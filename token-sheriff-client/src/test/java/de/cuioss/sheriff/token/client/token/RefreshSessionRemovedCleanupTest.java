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
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A refresh whose session was removed while the exchange was in flight returns empty even when the
 * cleanup that path owes the session fails ({@code CLIENT-38}).
 * <p>
 * The cleanup revokes the live refresh token best effort and clears the session. An unchecked exception
 * from {@link de.cuioss.sheriff.token.client.lifecycle.TokenStore#remove} or from an overriding
 * {@link RevocationClient#revoke} is contained on this path: the caller, and a caller that joined the
 * in-flight refresh, receive empty, and the failure is logged at DEBUG with the masked session id and the
 * exception class name only. Its message is never logged, because a custom store or client may put a token
 * in it. The failures the cleanup absorbs itself — a {@link TransportException} from a best-effort
 * revocation, and a store that cannot be read before the fail-closed clear — are logged the same way.
 *
 * @since 1.0
 */
@EnableTestLogger(debug = TokenLifecycleManager.class)
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: a session removed in flight returns empty even when its cleanup fails")
class RefreshSessionRemovedCleanupTest extends RefreshDispositionTestSupport {

    /** Bound on every signal-based wait, so a broken hand-over fails the test instead of hanging it. */
    private static final long WAIT_SECONDS = 10;

    /** A secret the failing collaborator puts in its exception message; it must never reach a log. */
    private String secret;

    @BeforeEach
    void setUp(URIBuilder uriBuilder) {
        initDispositionFixture(uriBuilder);
        secret = Generators.letterStrings(41, 60).next();
    }

    @Test
    @DisplayName("Store removal fails after a rotating refresh: returns empty, the successor is still revoked")
    void failingRemovalAfterRotatingRefreshReturnsEmpty() {
        var removeFailure = new UncheckedIOException(new IOException(secret));
        var store = ScriptedTokenStore.removingBeforeApply(null);
        TokenLifecycleManager manager = managerHolding(store);
        store.failRemovalWith(removeFailure);
        respondRotating(successor);

        Optional<StoredToken> refreshed = assertDoesNotThrow(() -> refresh(manager),
                "a cleanup failure on the removed-session path does not escape");

        assertAll(
                () -> assertTrue(refreshed.isEmpty(), "a terminated session yields no refreshed bundle"),
                () -> assertTrue(revocationClient.revoked(successor), "the revocation ran before the failing clear"));
        assertCleanupFailureLoggedSafely(removeFailure);
    }

    @Test
    @DisplayName("Revocation client throws unchecked after a rotating refresh: returns empty, the session stays cleared")
    void failingRevocationAfterRotatingRefreshReturnsEmpty() {
        var revokeFailure = new IllegalStateException(secret);
        var failingClient = new FailingRevocationClient(config, revokeFailure);
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.removingBeforeApply(null));
        respondRotating(successor);

        Optional<StoredToken> refreshed = assertDoesNotThrow(
                () -> manager.refresh(session, metadata, flow, failingClient, idBridge, clientAuth(config)),
                "a revocation failure on the removed-session path does not escape");

        assertAll(
                () -> assertTrue(refreshed.isEmpty(), "a terminated session yields no refreshed bundle"),
                () -> assertTrue(failingClient.attempted(successor), "the successor revocation was attempted"),
                () -> assertTrue(manager.get(session).isEmpty(), "the clear still ran after the failed revocation"));
        assertCleanupFailureLoggedSafely(revokeFailure);
    }

    @Test
    @DisplayName("Revocation client throws unchecked after a non-rotating refresh: returns empty")
    void failingRevocationAfterNonRotatingRefreshReturnsEmpty() {
        var revokeFailure = new IllegalStateException(secret);
        var failingClient = new FailingRevocationClient(config, revokeFailure);
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.removingBeforeApply(null));
        respondRotating(null);

        Optional<StoredToken> refreshed = assertDoesNotThrow(
                () -> manager.refresh(session, metadata, flow, failingClient, idBridge, clientAuth(config)),
                "a revocation failure on the removed-session path does not escape");

        assertAll(
                () -> assertTrue(refreshed.isEmpty(), "a terminated session yields no refreshed bundle"),
                () -> assertTrue(failingClient.attempted(presented), "the still-live presented token revocation was attempted"));
        assertCleanupFailureLoggedSafely(revokeFailure);
    }

    @Test
    @DisplayName("Revocation client throws a TransportException carrying a secret: only its class name is logged")
    void transportFailureOfRevocationLogsClassNameOnly() {
        var transportFailure = new TransportException(secret);
        var failingClient = new FailingRevocationClient(config, transportFailure);
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.removingBeforeApply(null));
        respondRotating(successor);

        Optional<StoredToken> refreshed = assertDoesNotThrow(
                () -> manager.refresh(session, metadata, flow, failingClient, idBridge, clientAuth(config)),
                "a best-effort revocation failure does not escape");

        assertAll(
                () -> assertTrue(refreshed.isEmpty(), "a terminated session yields no refreshed bundle"),
                () -> assertTrue(failingClient.attempted(successor), "the successor revocation was attempted"),
                () -> assertTrue(manager.get(session).isEmpty(), "the clear still ran after the failed revocation"));
        assertCleanupFailureLoggedSafely(transportFailure);
    }

    @Test
    @DisplayName("Store read fails before the fail-closed clear: only its class name is logged, the clear still runs")
    void failingStoreReadBeforeClearLogsClassNameOnly() {
        var readFailure = new IllegalStateException(secret);
        var store = ScriptedTokenStore.removingBeforeApply(null);
        TokenLifecycleManager manager = managerHolding(store);
        store.failReadsAfterNextWith(readFailure);
        respondRotating(successor);

        Optional<StoredToken> refreshed = assertDoesNotThrow(() -> refresh(manager),
                "an unreadable store before the clear does not escape");

        assertAll(
                () -> assertTrue(refreshed.isEmpty(), "a terminated session yields no refreshed bundle"),
                () -> assertTrue(revocationClient.revoked(successor), "the successor revocation ran before the clear"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, TokenLifecycleManager.class);
        assertFailureLoggedSafely(TestLogLevel.DEBUG, readFailure);
    }

    @Test
    @DisplayName("A caller joining a refresh whose removed-session cleanup fails receives empty as well")
    void joiningCallerReceivesEmpty() throws Exception {
        var leaderInApply = new CountDownLatch(1);
        var joined = new CountDownLatch(1);
        var store = new ScriptedTokenStore((delegate, sessionId, updater) -> {
            leaderInApply.countDown();
            awaitSignal(joined);
            delegate.remove(sessionId);
            return delegate.update(sessionId, updater);
        });
        var manager = new TokenLifecycleManager(store, new RefreshScheduler()) {
            @Override
            protected void onSingleFlightJoin(String sessionId) {
                joined.countDown();
            }
        };
        manager.store(session, bearerBundle(presented, null));
        store.failRemovalWith(new UncheckedIOException(new IOException(secret)));
        respondRotating(successor);

        ExecutorService leaderThread = Executors.newSingleThreadExecutor();
        try {
            Future<Optional<StoredToken>> leader = leaderThread.submit(() -> refresh(manager));
            assertTrue(leaderInApply.await(WAIT_SECONDS, TimeUnit.SECONDS), "the leading caller reaches the apply");

            Optional<StoredToken> joinerResult = assertDoesNotThrow(() -> refresh(manager),
                    "the joining caller receives no cleanup failure");
            Optional<StoredToken> leaderResult = leader.get(WAIT_SECONDS, TimeUnit.SECONDS);

            assertAll(
                    () -> assertTrue(joinerResult.isEmpty(), "the joining caller receives empty"),
                    () -> assertTrue(leaderResult.isEmpty(), "the leading caller receives empty"));
        } finally {
            leaderThread.shutdownNow();
        }
    }

    /** One WARN record names the class of {@code failure}: a live refresh token may be left behind. */
    private void assertCleanupFailureLoggedSafely(RuntimeException failure) {
        assertWarn("TokenSheriffClient-120");
        assertFailureLoggedSafely(TestLogLevel.WARN, failure);
    }

    /**
     * A record at {@code level} names the class of {@code failure}; no record carries its message, the
     * throwable itself, the raw session id or a token.
     */
    private void assertFailureLoggedSafely(TestLogLevel level, RuntimeException failure) {
        LogAsserts.assertLogMessagePresentContaining(level, failure.getClass().getName());
        assertAll(
                () -> assertNotLogged(secret, "the exception message is never logged"),
                () -> assertNotLogged(session, "the session id is logged masked only"),
                () -> assertTrue(TestLoggerFactory.getTestHandler().getRecords().stream()
                                .noneMatch(logRecord -> logRecord.getThrown() == failure),
                        "the throwable is not attached to any record"));
        assertNoTokenLogged();
    }

    /** Waits for {@code signal} within the bound; a missed hand-over fails the scripted apply loudly. */
    private static void awaitSignal(CountDownLatch signal) {
        try {
            if (!signal.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("the joining caller never joined the in-flight refresh");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for the joining caller", interrupted);
        }
    }

    /** An overriding revocation client that records the attempt and throws {@code failure}. */
    private static final class FailingRevocationClient extends RevocationClient {

        private final List<String> attemptedTokens = Collections.synchronizedList(new ArrayList<>());
        private final RuntimeException failure;

        FailingRevocationClient(ClientConfiguration configuration, RuntimeException failure) {
            super(configuration);
            this.failure = failure;
        }

        @Override
        public void revoke(String revocationEndpoint, String token, String tokenTypeHint,
                ClientAuthentication clientAuthentication) {
            attemptedTokens.add(token);
            throw failure;
        }

        boolean attempted(String token) {
            return attemptedTokens.contains(token);
        }
    }
}
