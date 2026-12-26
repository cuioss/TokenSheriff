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
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwe.JweDecryptionConfig;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.JweTestTokenFactory;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigInteger;
import java.security.KeyPair;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.validation.TokenKindFixture.*;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.ACCESS_TOKEN_JWT;
import static org.junit.jupiter.api.Assertions.*;

/**
 * States which header the token type check judges, what it makes of a {@code typ} member that is not one string,
 * and which token does not reach it: the header of the signed token is judged, also when that token arrives
 * encrypted, with its {@code typ} as the JSON parser hands it over.
 */
@EnableGeneratorController
@DisplayName("The typ header that is judged by createAccessToken and createIdToken")
class TokenKindHeaderLayerTest {

    private static final String KEY_MANAGEMENT = "RSA-OAEP";
    private static final String CONTENT_ENCRYPTION = "A256GCM";
    private static final String OUTER_HEADER_REASON = "whoever holds the public encryption key writes the header of"
            + " the encryption layer; the issuer signs the token inside, whose typ is the one judged (RFC 8725"
            + " section 3.11)";
    private static final String PROOF_HEADER = "{\"typ\":\"dpop+jwt\",\"alg\":\"RS256\","
            + "\"jwk\":{\"kty\":\"RSA\",\"n\":\"%s\",\"e\":\"%s\"}}";
    private static final String NULL_TYP_REASON = "a typ of null names no kind, like an absent one: the known limit"
            + " of row S5 of doc/validation/threat-model.adoc";

    private final List<TokenValidator> validators = new ArrayList<>();

    @AfterEach
    void closeValidators() {
        validators.forEach(TokenValidator::close);
    }

    @Nested
    @DisplayName("An encrypted token (JWE)")
    class Encrypted {

        private final KeyPair encryptionKeys = JweTestTokenFactory.generateRsaKeyPair();

        @ParameterizedTest(name = "inner typ \"{1}\" through {0}")
        @CsvSource(delimiter = '|', textBlock = """
                CREATE_ACCESS_TOKEN|logout+jwt
                CREATE_ACCESS_TOKEN|application/dpop+jwt
                CREATE_ID_TOKEN|logout+jwt
                CREATE_ID_TOKEN|dpop+jwt
                CREATE_ID_TOKEN|at+jwt
                """)
        @DisplayName("is refused when the signed token inside names another kind")
        void shouldRefuseForeignKindOfSignedTokenInside(Entry entry, String typ) {
            TokenValidator validator = decryptingValidator();
            String jwe = JweTestTokenFactory.encryptAsJwe(
                    signed(ACCESS_TOKEN_JWT.claims(Generators.letterStrings(8, 16).next()), typ),
                    encryptionKeys.getPublic(), KEY_MANAGEMENT, CONTENT_ENCRYPTION, null);

            assertTypeMismatch(validator, () -> entry.call(validator, jwe));
        }

        @ParameterizedTest(name = "outer typ \"{1}\" through {0}")
        @CsvSource(delimiter = '|', textBlock = """
                CREATE_ACCESS_TOKEN|logout+jwt
                CREATE_ACCESS_TOKEN|dpop+jwt
                CREATE_ID_TOKEN|logout+jwt
                CREATE_ID_TOKEN|at+jwt
                """)
        @DisplayName("is accepted when only the header of the encryption layer names another kind")
        void shouldNotJudgeHeaderOfEncryptionLayer(Entry entry, String typ) {
            TokenValidator validator = decryptingValidator();
            String subject = Generators.letterStrings(8, 16).next();
            String jwe = JweTestTokenFactory.encryptAsJwe(signed(ACCESS_TOKEN_JWT.claims(subject), "JWT"),
                    encryptionKeys.getPublic(), KEY_MANAGEMENT, CONTENT_ENCRYPTION, null, typ);

            TokenContent content = assertDoesNotThrow(() -> entry.call(validator, jwe), OUTER_HEADER_REASON);

            assertSubject(subject, content);
        }

        private TokenValidator decryptingValidator() {
            TokenValidator validator = TokenValidator.builder()
                    .issuerConfig(issuerConfig(null))
                    .jweDecryptionConfig(JweDecryptionConfig.builder()
                            .defaultDecryptionKey(encryptionKeys.getPrivate()).build())
                    .build();
            validators.add(validator);
            return validator;
        }
    }

    @Nested
    @DisplayName("A typ member that is not one string")
    class Shape {

