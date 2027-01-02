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
package de.cuioss.sheriff.token.client.dpop;

import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Several threads on one {@link DpopProofGenerator} ({@code CLIENT-11}): the replay defence holds when the
 * same {@code jti} reaches the generator on all of them at the same moment.
 */
@EnableTestLogger
@DisplayName("DpopProofGenerator is safe for concurrent use")
class DpopProofGeneratorConcurrencyTest {

    private static final int THREADS = 8;
    private static final int ROUNDS = 500;
    private static final long WAIT_SECONDS = 30;

    @Test
    @DisplayName("Should emit exactly one proof per jti when every thread is handed the same jti at once")
    void shouldEmitOneProofPerJti() throws Exception {
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(new ECGenParameterSpec("secp256r1"));
        KeyPair proofKey = ec.generateKeyPair();
        ThreadLocal<String> jti = new ThreadLocal<>();
        var generator = new DpopProofGenerator(proofKey, "ES256", jti::get);
        var round = new CyclicBarrier(THREADS);
        ExecutorService pool = Executors.newFixedThreadPool(THREADS,
                task -> Thread.ofPlatform().daemon().unstarted(task));

        int emitted = 0;
        try {
            List<Future<Integer>> workers = new ArrayList<>();
            for (int i = 0; i < THREADS; i++) {
                workers.add(pool.submit(() -> {
                    int proofs = 0;
                    for (int current = 0; current < ROUNDS; current++) {
                        jti.set("jti-" + current);
                        round.await(WAIT_SECONDS, TimeUnit.SECONDS);
                        proofs += emits(generator);
                    }
                    return proofs;
                }));
            }
            for (Future<Integer> worker : workers) {
                emitted += worker.get(WAIT_SECONDS, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertEquals(ROUNDS, emitted, "one thread per jti emits a proof, every other one is refused");
    }

    /** The number of proofs one call emits: 1, or 0 when it is refused as a reused {@code jti}. */
    private static int emits(DpopProofGenerator generator) {
        try {
            generator.generateProof("POST", "https://as.example.com/token");
            return 1;
        } catch (IllegalStateException _) {
            return 0;
        }
    }
}
