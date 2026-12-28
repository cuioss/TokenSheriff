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
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.validation.dpop.DpopPipelineIntegrationTest.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The authorization scheme of an access token, judged by the validation pipeline (RFC 9449 §7.1: a bound
 * token is sent with the {@code DPoP} scheme; §7.2: a resource that supports both schemes refuses a bound
 * token sent as {@code Bearer}).
 * <p>
 * Each refused request differs from an accepted one of the same test in the scheme alone, or in the one
 * point the test names.
 */
@EnableTestLogger
@DisplayName("The pipeline judges the authorization scheme of an access token")
class DpopSchemePipelineTest {

    private static KeyPair clientKeyPair;
    private static Map<String, Object> clientJwk;
    private static String thumbprint;

    private TokenValidator dpopIssuerValidator;
    private TokenValidator plainIssuerValidator;

    @BeforeAll
    static void createClientKey() {
        clientKeyPair = generateRsaKeyPair();
        clientJwk = rsaPublicKeyToJwkMap((RSAPublicKey) clientKeyPair.getPublic());
        thumbprint = JwkThumbprintUtil.computeThumbprint(clientJwk);
    }

    @BeforeEach
    void createValidators() {
        dpopIssuerValidator = TokenValidator.builder().issuerConfig(createDpopIssuerConfig()).build();
        plainIssuerValidator = TokenValidator.builder().issuerConfig(IssuerConfig.builder()
                .issuerIdentifier(TEST_ISSUER)
                .expectedAudience(TEST_AUDIENCE)
                .expectedClientId(TEST_CLIENT_ID)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks())
                .build()).build();
    }

    @AfterEach
    void closeValidators() {
        dpopIssuerValidator.close();
        plainIssuerValidator.close();
    }

    private static AccessTokenRequest request(String authorization, String token, String proof) {
        Map<String, List<String>> headers = new HashMap<>();
        if (authorization != null) {
            headers.put("authorization", List.of(authorization));
        }
        if (proof != null) {
            headers.put("dpop", List.of(proof));
        }
        return new AccessTokenRequest(token, headers, RESOURCE_URI, RESOURCE_METHOD);
    }

    @Test
    @DisplayName("A bound token as Bearer is reported for its scheme, also with two DPoP header values")
    void shouldJudgeSchemeBeforeReadingProofHeader() {
        String token = createSignedAccessToken(thumbprint);
        String proof = proofFor(token);
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("authorization", List.of("Bearer " + token));
        headers.put("dpop", List.of(proof, proof));

        assertSchemeRefused(dpopIssuerValidator, new AccessTokenRequest(token, headers, RESOURCE_URI, RESOURCE_METHOD),
                DpopSchemeRule.BOUND_TOKEN_AS_BEARER);
    }

    private static String proofFor(String token) {
        return createDpopProof(clientKeyPair, clientJwk, token);
    }

    private static void assertSchemeRefused(TokenValidator validator, AccessTokenRequest request, String reason) {
        TokenValidationException refusal = assertThrows(TokenValidationException.class,
                () -> validator.createAccessToken(request));
        assertAll(
                () -> assertEquals(EventType.DPOP_SCHEME_MISMATCH, refusal.getEventType()),
                () -> assertTrue(refusal.getMessage().contains(reason), refusal.getMessage()),
                () -> LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriff-177"),
                () -> LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, reason));
    }

    @ParameterizedTest(name = "scheme \"{0}\"")
    @ValueSource(strings = {"DPoP", "dpop", "DPOP"})
    @DisplayName("A bound token with the DPoP scheme and a proof is accepted (RFC 9449 §7.1)")
    void shouldAcceptBoundTokenWithDpopScheme(String scheme) {
        String token = createSignedAccessToken(thumbprint);

        var content = dpopIssuerValidator.createAccessToken(request(scheme + " " + token, token, proofFor(token)));

        assertEquals("test-subject", content.getSubject().orElseThrow());
    }

    @Test
    @DisplayName("A bound token sent as Bearer is refused for an issuer with DPoP (RFC 9449 §7.2)")
    void shouldRefuseBoundTokenAsBearer() {
        String token = createSignedAccessToken(thumbprint);
        String proof = proofFor(token);

        assertSchemeRefused(dpopIssuerValidator, request("Bearer " + token, token, proof),
                DpopSchemeRule.BOUND_TOKEN_AS_BEARER);

        // The refusal came before the proof was read: the same proof still passes with the right scheme
        assertDoesNotThrow(() -> dpopIssuerValidator.createAccessToken(request("DPoP " + token, token, proof)));
    }

    @Test
    @DisplayName("A bound token sent as Bearer is refused on a cache hit too")
    void shouldRefuseBoundTokenAsBearerOnCacheHit() {
        String token = createSignedAccessToken(thumbprint);
        dpopIssuerValidator.createAccessToken(request("DPoP " + token, token, proofFor(token)));

        assertSchemeRefused(dpopIssuerValidator, request("Bearer " + token, token, proofFor(token)),
                DpopSchemeRule.BOUND_TOKEN_AS_BEARER);
    }

    @Test
    @DisplayName("A plain bearer token is accepted as Bearer by an issuer with DPoP that does not require it")
    void shouldAcceptPlainBearerToken() {
        String token = createSignedAccessTokenWithoutCnf();

        var content = dpopIssuerValidator.createAccessToken(request("Bearer " + token, token, null));

        assertEquals("test-subject", content.getSubject().orElseThrow());
    }

    @Test
    @DisplayName("The DPoP scheme with a token that is not bound is refused")
    void shouldRefuseDpopSchemeWithUnboundToken() {
        String token = createSignedAccessTokenWithoutCnf();

        assertSchemeRefused(dpopIssuerValidator, request("DPoP " + token, token, null),
                DpopSchemeRule.DPOP_SCHEME_WITHOUT_BINDING);
    }

    @Test
    @DisplayName("The DPoP scheme with a bound token and no proof is refused for the missing proof")
    void shouldRefuseDpopSchemeWithoutProof() {
        String token = createSignedAccessToken(thumbprint);

        var request = request("DPoP " + token, token, null);

        TokenValidationException refusal = assertThrows(TokenValidationException.class,
                () -> dpopIssuerValidator.createAccessToken(request));

        assertEquals(EventType.DPOP_PROOF_MISSING, refusal.getEventType());
    }

    @Test
    @DisplayName("The DPoP scheme is refused for an issuer without DPoP, which would check no proof")
    void shouldRefuseDpopSchemeForIssuerWithoutDpop() {
        String token = createSignedAccessToken(thumbprint);

        assertSchemeRefused(plainIssuerValidator, request("DPoP " + token, token, proofFor(token)),
                DpopSchemeRule.DPOP_NOT_CONFIGURED);
    }

    @Test
    @DisplayName("The DPoP scheme is refused for an issuer without DPoP on a cache hit too")
    void shouldRefuseDpopSchemeForIssuerWithoutDpopOnCacheHit() {
        String token = createSignedAccessToken(thumbprint);
        // Positive control and cache fill: the issuer without DPoP takes the token as a bearer token
        assertDoesNotThrow(() -> plainIssuerValidator.createAccessToken(request("Bearer " + token, token, null)));

        assertSchemeRefused(plainIssuerValidator, request("DPoP " + token, token, proofFor(token)),
                DpopSchemeRule.DPOP_NOT_CONFIGURED);
    }

    @ParameterizedTest(name = "Authorization: {0}")
    @ValueSource(strings = {"Bearer another.token.value", "Basic dXNlcjpwYXNz"})
    @DisplayName("A token that the Authorization header does not carry has no scheme and is not judged by one")
    void shouldNotJudgeTokenFromAnotherPlace(String authorization) {
        // Fail-open by design: the caller read the token elsewhere, as from a cookie, where no scheme exists
        String token = createSignedAccessToken(thumbprint);

        assertDoesNotThrow(
                () -> dpopIssuerValidator.createAccessToken(request(authorization, token, proofFor(token))));
    }

    @Test
    @DisplayName("A request without an Authorization header is validated as before")
    void shouldAcceptBoundTokenWithoutAuthorizationHeader() {
        String token = createSignedAccessToken(thumbprint);

        assertDoesNotThrow(() -> dpopIssuerValidator.createAccessToken(request(null, token, proofFor(token))));
    }
}
