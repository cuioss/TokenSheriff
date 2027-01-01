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
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DpopProofValidator} tests of the proofs it must refuse with a typed error at bounded cost: an
 * undecodable part, a structure beyond the configured limits, an unusable or private proof key, and a URL that
 * names another resource.
 */
@EnableTestLogger
@DisplayName("DPoP proofs that are refused")
class DpopProofRefusalTest extends DpopProofValidatorSupport {

    private static final String ACCESS_TOKEN = "some.access.token";
    private static final String REQUEST_URI = "https://resource.example.org/protectedresource";

    private final Map<String, Object> jwkMap = rsaPublicKeyToJwkMap((RSAPublicKey) FIXTURE_KEY_PAIR.getPublic());
    private final String thumbprint = JwkThumbprintUtil.computeThumbprint(jwkMap);

    @Nested
    @DisplayName("Malformed proofs")
    class MalformedProofs {

        @ParameterizedTest(name = "signature part ''{0}''")
        @ValueSource(strings = {"*", "abc*", "a"})
        @DisplayName("Should refuse a signature part that is not Base64url")
        void shouldRefuseUndecodableSignature(String signaturePart) {
            String valid = proof(header(""), body(""));
            String broken = valid.substring(0, valid.lastIndexOf('.') + 1) + signaturePart;

            var refusal = refusalOf(broken, REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("signature"), refusal.getMessage()),
                    () -> assertEquals(1, securityEventCounter.getCount(EventType.DPOP_PROOF_INVALID)));
        }

