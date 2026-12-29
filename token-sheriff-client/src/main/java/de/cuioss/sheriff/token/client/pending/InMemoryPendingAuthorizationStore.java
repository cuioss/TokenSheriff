/*
 * Copyright © 2025-present CUI-OpenSource-Software (info@cuioss.de)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package de.cuioss.sheriff.token.client.pending;

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Comparator;
import java.util.Deque;
import java.util.Iterator;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * The default, in-memory {@link PendingAuthorizationStore} ({@code CLIENT-37}).
 * <p>
 * <strong>Reference.</strong> Each record is stored under 32 bytes from a {@link SecureRandom},
 * encoded base64url without padding. The reference names the record only: {@code take} hands out
 * nothing without the binding value. {@code release} checks no binding value, so whoever supplies the
 * reference to it removes the record; an application passes only a reference its own {@code put}
 * returned.
 * <p>
 * <strong>Binding.</strong> Only the SHA-256 digest of the binding value's UTF-16 code units is kept;
 * hashing the code units rather than a charset encoding keeps an unpaired surrogate distinct, so two
 * different values never share a digest. {@code take}
 * compares the digest of the presented value with {@link MessageDigest#isEqual(byte[], byte[])}, so
 * neither the content nor the length of the stored value leaks through timing.
 * <p>
 * <strong>Bounds and concurrency.</strong> Records sit in a {@link ConcurrentHashMap}; each source key
 * keeps its own insertion-ordered queue behind its own lock, and there is no global lock. A
 * {@code put} first computes the new record's expiry instant, before it touches any record or slot, so
 * a {@code put} whose expiry the clock cannot represent fails and leaves the store unchanged. It then
 * purges the source's expired entries. At the per-source bound it evicts the
 * source's own oldest entry and hands that entry's total slot to the new record; below the bound it
 * reserves a total slot with a compare-and-set that never counts past the total bound. When no slot is
 * free it purges the expired entries store-wide, which an index in order of expiry finds without looking at
 * a live one, and tries once more, and only then refuses the start with
 * {@link PendingAuthorizationStoreSaturatedException}, keeping every stored record. Every removal —
 * take, release, eviction or expiry — is one conditional map removal of the expected record, so exactly
 * one caller wins a record. A take, release or expiry releases exactly one reserved slot; an eviction
 * passes its slot on to the record that replaces it. A {@code put} that fails gives its slot back and
 * replaces no entry.
 * <p>
 * <strong>Source keys.</strong> The store keeps the SHA-256 digest of a source key and not the key, so its
 * memory does not grow with the length of the keys an application derives.
 * <p>
 * <strong>Logging.</strong> A refused start logs
 * {@link ClientLogMessages.WARN#PENDING_AUTHORIZATION_STORE_SATURATED} at most once a minute, and
 * at {@code DEBUG} otherwise, so the number of records does not follow the traffic. No log record
 * names a reference, binding value or source key.
 * <p>
 * <strong>One process.</strong> The store lives in process memory, and a started login cannot leave
 * the process: a {@link FlowContext} has no public constructor and cannot be built again from stored
 * values. An application running several instances routes the callback to the instance that started
 * the login (sticky routing). A restart ends the logins started before it.
 *
 * @since 1.0
 */
public class InMemoryPendingAuthorizationStore implements PendingAuthorizationStore {

    private static final CuiLogger LOGGER = new CuiLogger(InMemoryPendingAuthorizationStore.class);

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();
    private static final int REFERENCE_BYTES = 32;
    private static final String DIGEST_ALGORITHM = "SHA-256";

    /** The least time between two WARN records of refused starts. */
    static final Duration WARN_INTERVAL = Duration.ofMinutes(1);

    private final PendingAuthorizationLimits limits;
    private final Clock clock;
    private final Supplier<String> references;
    private final ConcurrentMap<String, PendingRecord> records = new ConcurrentHashMap<>();
    private final ConcurrentMap<String, SourceQueue> sources = new ConcurrentHashMap<>();
    private final AtomicInteger reserved = new AtomicInteger();
    private final AtomicReference<@Nullable Instant> lastWarning = new AtomicReference<>();

    /** Every stored record in the order it expires in, so that a full store finds the expired ones first. */
    private final NavigableSet<PendingRecord> byExpiry = new ConcurrentSkipListSet<>(
            Comparator.comparing(PendingRecord::expiresAt).thenComparing(PendingRecord::reference));

    /**
     * Creates a store with the {@link PendingAuthorizationLimits#defaults() default limits} and the
     * system clock.
     */
    public InMemoryPendingAuthorizationStore() {
        this(PendingAuthorizationLimits.defaults(), Clock.systemUTC());
    }

