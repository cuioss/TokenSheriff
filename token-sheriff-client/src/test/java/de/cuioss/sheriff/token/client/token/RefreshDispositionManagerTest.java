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

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.InvalidScopeException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.lifecycle.TokenStore;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The wired contract of {@link TokenLifecycleManager} carrying out the published
 * {@link RefreshDisposition} table.
 * <p>
 * Two groups of cases are pinned. The <em>preserved edges</em> are the four refusal kinds raised inside
 * the exchange — redeemed (with a successor, with rotation unknown, without rotation), credential
 * rejected, pre-redemption and scope refused — and each must behave exactly as before the manager read
 * them off the table. The <em>deliberate changes</em> are the two outcomes of a successful exchange whose
 * result cannot be written: the session was removed while the exchange was in flight, and the save
 * failed. Before the table those left a live refresh token at the authorization server unrevoked; each
 * case below that asserts a revocation on those paths fails against that earlier behaviour.
 * <p>
 * The store-side situations are produced by a {@link ScriptedStore} decorator that intercepts the one
 * {@link TokenStore#update} the apply performs, so no timing assumption is involved. Debug logging is
 * enabled for the manager so the no-token-in-logs assertion also covers the debug rows.
 *
 * @since 1.0
 */
@EnableTestLogger(debug = TokenLifecycleManager.class)
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: the manager carries out the published disposition table")
class RefreshDispositionManagerTest extends RefreshTestSupport {

    private ClientConfiguration config;
    private ProviderMetadata metadata;
    private RefreshFlow flow;
    private RecordingRevocationClient revocationClient;
    private String session;
    private String presented;
    private String successor;

    @BeforeEach
    void setUp(URIBuilder uriBuilder) {
        initRefreshFixture();
        config = config();
        metadata = metadata(uriBuilder);
        flow = refreshFlow(config);
        revocationClient = new RecordingRevocationClient(config);
        session = Generators.letterStrings(10, 20).next();
        presented = Generators.letterStrings(20, 30).next();
        successor = Generators.letterStrings(31, 40).next();
    }

    // --- preserved edges: refusals raised inside the exchange ---

    @Test
    @DisplayName("REDEEMED with a successor: the session is cleared and the successor revoked")
    void redeemedWithSuccessorClearsAndRevokesSuccessor() {
        TokenLifecycleManager manager = managerHolding(new ScriptedStore());
        rejectAccessTokenOnResponse(successor);

        assertThrows(TokenValidationException.class, () -> refresh(manager));

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session is cleared"),
                () -> assertTrue(revocationClient.revoked(successor), "the successor is revoked"),
                () -> assertFalse(revocationClient.revoked(presented), "the burned presented token is not"));
        assertWarn(ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("REDEEMED with rotation unknown: the session is cleared and nothing is revoked")
    void redeemedWithRotationUnknownClearsWithoutRevocation() {
        TokenLifecycleManager manager = managerHolding(new ScriptedStore());
        getModuleDispatcher().respondWith(200, "{ not json");

        assertThrows(TransportException.class, () -> refresh(manager));

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session is cleared"),
                () -> assertFalse(revocationClient.revokedAny(), "no token is invented to revoke"));
        assertWarn(ClientLogMessages.WARN.REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("REDEEMED without rotation: the session is kept and nothing is revoked")
    void redeemedWithoutRotationKeepsSession() {
        TokenLifecycleManager manager = managerHolding(new ScriptedStore());
        rejectAccessTokenOnResponse(null);

        assertThrows(TokenValidationException.class, () -> refresh(manager));

        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("CREDENTIAL_REJECTED: the session is cleared and nothing is revoked")
    void credentialRejectedClearsWithoutRevocation() {
        TokenLifecycleManager manager = managerHolding(new ScriptedStore());
        getModuleDispatcher().respondWith(400, "{\"error\":\"invalid_grant\"}");

        assertThrows(TransportException.class, () -> refresh(manager));

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the dead credential is not kept"),
                () -> assertFalse(revocationClient.revokedAny(), "nothing is revoked"));
        assertWarn(ClientLogMessages.WARN.REFRESH_CREDENTIAL_REJECTED_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("PRE_REDEMPTION: the session is kept and nothing is revoked")
    void preRedemptionKeepsSession() {
        TokenLifecycleManager manager = managerHolding(new ScriptedStore());
        getModuleDispatcher().returnError();

        assertThrows(TransportException.class, () -> refresh(manager));

        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("SCOPE_REFUSED: the session is kept and nothing is revoked")
    void scopeRefusedKeepsSession() {
        TokenLifecycleManager manager = managerHolding(new ScriptedStore());
        getModuleDispatcher().respondWith(400, "{\"error\":\"invalid_scope\"}");

        assertThrows(InvalidScopeException.class, () -> refresh(manager));

        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("CREDENTIAL_REJECTED after a newer grant without a refresh token: the grant is kept, the refusal reaches the caller")
    void credentialRejectedSparesNewerGrantWithoutRefreshToken() {
        StoredToken newerGrant = bearerBundle(null, null);
        TokenLifecycleManager manager = managerHolding(ScriptedStore.storingBeforeSecondRead(newerGrant));
        getModuleDispatcher().respondWith(400, "{\"error\":\"invalid_grant\"}");

        assertThrows(TransportException.class, () -> refresh(manager),
                "the refusal itself reaches the caller, not a failure of the clear");

        StoredToken kept = manager.get(session).orElseThrow();
        assertAll(
                () -> assertNull(kept.refreshToken(), "the newer grant holds no refresh token"),
                () -> assertEquals(newerGrant.accessToken(), kept.accessToken(), "the newer grant is kept"),
                () -> assertFalse(revocationClient.revokedAny(), "nothing is revoked"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                ClientLogMessages.INFO.REFUSED_REFRESH_KEPT_NEWER_GRANT.resolveIdentifierString());
        assertNoTokenLogged();
    }

    // --- deliberate change A: the session was removed while the exchange was in flight ---

    @Test
    @DisplayName("Session removed during a rotating refresh: returns empty and revokes the successor")
    void removedDuringRotatingRefreshRevokesSuccessor() {
        TokenLifecycleManager manager = managerHolding(ScriptedStore.removingBeforeApply(null));
        respondRotating(successor);

        assertTrue(refresh(manager).isEmpty(), "a terminated session yields no refreshed bundle");

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session stays gone"),
                () -> assertTrue(revocationClient.revoked(successor), "the live successor is revoked"),
                () -> assertFalse(revocationClient.revoked(presented), "the burned presented token is not"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, TokenLifecycleManager.class);
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("Session removed during a non-rotating refresh: returns empty and revokes the presented token")
    void removedDuringNonRotatingRefreshRevokesPresented() {
        TokenLifecycleManager manager = managerHolding(ScriptedStore.removingBeforeApply(null));
        respondRotating(null);

        assertTrue(refresh(manager).isEmpty(), "a terminated session yields no refreshed bundle");

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session stays gone"),
                () -> assertTrue(revocationClient.revoked(presented),
                        "the presented token is still live and is revoked"));
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("Session removed during the refresh and re-logged in after the apply: the newer grant is spared")
    void removedDuringRefreshSparesGrantStoredAfterApply() {
        String newerRefreshToken = Generators.letterStrings(20, 40).next();
        TokenLifecycleManager manager = managerHolding(
                ScriptedStore.removingBeforeApply(bearerBundle(newerRefreshToken, null)));
        respondRotating(successor);

        assertTrue(refresh(manager).isEmpty(), "a terminated session yields no refreshed bundle");

        assertAll(
                () -> assertEquals(newerRefreshToken, manager.get(session).orElseThrow().refreshToken(),
                        "the grant stored after the apply is not cleared"),
                () -> assertTrue(revocationClient.revoked(successor), "the orphaned successor is revoked"),
                () -> assertFalse(revocationClient.revoked(newerRefreshToken), "the newer grant is not revoked"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                ClientLogMessages.INFO.REFUSED_REFRESH_KEPT_NEWER_GRANT.resolveIdentifierString());
    }

    @Test
    @DisplayName("applyRefresh called directly on an absent session stays a no-op")
    void directApplyOnAbsentSessionStaysNoOp() {
        var store = new ScriptedStore();
        TokenLifecycleManager manager = new TokenLifecycleManager(store, new RefreshScheduler());

        Optional<StoredToken> applied = manager.applyRefresh(session, presented,
                Generators.letterStrings(20, 40).next(), successor, null, null, null, null);

        assertAll(
                () -> assertTrue(applied.isEmpty(), "nothing was held, so nothing is applied"),
                () -> assertTrue(manager.get(session).isEmpty(), "nothing is written"));
    }

    // --- deliberate change B: saving the refreshed bundle failed ---

    @Test
    @DisplayName("Save failure after rotation: WARN 118, successor revoked, session cleared, failure rethrown")
    void saveFailureAfterRotationRevokesSuccessorAndClears() {
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        TokenLifecycleManager manager = managerHolding(ScriptedStore.failingApply(saveFailure, false, null));
        respondRotating(successor);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertAll(
                () -> assertSame(saveFailure, thrown, "the save failure itself is rethrown"),
                () -> assertTrue(manager.get(session).isEmpty(), "the session holding the burned token is cleared"),
                () -> assertTrue(revocationClient.revoked(successor), "the unsaved successor is revoked"),
                () -> assertFalse(revocationClient.revoked(presented), "the burned presented token is not"));
        assertWarn(ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("Save failure after a partly landed save: the bundle holding the successor is cleared too")
    void partlyLandedSaveIsCleared() {
        var saveFailure = new UncheckedIOException(new IOException("simulated failure after the write"));
        TokenLifecycleManager manager = managerHolding(ScriptedStore.failingApply(saveFailure, true, null));
        respondRotating(successor);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertAll(
                () -> assertSame(saveFailure, thrown, "the save failure itself is rethrown"),
                () -> assertTrue(manager.get(session).isEmpty(),
                        "a stored bundle holding the revoked successor is not left behind"),
                () -> assertTrue(revocationClient.revoked(successor), "the successor is revoked"));
        assertWarn(ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString());
    }

    @Test
    @DisplayName("Save failure after a newer login stored its grant: the newer grant is spared")
    void saveFailureSparesNewerGrant() {
        String newerRefreshToken = Generators.letterStrings(20, 40).next();
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        TokenLifecycleManager manager = managerHolding(
                ScriptedStore.failingApply(saveFailure, false, bearerBundle(newerRefreshToken, null)));
        respondRotating(successor);

        assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertAll(
                () -> assertEquals(newerRefreshToken, manager.get(session).orElseThrow().refreshToken(),
                        "a grant holding neither the presented token nor the successor is spared"),
                () -> assertTrue(revocationClient.revoked(successor), "the unsaved successor is still revoked"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                ClientLogMessages.INFO.REFUSED_REFRESH_KEPT_NEWER_GRANT.resolveIdentifierString());
    }

    @Test
    @DisplayName("Save failure after a newer grant without a refresh token: the grant is kept, the failure rethrown")
    void saveFailureSparesNewerGrantWithoutRefreshToken() {
        StoredToken newerGrant = bearerBundle(null, null);
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        TokenLifecycleManager manager = managerHolding(ScriptedStore.failingApply(saveFailure, false, newerGrant));
        respondRotating(successor);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        StoredToken kept = manager.get(session).orElseThrow();
        assertAll(
                () -> assertSame(saveFailure, thrown, "the save failure itself is rethrown"),
                () -> assertNull(kept.refreshToken(), "the newer grant holds no refresh token"),
                () -> assertEquals(newerGrant.accessToken(), kept.accessToken(), "the newer grant is kept"),
                () -> assertTrue(revocationClient.revoked(successor), "the unsaved successor is still revoked"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                ClientLogMessages.INFO.REFUSED_REFRESH_KEPT_NEWER_GRANT.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("Save failure without rotation: the session is kept, nothing is revoked, failure rethrown")
    void saveFailureWithoutRotationKeepsSession() {
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        TokenLifecycleManager manager = managerHolding(ScriptedStore.failingApply(saveFailure, false, null));
        respondRotating(null);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertSame(saveFailure, thrown, "the save failure itself is rethrown");
        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("Save failure whose cleanup removal also fails: the removal failure surfaces, the entry stays")
    void saveFailureWithFailingRemovalKeepsEntry() {
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        var removeFailure = new UncheckedIOException(new IOException("simulated store removal failure"));
        var store = ScriptedStore.failingApply(saveFailure, false, null);
        TokenLifecycleManager manager = managerHolding(store);
        store.failRemovalWith(removeFailure);
        respondRotating(successor);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertAll(
                () -> assertSame(removeFailure, thrown, "the cleanup failure replaces the save failure"),
                () -> assertEquals(presented, manager.get(session).orElseThrow().refreshToken(),
                        "a store that cannot remove keeps its entry"),
                () -> assertTrue(revocationClient.revoked(successor), "the revocation ran before the clear"));
    }

    // --- a family refusal from the apply is reuse, not a failed save ---

    @Test
    @DisplayName("Reuse refused by the apply: both tokens revoked and reuse logged, not WARN 118")
    void reuseRefusedByApplyIsNotASaveFailure() {
        String newerRefreshToken = Generators.letterStrings(41, 50).next();
        var manager = new TokenLifecycleManager(new ScriptedStore(), new RefreshScheduler()) {
            @Override
            public Optional<StoredToken> applyRefresh(String sessionId, @Nullable String baseRefreshToken,
                    String newAccessToken, @Nullable String newRefreshToken, @Nullable Instant newExpiresAt,
                    @Nullable ConstraintBinding refreshedBinding, @Nullable String refreshedSubject,
                    @Nullable String newIdToken) {
                // A newer grant supersedes the presented token, then a stale re-store brings it back.
                store(sessionId, bearerBundle(newerRefreshToken, null));
                store(sessionId, bearerBundle(presented, null));
                return super.applyRefresh(sessionId, baseRefreshToken, newAccessToken, newRefreshToken,
                        newExpiresAt, refreshedBinding, refreshedSubject, newIdToken);
            }
        };
        manager.store(session, bearerBundle(presented, null));
        respondRotating(successor);

        assertThrows(RefreshTokenFamilyRevokedException.class, () -> refresh(manager));

        String persistFailedId = ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString();
        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session is cleared"),
                () -> assertTrue(revocationClient.revoked(presented), "the replayed token is revoked"),
                () -> assertTrue(revocationClient.revoked(successor), "the successor is revoked"),
                () -> assertTrue(TestLoggerFactory.getTestHandler().getRecords().stream()
                                .noneMatch(logRecord -> String.valueOf(logRecord.getMessage()).contains(persistFailedId)),
                        "reuse is not reported as a failed save"));
        assertWarn(ClientLogMessages.WARN.REFRESH_REUSE_REVOCATION.resolveIdentifierString());
        assertNoTokenLogged();
    }

    // --- helpers ---

    private TokenLifecycleManager managerHolding(ScriptedStore store) {
        var manager = new TokenLifecycleManager(store, new RefreshScheduler());
        manager.store(session, bearerBundle(presented, null));
        return manager;
    }

    private Optional<StoredToken> refresh(TokenLifecycleManager manager) {
        return manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth(config));
    }

    private void respondRotating(@Nullable String refreshToken) {
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), refreshToken, null, 300));
    }

    /** A redemption whose access token fails client-side validation (foreign issuer). */
    private void rejectAccessTokenOnResponse(@Nullable String refreshToken) {
        accessHolder.withClaim(ClaimName.ISSUER.getName(),
                ClaimValue.forPlainString("https://attacker.example.com"));
        respondRotating(refreshToken);
    }

    private void assertKeptUntouched(TokenLifecycleManager manager) {
        assertAll(
                () -> assertEquals(presented, manager.get(session).orElseThrow().refreshToken(),
                        "the still-valid presented token is kept"),
                () -> assertFalse(revocationClient.revokedAny(), "nothing is revoked"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, TokenLifecycleManager.class);
        assertNoTokenLogged();
    }

    private static void assertWarn(String identifier) {
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, identifier);
    }

    /** No captured record, at any level, carries the presented token or the successor. */
    private void assertNoTokenLogged() {
        for (LogRecord logRecord : TestLoggerFactory.getTestHandler().getRecords()) {
            String message = String.valueOf(logRecord.getMessage());
            assertFalse(message.contains(presented), "the presented token must not be logged: " + message);
            assertFalse(message.contains(successor), "the successor must not be logged: " + message);
        }
    }

    /**
     * An in-memory {@link TokenStore} whose {@link #update} runs a scripted situation around the apply:
     * the session removed first (optionally re-logged in after the apply), or a save that fails (optionally
     * after landing, or after a newer login stored its grant). {@link #retrieve} can store a newer login
     * just before the fail-closed clear reads the store, and {@link #remove} can be made to fail too.
     */
    private static final class ScriptedStore implements TokenStore {

        private final InMemoryTokenStore delegate = new InMemoryTokenStore();
        private final UpdateScript script;
        private @Nullable RuntimeException removeFailure;
        private @Nullable StoredToken storeBeforeSecondRead;
        private int reads;

        ScriptedStore() {
            this((store, sessionId, updater) -> store.update(sessionId, updater));
        }

        private ScriptedStore(UpdateScript script) {
            this.script = script;
        }

        /**
         * {@code newerLogin} is stored just before the second read: after the refresh captured the held
         * token, before the fail-closed clear compares the stored bundle against it.
         */
        static ScriptedStore storingBeforeSecondRead(StoredToken newerLogin) {
            var store = new ScriptedStore();
            store.storeBeforeSecondRead = newerLogin;
            return store;
        }

        /** The session is removed before the apply; {@code reLogin}, when given, is stored after it. */
        static ScriptedStore removingBeforeApply(@Nullable StoredToken reLogin) {
            return new ScriptedStore((store, sessionId, updater) -> {
                store.remove(sessionId);
                Optional<StoredToken> applied = store.update(sessionId, updater);
                if (reLogin != null) {
                    store.store(sessionId, reLogin);
                }
                return applied;
            });
        }

        /**
         * The save fails with {@code failure}: after landing when {@code landFirst}, or after
         * {@code newerLogin} was stored when given.
         */
        static ScriptedStore failingApply(RuntimeException failure, boolean landFirst,
                @Nullable StoredToken newerLogin) {
            return new ScriptedStore((store, sessionId, updater) -> {
                if (landFirst) {
                    store.update(sessionId, updater);
                }
                if (newerLogin != null) {
                    store.store(sessionId, newerLogin);
                }
                throw failure;
            });
        }

        void failRemovalWith(RuntimeException failure) {
            this.removeFailure = failure;
        }

        @Override
        public Optional<StoredToken> retrieve(String sessionId) {
            reads++;
            if (reads == 2 && storeBeforeSecondRead != null) {
                delegate.store(sessionId, storeBeforeSecondRead);
            }
            return delegate.retrieve(sessionId);
        }

        @Override
        public void store(String sessionId, StoredToken token) {
            delegate.store(sessionId, token);
        }

        @Override
        public Optional<StoredToken> remove(String sessionId) {
            if (removeFailure != null) {
                throw removeFailure;
            }
            return delegate.remove(sessionId);
        }

        @Override
        public Optional<StoredToken> update(String sessionId, UnaryOperator<StoredToken> updater) {
            return script.apply(delegate, sessionId, updater);
        }

        @FunctionalInterface
        private interface UpdateScript {
            Optional<StoredToken> apply(TokenStore store, String sessionId, UnaryOperator<StoredToken> updater);
        }
    }
}
