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
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.HookClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.IdentityMapper;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.TokenBuilder;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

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
    private static final String ISS = "https://issuer.example.com";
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

    private static Map<String, ClaimValue> idTokenClaims() {
        Map<String, ClaimValue> claims = new HashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS));
        claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub1"));
        return claims;
    }

    /**
     * An ID token carrying {@code claims}, whose raw token is a real compact JWS over the JSON body those
     * claims are mapped from, so {@link SessionRefreshCoordinator#rebuild} reads the same JSON types from it.
     */
    private static IdTokenContent idToken(Map<String, ClaimValue> claims) {
        return new IdTokenContent(claims, jwt(jsonBodyOf(claims)));
    }

    /** An ID token as the validation pipeline builds it from {@code jsonBody}: its mapped claims and raw token. */
    private static IdTokenContent idTokenFromBody(String jsonBody) {
        return new IdTokenContent(pipelineClaims(jsonBody), jwt(jsonBody));
    }

    /**
     * A compact JWS over {@code jsonBody}. Its signature is a placeholder: {@code rebuild} decodes the body of
     * a token the engine has already validated and checks no signature.
     */
    private static String jwt(String jsonBody) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(jsonBody.getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString("signature".getBytes(StandardCharsets.UTF_8));
    }

    /** The JSON body mapped claims come from: a list claim as an array of strings, every other as a string. */
    private static String jsonBodyOf(Map<String, ClaimValue> claims) {
        StringJoiner members = new StringJoiner(",", "{", "}");
        claims.forEach((name, value) -> members.add(jsonString(name) + ":"
                + (value.getType() == ClaimValueType.STRING_LIST
                ? value.getAsList().stream().map(SessionRefreshCoordinatorTest::jsonString)
                .collect(Collectors.joining(",", "[", "]"))
                : jsonString(value.getOriginalString()))));
        return members.toString();
    }

    private static String jsonString(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** The JSON body of a token of the session's end-user, with {@code members} added. */
    private static String endUserBody(String members) {
        return "{\"iss\":\"" + ISS + "\",\"sub\":\"sub1\"," + members + "}";
    }

    /**
     * The claims the validation pipeline maps from a JSON token body, under the default claim mappers, so a
     * claim reaches {@link SessionRefreshCoordinator#rebuild} in the shape a validated ID token carries it.
     */
    private static Map<String, ClaimValue> pipelineClaims(String jsonBody) {
        return pipelineClaims(jsonBody, ParserConfig.builder().build());
    }

    /** The claims the validation pipeline maps from a JSON token body parsed under {@code parserConfig}. */
    private static Map<String, ClaimValue> pipelineClaims(String jsonBody, ParserConfig parserConfig) {
        return pipelineClaims(jsonBody, parserConfig, Map.of());
    }

    /**
     * The claims the validation pipeline maps from a JSON token body for an issuer that configures
     * {@code claimMappers}, by claim name, in place of the default mappers.
     */
    private static Map<String, ClaimValue> pipelineClaims(String jsonBody, Map<String, ClaimMapper> claimMappers) {
        return pipelineClaims(jsonBody, ParserConfig.builder().build(), claimMappers);
    }

    private static Map<String, ClaimValue> pipelineClaims(String jsonBody, ParserConfig parserConfig,
            Map<String, ClaimMapper> claimMappers) {
        MapRepresentation body;
        try {
            body = MapRepresentation.fromJson(parserConfig.getDslJson(), jsonBody);
        } catch (IOException e) {
            throw new AssertionError("the scripted token body is not JSON", e);
        }
        JwtHeader header = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
        DecodedJwt decodedJwt = new DecodedJwt(header, body, null, new String[]{"", "", ""}, raw());
        var issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISS)
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true);
        claimMappers.forEach(issuerConfig::claimMapper);
        return new TokenBuilder(issuerConfig.build(), new SecurityEventCounter()).mapClaims(decodedJwt);
    }

    @Nested
    @DisplayName("Claim rules of a refreshed ID token")
    class ClaimRules {

        @Test
        @DisplayName("Should take groups, sid, acr, amr and auth_time from a token of the session's end-user")
        void shouldTakeClaimsTheTokenCarries() {
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[\"a\",\"b\"]", List.of("a", "b")));
            claims.put("sid", ClaimValue.forPlainString("sid-new"));
            claims.put("acr", ClaimValue.forPlainString("acr-new"));
            claims.put("amr", pipelineClaims("{\"amr\":[\"otp\",\"hwk\"]}").get("amr"));
            claims.put("auth_time", ClaimValue.forDateTime("1784800000",
                    OffsetDateTime.ofInstant(Instant.ofEpochSecond(1_784_800_000L), ZoneOffset.UTC)));

            SessionRecord rebuilt = SessionRefreshCoordinator.rebuild(loginRecord("sub1"), idToken(claims));

            assertEquals(SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-new").acr("acr-new")
                            .amr(List.of("otp", "hwk")).authTime(Instant.ofEpochSecond(1_784_800_000L))
                            .groups(List.of("a", "b")).build(), rebuilt,
                    "every claim the token carries is taken; iss and sub are fixed for the session's life");
        }

        @Test
        @DisplayName("Should refuse a token that names another subject or issuer, or lacks sub or iss")
        void shouldRefuseTokenOfAnotherEndUser() {
            SessionRecord login = loginRecord("sub1");
            String otherSubject = "sub-" + Generators.letterStrings(5, 10).next();
            String otherIssuer = "https://" + Generators.letterStrings(5, 10).next() + ".example.com";
            Map<String, ClaimValue> anotherSubject = idTokenClaims();
            anotherSubject.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString(otherSubject));
            Map<String, ClaimValue> anotherIssuer = idTokenClaims();
            anotherIssuer.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(otherIssuer));
            Map<String, ClaimValue> noSubject = idTokenClaims();
            noSubject.remove(ClaimName.SUBJECT.getName());
            Map<String, ClaimValue> noIssuer = idTokenClaims();
            noIssuer.remove(ClaimName.ISSUER.getName());
            IdTokenContent anotherSubjectToken = idToken(anotherSubject);
            IdTokenContent anotherIssuerToken = idToken(anotherIssuer);
            IdTokenContent noSubjectToken = idToken(noSubject);
            IdTokenContent noIssuerToken = idToken(noIssuer);

            IllegalStateException subjectRefusal = assertThrows(IllegalStateException.class,
                    () -> SessionRefreshCoordinator.rebuild(login, anotherSubjectToken));
            IllegalStateException issuerRefusal = assertThrows(IllegalStateException.class,
                    () -> SessionRefreshCoordinator.rebuild(login, anotherIssuerToken));

            assertAll("a token of another end-user is refused, naming no claim value",
                    () -> assertFalse(subjectRefusal.getMessage().contains(otherSubject)),
                    () -> assertFalse(subjectRefusal.getMessage().contains(login.sub())),
                    () -> assertFalse(issuerRefusal.getMessage().contains(otherIssuer)),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, noSubjectToken)),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, noIssuerToken)));
        }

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
        @DisplayName("Should read a fractional or exponent auth_time and drop the fraction")
        void shouldReadFractionalAndExponentAuthTime() {
            Instant expected = Instant.ofEpochSecond(1_784_800_000L);

            assertAll("NumericDate forms of RFC 7519",
                    () -> assertEquals(expected, authTimeRebuiltFrom(ClaimValue.forPlainString("1784800000.5"))),
                    () -> assertEquals(expected, authTimeRebuiltFrom(ClaimValue.forPlainString("1.7848E9"))),
                    () -> assertEquals(expected, authTimeRebuiltFrom(ClaimValue.forPlainString("1784800000.999"))),
                    () -> assertEquals(expected, authTimeRebuiltFrom(
                            pipelineClaims("{\"auth_time\":1784800000.5}").get("auth_time")),
                            "the shape the validation pipeline maps a fractional auth_time to"));
        }

        @Test
        @DisplayName("Should drop the fraction of an auth_time before the epoch towards the earlier second")
        void shouldFloorNegativeFractions() {
            assertAll("the second the engine's StepUpResultVerifier verifies a step-up against",
                    () -> assertEquals(Instant.ofEpochSecond(-1),
                            authTimeRebuiltFrom(ClaimValue.forPlainString("-0.9"))),
                    () -> assertEquals(Instant.ofEpochSecond(-1),
                            authTimeRebuiltFrom(ClaimValue.forPlainString("-1.0"))),
                    () -> assertEquals(Instant.ofEpochSecond(-2),
                            authTimeRebuiltFrom(ClaimValue.forPlainString("-1.9"))),
                    () -> assertEquals(Instant.ofEpochSecond(-2),
                            authTimeRebuiltFrom(ClaimValue.forPlainString("-2"))));
        }

        @Test
        @DisplayName("Should read a zero auth_time as the epoch whatever its exponent")
        void shouldReadZeroWithAnyExponent() {
            assertAll("zero in exponent form",
                    () -> assertEquals(Instant.EPOCH, authTimeRebuiltFrom(ClaimValue.forPlainString("0E19"))),
                    () -> assertEquals(Instant.EPOCH, authTimeRebuiltFrom(ClaimValue.forPlainString("-0.0E25"))),
                    () -> assertEquals(Instant.EPOCH,
                            authTimeRebuiltFrom(ClaimValue.forPlainString("0E2147483647"))));
        }

        @Test
        @DisplayName("Should refuse an auth_time outside the range of an instant")
        void shouldRefuseOutOfRangeAuthTime() {
            SessionRecord login = loginRecord("sub1");
            Map<String, ClaimValue> hugeExponent = idTokenClaims();
            hugeExponent.put("auth_time", ClaimValue.forPlainString("1E999999999"));
            Map<String, ClaimValue> beyondLong = idTokenClaims();
            beyondLong.put("auth_time", ClaimValue.forPlainString("99999999999999999999"));
            Map<String, ClaimValue> beyondInstant = idTokenClaims();
            beyondInstant.put("auth_time", ClaimValue.forPlainString("1E18"));
            IdTokenContent hugeExponentToken = idToken(hugeExponent);
            IdTokenContent beyondLongToken = idToken(beyondLong);
            IdTokenContent beyondInstantToken = idToken(beyondInstant);

            assertAll("out-of-range auth_time",
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, hugeExponentToken)),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, beyondLongToken)),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, beyondInstantToken)));
        }

        @Test
        @Timeout(value = 10, unit = TimeUnit.SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
        @DisplayName("Should never expand an extreme auth_time exponent")
        void shouldNotExpandExtremeAuthTimeExponent() {
            SessionRecord login = loginRecord("sub1");
            Map<String, ClaimValue> nearMaxExponent = idTokenClaims();
            nearMaxExponent.put("auth_time", ClaimValue.forPlainString("1E2147483647"));
            IdTokenContent nearMaxExponentToken = idToken(nearMaxExponent);

            assertAll("extreme exponents",
                    () -> assertEquals(Instant.EPOCH,
                            authTimeRebuiltFrom(ClaimValue.forPlainString("1E-100000000")),
                            "a value with no integer digit truncates to 0"),
                    () -> assertEquals(Instant.EPOCH.minusSeconds(1),
                            authTimeRebuiltFrom(ClaimValue.forPlainString("-5E-2147483647")),
                            "a negative one lies in the second before, also at the most negative exponent"),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, nearMaxExponentToken),
                            "an exponent whose integer digits overflow an int is out of range"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {
                "\"sid\":[\"abc-secret\"]",
                "\"sid\":{\"value\":\"abc-secret\"}",
                "\"sid\":12345",
                "\"acr\":[\"abc-secret\"]",
                "\"acr\":true"})
        @DisplayName("Should refuse a sid or acr that is not a JSON string, naming no claim value")
        void shouldRefuseNonStringSidAndAcr(String member) {
            SessionRecord login = loginRecord("sub1");
            IdTokenContent token = idTokenFromBody(endUserBody(member));

            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    () -> SessionRefreshCoordinator.rebuild(login, token));

            assertAll("refused without a claim value",
                    () -> assertFalse(refusal.getMessage().contains("abc-secret")),
                    () -> assertFalse(refusal.getMessage().contains("12345")),
                    () -> assertNull(refusal.getCause(), "no rejection that may quote the body is attached"));
        }

        @Test
        @DisplayName("Should read the claims of an encrypted ID token as the pipeline mapped them")
        void shouldReadClaimsOfEncryptedToken() {
            String jsonBody = endUserBody("\"sid\":\"sid-refreshed\",\"acr\":\"acr-refreshed\",\"amr\":\"otp\"");
            IdTokenContent encrypted = new IdTokenContent(pipelineClaims(jsonBody),
                    "header.key.initVector.cipherText.authTag");

            SessionRecord rebuilt = SessionRefreshCoordinator.rebuild(loginRecord("sub1"), encrypted);

            assertAll("an encrypted token is not refused for a type it does not show",
                    () -> assertEquals("sid-refreshed", rebuilt.sid()),
                    () -> assertEquals("acr-refreshed", rebuilt.acr()),
                    () -> assertEquals(List.of("otp"), rebuilt.amr()));
        }

        @Test
        @DisplayName("Should refuse an amr that is neither a JSON string nor an array of strings")
        void shouldRefuseNonConformingAmr() {
            SessionRecord login = loginRecord("sub1");
            List<IdTokenContent> tokens = List.of(
                    idTokenFromBody(endUserBody("\"amr\":[\"pwd\",\"otp\",null]")),
                    idTokenFromBody(endUserBody("\"amr\":[\"pwd\",5]")),
                    idTokenFromBody(endUserBody("\"amr\":{\"method\":\"otp\"}")),
                    idTokenFromBody(endUserBody("\"amr\":5")));

            for (IdTokenContent token : tokens) {
                IllegalStateException refusal = assertThrows(IllegalStateException.class,
                        () -> SessionRefreshCoordinator.rebuild(login, token));
                assertFalse(refusal.getMessage().contains("otp"), "no claim value in the message");
            }
        }

        @Test
        @DisplayName("Should read a JSON string sid, acr and amr, an amr array and a mapped amr list; keep a null amr")
        void shouldReadConformingClaimsOfRealTokens() {
            SessionRecord login = loginRecord("sub1");
            String mappedBody = endUserBody("\"amr\":\"pwd otp\"");
            Map<String, ClaimValue> mappedClaims = new HashMap<>(pipelineClaims(mappedBody));
            mappedClaims.put("amr", ClaimValue.forList("pwd otp", List.of("pwd", "otp")));

            SessionRecord scalar = SessionRefreshCoordinator.rebuild(login,
                    idTokenFromBody(endUserBody("\"sid\":\"sid-new\",\"acr\":\"acr-new\",\"amr\":\"otp\"")));
            SessionRecord array = SessionRefreshCoordinator.rebuild(login,
                    idTokenFromBody(endUserBody("\"amr\":[\"pwd\",\"otp\"]")));
            SessionRecord mapped = SessionRefreshCoordinator.rebuild(login,
                    new IdTokenContent(mappedClaims, jwt(mappedBody)));
            SessionRecord nullAmr = SessionRefreshCoordinator.rebuild(login,
                    idTokenFromBody(endUserBody("\"amr\":null")));

            assertAll("conforming claims",
                    () -> assertEquals("sid-new", scalar.sid()),
                    () -> assertEquals("acr-new", scalar.acr()),
                    () -> assertEquals(List.of("otp"), scalar.amr(), "a JSON string amr is a one-element list"),
                    () -> assertEquals(List.of("pwd", "otp"), array.amr(), "an array of strings is taken"),
                    () -> assertEquals(List.of("pwd", "otp"), mapped.amr(),
                            "a list a configured mapper produced is taken"),
                    () -> assertEquals(login.amr(), nullAmr.amr(), "a JSON null amr is absent, so kept"));
        }

        @Test
        @DisplayName("Should read an amr array a configured mapper mapped to a string from the body, and refuse a non-string element")
        void shouldReadAmrArrayMappedToString() {
            SessionRecord login = loginRecord("sub1");
            Map<String, ClaimMapper> identityAmr = Map.of("amr", new IdentityMapper());
            String arrayBody = endUserBody("\"amr\":[\"pwd\",\"otp\"]");
            Map<String, ClaimValue> mappedArray = pipelineClaims(arrayBody, identityAmr);
            String emptyArrayBody = endUserBody("\"amr\":[]");
            String mixedBody = endUserBody("\"amr\":[\"pwd\",5]");
            IdTokenContent mixed = new IdTokenContent(pipelineClaims(mixedBody, identityAmr), jwt(mixedBody));

            SessionRecord array = SessionRefreshCoordinator.rebuild(login,
                    new IdTokenContent(mappedArray, jwt(arrayBody)));
            SessionRecord emptyArray = SessionRefreshCoordinator.rebuild(login,
                    new IdTokenContent(pipelineClaims(emptyArrayBody, identityAmr), jwt(emptyArrayBody)));

            assertAll("an amr array mapped to a string",
                    () -> assertEquals(ClaimValueType.STRING, mappedArray.get("amr").getType(),
                            "precondition: the configured mapper yields a string"),
                    () -> assertEquals(List.of("pwd", "otp"), array.amr(), "the list is read from the body"),
                    () -> assertEquals(List.of(), emptyArray.amr(), "an empty array is an empty list"),
                    () -> assertThrows(IllegalStateException.class,
                            () -> SessionRefreshCoordinator.rebuild(login, mixed),
                            "an array with a non-string element is still refused"));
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

        private Instant authTimeRebuiltFrom(ClaimValue authTime) {
            Map<String, ClaimValue> claims = idTokenClaims();
            claims.put("auth_time", authTime);
            return SessionRefreshCoordinator.rebuild(loginRecord("sub1"), idToken(claims)).authTime();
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
                    + groups.stream().map(SessionRefreshCoordinatorTest::jsonString)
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
                    () -> assertTrue(failure.getMessage()
                                    .contains(SecurityEventCounter.EventType.FAILED_TO_DECODE_JWT.name()),
                            "the message names the rejection's event type"),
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
                    new StoredToken(raw(), raw(), null, null, null, null)).orElseThrow()));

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
                    new StoredToken(raw(), raw(), null, null, null, null)).orElseThrow();
            refreshFlow.respondWith(null);

            SessionRefreshOutcome ofTheNewGrant = coordinator.refreshIfDue(reissued);

            assertAll("a refusal holds back the grant that was refused",
                    () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, ofTheRefusedGrant),
                    () -> assertEquals(SessionRefreshOutcome.REFRESHED, ofTheNewGrant,
                            "the grant of the re-issue was never refused"),
                    () -> assertEquals(2, refreshFlow.exchanges()),
                    () -> assertEquals(0, coordinator.backOffEntries()));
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
