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

import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Optional;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * How a failed save of a successful refresh exchange is reported, pinned on the wired
 * {@link TokenLifecycleManager} ({@code CLIENT-38}).
 * <p>
 * Three properties are pinned. A caller that joined the leading caller's in-flight refresh receives the
 * same save failure the leading caller receives, not a substitute. An {@link IllegalStateException} thrown
 * by the {@link de.cuioss.sheriff.token.client.lifecycle.TokenStore} itself is a failed save, while the
 * identity or sender-constraint binding refusal the apply raises keeps its own quarantine row; both still
 * reach the caller as an {@code IllegalStateException}. The remaining failed-save rows, including a cleanup
 * that also fails, are pinned by {@link RefreshDispositionManagerTest}.
 *
 * @since 1.0
 */
@EnableTestLogger(debug = TokenLifecycleManager.class)
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: a failed save reaches every caller as itself")
class RefreshSaveFailureManagerTest extends RefreshDispositionTestSupport {

    /** Bound on every signal-based wait, so a broken hand-over fails the test instead of hanging it. */
    private static final long WAIT_SECONDS = 10;

    @BeforeEach
    void setUp(URIBuilder uriBuilder) {
        initDispositionFixture(uriBuilder);
    }

    static Stream<Throwable> leaderFailures() {
        return Stream.of(
                new UncheckedIOException(new IOException("simulated store write failure")),
                // What a TokenStore that calls join() while saving raises.
                new CompletionException(
                        new UncheckedIOException(new IOException("simulated asynchronous store write failure"))),
                new NoClassDefFoundError("simulated linkage failure of a store"));
    }

    /**
     * Fails the leading caller's save with {@code saveFailure} once a second caller has joined the in-flight
     * refresh: the leading caller receives that very instance, the joining one an exception of its own.
     */
    @ParameterizedTest(name = "{0}")
    @MethodSource("leaderFailures")
    @DisplayName("A caller joining a refresh that fails receives its own exception with the leader's as its cause")
    void joiningCallerReceivesItsOwnException(Throwable saveFailure) throws Exception {
        var leaderInApply = new CountDownLatch(1);
        var joined = new CountDownLatch(1);
        var store = new ScriptedTokenStore((delegate, sessionId, updater) -> {
            leaderInApply.countDown();
            awaitSignal(joined);
            if (saveFailure instanceof Error error) {
                throw error;
            }
            throw (RuntimeException) saveFailure;
        });
        var manager = new TokenLifecycleManager(store, new RefreshScheduler()) {
            @Override
            protected void onSingleFlightJoin(String sessionId) {
                joined.countDown();
            }
        };
        manager.store(session, bearerBundle(presented, null));
        respondRotating(successor);

        ExecutorService leaderThread = Executors.newSingleThreadExecutor();
        try {
            Future<Optional<StoredToken>> leader = leaderThread.submit(() -> refresh(manager));
            assertTrue(leaderInApply.await(WAIT_SECONDS, TimeUnit.SECONDS), "the leading caller reaches the save");

            var joinerFailure = assertThrows(JoinedRefreshException.class, () -> refresh(manager),
                    "the joining caller receives an exception of its own");
            var leaderFailure = assertThrows(ExecutionException.class,
                    () -> leader.get(WAIT_SECONDS, TimeUnit.SECONDS));

            assertAll(
                    () -> assertSame(saveFailure, joinerFailure.getCause(), "its cause is the leading caller's failure"),
                    () -> assertSame(saveFailure, leaderFailure.getCause(), "the leading caller receives the failure itself"));
        } finally {
            leaderThread.shutdownNow();
        }
    }

    @Test
    @DisplayName("IllegalStateException from the store after rotation: WARN 118 not 112, successor revoked, session cleared")
    void storeIllegalStateIsAFailedSave() {
        var storeFailure = new IllegalStateException("simulated closed store connection");
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.failingApply(storeFailure, false, null));
        respondRotating(successor);

        var thrown = assertThrows(IllegalStateException.class, () -> refresh(manager));

        assertAll(
                () -> assertSame(storeFailure, thrown, "the store failure itself is rethrown"),
                () -> assertTrue(manager.get(session).isEmpty(), "the session holding the burned token is cleared"),
                () -> assertTrue(revocationClient.revoked(successor), "the unsaved successor is revoked"),
                () -> assertNotLogged(
                        ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE.resolveIdentifierString(),
                        "a store failure is not reported as a refused binding"));
        assertWarn(ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("IllegalStateException from the store after a partly landed save: the bundle holding the successor is cleared")
    void storeIllegalStateAfterPartlyLandedSaveIsCleared() {
        var storeFailure = new IllegalStateException("simulated failure after the write");
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.failingApply(storeFailure, true, null));
        respondRotating(successor);

        var thrown = assertThrows(IllegalStateException.class, () -> refresh(manager));

        assertAll(
                () -> assertSame(storeFailure, thrown, "the store failure itself is rethrown"),
                () -> assertTrue(manager.get(session).isEmpty(),
                        "a stored bundle holding the revoked successor is not spared as a newer grant"),
                () -> assertTrue(revocationClient.revoked(successor), "the successor is revoked"),
                () -> assertNotLogged(ClientLogMessages.INFO.REFUSED_REFRESH_KEPT_NEWER_GRANT.resolveIdentifierString(),
                        "the partly landed successor is this exchange's own, not a newer grant"));
        assertWarn(ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString());
    }

    @Test
    @DisplayName("Binding refusal by the apply after rotation: still WARN 112, an IllegalStateException, not a failed save")
    void bindingRefusalKeepsItsQuarantineRow() {
        var manager = new TokenLifecycleManager(new ScriptedTokenStore(), new RefreshScheduler());
        manager.store(session, new StoredToken(Generators.letterStrings(20, 40).next(), presented, null, null, null,
                Generators.letterStrings(41, 50).next()));
        respondRotating(successor);

        assertThrows(IllegalStateException.class, () -> refresh(manager),
                "the caller still sees the documented IllegalStateException");

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session holding the burned token is cleared"),
                () -> assertTrue(revocationClient.revoked(successor), "the rotated successor is revoked"),
                () -> assertNotLogged(ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString(),
                        "a refused binding is not reported as a failed save"));
        assertWarn(ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    /** Waits for {@code signal} within the bound; a missed hand-over fails the scripted save loudly. */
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
}
