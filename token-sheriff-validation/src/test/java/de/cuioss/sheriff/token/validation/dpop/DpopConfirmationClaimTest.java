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
package de.cuioss.sheriff.token.validation.dpop;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages.WARN;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DpopProofValidator} tests of the {@code cnf} claim of the access token: a {@code jkt} that names no
 * key is refused, and a confirmation method nobody checks is reported.
 */
@EnableTestLogger
@DisplayName("The confirmation claim of an access token")
class DpopConfirmationClaimTest extends DpopProofValidatorSupport {

    private static final String ACCESS_TOKEN = "some.access.token";
    private static final String REQUEST_URI = "https://resource.example.org/protectedresource";

    static Stream<Arguments> unusableThumbprints() {
        return Stream.of(Arguments.of("number", 5), Arguments.of("boolean", true),
                Arguments.of("array", List.of("thumbprint")), Arguments.of("object", Map.of("a", "b")),
                Arguments.of("null", null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableThumbprints")
    @DisplayName("Should refuse a cnf.jkt that is no string, also for a Bearer token without a proof")
    void shouldRefuseUnusableThumbprint(String kind, Object thumbprint) {
        Map<String, Object> confirmation = new HashMap<>();
        confirmation.put("jkt", thumbprint);
        var accessToken = accessTokenWithCnf(confirmation);
        var request = AccessTokenRequest.of(ACCESS_TOKEN,
                Map.of("authorization", List.of("Bearer " + ACCESS_TOKEN)));

        var refusal = assertThrows(TokenValidationException.class,
                () -> validator.validate(request, accessToken, ACCESS_TOKEN));

        assertAll(kind,
                () -> assertEquals(EventType.DPOP_CNF_MISSING, refusal.getEventType()),
                () -> assertTrue(refusal.getMessage().contains("cnf.jkt"), refusal.getMessage()),
                () -> assertEquals(1, securityEventCounter.getCount(EventType.DPOP_CNF_MISSING)));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                WARN.DPOP_CNF_JKT_INVALID.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should accept a token bound to a certificate only, and report that nobody checks it")
    void shouldReportCertificateBinding() {
        var accessToken = accessTokenWithCnf(Map.of("x5t#S256", "certificate-thumbprint"));
        var request = AccessTokenRequest.of(ACCESS_TOKEN);

        assertDoesNotThrow(() -> validator.validate(request, accessToken, ACCESS_TOKEN));

        assertSingleReport("x5t#S256");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "certificate-thumbprint");
    }

    @Test
    @DisplayName("Should report a second method beside jkt and still check the proof")
    void shouldReportMethodBesideThumbprint() {
        var jwkMap = rsaPublicKeyToJwkMap((RSAPublicKey) FIXTURE_KEY_PAIR.getPublic());
        var accessToken = accessTokenWithCnf(Map.of("jkt", JwkThumbprintUtil.computeThumbprint(jwkMap),
                "x5t#S256", "certificate-thumbprint"));
        String proof = buildDpopProofWithHtuHtm(FIXTURE_KEY_PAIR, jwkMap, "RS256", ACCESS_TOKEN, "GET", REQUEST_URI);
        var bound = new AccessTokenRequest(ACCESS_TOKEN, Map.of("dpop", List.of(proof)), REQUEST_URI, "GET");
        var withoutProof = AccessTokenRequest.of(ACCESS_TOKEN);

        assertDoesNotThrow(() -> validator.validate(bound, accessToken, ACCESS_TOKEN));
        assertSingleReport("x5t#S256");

        var refusal = assertThrows(TokenValidationException.class,
                () -> validator.validate(withoutProof, accessToken, ACCESS_TOKEN));
        assertEquals(EventType.DPOP_PROOF_MISSING, refusal.getEventType());
    }

    @Test
    @DisplayName("Should neutralise the name of a method before it is logged")
    void shouldSanitiseMethodName() {
        var accessToken = accessTokenWithCnf(Map.of("x\r\nWARN forged", "value"));
        var request = AccessTokenRequest.of(ACCESS_TOKEN);

        assertDoesNotThrow(() -> validator.validate(request, accessToken, ACCESS_TOKEN));

        String message = assertSingleReport("WARN forged");
        assertFalse(message.contains("\n") || message.contains("\r"), message);
    }

    @Test
    @DisplayName("Should report a cnf claim that is no object")
    void shouldReportConfirmationThatIsNoObject() {
        var accessToken = accessTokenWithCnf("thumbprint");
        var request = AccessTokenRequest.of(ACCESS_TOKEN);

        assertDoesNotThrow(() -> validator.validate(request, accessToken, ACCESS_TOKEN));

        assertSingleReport("no object");
    }

    @Test
    @DisplayName("Should write no report for a token without cnf and for one with jkt alone")
    void shouldNotReportWithoutOtherMethod() {
        var request = AccessTokenRequest.of(ACCESS_TOKEN);
        var bearerToken = createAccessTokenJwt(null);
        var boundToken = createAccessTokenJwt("thumbprint");

        assertDoesNotThrow(() -> validator.validate(request, bearerToken, ACCESS_TOKEN));
        assertThrows(TokenValidationException.class, () -> validator.validate(request, boundToken, ACCESS_TOKEN));

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN,
                WARN.DPOP_CNF_METHOD_NOT_CHECKED.resolveIdentifierString());
    }

    private static String assertSingleReport(String expectedText) {
        var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                WARN.DPOP_CNF_METHOD_NOT_CHECKED.resolveIdentifierString());
        assertEquals(1, records.size(), "exactly one report of the unchecked method");
        String message = records.getFirst().getMessage();
        assertTrue(message.contains(expectedText), message);
        return message;
    }

    private static DecodedJwt accessTokenWithCnf(Object confirmation) {
        var body = new MapRepresentation(Map.of("iss", TEST_ISSUER, "sub", "test-subject", "cnf", confirmation));
        var header = new JwtHeader("RS256", null, "test-key-id", null, null, null, null, null, null, null);
        String[] parts = {"a", "b", "c"};
        return new DecodedJwt(header, body, "dummy-sig", Arrays.copyOf(parts, 3), "a.b.c");
    }
}
