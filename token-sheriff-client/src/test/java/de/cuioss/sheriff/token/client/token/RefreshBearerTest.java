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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.lifecycle.TokenStore;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins {@link TokenLifecycleManager#refreshBearer}: a sender-constrained bundle is declined in the capture
 * step — no token request is sent and the stored bundle is left as it is — a bearer bundle is refreshed as
 * {@link TokenLifecycleManager#refresh} refreshes it, and the one single-flight both methods share hands a
 * caller of either method the result of the refresh it joins, whichever method started it.
 *
 * @since 1.0
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: the bearer-only refresh")
class RefreshBearerTest extends RefreshTestSupport {

    private static final long AWAIT_SECONDS = 10;

    @BeforeEach
    void setUp() {
        initRefreshFixture();
    }

    private static String token() {
        return Generators.letterStrings(20, 40).next();
    }

    private static StoredToken dpopBundle(String refreshToken) {
        return new StoredToken(token(), refreshToken, token(), ConstraintBinding.dpop(token()), null, null);
    }

    @Test
    @DisplayName("Should send nothing and keep a sender-constrained bundle as it is")
    void shouldDeclineSenderConstrainedBundle(URIBuilder uriBuilder) {
        ClientConfiguration config = config();
        var revocationClient = new RecordingRevocationClient(config);
        TokenLifecycleManager manager = manager();
        String session = Generators.letterStrings(10, 20).next();
        StoredToken dpop = dpopBundle(token());
        manager.store(session, dpop);
        getModuleDispatcher().respondWith(TokenDispatcher.tokenResponse(accessHolder.getRawToken(), token(), null,
                300));

        Optional<StoredToken> refreshed = manager.refreshBearer(session, metadata(uriBuilder), refreshFlow(config),
                revocationClient, idBridge, clientAuth(config));

        assertAll("declined in the capture step",
                () -> assertTrue(refreshed.isEmpty(), "a sender-constrained bundle is not refreshed"),
                () -> assertEquals(0, getModuleDispatcher().getCallCounter(), "no token request was sent"),
                () -> assertEquals(Optional.of(dpop), manager.get(session), "the stored bundle is left as it is"),
                () -> assertFalse(revocationClient.revokedAny(), "nothing is revoked"));
    }

    @Test
    @DisplayName("Should refresh a bearer bundle as refresh does")
    void shouldRefreshBearerBundle(URIBuilder uriBuilder) {
        ClientConfiguration config = config();
        TokenLifecycleManager manager = manager();
        String session = Generators.letterStrings(10, 20).next();
        String rotated = token();
        manager.store(session, bearerBundle(token(), null));
        getModuleDispatcher().respondWith(TokenDispatcher.tokenResponse(accessHolder.getRawToken(), rotated, null,
                300));

        StoredToken refreshed = manager.refreshBearer(session, metadata(uriBuilder), refreshFlow(config),
                new RecordingRevocationClient(config), idBridge, clientAuth(config)).orElseThrow();

        assertAll("refreshed",
                () -> assertEquals(rotated, refreshed.refreshToken(), "the rotated refresh token is held"),
                () -> assertEquals(Optional.of(refreshed), manager.get(session)),
                () -> assertEquals(1, getModuleDispatcher().getCallCounter(), "one token request was sent"));
    }

    @Test
    @DisplayName("Should hand a refreshBearer caller that joins a refresh of a DPoP bundle that refresh's failure")
    void shouldJoinRefreshInFlight(URIBuilder uriBuilder) throws Exception {
        ClientConfiguration config = config();
        ProviderMetadata metadata = metadata(uriBuilder);
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        ClientAuthentication clientAuth = clientAuth(config);
        Rendezvous rendezvous = new Rendezvous();
        TokenLifecycleManager manager = rendezvous.manager();
        String session = Generators.letterStrings(10, 20).next();
        manager.store(session, dpopBundle(token()));
        getModuleDispatcher().respondWith(TokenDispatcher.tokenResponse(accessHolder.getRawToken(), token(), null,
                300));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Class<?>> leader = pool.submit(thrownBy(
                    () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth)));
            assertTrue(rendezvous.awaitLeader(), "the leading refresh must register its single-flight entry");
            Future<Class<?>> joiner = pool.submit(thrownBy(
                    () -> manager.refreshBearer(session, metadata, flow, revocationClient, idBridge, clientAuth)));
            assertTrue(rendezvous.awaitJoin(), "the refreshBearer caller must join the refresh in flight");
            rendezvous.releaseLeader();

            Class<?> leaderFailure = leader.get(AWAIT_SECONDS, TimeUnit.SECONDS);
            assertAll("the joining caller receives the refresh's own outcome",
                    () -> assertTrue(IllegalStateException.class.isAssignableFrom(leaderFailure),
                            "refresh sends the request and refuses the bearer result for a DPoP bundle"),
                    () -> assertEquals(JoinedRefreshException.class, joiner.get(AWAIT_SECONDS, TimeUnit.SECONDS),
                            "the refreshBearer caller receives that failure as the cause of its own"),
                    () -> assertEquals(1, getModuleDispatcher().getCallCounter(),
                            "the only token request is the one the leading refresh sent"));
        } finally {
            rendezvous.releaseLeader();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Should hand a refresh caller that joins a declining refreshBearer an empty result")
    void shouldJoinRefreshBearerInFlight(URIBuilder uriBuilder) throws Exception {
        ClientConfiguration config = config();
        ProviderMetadata metadata = metadata(uriBuilder);
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        ClientAuthentication clientAuth = clientAuth(config);
        Rendezvous rendezvous = new Rendezvous();
        TokenLifecycleManager manager = rendezvous.manager();
        String session = Generators.letterStrings(10, 20).next();
        StoredToken dpop = dpopBundle(token());
        manager.store(session, dpop);
        getModuleDispatcher().respondWith(TokenDispatcher.tokenResponse(accessHolder.getRawToken(), token(), null,
                300));

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Optional<StoredToken>> leader = pool.submit(
                    () -> manager.refreshBearer(session, metadata, flow, revocationClient, idBridge, clientAuth));
            assertTrue(rendezvous.awaitLeader(), "the leading refreshBearer must register its single-flight entry");
            Future<Optional<StoredToken>> joiner = pool.submit(
                    () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth));
            assertTrue(rendezvous.awaitJoin(), "the refresh caller must join the refreshBearer in flight");
            rendezvous.releaseLeader();

            assertAll("the joining caller receives the decline",
                    () -> assertEquals(Optional.empty(), leader.get(AWAIT_SECONDS, TimeUnit.SECONDS)),
                    () -> assertEquals(Optional.empty(), joiner.get(AWAIT_SECONDS, TimeUnit.SECONDS),
                            "the refresh caller receives the empty result and sends nothing of its own"),
                    () -> assertEquals(0, getModuleDispatcher().getCallCounter(), "no token request was sent"),
                    () -> assertEquals(Optional.of(dpop), manager.get(session), "the stored bundle is left as it is"));
        } finally {
            rendezvous.releaseLeader();
            pool.shutdownNow();
        }
    }

    /** Runs {@code action} and reports the type of the throwable it raised. */
    private static Callable<Class<?>> thrownBy(Runnable action) {
        return () -> assertThrows(Throwable.class, action::run).getClass();
    }

    /**
     * Opens the single-flight window without a timing assumption: the leading caller's first read of the
     * store — reached only after it registered its in-flight entry — parks it until {@link #releaseLeader},
     * and {@link TokenLifecycleManager#onSingleFlightJoin} announces the joining caller once it holds the
     * leader's future.
     */
    private static final class Rendezvous {

        private final CountDownLatch leaderParked = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final CountDownLatch joined = new CountDownLatch(1);
        private final AtomicBoolean leaderArrived = new AtomicBoolean();

        TokenLifecycleManager manager() {
            return new TokenLifecycleManager(new ParkingStore(), new RefreshScheduler()) {
                @Override
                protected void onSingleFlightJoin(String sessionId) {
                    joined.countDown();
                }
            };
        }

        boolean awaitLeader() throws InterruptedException {
            return leaderParked.await(AWAIT_SECONDS, TimeUnit.SECONDS);
        }

        boolean awaitJoin() throws InterruptedException {
            return joined.await(AWAIT_SECONDS, TimeUnit.SECONDS);
        }

        /** Idempotent, so the finally block may repeat it. */
        void releaseLeader() {
            release.countDown();
        }

        private final class ParkingStore implements TokenStore {

            private final TokenStore delegate = new InMemoryTokenStore();

            @Override
            public Optional<StoredToken> retrieve(String sessionId) {
                if (leaderArrived.compareAndSet(false, true)) {
                    leaderParked.countDown();
                    try {
                        assertTrue(release.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                                "the test must release the parked leading caller");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException("interrupted while parking the leading caller", e);
                    }
                }
                return delegate.retrieve(sessionId);
            }

            @Override
            public Optional<StoredToken> store(String sessionId, StoredToken token) {
                return delegate.store(sessionId, token);
            }

            @Override
            public Optional<StoredToken> remove(String sessionId) {
                return delegate.remove(sessionId);
            }

            @Override
            public Optional<StoredToken> update(String sessionId, UnaryOperator<StoredToken> updater) {
                return delegate.update(sessionId, updater);
            }
        }
    }
}
