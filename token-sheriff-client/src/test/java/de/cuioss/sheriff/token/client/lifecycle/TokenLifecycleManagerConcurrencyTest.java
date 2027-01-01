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

import de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Many sessions on one {@link TokenLifecycleManager} at the same time ({@code CLIENT-29}).
 * <p>
 * The sessions share the map of rotation families, which even a read reorders and which evicts beyond its
 * bound. The bound is small here, so every thread inserts, reorders and evicts at once. The family map is
 * observed through the public API afterwards: a map that lost or kept an entry it should not have no longer
 * tracks exactly the last sessions stored.
 */
@EnableTestLogger
@DisplayName("TokenLifecycleManager serves many sessions at the same time")
class TokenLifecycleManagerConcurrencyTest {

    private static final int THREADS = 16;
    private static final int SESSIONS_PER_THREAD = 200;
    private static final int FAMILY_BOUND = 32;
    private static final int ROUNDS = 5;
    private static final long WAIT_SECONDS = 30;

    @RepeatedTest(ROUNDS)
    @DisplayName("Should rotate every session and keep the family map intact under concurrent eviction")
    void shouldKeepFamilyMapIntactAcrossSessions() throws Exception {
        var manager = new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler(), FAMILY_BOUND);
        var start = new CyclicBarrier(THREADS);
        // Daemon threads: a family map corrupted by a missing lock can spin for ever, and such a thread must
        // not keep the test JVM alive after the bounded read below has failed the test.
        ExecutorService pool = Executors.newFixedThreadPool(THREADS,
                task -> Thread.ofPlatform().daemon().unstarted(task));
        try {
            List<Future<List<Optional<String>>>> workers = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                String worker = "worker-" + i + "-";
                workers.add(pool.submit(() -> {
                    start.await(WAIT_SECONDS, TimeUnit.SECONDS);
                    return rotateSessions(manager, worker, SESSIONS_PER_THREAD);
                }));
            }
            for (int i = 0; i < THREADS; i++) {
                assertEquals(successors("worker-" + i + "-", SESSIONS_PER_THREAD),
                        workers.get(i).get(WAIT_SECONDS, TimeUnit.SECONDS),
                        "every session rotates to its own successor");
            }
        } finally {
            pool.shutdownNow();
        }

        rotateSessions(manager, "before-last-", 1);
        rotateSessions(manager, "last-", FAMILY_BOUND);
        for (int i = 0; i < FAMILY_BOUND; i++) {
            assertTrue(replayIsReuse(manager, "last-" + i), "last-" + i + " is within the bound, so it is tracked");
        }
        assertFalse(replayIsReuse(manager, "before-last-0"), "the session before the last ones was evicted");
    }

    /** Stores and rotates {@code count} sessions; answers the refresh token each of them holds afterwards. */
    private static List<Optional<String>> rotateSessions(TokenLifecycleManager manager, String prefix, int count) {
        List<Optional<String>> held = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            String session = prefix + i;
            manager.store(session, bundle(session));
            held.add(manager.applyRefresh(session, "first-" + session, "access", "second-" + session, null, null,
                    null).map(StoredToken::refreshToken));
        }
        return held;
    }

    private static List<Optional<String>> successors(String prefix, int count) {
        List<Optional<String>> successors = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            successors.add(Optional.of("second-" + prefix + i));
        }
        return successors;
    }

    /** Replays the superseded token of {@code session}: reuse while its family is tracked, accepted after. */
    private static boolean replayIsReuse(TokenLifecycleManager manager, String session) {
        manager.store(session, bundle(session));
        try {
            manager.applyRefresh(session, "first-" + session, "access", "replayed-" + session, null, null, null);
            return false;
        } catch (RefreshTokenFamilyRevokedException _) {
            return true;
        }
    }

    private static StoredToken bundle(String session) {
        return new StoredToken("access", "first-" + session, null, null, null, null);
    }
}