        @ParameterizedTest(name = "{0} nested {1} deep")
        @CsvSource({"header, 11", "payload, 11", "payload, 2500"})
        @DisplayName("Should refuse a proof nested beyond the configured depth")
        void shouldRefuseDeeplyNestedProof(String part, int depth) {
            // The member value starts at depth 2: the part itself is an object
            String nested = ",\"n\":" + "[".repeat(depth - 1) + "]".repeat(depth - 1);
            String proof = "header".equals(part) ? proof(header(nested), body("")) : proof(header(""), body(nested));

            var refusal = refusalOf(proof, REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("nesting depth"), refusal.getMessage()));
        }

        @Test
        @DisplayName("Should refuse a proof that opens as many arrays as the size limit allows, without a stack overflow")
        void shouldRefuseUnclosedNesting() {
            var refusal = refusalOf(unsigned(header(""), "[".repeat(5300)), REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("nesting depth"), refusal.getMessage()));
        }

        @Test
        @DisplayName("Should refuse an array beyond the configured size")
        void shouldRefuseOversizedArray() {
            String array = ",\"n\":[1" + ",1".repeat(1000) + "]";

            var refusal = refusalOf(proof(header(""), body(array)), REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("array size"), refusal.getMessage()));
        }

        @Test
        @DisplayName("Should accept a proof nested exactly to the configured depth")
        void shouldAcceptProofAtTheConfiguredDepth() {
            String nested = ",\"n\":" + "[".repeat(9) + "]".repeat(9);

            assertAccepted(proof(header(""), body(nested)), REQUEST_URI);
        }

        @ParameterizedTest(name = "padded part {0}")
        @ValueSource(ints = {0, 1, 2})
        @DisplayName("Should refuse padding in every part")
        void shouldRefusePaddedPart(int paddedPart) {
            String[] parts = proof(header(""), body("")).split("\\.");
            parts[paddedPart] = parts[paddedPart] + "=".repeat((4 - parts[paddedPart].length() % 4) % 4);
            // A part whose length needs no padding is lengthened by insignificant JSON white space first
            if (!parts[paddedPart].endsWith("=")) {
                parts[paddedPart] = padded(parts[paddedPart]);
            }
            String padded = paddedPart == 2 ? String.join(".", parts) : signed(parts[0] + "." + parts[1]);

            var refusal = refusalOf(padded, REQUEST_URI, thumbprint);

            assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType());
            assertTrue(refusal.getMessage().contains("padding"), refusal.getMessage());
        }

        private String padded(String part) {
            byte[] octets = Base64.getUrlDecoder().decode(part);
            byte[] longer = new byte[octets.length + 1];
            longer[0] = ' ';
            System.arraycopy(octets, 0, longer, 1, octets.length);
            return Base64.getUrlEncoder().encodeToString(longer);
        }

        @ParameterizedTest(name = "jti ''{0}''")
        @ValueSource(strings = {"", " ", "\\t"})
        @DisplayName("Should refuse a blank jti as a missing claim")
        void shouldRefuseBlankJti(String jti) {
            String body = body("").replaceFirst("\"jti\":\"[^\"]*\"", "\"jti\":\"" + jti.replace("\\", "\\\\") + "\"");

            var refusal = refusalOf(proof(header(""), body), REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("missing required claim: jti"), refusal.getMessage()));
        }
    }

    @Nested
    @DisplayName("The proof key")
    class ProofKey {

        @Test
        @DisplayName("Should refuse an EC key whose coordinate is longer than the field")
        void shouldRefuseOverLongCoordinate() {
            var key = (ECPublicKey) newEcKeyPair("P-256").getPublic();
            Map<String, Object> ecJwk = ecPublicKeyToJwkMap(key, "P-256", 32);
            byte[] overLong = new byte[33];
            overLong[0] = 1;
            ecJwk.put("x", Base64.getUrlEncoder().withoutPadding().encodeToString(overLong));
            String headerJson = "{\"typ\":\"dpop+jwt\",\"alg\":\"ES256\",\"jwk\":%s}".formatted(mapToJson(ecJwk));

            var refusal = refusalOf(unsigned(headerJson, body("")), REQUEST_URI,
                    JwkThumbprintUtil.computeThumbprint(ecJwk));

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("EC coordinate 'x'"), refusal.getMessage()));
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
                "d|\"private-value\"", "p|\"private-value\"", "q|\"private-value\"", "dp|\"private-value\"",
                "dq|\"private-value\"", "qi|\"private-value\"", "oth|[{\"r\":\"private-value\"}]",
                "k|\"private-value\"", "d|null"})
        @DisplayName("Should refuse a proof key that holds private material, naming the member only")
        void shouldRefusePrivateMember(String member, String value) {
            String jwkJson = mapToJson(jwkMap).replaceFirst("\\{", "{\"" + member + "\":" + value + ",");
            String headerJson = "{\"typ\":\"dpop+jwt\",\"alg\":\"RS256\",\"jwk\":%s}".formatted(jwkJson);

            var refusal = refusalOf(proof(headerJson, body("")), REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("private key member '" + member + "'"),
                            refusal.getMessage()),
                    () -> assertFalse(refusal.getMessage().contains("private-value"), refusal.getMessage()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "private-value");
        }

        @Test
        @DisplayName("Should report a foreign key before it looks at the signature")
        void shouldCompareThumbprintBeforeTheSignature() {
            String valid = proof(header(""), body(""));
            String brokenSignature = valid.substring(0, valid.lastIndexOf('.') + 1) + "AAAA";

            var refusal = refusalOf(brokenSignature, REQUEST_URI, "thumbprint-of-another-key");

            assertEquals(EventType.DPOP_THUMBPRINT_MISMATCH, refusal.getEventType());
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource({"iat, DPOP_PROOF_EXPIRED", "htm, DPOP_HTM_MISMATCH", "htu, DPOP_HTU_MISMATCH",
                "ath, DPOP_ATH_MISMATCH"})
        @DisplayName("Should report a claim that does not fit before it looks at the signature")
        void shouldCheckClaimsBeforeTheSignature(String claim, EventType expected) {
            String body = "iat".equals(claim)
                    ? body("").replaceFirst("\"iat\":\\d+", "\"iat\":1")
                    : body("").replaceFirst("\"" + claim + "\":\"[^\"]*\"", "\"" + claim + "\":\"other\"");

            var refusal = refusalOf(unsigned(header(""), body), REQUEST_URI, thumbprint);

            assertEquals(expected, refusal.getEventType());
        }
    }

    @Nested
    @DisplayName("The URL of a proof")
    class ProofUrl {

        @ParameterizedTest(name = "htu {0} for the request {1}")
        @CsvSource({
                "https://api.example.com/a%2Fb, https://api.example.com/a/b",
                "https://api.example.com/a/b, https://api.example.com/a%2Fb",
                "https://api.example.com, https://api.example.com/a"})
        @DisplayName("Should refuse a proof for another path")
        void shouldRefuseOtherPath(String htu, String requestUri) {
            var refusal = refusalOf(proof(header(""), bodyFor(htu)), requestUri, thumbprint);

            assertEquals(EventType.DPOP_HTU_MISMATCH, refusal.getEventType());
        }

        @ParameterizedTest(name = "htu {0} for the request {1}")
        @CsvSource({
                "https://api.example.com/a%2fb, https://api.example.com/a%2Fb",
                "https://api.example.com/%7Euser, https://api.example.com/~user",
                "https://api.example.com, https://api.example.com/",
                "https://api.example.com/, https://api.example.com",
                "https://api.example.com, https://api.example.com/?page=1"})
        @DisplayName("Should accept another spelling of the same path")
        void shouldAcceptEquivalentPath(String htu, String requestUri) {
            assertAccepted(proof(header(""), bodyFor(htu)), requestUri);
        }

        @ParameterizedTest(name = "htu {0} for the request {1}")
        @CsvSource({
                "https://api.example.com/a?code=secret-one#frag-one, https://api.example.com/b?code=secret-two#frag-two",
                "https://api.example.com/a b?code=secret-one, https://api.example.com/b c?code=secret-two",
                "/a?code=secret-one#frag-one, /b?code=secret-two#frag-two",
                "mailto:a?code=secret-one, mailto:b?code=secret-two",
                "https://user:secret@api.example.com/a@1, https://user:secret@api.example.com/b",
                "https://user:secret@api.example.com/a b, https://user:secret@api.example.com"})
        @DisplayName("Should keep user information, query string and fragment out of the log record and the message")
        void shouldNotRepeatTheQueryString(String htu, String requestUri) {
            var refusal = refusalOf(proof(header(""), bodyFor(htu)), requestUri, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_HTU_MISMATCH, refusal.getEventType()),
                    () -> assertFalse(refusal.getMessage().contains("secret"), refusal.getMessage()),
                    () -> assertFalse(refusal.getMessage().contains("frag"), refusal.getMessage()));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.DPOP_HTU_MISMATCH.resolveIdentifierString());
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "secret");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "frag-");
        }

        @Test
        @DisplayName("Should refuse a proof with htm and without htu")
        void shouldRefuseMissingHtu() {
            String body = body("").replaceFirst(",\"htu\":\"[^\"]*\"", "");
            assertTrue(body.contains("\"htm\"") && !body.contains("\"htu\""), body);

            var refusal = refusalOf(proof(header(""), body), REQUEST_URI, thumbprint);

            assertAll(
                    () -> assertEquals(EventType.DPOP_PROOF_INVALID, refusal.getEventType()),
                    () -> assertTrue(refusal.getMessage().contains("missing required claim: htu"), refusal.getMessage()));
        }
    }

    private TokenValidationException refusalOf(String proof, String requestUri, String boundThumbprint) {
        var request = new AccessTokenRequest(ACCESS_TOKEN, Map.of("dpop", List.of(proof)), requestUri, "GET");
        var accessToken = createAccessTokenJwt(boundThumbprint);
        return assertThrows(TokenValidationException.class,
                () -> validator.validate(request, accessToken, ACCESS_TOKEN));
    }

    private void assertAccepted(String proof, String requestUri) {
        var request = new AccessTokenRequest(ACCESS_TOKEN, Map.of("dpop", List.of(proof)), requestUri, "GET");
        var accessToken = createAccessTokenJwt(thumbprint);
        assertDoesNotThrow(() -> validator.validate(request, accessToken, ACCESS_TOKEN));
    }

    private String header(String furtherMembers) {
        return "{\"typ\":\"dpop+jwt\",\"alg\":\"RS256\",\"jwk\":%s%s}".formatted(
                mapToJson(new LinkedHashMap<>(jwkMap)), furtherMembers);
    }

    private String body(String furtherMembers) {
        return bodyFor(REQUEST_URI).replaceFirst("}$", furtherMembers + "}");
    }

    private String bodyFor(String htu) {
        return "{\"jti\":\"%s\",\"iat\":%d,\"ath\":\"%s\",\"htm\":\"GET\",\"htu\":\"%s\"}".formatted(
                UUID.randomUUID(), System.currentTimeMillis() / 1000, computeAth(ACCESS_TOKEN), htu);
    }

    private static String unsigned(String headerJson, String bodyJson) {
        return base64Url(headerJson) + "." + base64Url(bodyJson) + ".AAAA";
    }

    private static String proof(String headerJson, String bodyJson) {
        return signed(base64Url(headerJson) + "." + base64Url(bodyJson));
    }

    private static String signed(String signingInput) {
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(FIXTURE_KEY_PAIR.getPrivate());
            signer.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return signingInput + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign the proof", e);
        }
    }
}
