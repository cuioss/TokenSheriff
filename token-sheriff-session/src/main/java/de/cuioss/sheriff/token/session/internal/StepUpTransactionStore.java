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
 * leaves the transaction in place, so a party that learned a key can neither complete nor burn another
 * session's step-up.
 * <p>
 * <strong>Single use.</strong> {@link #take} removes what it returns, under the store's monitor: of several
 * takers of one key exactly one receives the transaction.
 * <p>
 * <strong>Bounds.</strong> Every transaction lives for the configured lifetime, and an expired one is never
 * handed out. Before a bound applies, the expired transactions are dropped. A session at its own bound loses
 * its own oldest transaction, and no other session's. At the total bound a new transaction is refused with
 * {@link PendingAuthorizationStoreSaturatedException}, and every transaction already stored is kept.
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

    private final Duration lifetime;
    private final int maxTransactions;
    private final int maxTransactionsPerSession;

    /** The transactions by key digest, oldest first: one lifetime for all, so also in order of expiry. */
    private final Map<String, Entry<T>> transactions = new LinkedHashMap<>();

    /** The key digests of each session's transactions, oldest first. */
    private final Map<Long, Deque<String>> keysBySession = new HashMap<>();

    /**
     * @param lifetime                  how long a transaction can be taken after it was stored, never
     *                                  {@code null}
     * @param maxTransactions           how many transactions the store holds before a new one is refused
     * @param maxTransactionsPerSession how many transactions one session holds before a new one drops its
     *                                  oldest
     */
    public StepUpTransactionStore(Duration lifetime, int maxTransactions, int maxTransactionsPerSession) {
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime must not be null");
        this.maxTransactions = maxTransactions;
        this.maxTransactionsPerSession = maxTransactionsPerSession;
    }

    /**
     * Stores a transaction for a session.
     *
     * @param key              the key the callback will present, never {@code null}
     * @param sessionReference the reference of the session that starts the step-up
     * @param transaction      what the transaction carries, never {@code null}
     * @param now              the instant of the start, never {@code null}
     * @throws PendingAuthorizationStoreSaturatedException if the store holds its total bound of live
     *                                                     transactions; nothing stored is dropped
     */
    public synchronized void put(String key, long sessionReference, T transaction, Instant now) {
        Objects.requireNonNull(transaction, "transaction must not be null");
        String digest = digest(key);
        dropExpired(now);
        remove(digest);
        Deque<String> ownKeys = keysBySession.computeIfAbsent(sessionReference, _ -> new ArrayDeque<>());
        while (ownKeys.size() >= maxTransactionsPerSession) {
            transactions.remove(ownKeys.removeFirst());
        }
        if (transactions.size() >= maxTransactions) {
            if (ownKeys.isEmpty()) {
                keysBySession.remove(sessionReference);
            }
            throw new PendingAuthorizationStoreSaturatedException(maxTransactions);
        }
        ownKeys.addLast(digest);
        transactions.put(digest, new Entry<>(sessionReference, transaction, now.plus(lifetime)));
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
        Entry<T> entry = transactions.get(digest);
        if (entry == null) {
            return Optional.empty();
        }
        if (!now.isBefore(entry.expiresAt())) {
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
     * @return the number of transactions held, expired ones not yet dropped included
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
            forget(candidate.getKey(), candidate.getValue().sessionReference());
        }
    }

    private void remove(String digest) {
        Entry<T> removed = transactions.remove(digest);
        if (removed != null) {
            forget(digest, removed.sessionReference());
        }
    }

    private void forget(String digest, long sessionReference) {
        Deque<String> ownKeys = keysBySession.get(sessionReference);
        if (ownKeys != null) {
            ownKeys.remove(digest);
            if (ownKeys.isEmpty()) {
                keysBySession.remove(sessionReference);
            }
        }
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

    private record Entry<T>(long sessionReference, T transaction, Instant expiresAt) {
    }
}
