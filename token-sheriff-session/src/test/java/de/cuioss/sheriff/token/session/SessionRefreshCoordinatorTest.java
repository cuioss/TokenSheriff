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
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.HookClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.IdentityMapper;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static de.cuioss.sheriff.token.session.IdTokenFixture.*;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.CLIENT_CONFIGURATION;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link SessionRefreshCoordinator} ({@code SESSION-5}), driven through a {@link RefreshFlow} subclass
 * over a real {@link TokenLifecycleManager} and {@code InMemoryTokenStore}: the claim rules of a refreshed ID
 * token ({@code groups} replaced or emptied; {@code sid}, {@code acr}, {@code amr}, {@code auth_time} taken
 * or kept; no ID token in the record); the outcomes {@code NOT_DUE}, {@code NOT_REFRESHABLE} (a DPoP bundle
 * among them, with no exchange made, and a live session whose token-store entry was dropped in flight),
 * {@code BACKING_OFF} and {@code GONE}; the back-off window and its
 * {@value SessionRefreshCoordinator#MAX_BACK_OFF_ENTRIES}-entry bound; the handle kept, only {@code sid} and
 * {@code groups} applied to a record another write replaced, and nothing written for an unchanged record; and a
 * session ended with cause {@link SessionEndCause#REFRESH}, once, when the refused
 * refresh removed its tokens, when the claims of the refreshed ID token cannot be read, when the body of that
 * signed token cannot be decoded and when that token names another subject than the session; the refusal of a
 * token that names another issuer, or lacks {@code iss} or {@code sub}, pinned on {@code rebuild}; a session
 * kept whose {@code amr} array a configured mapper mapped to a string; and a token beyond every default parser
 * limit read, not refused.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("SessionRefreshCoordinator")
class SessionRefreshCoordinatorTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final String ENDED_BY_REFRESH = "TokenSheriffSession-3";

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final ClientAuthentication clientAuthentication = SessionRefreshDispositionTest.clientAuthentication();
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final ScriptedIdTokenBridge idTokenBridge = new ScriptedIdTokenBridge();
    private final ServerSessionBinding binding = binding(100);
    private final SessionRefreshCoordinator coordinator = coordinator(binding);

    private ServerSessionBinding binding(int maxSessions) {
        return new ServerSessionBinding(SessionConfiguration.builder().maxSessions(maxSessions).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock, List.<SessionEndedListener>of(events::add));
    }

    private SessionRefreshCoordinator coordinator(ServerSessionBinding sessionBinding) {
        return coordinator(sessionBinding, ISS);
    }

    private SessionRefreshCoordinator coordinator(ServerSessionBinding sessionBinding, @Nullable String issuer) {
        ProviderMetadata metadata = new ProviderMetadata();
        metadata.issuer = issuer;
        return new SessionRefreshCoordinator(sessionBinding, metadata, refreshFlow,
                new SessionRefreshDispositionTest.RecordingRevocationClient(), idTokenBridge, clientAuthentication);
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

    @Nested
    @DisplayName("Claim rules of a refreshed ID token")
    class ClaimRules {

        @Test
        @DisplayName("Should end the session with cause REFRESH and write nothing for a token of another subject")
        void shouldEndSessionOnTokenOfAnotherSubject() {
            SessionHandle handle = sessionHolding(null);
            SessionRecord before = binding.resolve(handle).orElseThrow().sessionRecord();
            String newIdToken = raw();
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub2"));
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"admin\"]", List.of("admin")));
            idTokenBridge.answer(newIdToken, claims);
            refreshFlow.respondWith(newIdToken);
            SessionHandle observer = binding.bind(loginRecord("sub-observer"));

            assertThrows(IllegalStateException.class, () -> coordinator.refreshIfDue(handle),
                    "the refusal of the token reaches the caller");

            assertAll("ended by refresh, no claim of the other subject taken",
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                    () -> assertEquals(before, events.getFirst().sessionRecord(),
                            "the ended session still held its own record"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle resolves nothing"),
                    () -> assertTrue(binding.resolve(observer).isPresent(), "no other session ended"),
                    () -> assertEquals(0, tokenStore.heldCount(), "its tokens are cleared"),
                    () -> assertEquals(0, coordinator.backOffEntries(), "no back-off is kept"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should keep the session and take the amr when a configured mapper mapped its array to a string")
        void shouldKeepSessionForAmrArrayMappedToString() {
            SessionHandle handle = sessionHolding(null);
            String body = endUserBody("\"amr\":[\"pwd\",\"otp\"]");
            String newIdToken = jwt(body);
            idTokenBridge.answer(newIdToken, pipelineClaims(body, Map.of("amr", new IdentityMapper())));
            refreshFlow.respondWith(newIdToken);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("the session is refreshed, not ended",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals(List.of("pwd", "otp"),
                            binding.resolve(handle).orElseThrow().sessionRecord().amr(), "amr taken"),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should end the session with cause REFRESH and write nothing for a non-string sid")
        void shouldEndSessionOnNonStringSid() {
            SessionHandle handle = sessionHolding(null);
            String body = endUserBody("\"sid\":[\"sid-other\"]");
            String newIdToken = jwt(body);
            idTokenBridge.answer(newIdToken, pipelineClaims(body));
            refreshFlow.respondWith(newIdToken);

            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    () -> coordinator.refreshIfDue(handle), "the refusal of the claim reaches the caller");

            assertAll("ended by refresh",
                    () -> assertFalse(refusal.getMessage().contains("sid-other"), "no claim value in the message"),
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                    () -> assertEquals("sid-login", events.getFirst().sessionRecord().sid(),
                            "the held sid was not overwritten"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle resolves nothing"),
                    () -> assertEquals(0, tokenStore.heldCount(), "its tokens are cleared"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }

        @Test
        @DisplayName("Should write the rebuilt record, keep the handle and hold no ID token")
        void shouldWriteRebuiltRecordUnderSameHandle() {
            SessionHandle handle = sessionHolding(raw());
            long generationBefore = binding.resolve(handle).orElseThrow().handleGeneration();
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"a\"]", List.of("a")));
            claims.put("sid", ClaimValue.forPlainString("sid-new"));
            // A real token: the JSON type of sid is read from its body
            String newIdToken = jwt(jsonBodyOf(claims));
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
                            "the handle is kept: the record was replaced in place, not re-issued"),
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
            // A write would hold the rebuilt record, an equal but distinct instance
            assertSame(before, binding.resolve(handle).orElseThrow().sessionRecord(),
                    "the held record instance is still the one bound, so nothing was written");
        }

        @Test
        @DisplayName("Should report REFRESHED and apply only sid and groups to a record another write replaced")
        void shouldApplySidAndGroupsToConcurrentWrite() {
            SessionHandle handle = sessionHolding(null);
            SessionRecord concurrent = SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-concurrent")
                    .acr("acr-concurrent").amr(List.of("otp")).groups(List.of("g-concurrent")).build();
            String newIdToken = raw();
            idTokenBridge.answer(newIdToken, idTokenClaims());
            refreshFlow.respondWith(newIdToken);
            refreshFlow.duringExchange(() -> assertEquals(PersistOutcome.WRITTEN,
                    binding.persist(binding.resolve(handle).orElseThrow(), concurrent)));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            SessionRecord after = binding.resolve(handle).orElseThrow().sessionRecord();
            assertAll("superseded write",
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals(List.of(), after.groups(),
                            "the held ID token's groups, none, replace those written meanwhile"),
                    () -> assertEquals("sid-concurrent", after.sid(),
                            "a token without sid keeps the sid written meanwhile"),
                    () -> assertEquals("acr-concurrent", after.acr(), "acr written meanwhile is kept"),
                    () -> assertEquals(List.of("otp"), after.amr(), "amr written meanwhile is kept"));
        }

        @Test
        @DisplayName("Should report GONE when the session ends before the rebuilt record is written")
        void shouldReportGoneWhenSessionEndsBeforeWrite() {
            SessionHandle handle = sessionHolding(null);
            String newIdToken = raw();
            idTokenBridge.answer(newIdToken, idTokenClaims());
            idTokenBridge.onCall(2, () -> binding.end(handle));
            refreshFlow.respondWith(newIdToken);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("ended before the write",
                    () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the write brought nothing back"),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes()));
        }

        @Test
        @DisplayName("Should end the session once with cause REFRESH and rethrow when the claims cannot be read")
        void shouldEndSessionOnUnreadableClaims() {
            SessionHandle handle = sessionHolding(null);
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put("sid", ClaimValue.forPlainString(""));
            // A real token whose body holds the empty sid as a JSON string, so the body decodes and the
            // session ends on the empty claim itself
            String newIdToken = jwt(jsonBodyOf(claims));
            idTokenBridge.answer(newIdToken, claims);
            refreshFlow.respondWith(newIdToken);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> coordinator.refreshIfDue(handle), "the failure to read the claims reaches the caller");

            assertAll("ended by refresh",
                    () -> assertTrue(failure.getMessage().contains("empty 'sid'"),
                            "the session ended on the empty sid, not on an undecodable body"),
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle resolves nothing"),
                    () -> assertEquals(0, tokenStore.heldCount(), "its tokens are cleared"),
                    () -> assertEquals(0, coordinator.backOffEntries(), "no back-off is kept"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO, ENDED_BY_REFRESH);
        }
    }

    @Nested
    @DisplayName("Decoding the body of a refreshed signed ID token")
    class BodyDecoding {

        @Test
        @DisplayName("Should read the claims of a token the engine accepted beyond every default parser limit")
        void shouldReadTokenBeyondDefaultParserLimits() {
            SessionHandle handle = sessionHolding(null);
            List<String> groups = IntStream.range(0, ParserConfig.DEFAULT_MAX_ARRAY_SIZE + 500)
                    .mapToObj(index -> "group-" + index).toList();
            int depth = ParserConfig.DEFAULT_MAX_NESTING_DEPTH + 1;
            String body = endUserBody("\"sid\":\"sid-large\",\"groups\":"
                    + groups.stream().map(IdTokenFixture::jsonString)
                    .collect(Collectors.joining(",", "[", "]"))
                    + ",\"note\":" + jsonString("x".repeat(ParserConfig.DEFAULT_MAX_STRING_LENGTH + 1))
                    + ",\"nested\":" + "{\"n\":".repeat(depth) + "0" + "}".repeat(depth));
            String newIdToken = jwt(body);
            // The engine validated it under limits the application configured larger than the defaults
            ParserConfig configured = ParserConfig.builder().maxStringLength(newIdToken.length()).build();
            idTokenBridge.answer(newIdToken, pipelineClaims(body, configured));
            refreshFlow.respondWith(newIdToken);

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("the token's claims are taken, the session kept",
                    () -> assertTrue(newIdToken.length() > ParserConfig.DEFAULT_MAX_TOKEN_SIZE,
                            "precondition: the token is beyond the default token size"),
                    () -> assertTrue(body.getBytes(StandardCharsets.UTF_8).length
                            > ParserConfig.DEFAULT_MAX_PAYLOAD_SIZE, "precondition: the body is beyond the default"),
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, outcome),
                    () -> assertEquals("sid-large", binding.resolve(handle).orElseThrow().sessionRecord().sid()),
                    () -> assertEquals(groups, binding.resolve(handle).orElseThrow().sessionRecord().groups()),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
        }

        @Test
        @DisplayName("Should end the session with cause REFRESH when the body of a signed token cannot be decoded")
        void shouldEndSessionOnUndecodableBody() {
            SessionHandle handle = sessionHolding(null);
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put("sid", ClaimValue.forPlainString("sid-new"));
            // A signed token whose body is truncated JSON
            String newIdToken = jwt("{\"iss\":\"" + ISS + "\",\"sid\":\"abc-secret\"");
            idTokenBridge.answer(newIdToken, claims);
            refreshFlow.respondWith(newIdToken);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> coordinator.refreshIfDue(handle), "the decode failure reaches the caller");

            assertAll("ended by refresh, the claims not taken",
                    () -> assertEquals("refreshed ID token body cannot be read", failure.getMessage()),
                    () -> assertFalse(failure.getMessage().contains("abc-secret"), "no body in the message"),
                    () -> assertNull(failure.getCause(), "the rejection, which may quote the body, is not attached"),
                    () -> assertEquals(List.of(SessionEndCause.REFRESH), causes(), "exactly one event"),
                    () -> assertEquals("sid-login", events.getFirst().sessionRecord().sid(),
                            "the held sid was not overwritten"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle resolves nothing"));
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
            assertEquals(0, refreshFlow.exchanges(), "no exchange was made");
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
                            "a sender-constrained bundle is not refreshed"),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE,
                            coordinator.refreshIfDue(noRefreshToken)),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE,
                            coordinator.refreshIfDue(blankRefreshToken)),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, coordinator.refreshIfDue(noTokens)),
                    () -> assertEquals(0, refreshFlow.exchanges(), "no exchange was made"));
        }

        @Test
        @DisplayName("Should send nothing for a session another issuer's provider issued, or when none is named")
        void shouldNotSendRefreshTokenToAnotherProvider() {
            SessionHandle handle = sessionHolding(null);

            assertAll("only the issuing provider gets the refresh token",
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE,
                            coordinator(binding, "https://other.example.com").refreshIfDue(handle)),
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE,
                            coordinator(binding, null).refreshIfDue(handle)),
                    () -> assertEquals(0, refreshFlow.exchanges(), "no exchange was made"),
                    () -> assertTrue(binding.resolve(handle).isPresent(), "the session is kept"),
                    () -> assertEquals(List.of(), causes(), "no session ended"));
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
        @DisplayName("Should report NOT_REFRESHABLE, not GONE, when the token store drops a live session's entry in flight")
        void shouldReportNotRefreshableWhenEntryDroppedInFlight() {
            SessionHandle handle = sessionHolding(null);
            String sessionId = binding.internalSessionIdOf(binding.resolve(handle).orElseThrow()).orElseThrow();
            refreshFlow.respondWith(null);
            refreshFlow.duringExchange(() -> tokenStore.remove(sessionId));

            SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

            assertAll("the session is live, so it is not gone",
                    () -> assertEquals(SessionRefreshOutcome.NOT_REFRESHABLE, outcome),
                    () -> assertTrue(binding.resolve(handle).isPresent(), "the handle still resolves"),
                    () -> assertEquals(List.of(), causes(), "no session ended"),
                    () -> assertEquals(0, coordinator.backOffEntries(), "no back-off is kept"));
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
                    () -> assertEquals(2, refreshFlow.exchanges(), "nothing was sent while backing off"),
                    () -> assertEquals(0, coordinator.backOffEntries(), "a successful refresh drops the entry"),
                    () -> assertTrue(binding.resolve(handle).isPresent(), "the session was kept"),
                    () -> assertEquals(List.of(), causes()));
        }

        @Test
        @DisplayName("Should start no refresh for a request whose handle a re-issue retired after it was resolved")
        void shouldNotRefreshUnderARetiredHandle() {
            HookClock hookClock = new HookClock(T0);
            ServerSessionBinding hooked = new ServerSessionBinding(SessionConfiguration.defaults(),
                    new TokenLifecycleManager(tokenStore, new RefreshScheduler()), hookClock);
            SessionRefreshCoordinator overHooked = coordinator(hooked);
            SessionHandle handle = hooked.bind(loginRecord("sub1"));
            assertTrue(hooked.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
            ResolvedSession basis = hooked.resolve(handle).orElseThrow();
            List<SessionHandle> reissued = new ArrayList<>();
            // refreshIfDue reads the clock when it resolves the handle (1) and again for its token read under
            // the session lock (2); the step-up lands between the two.
            hookClock.armAt(2, () -> reissued.add(hooked.reissue(basis, loginRecord("sub1"),
                    new StoredToken(raw(), raw(), null, null, null, null)).orElseThrow().handle()));

            SessionRefreshOutcome underTheRetiredHandle = overHooked.refreshIfDue(handle);

            assertAll("the grant of the step-up is refreshed for the re-issued handle only",
                    () -> assertTrue(hookClock.fired(), "precondition: the re-issue ran after the handle resolved"),
                    () -> assertEquals(SessionRefreshOutcome.HANDLE_RETIRED, underTheRetiredHandle,
                            "the session lives under the re-issued handle, so it is not gone"),
                    () -> assertEquals(0, refreshFlow.exchanges(), "no token request was sent"),
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED,
                            overHooked.refreshIfDue(reissued.getFirst())));
        }

        @Test
        @DisplayName("Should not hold back the grant a re-issue installed for a refusal of the grant it replaced")
        void shouldNotCarryTheBackOffOverToAReplacedGrant() {
            SessionHandle handle = sessionHolding(null);
            refreshFlow.refuseWith(new TransportException("token endpoint unreachable"));
            assertThrows(TransportException.class, () -> coordinator.refreshIfDue(handle));
            SessionRefreshOutcome ofTheRefusedGrant = coordinator.refreshIfDue(handle);
            SessionHandle reissued = binding.reissue(binding.resolve(handle).orElseThrow(), loginRecord("sub1"),
                    new StoredToken(raw(), raw(), null, null, null, null)).orElseThrow().handle();
            refreshFlow.respondWith(null);

            SessionRefreshOutcome ofTheNewGrant = coordinator.refreshIfDue(reissued);

            assertAll("a refusal holds back the grant that was refused",
                    () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, ofTheRefusedGrant),
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, ofTheNewGrant,
                            "the grant of the re-issue was never refused"),
                    () -> assertEquals(2, refreshFlow.exchanges()));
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
        @DisplayName("Should back off and rethrow the refusal, carrying the failed read, when the token store cannot be read")
        void shouldKeepRefusalWhenTokenStoreCannotBeRead() {
            UnreadableTokenStore store = new UnreadableTokenStore();
            ServerSessionBinding unreadable = new ServerSessionBinding(SessionConfiguration.defaults(),
                    new TokenLifecycleManager(store, new RefreshScheduler()), clock,
                    List.<SessionEndedListener>of(events::add));
            SessionRefreshCoordinator observing = coordinator(unreadable);
            SessionHandle handle = unreadable.bind(loginRecord("sub1"));
            assertTrue(unreadable.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
            TransportException refusal = new TransportException("token endpoint unreachable");
            IllegalStateException storeFailure = new IllegalStateException("token store unreachable");
            refreshFlow.duringExchange(() -> store.failReadsWith(storeFailure));
            refreshFlow.refuseWith(refusal);

            TransportException thrown = assertThrows(TransportException.class,
                    () -> observing.refreshIfDue(handle));
            store.failReadsWith(null);
            SessionRefreshOutcome next = observing.refreshIfDue(handle);

            assertAll("refusal kept, back-off recorded",
                    () -> assertSame(refusal, thrown, "the refusal, not the store's failure, reaches the caller"),
                    () -> assertArrayEquals(new Throwable[]{storeFailure}, thrown.getSuppressed(),
                            "the failed read is attached to the refusal"),
                    () -> assertEquals(1, observing.backOffEntries(), "the back-off was recorded"),
                    () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, next),
                    () -> assertEquals(1, refreshFlow.exchanges(), "no second token request was sent"),
                    () -> assertEquals(List.of(), causes(), "the session was kept"),
                    () -> assertTrue(unreadable.resolve(handle).isPresent()));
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
            for (int index = 0;index < bound;index++) {
                SessionHandle handle = wide.bind(loginRecord("sub-" + index));
                assertTrue(wide.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
                assertThrows(TransportException.class, () -> bounded.refreshIfDue(handle));
            }
            int entriesAtBound = bounded.backOffEntries();
            SessionHandle overflow = wide.bind(loginRecord("sub-overflow"));
            assertTrue(wide.storeTokens(overflow, new StoredToken(raw(), raw(), null, null, null, null)));

            assertThrows(TransportException.class, () -> bounded.refreshIfDue(overflow));
            int entriesAfterOverflow = bounded.backOffEntries();
            int attemptsBefore = refreshFlow.exchanges();
            assertThrows(TransportException.class, () -> bounded.refreshIfDue(overflow),
                    "an unrecorded refusal does not back off, so the next call refreshes again");
            int attemptsAfterRetry = refreshFlow.exchanges();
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

    /** A token store whose reads fail with a chosen exception while one is set. */
    private static final class UnreadableTokenStore extends InMemoryTokenStore {

        private final AtomicReference<@Nullable RuntimeException> readFailure = new AtomicReference<>();

        void failReadsWith(@Nullable RuntimeException failure) {
            readFailure.set(failure);
        }

        @Override
        public Optional<StoredToken> retrieve(String sessionId) {
            RuntimeException failure = readFailure.get();
            if (failure != null) {
                throw failure;
            }
            return super.retrieve(sessionId);
        }
    }
}
