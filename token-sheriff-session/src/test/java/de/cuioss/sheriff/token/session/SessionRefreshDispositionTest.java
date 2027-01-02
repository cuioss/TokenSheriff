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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.flow.InvalidScopeException;
import de.cuioss.sheriff.token.client.flow.RedeemedResponseException;
import de.cuioss.sheriff.token.client.flow.RedeemedValidationRefusalException;
import de.cuioss.sheriff.token.client.flow.RefreshFailureClassification;
import de.cuioss.sheriff.token.client.flow.RefreshFailureClassification.Kind;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.RefreshRedemption;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.RotationResult;
import de.cuioss.sheriff.token.client.token.RotationResult.ScopeDelta;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntConsumer;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins every row of the client engine's published {@code RefreshDisposition} table as a session sees it
 * through the {@link SessionRefreshCoordinator} ({@code SESSION-5}): the refused rows {@code PRE_REDEMPTION},
 * {@code SCOPE_REFUSED} and {@code REDEEMED} not rotated keep the session, record a back-off and rethrow the
 * refusal; {@code CREDENTIAL_REJECTED}, {@code REDEEMED} rotated and {@code REDEEMED} rotation unknown end it
 * with exactly one {@link SessionEndCause#REFRESH} event; a failed save ends it when the server rotated and
 * keeps it when it did not; and a session that ended while its exchange was in flight reports {@code GONE}
 * with no second event, rotated or not.
 * <p>
 * Each row is produced the way production produces it — a {@link RefreshFlow} subclass raising the refusal
 * or answering the exchange, and a token store whose one save fails — over a real
 * {@link TokenLifecycleManager}; the test never classifies a refusal itself. Every case asserts the
 * session's fate and the number of events. The refusal rows additionally pin that the engine's own
 * classification of the raised refusal is the row's kind, so each case reaches the row it names.
 * <p>
 * The nested fixtures — the scripted flow, the recording revocation client and the scripted ID-token bridge
 * — are declared here once and shared with the other refresh and lifecycle tests of this package.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Refresh disposition rows as seen through a session")
class SessionRefreshDispositionTest {

    static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    static final String ISS = "https://issuer.example.com";
    static final String REVOCATION_ENDPOINT = "https://issuer.example.com/revoke";
    static final String ENDED_BY_REFRESH = "TokenSheriffSession-3";

    static final ClientConfiguration CLIENT_CONFIGURATION = ClientConfiguration.builder()
            .issuer(ISS)
            .clientId("session-lifecycle-client")
            .clientSecret("session-lifecycle-secret")
            .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
            .build();

    /** Never asked to validate anything: the flow and the bridge here are subclasses that answer for it. */
    static final TokenValidator UNUSED_VALIDATOR = TokenValidator.builder()
            .issuerConfig(IssuerConfig.builder()
                    .issuerIdentifier(ISS)
                    .jwksContent("{\"keys\":[]}")
                    .audienceValidationDisabled(true)
                    .build())
            .build();

    private static final SecurityEventCounter.EventType ANY_EVENT =
            SecurityEventCounter.EventType.INVALID_JWT_FORMAT;

    private final MutableClock clock = new MutableClock(T0);
    private final SaveFailingTokenStore tokenStore = new SaveFailingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final RecordingRevocationClient revocationClient = new RecordingRevocationClient();
    private final ProviderMetadata metadata = metadataWithRevocationEndpoint();
    private final ClientAuthentication clientAuthentication = clientAuthentication();
    private final ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
            new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock,
            List.<SessionEndedListener>of(events::add));
    private final SessionRefreshCoordinator coordinator = new SessionRefreshCoordinator(binding, metadata,
            refreshFlow, revocationClient, new ScriptedIdTokenBridge(), clientAuthentication);
    private final String presented = raw();
    private final String successor = raw();

    static String raw() {
        return Generators.letterStrings(20, 40).next();
    }

    static ClientAuthentication clientAuthentication() {
        return new ClientSecretBasicAuth(CLIENT_CONFIGURATION.getClientId(), CLIENT_CONFIGURATION.getClientSecret());
    }

    /** Provider metadata advertising a revocation endpoint, so every revocation the engine owes is made. */
    static ProviderMetadata metadataWithRevocationEndpoint() {
        ProviderMetadata providerMetadata = new ProviderMetadata();
        providerMetadata.issuer = ISS;
        providerMetadata.revocationEndpoint = REVOCATION_ENDPOINT;
        return providerMetadata;
    }

    /** A live session holding a plain-bearer bundle with an unknown expiry, which is always due. */
    private SessionHandle liveSession() {
        SessionHandle handle = binding.bind(ServerSessionBindingTest.sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, new StoredToken(raw(), presented, null, null, null, null)));
        return handle;
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    private Optional<StoredToken> heldTokens(SessionHandle handle) {
        return binding.resolve(handle)
                .flatMap(binding::internalSessionIdOf)
                .flatMap(binding::heldTokens);
    }

    /** Asserts the kept fate: the session and its presented token are untouched, a back-off is recorded. */
    private void assertKept(SessionHandle handle) {
        SessionRefreshOutcome nextCall = coordinator.refreshIfDue(handle);
        assertAll("session kept",
                () -> assertTrue(binding.resolve(handle).isPresent(), "the handle still resolves the session"),
                () -> assertEquals(presented, heldTokens(handle).orElseThrow().refreshToken(),
                        "the presented refresh token is still held"),
                () -> assertEquals(List.of(), causes(), "no event"),
                () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, nextCall, "a back-off was recorded"),
                () -> assertEquals(1, refreshFlow.exchanges(), "nothing was sent while backing off"),
                () -> assertEquals(List.of(), revocationClient.revokedTokens(), "nothing is revoked"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
    }

    /** Asserts the ended fate: exactly one REFRESH event, no tokens left, the given revocations made. */
    private void assertEndedByRefresh(SessionHandle handle, List<String> expectedRevocations) {
        assertAll("session ended by refresh",
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle resolves nothing"),
                () -> assertEquals(0, tokenStore.heldCount(), "no TokenStore entry remains"),
                () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                () -> assertEquals(0, coordinator.backOffEntries(), "no back-off is kept for an ended session"),
                () -> assertEquals(expectedRevocations.stream().map(this::inFull).toList(),
                        revocationClient.revocations(), "the revocations the row owes, in full"),
                () -> assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(handle)));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
    }

    /** The revocation the engine owes for {@code token}: endpoint, hint and client authentication included. */
    private Revocation inFull(String token) {
        return new Revocation(REVOCATION_ENDPOINT, token, "refresh_token", clientAuthentication);
    }

    /** Asserts that a refusal rethrown by the coordinator is the one the flow raised, in the row's kind. */
    private void assertRefusalReachesCaller(SessionHandle handle, RuntimeException refusal, Kind expectedKind) {
        RefreshFailureClassification classification = RefreshFlow.classify(refusal);
        assertEquals(expectedKind, classification.kind(), "the engine reads the refusal as this row");
        assertSame(refusal, assertThrows(RuntimeException.class, () -> coordinator.refreshIfDue(handle)),
                "the refusal reaches the caller unchanged");
    }

    @Nested
    @DisplayName("Refused exchanges")
    class RefusedExchanges {

        @Test
        @DisplayName("PRE_REDEMPTION: the session is kept, a back-off recorded and the refusal rethrown")
        void preRedemptionKeepsSession() {
            SessionHandle handle = liveSession();
            TransportException refusal = new TransportException("token endpoint unreachable");
            refreshFlow.refuseWith(refusal);

            assertRefusalReachesCaller(handle, refusal, Kind.PRE_REDEMPTION);

            assertKept(handle);
        }

        @Test
        @DisplayName("SCOPE_REFUSED: the session is kept, a back-off recorded and the refusal rethrown")
        void scopeRefusedKeepsSession() {
            SessionHandle handle = liveSession();
            InvalidScopeException refusal = new InvalidScopeException("token endpoint refused the scope",
                    InvalidScopeException.ERROR_CODE, null);
            refreshFlow.refuseWith(refusal);

            assertRefusalReachesCaller(handle, refusal, Kind.SCOPE_REFUSED);

            assertKept(handle);
        }

        @Test
        @DisplayName("REDEEMED, not rotated: the session is kept, a back-off recorded and the refusal rethrown")
        void redeemedNotRotatedKeepsSession() {
            SessionHandle handle = liveSession();
            RedeemedValidationRefusalException refusal = new RedeemedValidationRefusalException(
                    new TokenValidationException(ANY_EVENT, "refreshed access token refused"),
                    RefreshRedemption.notRotated());
            refreshFlow.refuseWith(refusal);

            assertRefusalReachesCaller(handle, refusal, Kind.REDEEMED);

            assertKept(handle);
        }

        @Test
        @DisplayName("CREDENTIAL_REJECTED: the session ends once with REFRESH and nothing is revoked")
        void credentialRejectedEndsSession() {
            SessionHandle handle = liveSession();
            CredentialRejectedException refusal = new CredentialRejectedException("refresh token rejected");
            refreshFlow.refuseWith(refusal);

            assertRefusalReachesCaller(handle, refusal, Kind.CREDENTIAL_REJECTED);

            assertEndedByRefresh(handle, List.of());
        }

        @Test
        @DisplayName("REDEEMED, rotated: the session ends once with REFRESH and the successor is revoked")
        void redeemedRotatedEndsSession() {
            SessionHandle handle = liveSession();
            RedeemedValidationRefusalException refusal = new RedeemedValidationRefusalException(
                    new TokenValidationException(ANY_EVENT, "refreshed access token refused"),
                    RefreshRedemption.rotated(successor));
            refreshFlow.refuseWith(refusal);

            assertRefusalReachesCaller(handle, refusal, Kind.REDEEMED);

            assertEndedByRefresh(handle, List.of(successor));
        }

        @Test
        @DisplayName("REDEEMED, rotation unknown: the session ends once with REFRESH and nothing is revoked")
        void redeemedRotationUnknownEndsSession() {
            SessionHandle handle = liveSession();
            RedeemedResponseException refusal = new RedeemedResponseException("success response unparseable");
            refreshFlow.refuseWith(refusal);

            assertRefusalReachesCaller(handle, refusal, Kind.REDEEMED);

            assertEndedByRefresh(handle, List.of());
        }
    }

    @Nested
    @DisplayName("Successful exchanges whose result cannot be written")
    class UnwrittenResults {

        @Test
        @DisplayName("Persist failed, rotated: the session ends once with REFRESH and the successor is revoked")
        void persistFailedRotatedEndsSession() {
            SessionHandle handle = liveSession();
            UncheckedIOException saveFailure = new UncheckedIOException(new IOException("store write failed"));
            refreshFlow.respondRotatingTo(successor);
            tokenStore.failNextSaveWith(saveFailure);

            assertSame(saveFailure, assertThrows(UncheckedIOException.class, () -> coordinator.refreshIfDue(handle)),
                    "the save failure reaches the caller unchanged");

            assertEndedByRefresh(handle, List.of(successor));
        }

        @Test
        @DisplayName("Persist failed, not rotated: the session is kept, a back-off recorded and the failure rethrown")
        void persistFailedNotRotatedKeepsSession() {
            SessionHandle handle = liveSession();
            UncheckedIOException saveFailure = new UncheckedIOException(new IOException("store write failed"));
            refreshFlow.respondWithoutRotation();
            tokenStore.failNextSaveWith(saveFailure);

            assertSame(saveFailure, assertThrows(UncheckedIOException.class, () -> coordinator.refreshIfDue(handle)),
                    "the save failure reaches the caller unchanged");

            assertKept(handle);
        }

        @Test
        @DisplayName("Session already terminated, rotated: GONE, the successor revoked, no second event")
        void terminatedRotatedReportsGone() {
            SessionHandle handle = liveSession();
            refreshFlow.respondRotatingTo(successor);
            refreshFlow.duringExchange(() -> binding.end(handle));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("ended in flight, rotated",
                    () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session does not come back"),
                    () -> assertEquals(0, tokenStore.heldCount(), "no TokenStore entry remains"),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(),
                            "the logout was the only event"),
                    () -> assertEquals(List.of(inFull(successor)), revocationClient.revocations(),
                            "the successor nothing holds is revoked"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Session already terminated, not rotated: GONE, the presented token revoked, no second event")
        void terminatedNotRotatedReportsGone() {
            SessionHandle handle = liveSession();
            refreshFlow.respondWithoutRotation();
            refreshFlow.duringExchange(() -> binding.end(handle));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("ended in flight, not rotated",
                    () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session does not come back"),
                    () -> assertEquals(0, tokenStore.heldCount(), "no TokenStore entry remains"),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes(),
                            "the logout was the only event"),
                    () -> assertEquals(List.of(inFull(presented)), revocationClient.revocations(),
                            "the still-live presented token is revoked"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }
    }

    /** A recording token store whose next save — the one {@code update} a refresh's apply makes — fails. */
    private static final class SaveFailingTokenStore extends RecordingTokenStore {

        private @Nullable RuntimeException nextSaveFailure;

        void failNextSaveWith(RuntimeException failure) {
            nextSaveFailure = failure;
        }

        @Override
        public Optional<StoredToken> update(String sessionId, UnaryOperator<StoredToken> updater) {
            RuntimeException failure = nextSaveFailure;
            if (failure != null) {
                nextSaveFailure = null;
                throw failure;
            }
            return super.update(sessionId, updater);
        }
    }

    /**
     * A refresh flow that sends nothing. Each exchange first runs the armed action, once, and then raises
     * the scripted refusal or answers with a result that keeps the presented refresh token or rotates it to
     * the scripted successor, carrying the scripted ID token. It counts its exchanges and is
     * safe to call from several threads.
     */
    static final class ScriptedRefreshFlow extends RefreshFlow {

        private final AtomicInteger exchanges = new AtomicInteger();
        private volatile @Nullable RuntimeException refusal;
        private volatile @Nullable String rotatedSuccessor;
        private volatile @Nullable String idToken;
        // Taken with getAndSet, so of several concurrent exchanges exactly one runs the armed action
        private final AtomicReference<@Nullable Runnable> duringExchange = new AtomicReference<>();

        ScriptedRefreshFlow() {
            super(CLIENT_CONFIGURATION, new TokenEndpointClient(CLIENT_CONFIGURATION),
                    new TokenValidationBridge(UNUSED_VALIDATOR), clientAuthentication());
        }

        void refuseWith(RuntimeException nextRefusal) {
            refusal = nextRefusal;
        }

        void respondWithoutRotation() {
            refusal = null;
            rotatedSuccessor = null;
        }

        void respondRotatingTo(String successor) {
            refusal = null;
            rotatedSuccessor = successor;
        }

        void carryIdToken(@Nullable String nextIdToken) {
            idToken = nextIdToken;
        }

        /** Answers without rotation, carrying {@code nextIdToken} ({@code null} for no ID token). */
        void respondWith(@Nullable String nextIdToken) {
            respondWithoutRotation();
            carryIdToken(nextIdToken);
        }

        void duringExchange(Runnable action) {
            duringExchange.set(action);
        }

        int exchanges() {
            return exchanges.get();
        }

        @Override
        public RotationResult refresh(ProviderMetadata providerMetadata, String refreshToken) {
            exchanges.incrementAndGet();
            Runnable action = duringExchange.getAndSet(null);
            if (action != null) {
                action.run();
            }
            RuntimeException scripted = refusal;
            if (scripted != null) {
                throw scripted;
            }
            String rotated = rotatedSuccessor;
            AccessTokenContent accessToken = new AccessTokenContent(
                    Map.of(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS)), raw());
            // A lifetime of 0 means no known expiry, so the refreshed bundle stays due like the one it replaces.
            return new RotationResult(accessToken, rotated == null ? refreshToken : rotated, idToken,
                    0, rotated != null, null, ScopeDelta.UNDECLARED);
        }
    }

    /** The four arguments of one {@link RevocationClient#revoke} call. */
    record Revocation(String endpoint, String token, @Nullable String tokenTypeHint,
    ClientAuthentication clientAuthentication) {
    }

    /**
     * A revocation client that sends nothing: it records every revocation, in order. The
     * engine and the logout step both revoke through {@link #revoke}, so this sees every revocation either
     * makes.
     */
    static final class RecordingRevocationClient extends RevocationClient {

        private final List<Revocation> revocations = Collections.synchronizedList(new ArrayList<>());

        RecordingRevocationClient() {
            super(CLIENT_CONFIGURATION);
        }

        @Override
        public void revoke(String revocationEndpoint, String token, @Nullable String tokenTypeHint,
                ClientAuthentication auth) {
            revocations.add(new Revocation(revocationEndpoint, token, tokenTypeHint, auth));
        }

        List<Revocation> revocations() {
            synchronized (revocations) {
                return List.copyOf(revocations);
            }
        }

        List<String> revokedTokens() {
            return revocations().stream().map(Revocation::token).toList();
        }
    }

    /**
     * An ID-token bridge that validates nothing: it answers each raw ID token with the claims scripted for
     * it. It counts its calls and, before each answer, runs the armed hook with the call's number, from 1.
     * Safe to call from several threads once scripted.
     */
    static final class ScriptedIdTokenBridge extends IdTokenValidationBridge {

        private final Map<String, Map<String, ClaimValue>> claimsByToken =
                Collections.synchronizedMap(new HashMap<>());
        private final AtomicInteger calls = new AtomicInteger();
        private volatile IntConsumer beforeEachAnswer = call -> {
        };

        ScriptedIdTokenBridge() {
            super(UNUSED_VALIDATOR);
        }

        void answer(String rawIdToken, Map<String, ClaimValue> claims) {
            claimsByToken.put(rawIdToken, Map.copyOf(claims));
        }

        /** Runs {@code hook} with the number of every later call, before that call reads its answer. */
        void onEveryCall(IntConsumer hook) {
            beforeEachAnswer = hook;
        }

        /** Runs {@code atCall} once, at the start of the call numbered {@code call}. */
        void onCall(int call, Runnable atCall) {
            onEveryCall(number -> {
                if (number == call) {
                    atCall.run();
                }
            });
        }

        int calls() {
            return calls.get();
        }

        @Override
        public IdTokenContent validateRefreshedIdToken(String rawIdToken) {
            beforeEachAnswer.accept(calls.incrementAndGet());
            Map<String, ClaimValue> claims = claimsByToken.get(rawIdToken);
            if (claims == null) {
                throw new IllegalStateException("no claims scripted for this ID token");
            }
            return new IdTokenContent(claims, rawIdToken);
        }
    }
}
