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

import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.IdentityMapper;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static de.cuioss.sheriff.token.session.IdTokenFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins {@link RefreshedClaims}: which claims of a refreshed ID token ({@code SESSION-5}) replace those of the
 * session's record and which are kept, that a token of another end-user is refused, and that a claim whose JSON
 * type is not the one the record needs is refused and never guessed at.
 */
@EnableGeneratorController
@DisplayName("RefreshedClaims")
class RefreshedClaimsTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");

    private static SessionRecord loginRecord(String sub) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid("sid-login").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-login")).build();
    }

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

        SessionRecord rebuilt = RefreshedClaims.rebuild(loginRecord("sub1"), idToken(claims));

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
                () -> RefreshedClaims.rebuild(login, anotherSubjectToken));
        IllegalStateException issuerRefusal = assertThrows(IllegalStateException.class,
                () -> RefreshedClaims.rebuild(login, anotherIssuerToken));

        assertAll("a token of another end-user is refused, naming no claim value",
                () -> assertFalse(subjectRefusal.getMessage().contains(otherSubject)),
                () -> assertFalse(subjectRefusal.getMessage().contains(login.sub())),
                () -> assertFalse(issuerRefusal.getMessage().contains(otherIssuer)),
                () -> assertThrows(IllegalStateException.class,
                        () -> RefreshedClaims.rebuild(login, noSubjectToken)),
                () -> assertThrows(IllegalStateException.class,
                        () -> RefreshedClaims.rebuild(login, noIssuerToken)));
    }

    @Test
    @DisplayName("Should empty the groups and keep sid, acr, amr and auth_time when the token omits them")
    void shouldKeepClaimsTheTokenOmits() {
        SessionRecord login = loginRecord("sub1");

        SessionRecord rebuilt = RefreshedClaims.rebuild(login, idToken(idTokenClaims()));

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

        SessionRecord rebuilt = RefreshedClaims.rebuild(loginRecord("sub1"), idToken(claims));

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
                        () -> RefreshedClaims.rebuild(login, hugeExponentToken)),
                () -> assertThrows(IllegalStateException.class,
                        () -> RefreshedClaims.rebuild(login, beyondLongToken)),
                () -> assertThrows(IllegalStateException.class,
                        () -> RefreshedClaims.rebuild(login, beyondInstantToken)));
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
                        () -> RefreshedClaims.rebuild(login, nearMaxExponentToken),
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
                () -> RefreshedClaims.rebuild(login, token));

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

        SessionRecord rebuilt = RefreshedClaims.rebuild(loginRecord("sub1"), encrypted);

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
                    () -> RefreshedClaims.rebuild(login, token));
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

        SessionRecord scalar = RefreshedClaims.rebuild(login,
                idTokenFromBody(endUserBody("\"sid\":\"sid-new\",\"acr\":\"acr-new\",\"amr\":\"otp\"")));
        SessionRecord array = RefreshedClaims.rebuild(login,
                idTokenFromBody(endUserBody("\"amr\":[\"pwd\",\"otp\"]")));
        SessionRecord mapped = RefreshedClaims.rebuild(login,
                new IdTokenContent(mappedClaims, jwt(mappedBody)));
        SessionRecord nullAmr = RefreshedClaims.rebuild(login,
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

        SessionRecord array = RefreshedClaims.rebuild(login,
                new IdTokenContent(mappedArray, jwt(arrayBody)));
        SessionRecord emptyArray = RefreshedClaims.rebuild(login,
                new IdTokenContent(pipelineClaims(emptyArrayBody, identityAmr), jwt(emptyArrayBody)));

        assertAll("an amr array mapped to a string",
                () -> assertEquals(ClaimValueType.STRING, mappedArray.get("amr").getType(),
                        "precondition: the configured mapper yields a string"),
                () -> assertEquals(List.of("pwd", "otp"), array.amr(), "the list is read from the body"),
                () -> assertEquals(List.of(), emptyArray.amr(), "an empty array is an empty list"),
                () -> assertThrows(IllegalStateException.class,
                        () -> RefreshedClaims.rebuild(login, mixed),
                        "an array with a non-string element is still refused"));
    }

    private Instant authTimeRebuiltFrom(ClaimValue authTime) {
        Map<String, ClaimValue> claims = idTokenClaims();
        claims.put("auth_time", authTime);
        return RefreshedClaims.rebuild(loginRecord("sub1"), idToken(claims)).authTime();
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
                        () -> RefreshedClaims.rebuild(login, emptySidToken)),
                () -> assertThrows(IllegalStateException.class,
                        () -> RefreshedClaims.rebuild(login, textAuthTimeToken)));
    }
}
