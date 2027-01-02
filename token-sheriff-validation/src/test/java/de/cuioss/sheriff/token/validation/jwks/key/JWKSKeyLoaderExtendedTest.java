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
package de.cuioss.sheriff.token.validation.jwks.key;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.JwkKey;
import de.cuioss.sheriff.token.commons.transport.Jwks;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.tools.logging.LogRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Extended tests for {@link JWKSKeyLoader} to improve coverage.
 * <p>
 * This test class focuses on testing edge cases and additional functionality
 * that might not be covered by the main test class.
 */
@EnableTestLogger(debug = {JWKSKeyLoader.class}, trace = {JWKSKeyLoader.class})
@DisplayName("Extended Tests for JWKSKeyLoader")
class JWKSKeyLoaderExtendedTest {

    private SecurityEventCounter securityEventCounter;

    @BeforeEach
    void setUp() {
        securityEventCounter = new SecurityEventCounter();
    }

    @Nested
    @DisplayName("EC Key Handling")
    class EcKeyHandlingTests {
        @Test
        @DisplayName("Should parse EC key")
        void shouldParseEcKey() {
            String jwksContent = InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.ES256, "ec-key-id");

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            Optional<KeyInfo> keyInfo = keyLoader.getKeyInfo("ec-key-id");
            assertTrue(keyInfo.isPresent(), "EC key info should be present");
            assertEquals("ES256", keyInfo.get().algorithm(), "Algorithm should be ES256");
        }