    /**
     * Creates a store with the given limits and clock.
     *
     * @param limits the validated limits; must not be {@code null}
     * @param clock  the clock that decides expiry; must not be {@code null}
     */
    public InMemoryPendingAuthorizationStore(PendingAuthorizationLimits limits, Clock clock) {
        this(limits, clock, InMemoryPendingAuthorizationStore::newReference);
    }

    /**
     * @param limits     the validated limits
     * @param clock      the clock that decides expiry
     * @param references draws the reference of a new record; it may fail
     */
    InMemoryPendingAuthorizationStore(PendingAuthorizationLimits limits, Clock clock, Supplier<String> references) {
        this.references = Objects.requireNonNull(references, "references must not be null");
        this.limits = Objects.requireNonNull(limits, "limits must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public String put(String sourceKey, String binding, FlowContext context) {
        requireNonBlank(sourceKey, "sourceKey");
        requireNonBlank(binding, "binding");
        Objects.requireNonNull(context, "context must not be null");
        String source = BASE64_URL.encodeToString(digest(sourceKey));
        byte[] bindingDigest = digest(binding);
        Instant now = clock.instant();
        // Computed before any record or slot is touched: if it throws, the store is unchanged.
        Instant expiresAt = now.plus(limits.lifetime());
        Optional<String> stored = storeInSource(source, bindingDigest, context, now, expiresAt);
        if (stored.isEmpty()) {
            purgeExpiredStoreWide(now);
            stored = storeInSource(source, bindingDigest, context, now, expiresAt);
        }
        return stored.orElseThrow(this::refuse);
    }

    @Override
    public Optional<FlowContext> take(@Nullable String reference, @Nullable String binding) {
        if (reference == null || binding == null || binding.isBlank()) {
            return Optional.empty();
        }
        PendingRecord pending = records.get(reference);
        if (pending == null) {
            return Optional.empty();
        }
        if (pending.isExpiredAt(clock.instant())) {
            remove(pending);
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(pending.bindingDigest, digest(binding))) {
            LOGGER.debug("Refused a pending-authorization take with a non-matching binding");
            return Optional.empty();
        }
        return remove(pending) ? Optional.of(pending.context) : Optional.empty();
    }

    @Override
    public boolean release(@Nullable String reference) {
        if (reference == null) {
            return false;
        }
        PendingRecord pending = records.get(reference);
        return pending != null && remove(pending);
    }

    /**
     * Stores the record under the lock of its source's live queue. A queue retired by a concurrent
     * removal is skipped, and the next call to {@code computeIfAbsent} yields its replacement.
     */
    private Optional<String> storeInSource(String sourceKey, byte[] bindingDigest, FlowContext context,
            Instant now, Instant expiresAt) {
        while (true) {
            SourceQueue queue = sources.computeIfAbsent(sourceKey, key -> new SourceQueue());
            queue.lock.lock();
            try {
                if (!queue.retired) {
                    return storeUnderLock(queue, sourceKey, bindingDigest, context, now, expiresAt);
                }
            } finally {
                queue.lock.unlock();
            }
        }
    }

    /**
     * Purges the source's expired entries and stores the record if it can get a total slot: the one of
     * the source's own oldest record when the source is at its per-source bound, a free one otherwise.
     * Runs under the source's lock.
     */
    private Optional<String> storeUnderLock(SourceQueue queue, String sourceKey, byte[] bindingDigest,
            FlowContext context, Instant now, Instant expiresAt) {
        purgeExpired(queue, now);
        boolean replacing = queue.records.size() >= limits.maxPerSource();
        if (!replacing && !reserveSlot()) {
            retireIfEmpty(queue, sourceKey);
            return Optional.empty();
        }
        boolean stored = false;
        try {
            // Drawing the reference is what can fail, and nothing is evicted before it
            PendingRecord pending = new PendingRecord(references.get(), sourceKey, bindingDigest, context, expiresAt);
            if (replacing) {
                evictOldest(queue);
            }
            queue.records.addLast(pending);
            byExpiry.add(pending);
            records.put(pending.reference, pending);
            stored = true;
            return Optional.of(pending.reference);
        } finally {
            if (!stored) {
                if (!replacing) {
                    reserved.decrementAndGet();
                }
                retireIfEmpty(queue, sourceKey);
            }
        }
    }

    /**
     * Evicts the oldest record of a source at its bound and keeps its total slot reserved for
     * the record about to be stored. The slot is never released in between, so a concurrent start of
     * another source cannot claim it and get this source refused after it lost a login. Runs under the
     * source's lock, under which every record of the queue is also in the map.
     */
    private void evictOldest(SourceQueue queue) {
        PendingRecord oldest = queue.records.removeFirst();
        byExpiry.remove(oldest);
        records.remove(oldest.reference, oldest);
    }

    private boolean reserveSlot() {
        while (true) {
            int current = reserved.get();
            if (current >= limits.maxTotal()) {
                return false;
            }
            if (reserved.compareAndSet(current, current + 1)) {
                return true;
            }
        }
    }

    private PendingAuthorizationStoreSaturatedException refuse() {
        // Read in this order, and not taken from the start: a start that waited would look like a clock set back
        Instant last = lastWarning.get();
        Instant now = clock.instant();
        // The distance, not the time since: a warning from a clock that ran ahead must not silence the next ones
        boolean due = last == null || Duration.between(last, now).abs().compareTo(WARN_INTERVAL) >= 0;
        if (due && lastWarning.compareAndSet(last, now)) {
            LOGGER.warn(ClientLogMessages.WARN.PENDING_AUTHORIZATION_STORE_SATURATED, limits.maxTotal());
        } else {
            LOGGER.debug("Pending-authorization store is at its total bound of %s; refused a new login",
                    limits.maxTotal());
        }
        return new PendingAuthorizationStoreSaturatedException(limits.maxTotal());
    }

    /** Removes a record from the map and its source queue; returns whether this caller removed it. */
    private boolean remove(PendingRecord pending) {
        SourceQueue queue = sources.get(pending.sourceKey);
        if (queue == null) {
            return false;
        }
        queue.lock.lock();
        try {
            boolean removed = removeUnderLock(queue, pending);
            retireIfEmpty(queue, pending.sourceKey);
            return removed;
        } finally {
            queue.lock.unlock();
        }
    }

    private boolean removeUnderLock(SourceQueue queue, PendingRecord pending) {
        queue.records.remove(pending);
        byExpiry.remove(pending);
        if (records.remove(pending.reference, pending)) {
            reserved.decrementAndGet();
            return true;
        }
        return false;
    }

    /**
     * Removes every expired record of the queue. The whole queue is scanned: after the clock stepped
     * back, an expired record sits behind a live one. Runs under the source's lock.
     */
    private void purgeExpired(SourceQueue queue, Instant now) {
        Iterator<PendingRecord> stored = queue.records.iterator();
        while (stored.hasNext()) {
            PendingRecord pending = stored.next();
            if (pending.isExpiredAt(now)) {
                stored.remove();
                byExpiry.remove(pending);
                if (records.remove(pending.reference, pending)) {
                    reserved.decrementAndGet();
                }
            }
        }
    }

    private void purgeExpiredStoreWide(Instant now) {
        for (PendingRecord pending : byExpiry) {
            if (!pending.isExpiredAt(now)) {
                return;
            }
            remove(pending);
        }
    }

    private void retireIfEmpty(SourceQueue queue, String sourceKey) {
        if (queue.records.isEmpty()) {
            queue.retired = true;
            sources.remove(sourceKey, queue);
        }
    }

    private static String newReference() {
        byte[] entropy = new byte[REFERENCE_BYTES];
        SECURE_RANDOM.nextBytes(entropy);
        return BASE64_URL.encodeToString(entropy);
    }

    /**
     * Hashes the UTF-16 code units of a binding value or a source key, high byte first. Unlike a charset encoder, this
     * keeps an unpaired surrogate as it is instead of replacing it, so two different values never share
     * a digest input.
     */
    private static byte[] digest(String value) {
        MessageDigest sha256;
        try {
            sha256 = MessageDigest.getInstance(DIGEST_ALGORITHM);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
        for (int i = 0; i < value.length(); i++) {
            char unit = value.charAt(i);
            sha256.update((byte) (unit >>> Byte.SIZE));
            sha256.update((byte) unit);
        }
        return sha256.digest();
    }

    private static void requireNonBlank(String value, String name) {
        Objects.requireNonNull(value, name + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    /** The insertion-ordered records of one source key, guarded by the queue's own lock. */
    private static final class SourceQueue {

        private final ReentrantLock lock = new ReentrantLock();
        private final Deque<PendingRecord> records = new ArrayDeque<>();
        private boolean retired;
    }

    /** One pending login; identity equality, so a conditional removal targets exactly this record. */
    private static final class PendingRecord {

        private final String reference;
        private final String sourceKey;
        private final byte[] bindingDigest;
        private final FlowContext context;
        private final Instant expiresAt;

        private PendingRecord(String reference, String sourceKey, byte[] bindingDigest, FlowContext context,
                Instant expiresAt) {
            this.reference = reference;
            this.sourceKey = sourceKey;
            this.bindingDigest = bindingDigest;
            this.context = context;
            this.expiresAt = expiresAt;
        }

        private Instant expiresAt() {
            return expiresAt;
        }

        private String reference() {
            return reference;
        }

        private boolean isExpiredAt(Instant now) {
            return !now.isBefore(expiresAt);
        }
    }
}
