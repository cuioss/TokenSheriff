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
 * transaction; at the total bound a new transaction is refused while those stored are kept; a slot is
 * reserved before a transaction is stored; and the store's time does not run backwards.
 */
@DisplayName("StepUpTransactionStore")
class StepUpTransactionStoreTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofMinutes(5);
    private static final long ALICE = 1L;
    private static final long BOB = 2L;

    private final StepUpTransactionStore<String> store = new StepUpTransactionStore<>(LIFETIME, 3, 2);

    /** Stores a transaction the way a start does: a slot is reserved, then the transaction is put into it. */
    private void start(String key, Object owner, long sessionReference, String transaction, Instant now) {
        store.reserve(owner, now);
        store.put(key, owner, sessionReference, transaction, now);
    }

    @Test
    @DisplayName("Should hand a transaction out once")
    void shouldTakeOnce() {
        start("state-1", "alice", ALICE, "tx-1", T0);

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
        start("state-1", "alice", ALICE, "tx-1", T0);

        Optional<String> byBob = store.take("state-1", BOB, T0);
        Optional<String> byAlice = store.take("state-1", ALICE, T0);

        assertAll("session-bound",
                () -> assertEquals(Optional.empty(), byBob),
                () -> assertEquals(Optional.of("tx-1"), byAlice, "another session's take did not consume it"));
    }

    @Test
    @DisplayName("Should hand a transaction out until its lifetime has passed, and not at that instant")
    void shouldExpire() {
        start("state-1", "alice", ALICE, "tx-1", T0);
        start("state-2", "alice", ALICE, "tx-2", T0);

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
        start("state-1", "alice", ALICE, "tx-1", T0);

        assertAll("unknown key",
                () -> assertEquals(Optional.empty(), store.take("state-2", ALICE, T0)),
                () -> assertEquals(Optional.empty(), store.take("", ALICE, T0)),
                () -> assertEquals(1, store.size()));
    }

    @Test
    @DisplayName("Should drop an owner's own oldest transaction at its bound")
    void shouldEvictOwnOldest() {
        StepUpTransactionStore<String> roomy = new StepUpTransactionStore<>(LIFETIME, 4, 2);
        for (String[] started : new String[][]{{"bob-1", "bob"}, {"alice-1", "alice"}, {"alice-2", "alice"},
                {"alice-3", "alice"}}) {
            roomy.reserve(started[1], T0);
            roomy.put(started[0], started[1], "bob".equals(started[1]) ? BOB : ALICE, "tx-" + started[0], T0);
        }

        assertAll("own-oldest eviction",
                () -> assertEquals(3, roomy.size()),
                () -> assertEquals(Optional.empty(), roomy.take("alice-1", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-alice-2"), roomy.take("alice-2", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-alice-3"), roomy.take("alice-3", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-bob-1"), roomy.take("bob-1", BOB, T0)));
    }

    @Test
    @DisplayName("Should refuse a new transaction at the total bound and keep those stored")
    void shouldRefuseAtTotalBound() {
        start("alice-1", "alice", ALICE, "tx-1", T0);
        start("alice-2", "alice", ALICE, "tx-2", T0);
        start("bob-1", "bob", BOB, "tx-bob", T0);

        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.reserve("carol", T0));

        assertAll("refused, nothing dropped",
                () -> assertEquals(3, store.size()),
                () -> assertThrows(IllegalStateException.class,
                        () -> store.put("carol-1", "carol", 3L, "tx-carol", T0), "no slot, no transaction"),
                () -> assertEquals(Optional.empty(), store.take("carol-1", 3L, T0)),
                () -> assertEquals(Optional.of("tx-1"), store.take("alice-1", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-bob"), store.take("bob-1", BOB, T0)));
    }

    @Test
    @DisplayName("Should drop expired transactions before a bound applies")
    void shouldDropExpiredBeforeBounds() {
        start("alice-1", "alice", ALICE, "tx-1", T0);
        start("alice-2", "alice", ALICE, "tx-2", T0);
        start("bob-1", "bob", BOB, "tx-bob", T0.plusSeconds(60));
        Instant later = T0.plus(LIFETIME);

        start("carol-1", "carol", 3L, "tx-carol", later);
        start("alice-3", "alice", ALICE, "tx-3", later);

        assertAll("expired transactions make room",
                () -> assertEquals(3, store.size()),
                () -> assertEquals(Optional.of("tx-bob"), store.take("bob-1", BOB, later), "not yet expired"),
                () -> assertEquals(Optional.of("tx-carol"), store.take("carol-1", 3L, later)),
                () -> assertEquals(Optional.of("tx-3"), store.take("alice-3", ALICE, later)));
    }

    @Test
    @DisplayName("Should refuse a key that is already stored and keep the stored transaction")
    void shouldRefuseStoredKey() {
        start("state-1", "alice", ALICE, "tx-alice", T0);

        store.reserve("bob", T0);

        assertThrows(IllegalStateException.class, () -> store.put("state-1", "bob", BOB, "tx-bob", T0));

        assertAll("the stored transaction is not burned",
                () -> assertEquals(1, store.size()),
                () -> assertDoesNotThrow(() -> store.release("bob"),
                        "the refused transaction left its slot reserved"),
                () -> assertThrows(IllegalStateException.class, () -> store.release("bob"),
                        "and it is released once"),
                () -> assertEquals(Optional.empty(), store.take("state-1", BOB, T0)),
                () -> assertEquals(Optional.of("tx-alice"), store.take("state-1", ALICE, T0)));
    }

    @Test
    @DisplayName("Should store a key again once its transaction has expired")
    void shouldStoreExpiredKeyAgain() {
        start("state-1", "alice", ALICE, "tx-old", T0);
        Instant later = T0.plus(LIFETIME);

        start("state-1", "bob", BOB, "tx-new", later);

        assertAll("expired key",
                () -> assertEquals(1, store.size()),
                () -> assertEquals(Optional.of("tx-new"), store.take("state-1", BOB, later)));
    }

    @Test
    @DisplayName("Should count the bound per owner across that owner's sessions")
    void shouldBoundOwnerAcrossSessions() {
        long aliceAfterAnotherLogin = 7L;
        start("alice-1", "alice", ALICE, "tx-1", T0);
        start("alice-2", "alice", ALICE, "tx-2", T0);

        start("alice-3", "alice", aliceAfterAnotherLogin, "tx-3", T0);

        assertAll("one owner, two sessions",
                () -> assertEquals(2, store.size(), "a new session of the owner opens no further room"),
                () -> assertEquals(Optional.empty(), store.take("alice-1", ALICE, T0), "the owner's oldest"),
                () -> assertEquals(Optional.of("tx-2"), store.take("alice-2", ALICE, T0)),
                () -> assertEquals(Optional.of("tx-3"), store.take("alice-3", aliceAfterAnotherLogin, T0)));
    }

    @Test
    @DisplayName("Should count reserved slots against the total bound and give a released one back")
    void shouldReserveSlots() {
        start("alice-1", "alice", ALICE, "tx-1", T0);
        store.reserve("bob", T0);
        store.reserve("carol", T0);

        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> store.reserve("dave", T0),
                "one stored and two reserved reach the bound of three");
        store.release("carol");
        store.reserve("carol", T0);
        store.put("bob-1", "bob", BOB, "tx-bob", T0);
        store.put("carol-1", "carol", 3L, "tx-carol", T0);

        assertAll("every reserved slot was used or given back",
                () -> assertEquals(3, store.size()),
                () -> assertThrows(IllegalStateException.class,
                        () -> store.put("dave-1", "dave", 4L, "tx-dave", T0), "no slot is left reserved"),
                () -> assertThrows(IllegalStateException.class, () -> store.release("carol")),
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> store.reserve("dave", T0)));
    }

    @Test
    @DisplayName("Should let one owner reserve no more slots than it holds transactions")
    void shouldBoundAnOwnersReservedSlots() {
        StepUpTransactionStore<String> roomy = new StepUpTransactionStore<>(LIFETIME, 10, 2);
        roomy.reserve("alice", T0);
        roomy.reserve("alice", T0);

        assertThrows(PendingAuthorizationStoreSaturatedException.class, () -> roomy.reserve("alice", T0),
                "two starts of one owner are in flight");

        assertAll("the pool stays open to the others, and a slot belongs to the owner it was reserved for",
                () -> assertDoesNotThrow(() -> roomy.reserve("bob", T0)),
                () -> assertThrows(IllegalStateException.class,
                        () -> roomy.put("carol-1", "carol", 3L, "tx-carol", T0), "carol reserved none"),
                () -> assertThrows(IllegalStateException.class, () -> roomy.release("carol")),
                () -> assertDoesNotThrow(() -> roomy.put("alice-1", "alice", ALICE, "tx-1", T0)),
                () -> assertDoesNotThrow(() -> roomy.reserve("alice", T0), "a stored start frees its slot"),
                () -> assertDoesNotThrow(() -> roomy.release("alice")),
                () -> assertDoesNotThrow(() -> roomy.release("alice")),
                () -> assertThrows(IllegalStateException.class, () -> roomy.release("alice"),
                        "each slot is given back once"),
                () -> assertEquals(1, roomy.size()));
    }

    @Test
    @DisplayName("Should refuse an owner at its own bound at the total bound like every other owner")
    void shouldRefuseOwnerAtItsBoundWhenFull() {
        start("alice-1", "alice", ALICE, "tx-1", T0);
        start("alice-2", "alice", ALICE, "tx-2", T0);
        start("bob-1", "bob", BOB, "tx-bob", T0);
        Instant later = T0.plus(LIFETIME);

        assertAll("the slot is reserved before anything of the owner is dropped",
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> store.reserve("alice", T0)),
                () -> assertEquals(Optional.of("tx-1"), store.take("alice-1", ALICE, T0), "nothing was dropped"),
                () -> assertDoesNotThrow(() -> store.reserve("alice", later), "expired transactions make room"),
                () -> assertEquals(0, store.size()));
    }

    @Test
    @DisplayName("Should keep the transactions in order of expiry when a start presents an earlier instant")
    void shouldNotRunBackwards() {
        StepUpTransactionStore<String> two = new StepUpTransactionStore<>(LIFETIME, 2, 2);
        Instant readFirst = T0;
        Instant readSecond = T0.plusSeconds(1);
        two.reserve("alice", readFirst);
        two.reserve("bob", readSecond);
        // The start that read the clock second stores first.
        two.put("bob-1", "bob", BOB, "tx-bob", readSecond);
        two.put("alice-1", "alice", ALICE, "tx-alice", readFirst);
        Instant betweenTheTwoDeadlines = readFirst.plus(LIFETIME).plusMillis(500);
        Instant atTheDeadline = readSecond.plus(LIFETIME);

        assertAll("both live one lifetime from the latest instant the store has seen",
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> two.reserve("carol", betweenTheTwoDeadlines), "both are live, so the store is full"),
                () -> assertEquals(Optional.of("tx-alice"), two.take("alice-1", ALICE, betweenTheTwoDeadlines),
                        "the one stored last is not older than the one stored before it"),
                () -> assertDoesNotThrow(() -> two.reserve("carol", atTheDeadline), "the other expired and made room"),
                () -> assertEquals(0, two.size()),
                () -> assertEquals(Optional.empty(), two.take("bob-1", BOB, readFirst),
                        "an earlier instant does not bring an expired transaction back"));
    }

    @Test
    @DisplayName("Should recover once a clock that had jumped ahead is corrected")
    void shouldRecoverAfterAForwardClockJump() {
        StepUpTransactionStore<String> two = new StepUpTransactionStore<>(LIFETIME, 2, 2);
        Instant ahead = T0.plus(Duration.ofDays(1));
        two.reserve("alice", ahead);
        two.put("alice-1", "alice", ALICE, "tx-alice", ahead);

        two.reserve("bob", T0);
        two.put("bob-1", "bob", BOB, "tx-bob", T0);
        Instant justBeforeTheDeadline = T0.plus(LIFETIME).minusNanos(1);

        assertAll("every transaction lives one lifetime of the corrected clock at most",
                () -> assertThrows(PendingAuthorizationStoreSaturatedException.class,
                        () -> two.reserve("carol", justBeforeTheDeadline), "both are live, so the store is full"),
                () -> assertDoesNotThrow(() -> two.reserve("carol", T0.plus(LIFETIME))),
                () -> assertEquals(0, two.size()));
    }

    @Test
    @DisplayName("Should store a transaction at the end of time without dropping another")
    void shouldStoreAtTheEndOfTime() {
        StepUpTransactionStore<String> one = new StepUpTransactionStore<>(LIFETIME, 2, 1);
        Instant nearTheEnd = Instant.MAX.minus(LIFETIME).minusSeconds(1);
        Instant pastTheLastDeadline = Instant.MAX.minus(LIFETIME).plusSeconds(1);
        one.reserve("bob", nearTheEnd);
        one.put("bob-1", "bob", BOB, "tx-bob", nearTheEnd);
        one.reserve("alice", pastTheLastDeadline);

        assertDoesNotThrow(() -> one.put("alice-1", "alice", ALICE, "tx-alice", pastTheLastDeadline),
                "an instant with no later deadline is stored with the last one there is");

        assertAll("nothing was dropped and no slot is left reserved",
                () -> assertEquals(2, one.size()),
                () -> assertThrows(IllegalStateException.class, () -> one.release("alice")),
                () -> assertEquals(Optional.of("tx-bob"), one.take("bob-1", BOB, pastTheLastDeadline)),
                () -> assertEquals(Optional.of("tx-alice"), one.take("alice-1", ALICE, pastTheLastDeadline)));
    }

    @Test
    @DisplayName("Should refuse absent arguments")
    void shouldRefuseAbsentArguments() {
        assertAll("null guards",
                () -> assertThrows(NullPointerException.class, () -> new StepUpTransactionStore<String>(null, 1, 1)),
                () -> assertThrows(NullPointerException.class, () -> store.put(null, "alice", ALICE, "tx", T0)),
                () -> assertThrows(NullPointerException.class, () -> store.put("state", "alice", ALICE, null, T0)),
                () -> assertThrows(NullPointerException.class, () -> store.put("state", null, ALICE, "tx", T0)),
                () -> assertThrows(NullPointerException.class, () -> store.take(null, ALICE, T0)),
                () -> assertThrows(NullPointerException.class, () -> store.take("state", ALICE, null)),
                () -> assertThrows(NullPointerException.class, () -> store.reserve("alice", null)),
                () -> assertThrows(NullPointerException.class, () -> store.reserve(null, T0)),
                () -> assertThrows(NullPointerException.class, () -> store.release(null)));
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
                shared.reserve("alice", T0);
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
