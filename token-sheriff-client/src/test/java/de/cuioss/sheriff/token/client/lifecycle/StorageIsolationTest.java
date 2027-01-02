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
package de.cuioss.sheriff.token.client.lifecycle;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cross-session isolation tests for {@link InMemoryTokenStore} ({@code CLIENT-29}) — deliverable 9.
 * <p>
 * Verifies that tokens stored for one session never leak into another, including under concurrent
 * store/retrieve/remove across many sessions.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("TokenStore cross-session isolation")
class StorageIsolationTest {

    private static final int THREADS = 16;
    private static final long WAIT_SECONDS = 10;

    @Test
    @DisplayName("Should keep each session's token isolated from every other session")
    void shouldIsolateSessions() {
        var store = new InMemoryTokenStore();
        String sessionA = Generators.letterStrings(10, 20).next();
        String sessionB = Generators.letterStrings(21, 30).next();
        StoredToken tokenA = new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null, null, null);
        StoredToken tokenB = new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null, null, null);

        store.store(sessionA, tokenA);
        store.store(sessionB, tokenB);
        store.remove(sessionA);

        assertAll("isolation",
                () -> assertTrue(store.retrieve(sessionA).isEmpty(), "removing A does not affect A's own emptiness"),
                () -> assertEquals(tokenB, store.retrieve(sessionB).orElseThrow(),
                        "removing A leaves B untouched"));
    }

    @Test
    @DisplayName("Should keep every session's token intact under concurrent store, retrieve and remove")
    void shouldRemainConsistentUnderConcurrency() throws Exception {
        var store = new InMemoryTokenStore();
        int sessions = 64;
        Map<String, StoredToken> kept = new LinkedHashMap<>();
        Map<String, StoredToken> removed = new LinkedHashMap<>();
        for (int i = 0; i < sessions; i++) {
            kept.put("kept-" + i, bundle());
            removed.put("removed-" + i, bundle());
        }

        ExecutorService pool = Executors.newFixedThreadPool(THREADS);
        var start = new CyclicBarrier(THREADS + 1);
        List<Future<Integer>> gates = new ArrayList<>();
        List<Future<Optional<StoredToken>>> retrievals = new ArrayList<>();
        List<Future<Optional<StoredToken>>> removals = new ArrayList<>();
        try {
            for (int i = 0; i < THREADS; i++) {
                gates.add(pool.submit(() -> start.await(WAIT_SECONDS, TimeUnit.SECONDS)));
            }
            kept.forEach((id, token) -> retrievals.add(pool.submit(() -> {
                store.store(id, token);
                return store.retrieve(id);
            })));
            removed.forEach((id, token) -> removals.add(pool.submit(() -> {
                store.store(id, token);
                return store.remove(id);
            })));
            start.await(WAIT_SECONDS, TimeUnit.SECONDS);
            for (Future<Integer> gate : gates) {
                gate.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }

            assertEquals(optionals(kept), results(retrievals), "every session retrieves its own token");
            assertEquals(optionals(removed), results(removals), "every removal hands back its session's token");
        } finally {
            pool.shutdownNow();
        }

        assertAll("the store after every task",
                () -> kept.forEach((id, token) -> assertEquals(Optional.of(token), store.retrieve(id),
                        "session " + id + " retains its own token")),
                () -> removed.keySet().forEach(id -> assertEquals(Optional.empty(), store.retrieve(id),
                        "session " + id + " is gone")));
    }

    private static StoredToken bundle() {
        return new StoredToken(Generators.letterStrings(20, 40).next(), null, null, null, null, null);
    }

    private static List<Optional<StoredToken>> optionals(Map<String, StoredToken> tokens) {
        return tokens.values().stream().map(Optional::of).toList();
    }

    /** Reads every future, so an exception in a task fails the test. */
    private static List<Optional<StoredToken>> results(List<Future<Optional<StoredToken>>> futures) throws Exception {
        List<Optional<StoredToken>> results = new ArrayList<>();
        for (Future<Optional<StoredToken>> future : futures) {
            results.add(future.get(WAIT_SECONDS, TimeUnit.SECONDS));
        }
        return results;
    }
}
