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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStoreSaturatedException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The bounded, single-use store of step-up transactions ({@code SESSION-8}): what a started step-up keeps
 * until its authorization callback returns.
 * <p>
 * <strong>Bound to the session.</strong> A transaction is stored for the session that started it, named by
 * its reference, and is handed out only to that session. A take for another session yields nothing and
 * leaves the transaction in place, and a key that is already stored is never stored again, so a party that
 * learned a key can neither complete nor burn another session's step-up.
 * <p>
 * <strong>Single use.</strong> {@link #take} removes what it returns, under the store's monitor: of several
 * takers of one key exactly one receives the transaction.
 * <p>
 * <strong>Bounds.</strong> Every transaction lives for the configured lifetime, and an expired one is never
 * handed out. Before a bound applies, the expired transactions are dropped. The second bound is per owner —
 * the end-user the starting session belongs to, whatever number of sessions that user has or had: an owner
 * at its bound loses its own oldest transaction, and no other owner's, so one user who logs in again and
 * again cannot fill the store. At the total bound a new transaction is refused with
 * {@link PendingAuthorizationStoreSaturatedException}, and every transaction already stored is kept.
 * <p>
 * <strong>A slot is reserved first.</strong> A caller {@link #reserve reserves} a slot before it builds —
 * and for a pushed request sends — the authorization request, {@link #put stores} the transaction into
 * that slot afterwards, and {@link #release releases} the slot when the request failed. Reserved slots
 * count against the total bound, so of several concurrent starts none builds a request the store then
 * refuses. An owner at its own bound is refused at the total bound like everyone else: nothing of its own
 * is dropped before its new request exists. One owner holds no more reserved slots than the per-owner
 * bound, whatever it has stored, so its starts in flight take no more of the total than its stored
 * transactions may: a further start of that owner is refused until one of them is stored or released. An
 * owner therefore occupies at most twice the per-owner bound of the total.
 * <p>
 * <strong>Time does not run backwards, but a clock is corrected.</strong> Every operation is evaluated at the
 * latest instant any operation has presented. A transaction stored with an instant its caller read before
 * another caller's is therefore not older than the transactions stored before it, and the transactions lie in
 * order of expiry. An instant more than one lifetime before the latest is no late caller: the clock had run
 * ahead and was set right. The store then goes on from that instant, and every transaction it holds expires one
 * lifetime after it at the latest.
 * <p>
 * The key is the {@code state} of the step-up's authorization request. The map is keyed by its SHA-256
 * digest, so a lookup never compares a presented value with a stored one byte by byte.
 * <p>
 * A final class, not an SPI. It is thread-safe: every operation runs under one monitor.
 *
 * @param <T> what a transaction carries
 * @since 1.0
 */
public final class StepUpTransactionStore<T> {

    private static final String OWNER_REQUIRED = "owner must not be null";

    private final Duration lifetime;
    private final int maxTransactions;
    private final int maxTransactionsPerOwner;

    /** The transactions by key digest, oldest first: one lifetime for all, so also in order of expiry. */
    private final Map<String, Entry<T>> transactions = new LinkedHashMap<>();

    /** The key digests of each owner's transactions, oldest first. */
    private final Map<Object, Deque<String>> keysByOwner = new HashMap<>();

    /** The slots reserved for transactions whose authorization request is being built. */
    private int reserved;

    /** How many of the reserved slots each owner holds; an owner without one has no entry. */
    private final Map<Object, Integer> reservedByOwner = new HashMap<>();

    /** The instant the store has reached; see {@link #advanceTo}. */
    private Instant latest = Instant.MIN;

    /**
     * @param lifetime                how long a transaction can be taken after it was stored, never
     *                                {@code null}
     * @param maxTransactions         how many transactions the store holds before a new one is refused
     * @param maxTransactionsPerOwner how many transactions one owner holds before a new one drops its
     *                                oldest
     */
    public StepUpTransactionStore(Duration lifetime, int maxTransactions, int maxTransactionsPerOwner) {
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime must not be null");
        this.maxTransactions = maxTransactions;
        this.maxTransactionsPerOwner = maxTransactionsPerOwner;
    }

    /**
     * Reserves the slot of a transaction, before the caller builds — and for a pushed request sends — its
     * authorization request. The caller then {@link #put stores} the transaction or {@link #release
     * releases} the slot.
     *
     * @param owner the owner of the session that starts, as {@link #put} takes it, never {@code null}
     * @param now   the instant of the start, never {@code null}
     * @throws PendingAuthorizationStoreSaturatedException if the live transactions and the reserved slots
     *                                                     together reach the total bound, or if
     *                                                     {@code owner} already holds as many reserved
     *                                                     slots as the per-owner bound allows; nothing
     *                                                     stored is dropped
     */
    public synchronized void reserve(Object owner, Instant now) {
        Objects.requireNonNull(owner, OWNER_REQUIRED);
        dropExpired(advanceTo(now));
        if (transactions.size() + reserved >= maxTransactions) {
            throw new PendingAuthorizationStoreSaturatedException(maxTransactions);
        }
        // One owner's starts in flight take no more of the total than its stored transactions may.
        if (reservedByOwner.getOrDefault(owner, 0) >= maxTransactionsPerOwner) {
            throw new PendingAuthorizationStoreSaturatedException(maxTransactionsPerOwner);
        }
        reserved++;
        reservedByOwner.merge(owner, 1, Integer::sum);
    }

    /**
     * Gives back a reserved slot no transaction was stored into.
     *
     * @param owner the owner the slot was reserved for, never {@code null}
     * @throws IllegalStateException if {@code owner} holds no reserved slot
     */
    public synchronized void release(Object owner) {
        Objects.requireNonNull(owner, OWNER_REQUIRED);
        useReservation(owner);
    }

    /**
     * Stores a transaction for a session, into a slot the caller {@link #reserve reserved}. The slot is used
     * up only when the transaction is stored: after a refusal the caller still {@link #release releases} it.
     *
     * @param key              the key the callback will present, never {@code null}
     * @param owner            the owner of the session, by which the per-owner bound is counted: a value
     *                         with {@code equals} and {@code hashCode}, never {@code null}
     * @param sessionReference the reference of the session that starts the step-up
     * @param transaction      what the transaction carries, never {@code null}
     * @param now              the instant of this call, never {@code null}: not that of the start, which may lie
     *                         further back than one lifetime and would then read as a clock set back
     * @throws IllegalStateException if {@code owner} holds no reserved slot, or if a live transaction is
     *                               stored under {@code key}; that transaction is kept, whoever stored it
     */
    public synchronized void put(String key, Object owner, long sessionReference, T transaction, Instant now) {
        Objects.requireNonNull(owner, OWNER_REQUIRED);
        Objects.requireNonNull(transaction, "transaction must not be null");
        String digest = digest(key);
        requireReservation(owner);
        Instant at = advanceTo(now);
        dropExpired(at);
        if (transactions.containsKey(digest)) {
            throw new IllegalStateException("A step-up transaction is already stored under this key");
        }
        // Everything that can fail has run before a reservation or a live transaction is touched: a put
        // that throws keeps both. It may have moved the store's time on and dropped expired transactions.
        Instant expiresAt = deadline(at);
        useReservation(owner);
        Deque<String> ownKeys = keysByOwner.computeIfAbsent(owner, _ -> new ArrayDeque<>());
        while (ownKeys.size() >= maxTransactionsPerOwner) {
            transactions.remove(ownKeys.removeFirst());
        }
        ownKeys.addLast(digest);
        transactions.put(digest, new Entry<>(owner, sessionReference, transaction, expiresAt));
    }

    /** One lifetime after {@code at}; an instant that close to {@link Instant#MAX} has no later deadline. */
    private Instant deadline(Instant at) {
        return at.isAfter(Instant.MAX.minus(lifetime)) ? Instant.MAX : at.plus(lifetime);
    }

    /**
     * Takes a transaction, at most once.
     *
     * @param key              the key the callback presented, never {@code null}
     * @param sessionReference the reference of the session the callback's request carries
     * @param now              the instant of the callback, never {@code null}
     * @return the transaction; empty for an unknown, expired or already taken key, and for a key another
     *         session stored, which stays in place
     */
    public synchronized Optional<T> take(String key, long sessionReference, Instant now) {
        String digest = digest(key);
        Instant at = advanceTo(now);
        Entry<T> entry = transactions.get(digest);
        if (entry == null) {
            return Optional.empty();
        }
        if (!at.isBefore(entry.expiresAt())) {
            remove(digest);
            return Optional.empty();
        }
        if (entry.sessionReference() != sessionReference) {
            return Optional.empty();
        }
        remove(digest);
        return Optional.of(entry.transaction());
    }

    /**
     * @return the number of transactions held, expired ones not yet dropped included; reserved slots are
     *         not counted
     */
    public synchronized int size() {
        return transactions.size();
    }

    /** Drops the transactions whose lifetime has passed; they lead the map. */
    private void dropExpired(Instant now) {
        Iterator<Map.Entry<String, Entry<T>>> oldestFirst = transactions.entrySet().iterator();
        while (oldestFirst.hasNext()) {
            Map.Entry<String, Entry<T>> candidate = oldestFirst.next();
            if (now.isBefore(candidate.getValue().expiresAt())) {
                return;
            }
            oldestFirst.remove();
            forget(candidate.getKey(), candidate.getValue().owner());
        }
    }

    /** Removes a stored transaction. */
    private void remove(String digest) {
        forget(digest, transactions.remove(digest).owner());
    }

    /** Takes a removed transaction out of its owner's list: every stored transaction is in one. */
    private void forget(String digest, Object owner) {
        Deque<String> ownKeys = keysByOwner.get(owner);
        ownKeys.remove(digest);
        if (ownKeys.isEmpty()) {
            keysByOwner.remove(owner);
        }
    }

    private void requireReservation(Object owner) {
        if (!reservedByOwner.containsKey(owner)) {
            throw new IllegalStateException("No slot is reserved for a step-up transaction");
        }
    }

    /** Takes one reserved slot of {@code owner} out of the count, stored into or given back. */
    private void useReservation(Object owner) {
        requireReservation(owner);
        reserved--;
        reservedByOwner.computeIfPresent(owner, (_, held) -> held == 1 ? null : held - 1);
    }

    /**
     * @return the latest instant any operation has presented, {@code now} included; {@code now} itself when the
     *         clock was set back by more than one lifetime
     */
    private Instant advanceTo(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        if (now.isAfter(latest)) {
            latest = now;
        } else if (latest.isAfter(deadline(now))) {
            latest = now;
            Instant latestDeadline = deadline(now);
            transactions.replaceAll((_, entry) -> entry.expiringBy(latestDeadline));
        }
        return latest;
    }

    private static String digest(String key) {
        Objects.requireNonNull(key, "key must not be null");
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private record Entry<T>(Object owner, long sessionReference, T transaction, Instant expiresAt) {

        Entry<T> expiringBy(Instant deadline) {
            return expiresAt.isAfter(deadline) ? new Entry<>(owner, sessionReference, transaction, deadline) : this;
        }
    }
}
