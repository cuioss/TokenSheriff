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
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.ClientFixtures;
import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.client.flow.RedeemedResponseException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.lifecycle.TokenStore;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Lifecycle state preservation when a wired refresh <em>fails</em> mid-rotation.
 * <p>
 * {@code RefreshErrorPathSpecIT} pins the {@link RefreshFlow}-level typed refusal; the uncovered half
 * is what {@link TokenLifecycleManager} does around it. A transport failure must leave the rotation
 * family unadvanced, the store untouched, and the single-flight entry released, so the very next
 * refresh with the same still-valid token succeeds instead of being misclassified as reuse. A
 * concurrent caller that joined the failed rotation must observe the same failure rather than
 * redeeming the token a second time.
 * <p>
 * Every case here drives the failure with an HTTP 500 rather than an RFC 6749 §5.2 error response,
 * because the property under test is <em>state preservation across a fault the authorization server
 * never attributed to the credential</em>. A {@code 400 invalid_grant} is the opposite situation —
 * {@code RefreshFlow.classify} reports it as
 * {@link de.cuioss.sheriff.token.client.flow.RefreshFailureClassification.Kind#CREDENTIAL_REJECTED} and
 * the session is deliberately cleared — so using one here would assert preservation against the one
 * status that must not preserve. That path is pinned in {@code RefreshPostRedemptionQuarantineTest}.
 * <p>
 * The cases live here rather than in {@code RefreshAdversarialTest} so neither class grows past the
 * project's 500-line test-class guideline; both consume the shared {@link RefreshTestSupport} fixture.
 * <p>
 * A token response that stalls after its headers is the one case served by a server of this class: the
 * mock server answers whole responses only. The call ends at the deadline of the exchange, for the leading
 * caller and for one that joined it.
 * <p>
 * That the joining caller's exception carries the leading caller's failure as its cause, a
 * {@code CompletionException} and an {@code Error} included, is pinned by
 * {@code RefreshSaveFailureManagerTest}.
 *
 * @since 1.0
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: lifecycle state preservation on a failed rotation")
class RefreshInFlightFailureTest extends RefreshTestSupport {

    private static final long AWAIT_SECONDS = 10;

    /** The read timeout of the stalled exchange; its deadline is twice this, well inside {@link #AWAIT_SECONDS}. */
    private static final int STALL_READ_TIMEOUT_SECONDS = 1;

    @BeforeEach
    void setUp() {
        initRefreshFixture();
    }

    @Test
    @DisplayName("Should leave the stored bundle untouched when the token endpoint fails mid-refresh")
    void shouldPreserveStoredBundleOnTransportFailure(URIBuilder uriBuilder) {
        ClientConfiguration config = config();
        ProviderMetadata metadata = metadata(uriBuilder);
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        TokenLifecycleManager manager = manager();
        String session = Generators.letterStrings(10, 20).next();
        String rt1 = Generators.letterStrings(20, 40).next();
        String originalIdToken = Generators.letterStrings(20, 40).next();
        manager.store(session, bearerBundle(rt1, originalIdToken));
        getModuleDispatcher().returnError();
        var clientAuth = clientAuth(config);

        assertThrows(TransportException.class,
                () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth));

        StoredToken held = manager.get(session).orElseThrow();
        assertAll("failed rotation leaves the session exactly as it was",
                () -> assertEquals(rt1, held.refreshToken(),
                        "the still-valid refresh token must survive a failed rotation"),
                () -> assertEquals(originalIdToken, held.idToken(),
                        "the stored ID token must survive a failed rotation"),
                () -> assertFalse(revocationClient.revokedAny(),
                        "a transport failure is not reuse and must not revoke the family"));
    }

    @Test
    @DisplayName("Should not misclassify a retry with the same valid token as refresh-token reuse")
    void shouldNotMisclassifyRetryAfterFailureAsReuse(URIBuilder uriBuilder) {
        ClientConfiguration config = config();
        ProviderMetadata metadata = metadata(uriBuilder);
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        TokenLifecycleManager manager = manager();
        String session = Generators.letterStrings(10, 20).next();
        String rt1 = Generators.letterStrings(20, 40).next();
        String rt2 = Generators.letterStrings(20, 40).next();
        manager.store(session, bearerBundle(rt1, null));
        getModuleDispatcher().returnError();
        var clientAuth = clientAuth(config);
        assertThrows(TransportException.class,
                () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth));

        getModuleDispatcher().reset();
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), rt2, null, 300));
        StoredToken refreshed = manager
                .refresh(session, metadata, flow, revocationClient, idBridge, clientAuth)
                .orElseThrow();

        assertAll("the family was never advanced by the failed attempt",
                () -> assertEquals(rt2, refreshed.refreshToken(),
                        "the retry with the same token must rotate normally, not fail as reuse"),
                () -> assertFalse(revocationClient.revokedAny(),
                        "the retry must not be classified as reuse and must not revoke the family"));
    }

    @Test
    @DisplayName("Should surface the same failure to a caller that joined the failed in-flight rotation")
    void shouldPropagateFailureToConcurrentJoiner(URIBuilder uriBuilder) throws Exception {
        ClientConfiguration config = config();
        ProviderMetadata metadata = metadata(uriBuilder);
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        ClientAuthentication clientAuth = clientAuth(config);
        var rendezvous = new SingleFlightRendezvousStore(new InMemoryTokenStore());
        CountDownLatch joined = new CountDownLatch(1);
        TokenLifecycleManager manager = new TokenLifecycleManager(rendezvous, new RefreshScheduler()) {
            @Override
            protected void onSingleFlightJoin(String sessionId) {
                joined.countDown();
            }
        };
        String session = Generators.letterStrings(10, 20).next();
        manager.store(session, bearerBundle(Generators.letterStrings(20, 40).next(), null));
        getModuleDispatcher().returnError();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<Class<?>> leader = pool.submit(() -> thrownBy(
                    () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth)));
            assertTrue(rendezvous.awaitRegistration(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "the leading caller must register its single-flight entry");
            Future<Class<?>> joiner = pool.submit(() -> thrownBy(
                    () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth)));
            // The join point itself, not a proxy for it: the hook fires only once the joining caller's
            // putIfAbsent has returned the leading caller's future, so from here on the joining caller
            // is holding that future and cannot start a redemption of its own — whatever the scheduler
            // does with the two threads after the release below.
            assertTrue(joined.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "the joining caller must reach the single-flight join point");
            rendezvous.releaseLeader();

            assertAll("both callers observe the one failure",
                    () -> assertEquals(TransportException.class, leader.get(AWAIT_SECONDS, TimeUnit.SECONDS),
                            "the leading caller surfaces the transport failure"),
                    () -> assertEquals(JoinedRefreshException.class, joiner.get(AWAIT_SECONDS, TimeUnit.SECONDS),
                            "the joining caller receives an exception of its own"),
                    () -> assertEquals(1, getModuleDispatcher().getCallCounter(),
                            "the joining caller must join the in-flight rotation, never redeem the token itself"));
        } finally {
            rendezvous.releaseLeader();
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Should release the in-flight entry after a failed rotation so the session stays refreshable")
    void shouldReleaseInFlightEntryAfterFailure(URIBuilder uriBuilder) {
        ClientConfiguration config = config();
        ProviderMetadata metadata = metadata(uriBuilder);
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        TokenLifecycleManager manager = manager();
        String session = Generators.letterStrings(10, 20).next();
        String rt2 = Generators.letterStrings(20, 40).next();
        manager.store(session, bearerBundle(Generators.letterStrings(20, 40).next(), null));
        getModuleDispatcher().returnError();
        var clientAuth = clientAuth(config);
        assertThrows(TransportException.class,
                () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth));

        getModuleDispatcher().reset();
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), rt2, null, 300));
        Optional<StoredToken> refreshed = manager.refresh(session, metadata, flow, revocationClient, idBridge,
                clientAuth);

        assertAll("the failed rotation left no stale single-flight entry",
                () -> assertTrue(refreshed.isPresent(),
                        "a later refresh must not join a completed, failed rotation"),
                () -> assertEquals(rt2, refreshed.orElseThrow().refreshToken(),
                        "the later refresh redeems for itself and rotates"),
                () -> assertEquals(1, getModuleDispatcher().getCallCounter(),
                        "the later refresh reaches the token endpoint rather than replaying the failed result"));
    }

    @Test
    @DisplayName("Should end the leading and the joined caller when the token response stalls after its headers, and refresh the session afterwards")
    void shouldBoundStalledTokenResponseForJoinedCaller(URIBuilder uriBuilder) throws Exception {
        ClientConfiguration config = stallConfig();
        RefreshFlow flow = refreshFlow(config);
        var revocationClient = new RecordingRevocationClient(config);
        ClientAuthentication clientAuth = clientAuth(config);
        var rendezvous = new SingleFlightRendezvousStore(new InMemoryTokenStore());
        CountDownLatch joined = new CountDownLatch(1);
        TokenLifecycleManager manager = new TokenLifecycleManager(rendezvous, new RefreshScheduler()) {
            @Override
            protected void onSingleFlightJoin(String sessionId) {
                joined.countDown();
            }
        };
        String session = Generators.letterStrings(10, 20).next();
        manager.store(session, bearerBundle(Generators.letterStrings(20, 40).next(), null));
        CountDownLatch headSent = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);

        ExecutorService pool = Executors.newFixedThreadPool(3);
        try (ServerSocket stalling = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
            pool.execute(() -> answerHeadersThenStall(stalling, headSent, release));
            ProviderMetadata stalled = metadata(uriBuilder);
            stalled.tokenEndpoint = "http://127.0.0.1:" + stalling.getLocalPort() + "/oidc/token";
            Future<Class<?>> leader = pool.submit(() -> thrownBy(
                    () -> manager.refresh(session, stalled, flow, revocationClient, idBridge, clientAuth)));
            assertTrue(rendezvous.awaitRegistration(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "the leading caller must register its single-flight entry");
            Future<Class<?>> joiner = pool.submit(() -> thrownBy(
                    () -> manager.refresh(session, stalled, flow, revocationClient, idBridge, clientAuth)));
            assertTrue(joined.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "the joining caller must reach the single-flight join point");
            rendezvous.releaseLeader();
            assertTrue(headSent.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                    "the server answered the status line and the headers and holds the body");

            assertAll("both callers end although the body never arrives",
                    () -> assertEquals(RedeemedResponseException.class, leader.get(AWAIT_SECONDS, TimeUnit.SECONDS),
                            "the leading caller ends at the deadline of the exchange, after a success status"),
                    () -> assertEquals(JoinedRefreshException.class, joiner.get(AWAIT_SECONDS, TimeUnit.SECONDS),
                            "the joined caller waits as long as the leading one and ends with it"));
        } finally {
            release.countDown();
            rendezvous.releaseLeader();
            pool.shutdownNow();
        }
        assertTrue(manager.get(session).isEmpty(),
                "a success status means the presented token may be burned: the session is cleared");

        String rt2 = Generators.letterStrings(20, 40).next();
        manager.store(session, bearerBundle(Generators.letterStrings(20, 40).next(), null));
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), rt2, null, 300));
        Optional<StoredToken> refreshed = manager.refresh(session, metadata(uriBuilder), flow, revocationClient,
                idBridge, clientAuth);

        assertAll("the stalled refresh left no single-flight entry behind",
                () -> assertEquals(Optional.of(rt2), refreshed.map(StoredToken::refreshToken),
                        "a later refresh of the session runs an exchange of its own and rotates"),
                () -> assertEquals(1, getModuleDispatcher().getCallCounter(),
                        "the later refresh reaches the token endpoint"));
    }

    /** The configuration of {@link #config()} with a read timeout of {@link #STALL_READ_TIMEOUT_SECONDS}. */
    private static ClientConfiguration stallConfig() {
        return ClientConfiguration.builder()
                .issuer(ClientFixtures.ISSUER)
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .readTimeoutSeconds(STALL_READ_TIMEOUT_SECONDS)
                .build();
    }

    /**
     * Serves one connection: reads the request head, answers a success status, the headers and the first
     * byte of a longer JSON body, signals {@code headSent} and holds the connection until {@code release}.
     * It never closes the connection on its own, so the end of the client's call cannot come from here.
     */
    private static void answerHeadersThenStall(ServerSocket server, CountDownLatch headSent,
            CountDownLatch release) {
        try (Socket socket = server.accept()) {
            readRequestHead(socket.getInputStream());
            OutputStream out = socket.getOutputStream();
            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: 64\r\n\r\n{"
                    .getBytes(StandardCharsets.US_ASCII));
            out.flush();
            headSent.countDown();
            release.await();
        } catch (IOException _) {
            // The client ended the connection, or the test closed the server socket.
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }

    /** Reads up to and including the blank line that ends the request head. */
    private static void readRequestHead(InputStream in) throws IOException {
        int matched = 0;
        int current;
        while (matched < 4 && (current = in.read()) != -1) {
            boolean expected = current == (matched % 2 == 0 ? '\r' : '\n');
            if (expected) {
                matched++;
            } else {
                matched = current == '\r' ? 1 : 0;
            }
        }
    }

    /** Runs {@code action} and reports the type of the throwable it raised. */
    private static Class<?> thrownBy(Runnable action) {
        return assertThrows(Throwable.class, action::run).getClass();
    }

    /**
     * A {@link TokenStore} decorator that turns "the leading caller has registered its single-flight
     * entry" into a latch the production path itself trips, so the concurrent case needs no timing
     * assumption at all.
     * <p>
     * {@code TokenLifecycleManager.refresh} registers its in-flight entry <em>before</em> it delegates
     * to the store, so the first {@link #retrieve(String)} is reached strictly after that registration.
     * Announcing it there and parking the caller keeps the registration observably open until
     * {@link #releaseLeader()}, which is what guarantees the joining caller finds a rotation to join
     * rather than starting one of its own.
     * <p>
     * This decorator only opens the window; it deliberately does not try to observe the joining caller
     * arriving in it. Both earlier attempts did exactly that and stayed flaky, because every signal a
     * decorated collaborator can offer — the dispatcher's call counter, this store's {@code retrieve} —
     * fires strictly <em>before</em> the join and is therefore a prediction, not a fact. The join itself
     * is announced by {@code TokenLifecycleManager.onSingleFlightJoin}, overridden in the test above;
     * releasing the leader only after that hook has fired is what makes the case deterministic.
     */
    private static final class SingleFlightRendezvousStore implements TokenStore {

        private final TokenStore delegate;
        private final CountDownLatch registered = new CountDownLatch(1);
        private final CountDownLatch release = new CountDownLatch(1);
        private final AtomicBoolean leaderArrived = new AtomicBoolean();

        SingleFlightRendezvousStore(TokenStore delegate) {
            this.delegate = delegate;
        }

        /** Waits for the leading caller to have registered its single-flight entry. */
        boolean awaitRegistration(long timeout, TimeUnit unit) throws InterruptedException {
            return registered.await(timeout, unit);
        }

        /** Lets the parked leading caller proceed; idempotent, so the finally block may repeat it. */
        void releaseLeader() {
            release.countDown();
        }

        @Override
        public Optional<StoredToken> retrieve(String sessionId) {
            if (leaderArrived.compareAndSet(false, true)) {
                registered.countDown();
                awaitRelease();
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

        private void awaitRelease() {
            try {
                assertTrue(release.await(AWAIT_SECONDS, TimeUnit.SECONDS),
                        "the test must release the parked leading caller");
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while parking the leading caller", e);
            }
        }
    }
}