        @Test
        @DisplayName("Should determine EC algorithm from curve when not specified")
        void shouldDetermineEcAlgorithmFromCurve() {
            String jwksContent = """
                    {
                      "keys": [
                        {
                          "kty": "EC",
                          "kid": "ec-key-id",
                          "crv": "P-256",
                          "x": "MKBCTNIcKUSDii11ySs3526iDZ8AiTo7Tu6KPAqv7D4",
                          "y": "4Etl6SRW2YiLUrN5vfvVHuhp7x8PxltmWWlbbM4IFyM"
                        }
                      ]
                    }
                    """;

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            Optional<KeyInfo> keyInfo = keyLoader.getKeyInfo("ec-key-id");
            assertTrue(keyInfo.isPresent(), "EC key info should be present");
            assertEquals("ES256", keyInfo.get().algorithm(), "Algorithm should be determined from curve");
        }
    }

    @Nested
    @DisplayName("JWKS Structure Validation")
    class JwksStructureValidationTests {
        @Test
        @DisplayName("Should load a complete key from a JWKS with many unknown members")
        void shouldLoadKeyFromJwksWithUnknownMembers() {
            StringBuilder unknownMembers = new StringBuilder();
            for (int i = 0; i < 15; i++) {
                unknownMembers.append("\"prop").append(i).append("\":\"value").append(i).append("\",");
            }
            String completeKey = InMemoryKeyMaterialHandler.createJwks(InMemoryKeyMaterialHandler.Algorithm.RS256,
                    "test-key-id");
            String jwksContent = completeKey
                    .replaceFirst("\\{", "{" + unknownMembers)
                    .replaceFirst("\\[\\s*\\{", "[{" + unknownMembers);

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            assertSame(LoaderStatus.OK, keyLoader.getLoaderStatus());
            assertTrue(keyLoader.getKeyInfo("test-key-id").isPresent());
        }

        @Test
        @DisplayName("Should reject JWKS with empty keys array")
        void shouldRejectJwksWithEmptyKeysArray() {
            String jwksContent = "{\"keys\":[]}";

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            assertSame(LoaderStatus.ERROR, keyLoader.getLoaderStatus(), "Loader should reject JWKS with empty keys array");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, JWTValidationLogMessages.WARN.JWKS_KEYS_ARRAY_EMPTY.resolveIdentifierString());
        }

        static Stream<Arguments> refusedKeySets() {
            JwkKey key = usableKey("key");
            return Stream.of(
                    Arguments.of("51 keys", new Jwks(Collections.nCopies(51, key)),
                            JWTValidationLogMessages.WARN.JWKS_KEYS_ARRAY_TOO_LARGE),
                    Arguments.of("no keys array", new Jwks(null), JWTValidationLogMessages.WARN.JWKS_OBJECT_NULL),
                    Arguments.of("an empty keys array", new Jwks(List.of()),
                            JWTValidationLogMessages.WARN.JWKS_KEYS_ARRAY_EMPTY));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("refusedKeySets")
        @DisplayName("Should refuse a key set given as an object like the same key set given as text")
        void shouldApplyTheLimitsToAnObject(String kind, Jwks jwks, LogRecord expectedRecord) {
            String text = jwks.keys() == null ? "{\"keys\":null}"
                    : "{\"keys\":[" + String.join(",", Collections.nCopies(jwks.keys().size(), "{\"kty\":\"RSA\"}")) + "]}";
            var objectCounter = new SecurityEventCounter();
            JWKSKeyLoader objectLoader = JWKSKeyLoader.builder().jwksContent(jwks).build();
            JWKSKeyLoader textLoader = JWKSKeyLoader.builder().jwksContent(text).build();

            objectLoader.initJWKSLoader(objectCounter);
            textLoader.initJWKSLoader(securityEventCounter);

            assertAll(kind,
                    () -> assertSame(LoaderStatus.ERROR, objectLoader.getLoaderStatus()),
                    () -> assertSame(LoaderStatus.ERROR, textLoader.getLoaderStatus()),
                    () -> assertEquals(1, objectCounter.getCount(EventType.JWKS_JSON_PARSE_FAILED)),
                    () -> assertEquals(1, securityEventCounter.getCount(EventType.JWKS_JSON_PARSE_FAILED)),
                    () -> assertEquals(2, TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(
                            TestLogLevel.WARN, expectedRecord.resolveIdentifierString()).size()));
        }

        @Test
        @DisplayName("Should skip a null element of a key set given as an object")
        void shouldSkipNullElementOfAnObject() {
            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(new Jwks(Arrays.asList(null, usableKey("beside-null")))).build();

            keyLoader.initJWKSLoader(securityEventCounter);

            assertSame(LoaderStatus.OK, keyLoader.getLoaderStatus());
            assertEquals(Set.of("beside-null"), keyLoader.getKeyIds());
        }

        private static JwkKey usableKey(String kid) {
            return new JwkKey("EC", kid, "ES256", null, null, "P-256",
                    "MKBCTNIcKUSDii11ySs3526iDZ8AiTo7Tu6KPAqv7D4", "4Etl6SRW2YiLUrN5vfvVHuhp7x8PxltmWWlbbM4IFyM");
        }

        @Test
        @DisplayName("Should reject JWKS with excessive keys")
        void shouldRejectJwksWithExcessiveKeys() {
            StringBuilder jwksContent = new StringBuilder("{\"keys\":[");
            for (int i = 0; i < 60; i++) {
                if (i > 0) {
                    jwksContent.append(",");
                }
                jwksContent.append("{\"kty\":\"RSA\",\"kid\":\"key-").append(i).append("\"}");
            }
            jwksContent.append("]}");

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent.toString())
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            assertSame(LoaderStatus.ERROR, keyLoader.getLoaderStatus(), "Loader should reject JWKS with excessive keys");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, JWTValidationLogMessages.WARN.JWKS_KEYS_ARRAY_TOO_LARGE.resolveIdentifierString());
        }
    }

    @Nested
    @DisplayName("Key Parameter Validation")
    class KeyParameterValidationTests {
        @Test
        @DisplayName("Should reject key with unsupported key type")
        void shouldRejectKeyWithUnsupportedKeyType() {
            String jwksContent = """
                    {
                      "keys": [
                        {
                          "kty": "UNSUPPORTED",
                          "kid": "unsupported-key-id"
                        }
                      ]
                    }
                    """;

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            Optional<KeyInfo> keyInfo = keyLoader.getKeyInfo("unsupported-key-id");
            assertFalse(keyInfo.isPresent(), "Key with unsupported type should not be present");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "Unsupported key type");
        }

        @Test
        @DisplayName("Should reject key with excessively long key ID")
        void shouldRejectKeyWithExcessivelyLongKeyId() {
            String longKeyId = "a".repeat(150);
            String jwksContent = """
                    {
                      "keys": [
                        {
                          "kty": "RSA",
                          "kid": "%s"
                        }
                      ]
                    }
                    """.formatted(longKeyId);

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            Optional<KeyInfo> keyInfo = keyLoader.getKeyInfo(longKeyId);
            assertFalse(keyInfo.isPresent(), "Key with excessively long key ID should not be present");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "Key ID exceeds maximum length");
        }

        @Test
        @DisplayName("Should reject key with invalid algorithm")
        void shouldRejectKeyWithInvalidAlgorithm() {
            String jwksContent = """
                    {
                      "keys": [
                        {
                          "kty": "RSA",
                          "kid": "invalid-alg-key-id",
                          "alg": "INVALID_ALG"
                        }
                      ]
                    }
                    """;

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)
                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            Optional<KeyInfo> keyInfo = keyLoader.getKeyInfo("invalid-alg-key-id");
            assertFalse(keyInfo.isPresent(), "Key with invalid algorithm should not be present");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "Invalid or unsupported algorithm");
        }
    }

    @Nested
    @DisplayName("Factory Method and Builder Tests")
    class FactoryMethodAndBuilderTests {
        @Test
        @DisplayName("Should create loader using builder")
        void shouldCreateLoaderUsingBuilder() {
            String jwksContent = InMemoryJWKSFactory.createDefaultJwks();

            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent(jwksContent)

                    .build();
            keyLoader.initJWKSLoader(securityEventCounter);

            assertNotSame(LoaderStatus.ERROR, keyLoader.getLoaderStatus(), "Loader created with builder should parse JWKS");
            assertEquals(JwksType.MEMORY, keyLoader.getJwksType(), "Loader should have correct JWKS type");
        }

        @Test
        @DisplayName("Should throw exception when builder is missing originalString")
        void shouldThrowExceptionWhenBuilderIsMissingOriginalString() {
            JWKSKeyLoader.JWKSKeyLoaderBuilder builder = JWKSKeyLoader.builder();
            assertThrows(IllegalArgumentException.class, builder::build,
                    "Builder should throw exception when originalString is missing");
        }

        @Test
        @DisplayName("Should report UNDEFINED status before initialization")
        void shouldReportUndefinedStatusBeforeInitialization() {
            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent("{\"keys\":[]}")
                    .build();

            assertEquals(LoaderStatus.UNDEFINED, keyLoader.getLoaderStatus(),
                    "Loader should report UNDEFINED status before initialization");
        }

        @Test
        @DisplayName("Should throw exception when getKeyInfo is called without initialization")
        void shouldThrowExceptionWhenGetKeyInfoCalledWithoutInitialization() {
            JWKSKeyLoader keyLoader = JWKSKeyLoader.builder()
                    .jwksContent("{\"keys\":[]}")
                    .build();

            TokenValidationException refusal = assertThrows(TokenValidationException.class,
                    () -> keyLoader.getKeyInfo("test-kid"),
                    "Loader should throw exception when getKeyInfo is called before initialization");
            assertEquals(SecurityEventCounter.EventType.KEY_NOT_FOUND, refusal.getEventType(),
                    "getKeyInfo is the per-request key lookup, so an unpublished loader must refuse"
                            + " with the declared type rather than an unchecked exception");
        }
    }
}
