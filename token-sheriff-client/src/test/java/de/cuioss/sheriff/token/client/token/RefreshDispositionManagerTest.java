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

import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.flow.InvalidScopeException;
import de.cuioss.sheriff.token.client.flow.RedeemedResponseException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The wired contract of {@link TokenLifecycleManager} carrying out the published
 * {@link RefreshDisposition} table.
 * <p>
 * Two groups of cases are pinned. The first group covers the four refusal kinds raised inside the
 * exchange — redeemed (with a successor, with rotation unknown, without rotation), credential rejected,
 * pre-redemption and scope refused: each ends or keeps the session, revokes and logs exactly as its row
 * states. The second group covers the two outcomes of a successful exchange whose result cannot be
 * written — the session was removed while the exchange was in flight, and the save failed: each revokes
 * the refresh token that is still live at the authorization server with no session holding it, as its row
 * states. How a failed save reaches joining callers, and how it is told apart from a binding refusal, is
 * pinned by {@link RefreshSaveFailureManagerTest}; a removed session whose cleanup fails is pinned by
 * {@link RefreshSessionRemovedCleanupTest}.
 * <p>
 * The store-side situations are produced by a {@link ScriptedTokenStore} that intercepts the one
 * {@code TokenStore#update} the apply performs, so no timing assumption is involved. Debug logging is
 * enabled for the manager so the no-token-in-logs assertion also covers the debug rows.
 *
 * @since 1.0
 */
@EnableTestLogger(debug = TokenLifecycleManager.class)
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: the manager carries out the published disposition table")
class RefreshDispositionManagerTest extends RefreshDispositionTestSupport {

    @BeforeEach
    void setUp(URIBuilder uriBuilder) {
        initDispositionFixture(uriBuilder);
    }

    // --- refusals raised inside the exchange ---

    @Test
    @DisplayName("REDEEMED with a successor: the session is cleared and the successor revoked")
    void redeemedWithSuccessorClearsAndRevokesSuccessor() {
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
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
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
        getModuleDispatcher().respondWith(200, "{ not json");

        assertThrows(TransportException.class, () -> refresh(manager));

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session is cleared"),
                () -> assertFalse(revocationClient.revokedAny(), "no token is invented to revoke"));
        assertWarn(ClientLogMessages.WARN.REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    static Stream<Arguments> refusedSuccessResponses() {
        return Stream.of(
                Arguments.of("Bearer in answer to a DPoP request", true, "\"token_type\":\"Bearer\",", true),
                Arguments.of("no token_type", false, "", true),
                Arguments.of("an unknown token_type", false, "\"token_type\":\"mac\",", true),
                Arguments.of("a DPoP JWT access token without cnf.jkt", true, "\"token_type\":\"DPoP\",", true),
                Arguments.of("no access token", false, "\"token_type\":\"Bearer\",", false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedSuccessResponses")
    @DisplayName("REDEEMED by a response that was read and refused: the session is cleared and its refresh token revoked")
    void refusedSuccessResponseClearsAndRevokesItsRefreshToken(String description, boolean dpop,
            String tokenTypeMember, boolean withAccessToken) throws NoSuchAlgorithmException {
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
        if (dpop) {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            flow = new RefreshFlow(config, new TokenEndpointClient(config), accessBridge, clientAuth(config),
                    SenderConstraint.dpop(new DpopProofGenerator(generator.generateKeyPair(), "RS256")));
        }
        String answer = TokenDispatcher.tokenResponse(accessHolder.getRawToken(), successor, null, 300)
                .replace("\"token_type\":\"Bearer\",", tokenTypeMember);
        getModuleDispatcher().respondWith(withAccessToken ? answer
                : answer.replace("\"access_token\":", "\"another_member\":"));

        var refusal = assertThrows(RedeemedResponseException.class, () -> refresh(manager), description);

        assertAll(description,
                () -> assertTrue(manager.get(session).isEmpty(), "the session is cleared"),
                () -> assertTrue(revocationClient.revoked(successor),
                        "the refresh token the refused response named is revoked"),
                () -> assertFalse(revocationClient.revoked(presented), "the burned presented token is not"),
                () -> assertFalse(refusal.toString().contains(successor),
                        "the refusal must not show the token it carries"),
                () -> assertNull(refusal.getCause(), "the refusal has no cause that could show the token"));
        assertWarn(ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE.resolveIdentifierString());
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("REDEEMED without rotation: the session is kept and nothing is revoked")
    void redeemedWithoutRotationKeepsSession() {
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
        rejectAccessTokenOnResponse(null);

        assertThrows(TokenValidationException.class, () -> refresh(manager));

        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("CREDENTIAL_REJECTED: the session is cleared and nothing is revoked")
    void credentialRejectedClearsWithoutRevocation() {
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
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
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
        getModuleDispatcher().returnError();

        assertThrows(TransportException.class, () -> refresh(manager));

        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("SCOPE_REFUSED: the session is kept and nothing is revoked")
    void scopeRefusedKeepsSession() {
        TokenLifecycleManager manager = managerHolding(new ScriptedTokenStore());
        getModuleDispatcher().respondWith(400, "{\"error\":\"invalid_scope\"}");

        assertThrows(InvalidScopeException.class, () -> refresh(manager));

        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("The cases that keep the session are told apart in the log")
    void keptSessionsAreDistinguishableInTheLog() {
        getModuleDispatcher().returnError();
        TokenLifecycleManager unreachable = managerHolding(new ScriptedTokenStore());
        assertThrows(TransportException.class, () -> refresh(unreachable));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.DEBUG, "PRE_REDEMPTION");

        getModuleDispatcher().reset();
        getModuleDispatcher().respondWith(400, "{\"error\":\"invalid_scope\"}");
        TokenLifecycleManager refused = managerHolding(new ScriptedTokenStore());
        assertThrows(TransportException.class, () -> refresh(refused));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.DEBUG, "SCOPE_REFUSED");

        getModuleDispatcher().reset();
        respondRotating(null);
        TokenLifecycleManager unsaved = managerHolding(
                ScriptedTokenStore.failingApply(new IllegalStateException("simulated"), false, null));
        assertThrows(IllegalStateException.class, () -> refresh(unsaved));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.DEBUG, "PERSIST_FAILED");
    }

    @Test
    @DisplayName("CREDENTIAL_REJECTED after a newer grant without a refresh token: the grant is kept, the refusal reaches the caller")
    void credentialRejectedSparesNewerGrantWithoutRefreshToken() {
        StoredToken newerGrant = bearerBundle(null, null);
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.storingBeforeSecondRead(newerGrant));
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

    // --- the session was removed while the exchange was in flight ---

    @Test
    @DisplayName("Session removed during a rotating refresh: returns empty and revokes the successor")
    void removedDuringRotatingRefreshRevokesSuccessor() {
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.removingBeforeApply(null));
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
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.removingBeforeApply(null));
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
                ScriptedTokenStore.removingBeforeApply(bearerBundle(newerRefreshToken, null)));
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
        var store = new ScriptedTokenStore();
        TokenLifecycleManager manager = new TokenLifecycleManager(store, new RefreshScheduler());

        Optional<StoredToken> applied = manager.applyRefresh(session, presented,
                Generators.letterStrings(20, 40).next(), successor, null, null, null, null);

        assertAll(
                () -> assertTrue(applied.isEmpty(), "nothing was held, so nothing is applied"),
                () -> assertTrue(manager.get(session).isEmpty(), "nothing is written"));
    }

    // --- saving the refreshed bundle failed ---

    @Test
    @DisplayName("Save failure after rotation: WARN 118, successor revoked, session cleared, failure rethrown")
    void saveFailureAfterRotationRevokesSuccessorAndClears() {
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.failingApply(saveFailure, false, null));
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
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.failingApply(saveFailure, true, null));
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
                ScriptedTokenStore.failingApply(saveFailure, false, bearerBundle(newerRefreshToken, null)));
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
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.failingApply(saveFailure, false, newerGrant));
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
        TokenLifecycleManager manager = managerHolding(ScriptedTokenStore.failingApply(saveFailure, false, null));
        respondRotating(null);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertSame(saveFailure, thrown, "the save failure itself is rethrown");
        assertKeptUntouched(manager);
    }

    @Test
    @DisplayName("Save failure whose cleanup removal also fails: the removal failure surfaces carrying the save failure, the entry stays")
    void saveFailureWithFailingRemovalKeepsEntry() {
        var saveFailure = new UncheckedIOException(new IOException("simulated store write failure"));
        var removeFailure = new UncheckedIOException(new IOException("simulated store removal failure"));
        var store = ScriptedTokenStore.failingApply(saveFailure, false, null);
        TokenLifecycleManager manager = managerHolding(store);
        store.failRemovalWith(removeFailure);
        respondRotating(successor);

        var thrown = assertThrows(UncheckedIOException.class, () -> refresh(manager));

        assertAll(
                () -> assertSame(removeFailure, thrown, "the cleanup failure replaces the save failure"),
                () -> assertArrayEquals(new Throwable[]{saveFailure}, thrown.getSuppressed(),
                        "the save failure is not lost: it travels as suppressed on the cleanup failure"),
                () -> assertEquals(presented, manager.get(session).orElseThrow().refreshToken(),
                        "a store that cannot remove keeps its entry"),
                () -> assertTrue(revocationClient.revoked(successor), "the revocation ran before the clear"));
    }

    // --- a family refusal from the apply is reuse, not a failed save ---

    @Test
    @DisplayName("Reuse refused by the apply: both tokens revoked and reuse logged, not WARN 118")
    void reuseRefusedByApplyIsNotASaveFailure() {
        String newerRefreshToken = Generators.letterStrings(41, 50).next();
        var manager = new TokenLifecycleManager(new ScriptedTokenStore(), new RefreshScheduler()) {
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

        assertAll(
                () -> assertTrue(manager.get(session).isEmpty(), "the session is cleared"),
                () -> assertTrue(revocationClient.revoked(presented), "the replayed token is revoked"),
                () -> assertTrue(revocationClient.revoked(successor), "the successor is revoked"),
                () -> assertNotLogged(ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE.resolveIdentifierString(),
                        "reuse is not reported as a failed save"));
        assertWarn(ClientLogMessages.WARN.REFRESH_REUSE_REVOCATION.resolveIdentifierString());
        assertNoTokenLogged();
    }

    // --- helpers ---

    /** A redemption whose access token fails client-side validation (foreign issuer). */
    private void rejectAccessTokenOnResponse(@Nullable String refreshToken) {
        accessHolder.withClaim(ClaimName.ISSUER.getName(),
                ClaimValue.forPlainString("https://attacker.example.com"));
        respondRotating(refreshToken);
    }
}