        @ParameterizedTest(name = "\"typ\":{1} through {0}")
        @CsvSource(delimiter = '|', textBlock = """
                CREATE_ACCESS_TOKEN|123
                CREATE_ACCESS_TOKEN|["logout+jwt"]
                CREATE_ACCESS_TOKEN|{"type":"logout+jwt"}
                CREATE_ID_TOKEN|true
                CREATE_ID_TOKEN|["at+jwt"]
                CREATE_ID_TOKEN|{"type":"dpop+jwt"}
                """)
        @DisplayName("A typ that is no string is refused as a header that cannot be decoded")
        void shouldRefuseTypThatIsNoString(Entry entry, String typ) {
            TokenValidator validator = plainValidator();
            String token = signedWithHeader(header("\"typ\":" + typ),
                    ACCESS_TOKEN_JWT.claims(Generators.letterStrings(8, 16).next()));

            TokenValidationException refused = assertThrows(TokenValidationException.class,
                    () -> entry.call(validator, token), "A typ that is no string should be refused");

            assertEquals(EventType.FAILED_TO_DECODE_JWT, refused.getEventType(),
                    "The refusal should name the header that cannot be decoded");
        }

        @ParameterizedTest(name = "an escaped typ through {0}")
        @EnumSource(Entry.class)
        @DisplayName("A JSON escape in the typ does not hide the kind it names")
        void shouldRefuseEscapedForeignKind(Entry entry) {
            TokenValidator validator = plainValidator();
            String token = signedWithHeader(header("\"typ\":\"logout\\u002bjwt\""),
                    ACCESS_TOKEN_JWT.claims(Generators.letterStrings(8, 16).next()));

            assertTypeMismatch(validator, () -> entry.call(validator, token));
        }

        @ParameterizedTest(name = "\"typ\":null through {0}")
        @EnumSource(Entry.class)
        @DisplayName("A typ of null is accepted as an absent one")
        void shouldAcceptNullTypAsAbsent(Entry entry) {
            TokenValidator validator = plainValidator();
            String subject = Generators.letterStrings(8, 16).next();
            String token = signedWithHeader(header("\"typ\":null"), ACCESS_TOKEN_JWT.claims(subject));

            TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token), NULL_TYP_REASON);

            assertSubject(subject, content);
        }

        @ParameterizedTest(name = "typ twice, \"{1}\" then \"{2}\", through {0}")
        @CsvSource(delimiter = '|', textBlock = """
                CREATE_ACCESS_TOKEN|JWT|logout+jwt
                CREATE_ID_TOKEN|JWT|dpop+jwt
                """)
        @DisplayName("Of a typ that stands twice, the last one is judged (RFC 7515 section 4)")
        void shouldJudgeLastOfRepeatedTyp(Entry entry, String first, String last) {
            TokenValidator validator = plainValidator();
            String token = signedWithHeader(header("\"typ\":\"%s\",\"typ\":\"%s\"".formatted(first, last)),
                    ACCESS_TOKEN_JWT.claims(Generators.letterStrings(8, 16).next()));

            assertTypeMismatch(validator, () -> entry.call(validator, token));
        }

        private static String header(String typMember) {
            return "{\"alg\":\"RS256\",\"kid\":\"%s\",%s}"
                    .formatted(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID, typMember);
        }
    }

    @Nested
    @DisplayName("A token that does not reach the type check")
    class RefusedEarlier {

        @ParameterizedTest(name = "a DPoP proof of a client through {0}")
        @EnumSource(Entry.class)
        @DisplayName("A DPoP proof as a client makes it is refused before its typ is judged (RFC 9449 section 4.2)")
        void shouldRefuseClientMadeProofBeforeTypeCheck(Entry entry) {
            TokenValidator validator = plainValidator();
            KeyPair clientKeys = JweTestTokenFactory.generateRsaKeyPair();
            RSAPublicKey proofKey = (RSAPublicKey) clientKeys.getPublic();
            String proofHeader = PROOF_HEADER.formatted(unsigned(proofKey.getModulus()),
                    unsigned(proofKey.getPublicExponent()));
            Map<String, Object> proofClaims = Map.of(
                    "jti", Generators.letterStrings(8, 16).next(),
                    "htm", "GET",
                    "htu", "https://api.example.com/resource",
                    "iat", Instant.now().getEpochSecond());
            String proof = signedWithHeader(proofHeader, proofClaims, clientKeys.getPrivate());

            TokenValidationException refused = assertThrows(TokenValidationException.class,
                    () -> entry.call(validator, proof), "A DPoP proof is no token of the issuer");

            assertEquals(EventType.FAILED_TO_DECODE_JWT, refused.getEventType(),
                    "The jwk object of the proof header should refuse it at decoding");
            assertEquals(0, validator.getSecurityEventCounter().getCount(EventType.TOKEN_TYPE_MISMATCH),
                    "The type check should not be reached");
        }

        private static String unsigned(BigInteger value) {
            byte[] bytes = value.toByteArray();
            return base64Url(bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes);
        }
    }

    private TokenValidator plainValidator() {
        TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig(null)).build();
        validators.add(validator);
        return validator;
    }
}
