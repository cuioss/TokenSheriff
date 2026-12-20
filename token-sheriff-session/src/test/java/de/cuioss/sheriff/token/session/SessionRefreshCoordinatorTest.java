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
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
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
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link SessionRefreshCoordinator} ({@code SESSION-5}), driven through a {@link RefreshFlow} subclass
 * over a real {@link TokenLifecycleManager} and {@code InMemoryTokenStore}: the claim rules of a refreshed ID
 * token ({@code groups} replaced or emptied; {@code sid}, {@code acr}, {@code amr}, {@code auth_time} taken
 * or kept; no ID token in the record); the outcomes {@code NOT_DUE}, {@code NOT_REFRESHABLE} (a DPoP bundle
 * among them, with no exchange made), {@code BACKING_OFF} and {@code GONE}; the back-off window and its
 * {@value SessionRefreshCoordinator#MAX_BACK_OFF_ENTRIES}-entry bound; the handle kept and {@code persist}
 * the only write; and a session ended with cause {@link SessionEndCause#REFRESH}, once, both when the
 * refused refresh removed its tokens and when the claims of the refreshed ID token cannot be read.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("SessionRefreshCoordinator")
class SessionRefreshCoordinatorTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final String ISS = "https://issuer.example.com";
    private static final String ENDED_BY_REFRESH = "TokenSheriffSession-3";

    private static final ClientConfiguration CLIENT_CONFIGURATION = ClientConfiguration.builder()
            .issuer(ISS)
            .clientId("session-refresh-client")
            .clientSecret("session-refresh-secret")
            .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
            .build();

    /** Never asked to validate anything: every bridge here is a subclass that answers for it. */
    private static final TokenValidator UNUSED_VALIDATOR = TokenValidator.builder()
            .issuerConfig(IssuerConfig.builder()
                    .issuerIdentifier(ISS)
                    .jwksContent("{\"keys\":[]}")
                    .audienceValidationDisabled(true)
                    .build())
            .build();

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final ClientAuthentication clientAuthentication = new ClientSecretBasicAuth(
            CLIENT_CONFIGURATION.getClientId(), CLIENT_CONFIGURATION.getClientSecret());
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final ScriptedIdTokenBridge idTokenBridge = new ScriptedIdTokenBridge();
    private final ServerSessionBinding binding = binding(100);
    private final SessionRefreshCoordinator coordinator = coordinator(binding);

    private ServerSessionBinding binding(int maxSessions) {
        return new ServerSessionBinding(SessionConfiguration.builder().maxSessions(maxSessions).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock, List.<SessionEndedListener>of(events::add));
    }

    private SessionRefreshCoordinator coordinator(ServerSessionBinding sessionBinding) {
        return new SessionRefreshCoordinator(sessionBinding, new ProviderMetadata(), refreshFlow,
                new RevocationClient(CLIENT_CONFIGURATION), idTokenBridge, clientAuthentication);
    }

    private static String raw() {
        return Generators.letterStrings(20, 40).next();
    }

    private static SessionRecord loginRecord(String sub) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid("sid-login").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-login")).build();
    }

    /** A bound session holding a plain-bearer bundle with an unknown expiry, which is always due. */
    private SessionHandle sessionHolding(@Nullable String idToken) {
        SessionHandle handle = binding.bind(loginRecord("sub1"));
        assertTrue(binding.storeTokens(handle, new StoredToken(raw(), raw(), idToken, null, null, null)));
        return handle;
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    private static Map<String, ClaimValue> idTokenClaims() {
        Map<String, ClaimValue> claims = new HashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS));
        claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub1"));
        return claims;
    }

    private static IdTokenContent idToken(Map<String, ClaimValue> claims) {
        return new IdTokenContent(claims, raw());
    }

    @Nested
    @DisplayName("Claim rules of a refreshed ID token")
    class ClaimRules {

        @Test
        @DisplayName("Should take groups, sid, acr, amr and auth_time from the token and keep iss and sub")
        void shouldTakeClaimsTheTokenCarries() {
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("other-sub"));
            claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString("https://other.example.com"));
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"a\",\"b\"]", List.of("a", "b")));
            claims.put("sid", ClaimValue.forPlainString("sid-new"));
            claims.put("acr", ClaimValue.forPlainString("acr-new"));
            claims.put("amr", ClaimValue.forList("[\"otp\",\"hwk\"]", List.of("otp", "hwk")));
            claims.put("auth_time", ClaimValue.forDateTime("1784800000",
                    OffsetDateTime.ofInstant(Instant.ofEpochSecond(1_784_800_000L), ZoneOffset.UTC)));

            SessionRecord rebuilt = SessionRefreshCoordinator.rebuild(loginRecord("sub1"), idToken(claims));

            assertEquals(SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-new").acr("acr-new")
                            .amr(List.of("otp", "hwk")).authTime(Instant.ofEpochSecond(1_784_800_000L))
                            .groups(List.of("a", "b")).build(), rebuilt,
                    "every claim the token carries is taken; iss and sub are fixed for the session's life");
        }

        @Test
        @DisplayName("Should empty the groups and keep sid, acr, amr and auth_time when the token omits them")
        void shouldKeepClaimsTheTokenOmits() {
            SessionRecord login = loginRecord("sub1");

            SessionRecord rebuilt = SessionRefreshCoordinator.rebuild(login, idToken(idTokenClaims()));

            assertAll("omitted claims",
                    () -> assertEquals(List.of(), rebuilt.groups(), "an absent groups claim means none"),
                    () -> assertEquals(login.sid(), rebuilt.sid(), "sid is kept"),
                    () -> assertEquals(login.acr(), rebuilt.acr(), "acr is kept"),
                    () -> assertEquals(login.amr(), rebuilt.amr(), "amr is kept"),
                    () -> assertEquals(login.authTime(), rebuilt.authTime(), "auth_time is kept"));
        }

        @Test
        @DisplayName("Should read a single-valued amr as a one-element list and a numeric auth_time string")
        void shouldReadScalarAmrAndNumericAuthTime() {
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put("amr", ClaimValue.forPlainString("otp"));
            claims.put("auth_time", ClaimValue.forPlainString(" 1784800000 "));

            SessionRecord rebuilt = SessionRefreshCoordinator.rebuild(loginRecord("sub1"), idToken(claims));

            assertAll("scalar forms",
                    () -> assertEquals(List.of("otp"), rebuilt.amr()),
                    () -> assertEquals(Instant.ofEpochSecond(1_784_800_000L), rebuilt.authTime()));
        }

        @Test
        @DisplayName("Should refuse an empty string claim and a non-numeric auth_time")
        void shouldRefuseUnreadableClaims() {
            SessionRecord login = loginRecord("sub1");
            Map<String, ClaimValue> emptySid = idTokenClaims();
            emptySid.put("sid", ClaimValue.forPlainString(" "));
            Map<String, ClaimValue> textAuthTime = idTokenClaims();
            textAuthTime.put("auth_time", ClaimValue.forPlainString("yesterday"));
            IdTokenContent emptySidToken = idToken(emptySid);
            IdTokenContent textAuthTimeToken = idToken(textAuthTime);

            assertAll("unreadable claims",
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, emptySidToken)),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, textAuthTimeToken)));
        }

        @Test
        @DisplayName("Should write the rebuilt record through persist, keep the handle and hold no ID token")
        void shouldPersistRebuiltRecordUnderSameHandle() {
            SessionHandle handle = sessionHolding(raw());
            long generationBefore = binding.resolve(handle).orElseThrow().handleGeneration();
            String newIdToken = raw();
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"a\"]", List.of("a")));
            claims.put("sid", ClaimValue.forPlainString("sid-new"));
            idTokenBridge.answer(newIdToken, claims);
            refreshFlow.respondWith(newIdToken);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            ResolvedSession after = binding.resolve(handle).orElseThrow();
            assertAll("record follows the new ID token",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals(List.of("a"), after.sessionRecord().groups(), "groups replaced"),
                    () -> assertEquals("sid-new", after.sessionRecord().sid(), "sid taken"),
                    () -> assertEquals("acr-login", after.sessionRecord().acr(), "acr kept"),
                    () -> assertEquals(generationBefore, after.handleGeneration(),
                            "the handle is kept: persist, not reissue, wrote the record"),
                    () -> assertFalse(recordComponentsContain(after.sessionRecord(), newIdToken),
                            "no ID token leaves the token store"),
                    () -> assertEquals(newIdToken, binding.heldTokens(binding.internalSessionIdOf(after)
                            .orElseThrow()).orElseThrow().idToken(), "the new ID token is held by the token store"),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
        }

        @Test
        @DisplayName("Should leave the record as it is when the refresh carries no new ID token")
        void shouldKeepRecordWithoutNewIdToken() {
            String heldIdToken = raw();
            SessionHandle handle = sessionHolding(heldIdToken);
            SessionRecord before = binding.resolve(handle).orElseThrow().sessionRecord();
            idTokenBridge.answer(heldIdToken, idTokenClaims());

            refreshFlow.respondWith(null);
            SessionRefreshOutcome withoutIdToken = coordinator.refreshIfDue(handle);
            refreshFlow.respondWith(heldIdToken);
            SessionRefreshOutcome withSameIdToken = coordinator.refreshIfDue(handle);

            assertAll("record untouched",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, withoutIdToken),
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, withSameIdToken),
                    () -> assertEquals(before, binding.resolve(handle).orElseThrow().sessionRecord()),
                    () -> assertEquals(1, idTokenBridge.calls(),
                            "only the engine validated the re-sent ID token; the coordinator read no claims"));
        }

        @Test
        @DisplayName("Should write nothing when the new ID token carries the claims the record already holds")
        void shouldWriteNothingForUnchangedClaims() {
            SessionHandle handle = binding.bind(SessionRecord.builder().iss(ISS).sub("sub1")
                    .amr(List.of()).groups(List.of()).build());
            assertTrue(binding.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
            String newIdToken = raw();
            idTokenBridge.answer(newIdToken, idTokenClaims());
            refreshFlow.respondWith(newIdToken);
            SessionRecord before = binding.resolve(handle).orElseThrow().sessionRecord();

            assertEquals(SessionRefreshOutcome.REFRESHED, coordinator.refreshIfDue(handle));
            assertEquals(before, binding.resolve(handle).orElseThrow().sessionRecord());
        }

        @Test
        @DisplayName("Should report REFRESHED and keep the other write when persist finds the record superseded")
        void shouldYieldToConcurrentWrite() {
            SessionHandle handle = sessionHolding(null);
            SessionRecord concurrent = SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-concurrent")
                    .amr(List.of()).groups(List.of("g-concurrent")).build();
            String newIdToken = raw();
            idTokenBridge.answer(newIdToken, idTokenClaims());
            refreshFlow.respondWith(newIdToken);
            refreshFlow.duringExchange(() -> assertEquals(PersistOutcome.WRITTEN,
                    binding.persist(binding.resolve(handle).orElseThrow(), concurrent)));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("superseded write",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals(concurrent, binding.resolve(handle).orElseThrow().sessionRecord(),
                            "the record written meanwhile is not overwritten"));
        }

        @Test
        @DisplayName("Should report GONE when the session ends before the rebuilt record is persisted")
        void shouldReportGoneWhenSessionEndsBeforePersist() {
            SessionHandle handle = sessionHolding(null);
            String newIdToken = raw();
            idTokenBridge.answer(newIdToken, idTokenClaims());
            idTokenBridge.onCall(2, () -> binding.end(handle));
            refreshFlow.respondWith(newIdToken);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("ended before persist",
                    () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "persist brought nothing back"),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes()));
        }

        @Test
        @DisplayName("Should end the session once with cause REFRESH and rethrow when the claims cannot be read")
        void shouldEndSessionOnUnreadableClaims() {
            SessionHandle handle = sessionHolding(null);
            String newIdToken = raw();
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put("sid", ClaimValue.forPlainString(""));
            idTokenBridge.answer(newIdToken, claims);
            refreshFlow.respondWith(newIdToken);

            assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle),
                    "the failure to read the claims reaches the caller");

            assertAll("ended by refresh",
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle resolves nothing"),
                    () -> assertEquals(0, tokenStore.heldCount(), "its tokens are cleared"),
                    () -> assertEquals(0, coordinator.backOffEntries(), "no back-off is kept"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }
    }

    @Nested
    @DisplayName("Sessions that are not refreshed")
    class NotRefreshed {

        @Test
        @DisplayName("Should report NOT_DUE outside the proactive-refresh window and send nothing")
        void shouldReportNotDue() {
            SessionHandle handle = binding.bind(loginRecord("sub1"));
            assertTrue(binding.storeTokens(handle,
                    new StoredToken(raw(), raw(), null, null, T0.plus(Duration.ofHours(1)), null)));

            assertEquals(SessionRefreshOutcome.NOT_DUE, coordinator.refreshIfDue(handle));
            assertEquals(0, refreshFlow.attempts(), "no exchange was made");
        }

        @Test
        @DisplayName("Should report NOT_REFRESHABLE for a DPoP bundle, a bundle without refresh token and none")
        void shouldReportNotRefreshable() {
            SessionHandle dpop = binding.bind(loginRecord("sub1"));
            assertTrue(binding.storeTokens(dpop,
                    new StoredToken(raw(), raw(), null, ConstraintBinding.dpop(raw()), null, null)));
            SessionHandle noRefreshToken = binding.bind(loginRecord("sub2"));
            assertTrue(binding.storeTokens(noRefreshToken, new StoredToken(raw(), null, null, null, null, null)));
            SessionHandle blankRefreshToken = binding.bind(loginRecord("sub3"));
            assertTrue(binding.storeTokens(blankRefreshToken,
                    new StoredToken(raw(), " ", null, null, null, null)));
            SessionHandle noTokens = binding.bind(loginRecord("sub4"));

            assertAll("not refreshable",
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, coordinator.refreshIfDue(dpop),
                            "a sender-constrained bundle is excluded (ADR-0033 Q9)"),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE,
                            coordinator.refreshIfDue(noRefreshToken)),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE,
                            coordinator.refreshIfDue(blankRefreshToken)),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, coordinator.refreshIfDue(noTokens)),
                    () -> assertEquals(0, refreshFlow.attempts(), "no exchange was made"));
        }

        @Test
        @DisplayName("Should report GONE for a handle that names no session")
        void shouldReportGoneForUnknownHandle() {
            assertEquals(SessionRefreshOutcome.GONE,
                    coordinator.refreshIfDue(SessionHandle.generate(new SecureRandom())));
        }

        @Test
        @DisplayName("Should report GONE when the session's tokens were removed while the exchange was in flight")
        void shouldReportGoneWhenEndedInFlight() {
            SessionHandle handle = sessionHolding(null);
            refreshFlow.respondWith(null);
            refreshFlow.duringExchange(() -> binding.end(handle));

            assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(handle));
            assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "only the logout ended the session");
        }

        @Test
        @DisplayName("Should reject absent arguments")
        void shouldRejectAbsentArguments() {
            ProviderMetadata metadata = new ProviderMetadata();
            RevocationClient revocationClient = new RevocationClient(CLIENT_CONFIGURATION);

            assertAll("null arguments",
                    () -> assertThrows(NullPointerException.class, () -> coordinator.refreshIfDue(null)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionRefreshCoordinator(null,
                            metadata, refreshFlow, revocationClient, idTokenBridge, clientAuthentication)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionRefreshCoordinator(binding,
                            null, refreshFlow, revocationClient, idTokenBridge, clientAuthentication)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionRefreshCoordinator(binding,
                            metadata, null, revocationClient, idTokenBridge, clientAuthentication)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionRefreshCoordinator(binding,
                            metadata, refreshFlow, null, idTokenBridge, clientAuthentication)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionRefreshCoordinator(binding,
                            metadata, refreshFlow, revocationClient, null, clientAuthentication)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionRefreshCoordinator(binding,
                            metadata, refreshFlow, revocationClient, idTokenBridge, null)));
        }
    }

    @Nested
    @DisplayName("Refused refreshes and the back-off")
    class RefusedRefreshes {

        @Test
        @DisplayName("Should keep the session, back off for the window and rethrow a refusal that kept its tokens")
        void shouldBackOffAfterKeptRefusal() {
            SessionHandle handle = sessionHolding(null);
            TransportException refusal = new TransportException("token endpoint unreachable");
            refreshFlow.refuseWith(refusal);

            assertSame(refusal, assertThrows(TransportException.class, () -> coordinator.refreshIfDue(handle)),
                    "the refusal reaches the caller unchanged");
            SessionRefreshOutcome withinWindow = coordinator.refreshIfDue(handle);
            clock.advance(Duration.ofSeconds(SessionRefreshCoordinator.BACK_OFF_SECONDS).minusNanos(1));
            SessionRefreshOutcome atWindowEnd = coordinator.refreshIfDue(handle);
            int entriesWhileBackingOff = coordinator.backOffEntries();
            clock.advance(Duration.ofNanos(1));
            refreshFlow.respondWith(null);
            SessionRefreshOutcome afterWindow = coordinator.refreshIfDue(handle);

            assertAll("back-off",
                    () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, withinWindow),
                    () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, atWindowEnd),
                    () -> assertEquals(1, entriesWhileBackingOff),
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, afterWindow, "refreshed after the window"),
                    () -> assertEquals(2, refreshFlow.attempts(), "nothing was sent while backing off"),
                    () -> assertEquals(0, coordinator.backOffEntries(), "a successful refresh drops the entry"),
                    () -> assertTrue(binding.resolve(handle).isPresent(), "the session was kept"),
                    () -> assertEquals(List.of(), causes()));
        }

        @Test
        @DisplayName("Should end the session once with cause REFRESH when the refusal removed its tokens")
        void shouldEndSessionAfterRemovingRefusal() {
            SessionHandle handle = sessionHolding(null);
            refreshFlow.refuseWith(new TransportException("token endpoint unreachable"));
            assertThrows(TransportException.class, () -> coordinator.refreshIfDue(handle));
            clock.advance(Duration.ofSeconds(SessionRefreshCoordinator.BACK_OFF_SECONDS));
            CredentialRejectedException rejected = new CredentialRejectedException("refresh token rejected");
            refreshFlow.refuseWith(rejected);

            assertSame(rejected, assertThrows(CredentialRejectedException.class,
                    () -> coordinator.refreshIfDue(handle)), "the refusal reaches the caller unchanged");

            assertAll("ended by refresh",
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                    () -> assertTrue(binding.resolve(handle).isEmpty()),
                    () -> assertEquals(0, coordinator.backOffEntries(), "an ended session drops its entry"),
                    () -> assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(handle)));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should end nothing more when the session had already ended before the refusal")
        void shouldNotEndAnEndedSessionAgain() {
            SessionHandle handle = sessionHolding(null);
            refreshFlow.duringExchange(() -> binding.end(handle));
            refreshFlow.refuseWith(new CredentialRejectedException("refresh token rejected"));

            assertThrows(CredentialRejectedException.class, () -> coordinator.refreshIfDue(handle));

            assertEquals(List.of(SessionEndCause.LOGOUT), causes(), "the logout was the only end");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should never hold more than the bound of back-off entries and purge passed ones at the cap")
        void shouldBoundBackOffEntries() {
            int bound = SessionRefreshCoordinator.MAX_BACK_OFF_ENTRIES;
            ServerSessionBinding wide = binding(bound + 2);
            SessionRefreshCoordinator bounded = coordinator(wide);
            refreshFlow.refuseWith(new TransportException("token endpoint unreachable"));
            for (int index = 0; index < bound; index++) {
                SessionHandle handle = wide.bind(loginRecord("sub-" + index));
                assertTrue(wide.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
                assertThrows(TransportException.class, () -> bounded.refreshIfDue(handle));
            }
            int entriesAtBound = bounded.backOffEntries();
            SessionHandle overflow = wide.bind(loginRecord("sub-overflow"));
            assertTrue(wide.storeTokens(overflow, new StoredToken(raw(), raw(), null, null, null, null)));

            assertThrows(TransportException.class, () -> bounded.refreshIfDue(overflow));
            int entriesAfterOverflow = bounded.backOffEntries();
            int attemptsBefore = refreshFlow.attempts();
            assertThrows(TransportException.class, () -> bounded.refreshIfDue(overflow),
                    "an unrecorded refusal does not back off, so the next call refreshes again");
            int attemptsAfterRetry = refreshFlow.attempts();
            clock.advance(Duration.ofSeconds(SessionRefreshCoordinator.BACK_OFF_SECONDS));
            SessionHandle late = wide.bind(loginRecord("sub-late"));
            assertTrue(wide.storeTokens(late, new StoredToken(raw(), raw(), null, null, null, null)));
            assertThrows(TransportException.class, () -> bounded.refreshIfDue(late));

            assertAll("bounded back-off map",
                    () -> assertEquals(bound, entriesAtBound),
                    () -> assertEquals(bound, entriesAfterOverflow, "a refusal at the full cap is not recorded"),
                    () -> assertEquals(attemptsBefore + 1, attemptsAfterRetry),
                    () -> assertEquals(1, bounded.backOffEntries(),
                            "at the cap the passed entries are dropped before the new one is recorded"));
        }
    }

    /** Whether any component of the record equals {@code value}. */
    private static boolean recordComponentsContain(SessionRecord sessionRecord, String value) {
        List<Object> components = new ArrayList<>();
        Collections.addAll(components, sessionRecord.iss(), sessionRecord.sub(), sessionRecord.sid(),
                sessionRecord.acr(), sessionRecord.authTime());
        components.addAll(sessionRecord.amr());
        components.addAll(sessionRecord.groups());
        return components.contains(value);
    }

    /**
     * A refresh flow that sends nothing: it answers each exchange with a non-rotating result carrying the
     * scripted ID token, or throws the scripted refusal, after running an optional action once.
     */
    private static final class ScriptedRefreshFlow extends RefreshFlow {

        private final AtomicInteger attempts = new AtomicInteger();
        private @Nullable String idToken;
        private @Nullable RuntimeException refusal;
        private @Nullable Runnable duringExchange;

        ScriptedRefreshFlow() {
            super(CLIENT_CONFIGURATION, new TokenEndpointClient(CLIENT_CONFIGURATION),
                    new TokenValidationBridge(UNUSED_VALIDATOR),
                    new ClientSecretBasicAuth(CLIENT_CONFIGURATION.getClientId(),
                            CLIENT_CONFIGURATION.getClientSecret()));
        }

        void respondWith(@Nullable String nextIdToken) {
            idToken = nextIdToken;
            refusal = null;
        }

        void refuseWith(RuntimeException nextRefusal) {
            refusal = nextRefusal;
        }

        void duringExchange(Runnable action) {
            duringExchange = action;
        }

        int attempts() {
            return attempts.get();
        }

        @Override
        public RotationResult refresh(ProviderMetadata metadata, String refreshToken) {
            attempts.incrementAndGet();
            Runnable action = duringExchange;
            duringExchange = null;
            if (action != null) {
                action.run();
            }
            RuntimeException scripted = refusal;
            if (scripted != null) {
                throw scripted;
            }
            AccessTokenContent accessToken = new AccessTokenContent(
                    Map.of(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS)), raw());
            return new RotationResult(accessToken, refreshToken, idToken, 0, false, null, ScopeDelta.UNDECLARED);
        }
    }

    /**
     * An ID-token bridge that validates nothing: it answers each raw ID token with the claims scripted for
     * it, counts its calls and runs an optional action at the start of a chosen call.
     */
    private static final class ScriptedIdTokenBridge extends IdTokenValidationBridge {

        private final Map<String, Map<String, ClaimValue>> claimsByToken = new HashMap<>();
        private final AtomicInteger calls = new AtomicInteger();
        private int actionAtCall;
        private @Nullable Runnable action;

        ScriptedIdTokenBridge() {
            super(UNUSED_VALIDATOR);
        }

        void answer(String rawIdToken, Map<String, ClaimValue> claims) {
            claimsByToken.put(rawIdToken, Map.copyOf(claims));
        }

        void onCall(int call, Runnable atCall) {
            actionAtCall = call;
            action = atCall;
        }

        int calls() {
            return calls.get();
        }

        @Override
        public IdTokenContent validateRefreshedIdToken(String idToken) {
            int call = calls.incrementAndGet();
            Runnable armed = action;
            if (armed != null && call == actionAtCall) {
                action = null;
                armed.run();
            }
            Map<String, ClaimValue> claims = claimsByToken.get(idToken);
            if (claims == null) {
                throw new IllegalStateException("no claims scripted for this ID token");
            }
            return new IdTokenContent(claims, idToken);
        }
    }
}
