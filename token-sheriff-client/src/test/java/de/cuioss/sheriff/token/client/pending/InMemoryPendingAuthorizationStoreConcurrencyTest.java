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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.time.Clock;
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
 * Concurrency of {@link InMemoryPendingAuthorizationStore} ({@code CLIENT-37}): a record is handed out
 * to exactly one of many racing callers, concurrent starts never store more than the total bound, and a
 * take racing an eviction of the same record yields at most one owner. Every race starts behind a
 * latch and every wait is bounded.
 */
@DisplayName("InMemoryPendingAuthorizationStore concurrency")
class InMemoryPendingAuthorizationStoreConcurrencyTest {

    private static final String REDIRECT_URI = "https://app.example.com/callback";
    private static final String BINDING = "browser-binding-value";
    private static final int THREADS = 16;
    private static final long TIMEOUT_SECONDS = 10;

    private final ExecutorService executor = Executors.newFixedThreadPool(THREADS);

    @AfterEach
    void shutdown() throws InterruptedException {
        executor.shutdownNow();
        assertTrue(executor.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS), "workers stopped");
    }

    private static InMemoryPendingAuthorizationStore store(int maxPerSource) {
        return new InMemoryPendingAuthorizationStore(new PendingAuthorizationLimits(
                        PendingAuthorizationLimits.DEFAULT_LIFETIME, maxPerSource, PendingAuthorizationLimits.MIN_MAX_TOTAL),
                Clock.systemUTC());
    }

    /** Runs every task behind one start latch and returns their results, each wait bounded. */
    private <T> List<T> race(List<Callable<T>> tasks) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (Callable<T> task : tasks) {
            futures.add(executor.submit(() -> {
                assertTrue(start.await(TIMEOUT_SECONDS, TimeUnit.SECONDS), "start latch released");
                return task.call();
            }));
        }
        start.countDown();
        List<T> results = new ArrayList<>();
        for (Future<T> future : futures) {
            results.add(future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
        return results;
    }

    @RepeatedTest(5)
    @DisplayName("Should hand a record to exactly one of many concurrent takers")
    void shouldTakeOnceUnderConcurrency() throws Exception {
        var store = store(PendingAuthorizationLimits.MIN_MAX_TOTAL);
        FlowContext context = FlowContext.create(REDIRECT_URI);
        String reference = store.put("source-a", BINDING, context);
        List<Callable<Optional<FlowContext>>> takers = new ArrayList<>();
        for (int i = 0; i < THREADS; i++) {
            takers.add(() -> store.take(reference, BINDING));
        }

        List<Optional<FlowContext>> results = race(takers);

        assertAll("single use under concurrency",
                () -> assertEquals(1, results.stream().filter(Optional::isPresent).count(), "exactly one taker wins"),
                () -> assertSame(context, results.stream().flatMap(Optional::stream).findFirst().orElseThrow(),
                        "the winner receives the stored context"));
    }

    @RepeatedTest(5)
    @DisplayName("Should never store more than the total bound under concurrent starts")
    void shouldNotOvershootTotalBound() throws Exception {
        int maxTotal = PendingAuthorizationLimits.MIN_MAX_TOTAL;
        var store = store(PendingAuthorizationLimits.MIN_MAX_TOTAL);
        int perThread = maxTotal / THREADS + 5;
        List<Callable<List<String>>> starters = new ArrayList<>();
        for (int t = 0; t < THREADS; t++) {
            String source = "source-" + t;
            starters.add(() -> {
                List<String> stored = new ArrayList<>();
                for (int i = 0; i < perThread; i++) {
                    try {
                        stored.add(store.put(source, BINDING, FlowContext.create(REDIRECT_URI)));
                    } catch (PendingAuthorizationStoreSaturatedException expected) {
                        // the total bound was reached; this start is refused, which is what is counted
                    }
                }
                return stored;
            });
        }

        List<String> stored = race(starters).stream().flatMap(List::stream).toList();

        long takeable = stored.stream().filter(reference -> store.take(reference, BINDING).isPresent()).count();
        assertAll("total bound under concurrency",
                () -> assertEquals(maxTotal, stored.size(), "exactly the total bound was accepted"),
                () -> assertEquals(maxTotal, takeable, "every accepted start is still stored"));
    }

    @RepeatedTest(5)
    @DisplayName("Should give a record racing between take and eviction at most one owner")
    void shouldYieldAtMostOneOwnerWhenTakeRacesEviction() throws Exception {
        var store = store(1);
        FlowContext context = FlowContext.create(REDIRECT_URI);
        String reference = store.put("source-a", BINDING, context);
        List<Callable<Boolean>> racers = new ArrayList<>();
        for (int i = 0; i < THREADS / 2; i++) {
            racers.add(() -> store.take(reference, BINDING).isPresent());
            racers.add(() -> {
                store.put("source-a", BINDING, FlowContext.create(REDIRECT_URI));
                return false;
            });
        }

        long owners = race(racers).stream().filter(Boolean::booleanValue).count();

        assertAll("take against eviction",
                () -> assertTrue(owners <= 1, "at most one taker owns the record, got " + owners),
                () -> assertTrue(store.take(reference, BINDING).isEmpty(), "the record is gone either way"));
    }

    @RepeatedTest(5)
    @DisplayName("Should never refuse a source at its own bound while other sources compete for the full store")
    void shouldKeepEvictedSlotForTheEvictingSource() throws Exception {
        var store = store(1);
        FlowContext context = FlowContext.create(REDIRECT_URI);
        for (int i = 0; i < PendingAuthorizationLimits.MIN_MAX_TOTAL; i++) {
            store.put("source-" + i, BINDING, context);
        }
        int attempts = 500;
        List<Callable<Integer>> racers = new ArrayList<>();
        for (int t = 0; t < THREADS / 2; t++) {
            String atItsBound = "source-" + t;
            String newcomer = "newcomer-" + t;
            racers.add(() -> refusals(store, atItsBound, context, attempts));
            racers.add(() -> attempts - refusals(store, newcomer, context, attempts));
        }

        List<Integer> results = race(racers);

        assertAll("a full store under competing starts",
                () -> assertEquals(0, results.stream().mapToInt(Integer::intValue).sum(),
                        "a source at its bound is never refused and a newcomer never takes its place"));
    }

    /** Starts {@code attempts} logins for one source and returns how many of them were refused. */
    private static int refusals(PendingAuthorizationStore store, String source, FlowContext context, int attempts) {
        int refused = 0;
        for (int i = 0; i < attempts; i++) {
            try {
                store.put(source, BINDING, context);
            } catch (PendingAuthorizationStoreSaturatedException expected) {
                refused++;
            }
        }
        return refused;
    }

    @RepeatedTest(5)
    @DisplayName("Should keep a new login takeable while a take empties its source's queue")
    void shouldNotStoreIntoARetiredQueue() throws Exception {
        var store = store(PendingAuthorizationLimits.MIN_MAX_TOTAL);
        FlowContext context = FlowContext.create(REDIRECT_URI);
        List<Callable<Integer>> logins = new ArrayList<>();
        for (int t = 0; t < 2; t++) {
            logins.add(() -> lostLogins(store, "source-a", context, 2000));
        }

        List<Integer> lost = race(logins);

        assertEquals(0, lost.stream().mapToInt(Integer::intValue).sum(), "every started login is takeable");
    }

    /** Starts and at once takes {@code attempts} logins and returns how many of them were not there. */
    private static int lostLogins(PendingAuthorizationStore store, String source, FlowContext context, int attempts) {
        int lost = 0;
        for (int i = 0; i < attempts; i++) {
            if (store.take(store.put(source, BINDING, context), BINDING).isEmpty()) {
                lost++;
            }
        }
        return lost;
    }

    @Test
    @DisplayName("Should keep per-source bounds independent under concurrent starts from many sources")
    void shouldKeepPerSourceBoundsUnderConcurrency() throws Exception {
        int maxPerSource = 2;
        var store = store(maxPerSource);
        List<Callable<List<String>>> starters = new ArrayList<>();
        for (int t = 0; t < THREADS; t++) {
            String source = "source-" + t;
            starters.add(() -> {
                List<String> stored = new ArrayList<>();
                for (int i = 0; i < 4; i++) {
                    stored.add(store.put(source, BINDING, FlowContext.create(REDIRECT_URI)));
                }
                return stored;
            });
        }

        List<List<String>> perSource = race(starters);

        perSource.forEach(stored -> assertAll("one source",
                () -> assertTrue(store.take(stored.getFirst(), BINDING).isEmpty(), "oldest evicted"),
                () -> assertTrue(store.take(stored.get(1), BINDING).isEmpty(), "next oldest evicted"),
                () -> assertTrue(store.take(stored.get(2), BINDING).isPresent(), "second newest kept"),
                () -> assertTrue(store.take(stored.get(3), BINDING).isPresent(), "newest kept")));
    }
}
