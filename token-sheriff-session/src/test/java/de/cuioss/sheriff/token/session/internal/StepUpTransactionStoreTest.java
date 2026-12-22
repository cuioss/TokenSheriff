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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the step-up transaction store ({@code SESSION-8}): a transaction is taken at most once, by the
 * session that stored it only, and not after its lifetime; an owner at its bound loses its own oldest
 * transaction; and at the total bound a new transaction is refused while those stored are kept.
 */
@DisplayName("StepUpTransactionStore")
class StepUpTransactionStoreTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final long ALICE = 1L;
    private static final long BOB = 2L;

    private final StepUpTransactionStore<String> store = new StepUpTransactionStore<>(LIFETIME, 3, 2);

    @Test
    @DisplayName("Should hand a transaction out once")
    void shouldTakeOnce() {
        store.put("state-1", "alice", ALICE, "tx-1", T0);

        Optional<String> first = store.take("state-1", ALICE, T0);
        Optional<String> second = store.take("state-1", ALICE, T0);

        assertAll("single use",
                () -> assertEquals(Optional.of("tx-1"), first),
                () -> assertEquals(Optional.empty(), second),
                () -> assertEquals(0, store.size()));
    }

    @Test
    @DisplayName("Should hand a transaction to the session that stored it only, and keep it for that session")
    void shouldBindToTheSession() {
        store.put("state-1", "alice", ALICE, "tx-1", T0);

        Optional<String> byBob = store.take("state-1", BOB, T0);
        Optional<String> byAlice = store.take("state-1", ALICE, T0);

        assertAll("session-bound",
                () -> assertEquals(Optional.empty(), byBob),
                () -> assertEquals(Optional.of("tx-1"), byAlice, "another session's take did not consume it"));
    }

    @Test
    @DisplayName("Should hand a transaction out until its lifetime has passed, and not at that instant")
    void shouldExpire() {
        store.put("state-1", "alice", ALICE, "tx-1", T0);
        store.put("state-2", "alice", ALICE, "tx-2", T0);

        Optional<String> inside = store.take("state-1", ALICE, T0.plus(LIFETIME).minusNanos(1));
        Optional<String> atLifetime = store.take("state-2", ALICE, T0.plus(LIFETIME));

        assertAll("lifetime",
                () -> assertEquals(Optional.of("tx-1"), inside),
                () -> assertEquals(Optional.empty(), atLifetime),
                () -> assertEquals(0, store.size(), "the expired transaction was dropped by the take"));
    }

    @Test
    @DisplayName("Should answer nothing for a key that was never stored")
    void shouldAnswerNothingForUnknownKey() {
        store.put("state-1", "alice", ALICE, "tx-1", T0);

        assertAll("unknown key",
                () -> assertEquals(Optional.empty(), store.take("state-2", ALICE, T0)),
                () -> assertEquals(Optional.empty(), store.take("", ALICE, T0)),
                () -> assertEquals(1, store.size()));
    }

    @Test
    @DisplayName("Should drop an owner's own oldest transaction at its bound")
    void shouldEvictOwnOldest() {
        store.put("bob-1", "bob", BOB, "tx-bob", T0);
        store.put("alice-1", "alice", ALICE, "tx-1", T0);
        store.put("alice-2", "alice", ALICE, "tx-2", T0);

        store.put("alice-3", "alice", ALICE, "tx-3", T0);

        assertAll("own-oldest eviction",
                () -> assertEquals(3, store.size()),
                () -> assertEquals(Optional.empty(), store.take("alice-1", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-2"), store.take("alice-2", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-3"), store.take("alice-3", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-bob"), store.take("bob-1", BOB, T0)));
    }

    @Test
    @DisplayName("Should refuse a new transaction at the total bound and keep those stored")
    void shouldRefuseAtTotalBound() {
        store.put("alice-1", "alice", ALICE, "tx-1", T0);
        store.put("alice-2", "alice", ALICE, "tx-2", T0);
        store.put("bob-1", "bob", BOB, "tx-bob", T0);

        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.put("carol-1", "carol", 3L, "tx-carol", T0));

        assertAll("refused, nothing dropped",
                () -> assertEquals(3, store.size()),
                () -> assertEquals(Optional.empty(), store.take("carol-1", 3L, T0)),
                () -> assertEquals(Optional.of("tx-1"), store.take("alice-1", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-bob"), store.take("bob-1", BOB, T0)));
    }

    @Test
    @DisplayName("Should drop expired transactions before a bound applies")
    void shouldDropExpiredBeforeBounds() {
        store.put("alice-1", "alice", ALICE, "tx-1", T0);
        store.put("alice-2", "alice", ALICE, "tx-2", T0);
        store.put("bob-1", "bob", BOB, "tx-bob", T0.plusSeconds(60));
        Instant later = T0.plus(LIFETIME);

        store.put("carol-1", "carol", 3L, "tx-carol", later);
        store.put("alice-3", "alice", ALICE, "tx-3", later);

        assertAll("expired transactions make room",
                () -> assertEquals(3, store.size()),
                () -> assertEquals(Optional.of("tx-bob"), store.take("bob-1", BOB, later), "not yet expired"),
                () -> assertEquals(Optional.of("tx-carol"), store.take("carol-1", 3L, later)),
                () -> assertEquals(Optional.of("tx-3"), store.take("alice-3", ALICE, later)));
    }

    @Test
    @DisplayName("Should refuse a key that is already stored and keep the stored transaction")
    void shouldRefuseStoredKey() {
        store.put("state-1", "alice", ALICE, "tx-alice", T0);

        assertThrows(IllegalStateException.class, () -> store.put("state-1", "bob", BOB, "tx-bob", T0));

        assertAll("the stored transaction is not burned",
                () -> assertEquals(1, store.size()),
                () -> assertEquals(Optional.empty(), store.take("state-1", BOB, T0)),
                () -> assertEquals(Optional.of("tx-alice"), store.take("state-1", ALICE, T0)));
    }

    @Test
    @DisplayName("Should store a key again once its transaction has expired")
    void shouldStoreExpiredKeyAgain() {
        store.put("state-1", "alice", ALICE, "tx-old", T0);
        Instant later = T0.plus(LIFETIME);

        store.put("state-1", "bob", BOB, "tx-new", later);

        assertAll("expired key",
                () -> assertEquals(1, store.size()),
                () -> assertEquals(Optional.of("tx-new"), store.take("state-1", BOB, later)));
    }

    @Test
    @DisplayName("Should count the bound per owner across that owner's sessions")
    void shouldBoundOwnerAcrossSessions() {
        long aliceAfterAnotherLogin = 7L;
        store.put("alice-1", "alice", ALICE, "tx-1", T0);
        store.put("alice-2", "alice", ALICE, "tx-2", T0);

        store.put("alice-3", "alice", aliceAfterAnotherLogin, "tx-3", T0);

        assertAll("one owner, two sessions",
                () -> assertEquals(2, store.size(), "a new session of the owner opens no further room"),
                () -> assertEquals(Optional.empty(), store.take("alice-1", ALICE, T0), "the owner's oldest"),
                () -> assertEquals(Optional.of("tx-2"), store.take("alice-2", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-3"), store.take("alice-3", aliceAfterAnotherLogin, T0)));
    }

    @Test
    @DisplayName("Should tell a start that the total bound is reached before anything is stored")
    void shouldRequireCapacity() {
        store.put("alice-1", "alice", ALICE, "tx-1", T0);
        store.put("alice-2", "alice", ALICE, "tx-2", T0);
        store.put("bob-1", "bob", BOB, "tx-bob", T0);
        Instant later = T0.plus(LIFETIME);

        assertAll("capacity",
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> store.requireCapacity("carol", T0), "an owner without a transaction of its own"),
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> store.requireCapacity("bob", T0), "an owner below its own bound frees nothing"),
                () -> assertDoesNotThrow(() -> store.requireCapacity("alice", T0),
                        "an owner at its bound makes room by dropping its own oldest"),
                () -> assertDoesNotThrow(() -> store.requireCapacity("carol", later),
                        "expired transactions make room"),
                () -> assertThrows(NullPointerException.class, () -> store.requireCapacity(null, T0)));
    }

    @Test
    @DisplayName("Should refuse absent arguments")
    void shouldRefuseAbsentArguments() {
        assertAll("null guards",
                () -> assertThrows(NullPointerException.class, () -> new StepUpTransactionStore<String>(null, 1, 1)),
                () -> assertThrows(NullPointerException.class, () -> store.put(null, "alice", ALICE, "tx", T0)),
                () -> assertThrows(NullPointerException.class, () -> store.put("state", "alice", ALICE, null, T0)),
                () -> assertThrows(NullPointerException.class, () -> store.put("state", null, ALICE, "tx", T0)),
                () -> assertThrows(NullPointerException.class, () -> store.take(null, ALICE, T0)));
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    @DisplayName("Should hand a transaction to exactly one of many concurrent takers")
    void shouldTakeOnceUnderConcurrency() throws Exception {
        int takers = 16;
        int rounds = 200;
        StepUpTransactionStore<String> shared = new StepUpTransactionStore<>(LIFETIME, rounds, rounds);
        ExecutorService executor = Executors.newFixedThreadPool(takers);
        try {
            for (int round = 0;round < rounds;round++) {
                String key = "state-" + round;
                shared.put(key, "alice", ALICE, "tx-" + round, T0);
                CountDownLatch start = new CountDownLatch(1);
                List<Future<Optional<String>>> results = new ArrayList<>();
                for (int taker = 0;taker < takers;taker++) {
                    Callable<Optional<String>> take = () -> {
                        start.await();
                        return shared.take(key, ALICE, T0);
                    };
                    results.add(executor.submit(take));
                }
                start.countDown();
                int won = 0;
                for (Future<Optional<String>> result : results) {
                    if (result.get().isPresent()) {
                        won++;
                    }
                }
                assertEquals(1, won, "round " + round);
            }
        } finally {
            executor.shutdownNow();
        }
        assertEquals(0, shared.size());
    }
}
