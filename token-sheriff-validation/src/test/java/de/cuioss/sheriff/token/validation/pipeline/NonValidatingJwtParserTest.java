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
package de.cuioss.sheriff.token.validation.pipeline;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwe.JweDecryptionConfig;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.JweTestTokenFactory;
import de.cuioss.test.generator.junit.EnableGeneratorController;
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
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test for {@link NonValidatingJwtParser}
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Tests NonValidatingJwtParser functionality")
class NonValidatingJwtParserTest {

    // Sample validation parts
    private static final String SAMPLE_HEADER = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"test-key-id\"}";
    private static final String SAMPLE_PAYLOAD = "{\"sub\":\"1234567890\",\"name\":\"John Doe\",\"iss\":\"https://example.com\",\"exp\":1735689600}";
    private static final String SAMPLE_SIGNATURE = "signature";
    // Encoded validation parts
    private static final String ENCODED_HEADER = Base64.getUrlEncoder().withoutPadding().encodeToString(SAMPLE_HEADER.getBytes(StandardCharsets.UTF_8));
    private static final String ENCODED_PAYLOAD = Base64.getUrlEncoder().withoutPadding().encodeToString(SAMPLE_PAYLOAD.getBytes(StandardCharsets.UTF_8));
    private static final String ENCODED_SIGNATURE = Base64.getUrlEncoder().withoutPadding().encodeToString(SAMPLE_SIGNATURE.getBytes(StandardCharsets.UTF_8));
    // Complete validation
    private static final String VALID_TOKEN = ENCODED_HEADER + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;
    private NonValidatingJwtParser parser;

    @BeforeEach
    void setUp() {
        parser = NonValidatingJwtParser.builder().securityEventCounter(new SecurityEventCounter()).build();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"alg\":\"RS256\",\"kid\":\"abc\\",
            "{\"alg\":\"RS256\",\"kid\":\"\\u12"
    })
    @DisplayName("Should reject a header with a truncated escape as FAILED_TO_DECODE_JWT")
    void shouldRejectHeaderWithTruncatedEscape(String truncatedHeader) {
        String encodedHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(truncatedHeader.getBytes(StandardCharsets.UTF_8));
        String token = encodedHeader + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> parser.decode(token),
                "A truncated escape in the header must be a declared rejection, not an unchecked exception");

        assertEquals(EventType.FAILED_TO_DECODE_JWT, exception.getEventType());
    }

    /**
     * The JWE path decodes its protected header in {@code handleJweToken}, under its own
     * {@code IOException | ArrayIndexOutOfBoundsException} catch, separate from the JWS
     * token-parts catch the row above exercises. This row reaches that catch: the header fails
     * before any decryption, so the configured key never has to match.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"alg\":\"RSA-OAEP\",\"enc\":\"A256GCM\",\"kid\":\"abc\\",
            "{\"alg\":\"RSA-OAEP\",\"enc\":\"A256GCM\",\"kid\":\"\\u12"
    })
    @DisplayName("Should reject a JWE header with a truncated escape as FAILED_TO_DECODE_JWT")
    void shouldRejectJweHeaderWithTruncatedEscape(String truncatedHeader) {
        SecurityEventCounter counter = new SecurityEventCounter();
        NonValidatingJwtParser jweParser = NonValidatingJwtParser.builder()
                .securityEventCounter(counter)
                .jweDecryptionConfig(JweDecryptionConfig.builder()
                        .defaultDecryptionKey(InMemoryKeyMaterialHandler.getDefaultPrivateKey(
                                InMemoryKeyMaterialHandler.Algorithm.RS256))
                        .build())
                .build();
        String encodedHeader = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(truncatedHeader.getBytes(StandardCharsets.UTF_8));
        String token = encodedHeader + ".a2V5.aXY.Y2lwaGVy.dGFn";

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> jweParser.decode(token),
                "A truncated escape in the JWE header must be a declared rejection, not an unchecked exception");

        assertEquals(EventType.FAILED_TO_DECODE_JWT, exception.getEventType());
        assertEquals("Failed to decode JWE header: malformed or structurally invalid header JSON",
                exception.getMessage(), "Non-vacuity: the JWE-header catch, not the JWS token-parts catch, must answer");
        assertEquals(1, counter.getCount(EventType.FAILED_TO_DECODE_JWT));
    }

    /**
     * Pins the duplicate-member behaviour {@code doc/validation/security-reference.adoc} (Safe
     * Parsing) describes for the typed header: an earlier {@code alg} of the wrong JSON type is not
     * overridden by a later string {@code alg}.
     */
    @Nested
    @DisplayName("Duplicate Header Member Tests")
    class DuplicateHeaderMemberTests {

        private String jwsWithHeader(String headerJson) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                    + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;
        }

        @Test
        @DisplayName("A numeric alg ahead of a string alg fails deserialization instead of the last occurrence winning")
        void numericAlgAheadOfStringAlgShouldBeRejected() {
            String token = jwsWithHeader("{\"alg\":1,\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"test-key-id\"}");

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> parser.decode(token));

            assertEquals(EventType.FAILED_TO_DECODE_JWT, exception.getEventType());
        }

        @Test
        @DisplayName("Two string alg members: the last occurrence wins")
        void lastStringAlgShouldWin() {
            DecodedJwt jwt = parser.decode(
                    jwsWithHeader("{\"alg\":\"none\",\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"test-key-id\"}"));

            assertEquals("RS256", jwt.header().alg());
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "{\"\\u0061lg\":\"RS256\",\"typ\":\"JWT\"}",
                "{\"alg\":\"none\",\"\\u0061lg\":\"RS256\",\"typ\":\"JWT\"}"})
        @DisplayName("An alg written with an escape is the same member as a plain alg")
        void escapedAlgShouldBeTheSameMember(String headerJson) {
            DecodedJwt jwt = parser.decode(jwsWithHeader(headerJson));

            assertEquals("RS256", jwt.header().alg());
        }
    }

    @Nested
    @DisplayName("Valid Token Tests")
    class ValidTokenTests {

        @Test
        @DisplayName("Should decode valid validation")
        void shouldDecodeValidToken() {
            // When decoding a valid token, it should not throw an exception
            DecodedJwt jwt = parser.decode(VALID_TOKEN);

            // Verify header
            var header = jwt.header();
            assertNotNull(header, "Header should be present");
            assertNotNull(header.alg(), "Algorithm should be present");
            assertEquals("RS256", header.alg(), "Algorithm should be RS256");
            assertEquals("JWT", header.getTyp().orElse(""), "Type should be JWT");
            assertEquals("test-key-id", header.getKid().orElse(""), "Key ID should match expected");

            // Verify body
            var body = jwt.body();
            assertNotNull(body, "Body should be present");
            assertFalse(body.isEmpty(), "Body should not be empty");
            assertEquals("1234567890", body.getString("sub").orElse(""), "Subject should match expected");
            assertEquals("John Doe", body.getString("name").orElse(""), "Name should match expected");
            assertEquals("https://example.com", body.getString("iss").orElse(""), "Issuer should match expected");
            assertEquals(1735689600, body.getNumber("exp").orElse(0).intValue(), "Expiration should match expected");

            // Verify signature
            assertNotNull(jwt.signature(), "Signature should be present");

            // Verify extracted fields
            assertTrue(jwt.getIssuer().isPresent(), "Issuer should be present");
            assertEquals("https://example.com", jwt.getIssuer().get(), "Issuer should match expected");

            assertTrue(jwt.getKid().isPresent(), "Key ID should be present");
            assertEquals("test-key-id", jwt.getKid().get(), "Key ID should match expected");

            // Verify raw token
            assertEquals(VALID_TOKEN, jwt.rawToken(), "Raw token should match original");
        }
    }

    @Nested
    @DisplayName("Invalid Token Tests")
    class InvalidTokenTests {

        static Stream<Arguments> invalidTokenProvider() {
            return Stream.of(
                    Arguments.of("invalid.validation", "Should not decode a validation with invalid format"),
                    Arguments.of("invalid.base64.encoding", "Should not decode a validation with invalid Base64 encoding")
            );
        }

        // Note: Empty/null token validation is now handled by TokenStringValidator (precondition)

        @ParameterizedTest
        @MethodSource("invalidTokenProvider")
        @DisplayName("Should handle invalid validation format")
        void shouldHandleInvalidTokenFormat(String invalidToken, String message) {
            // When decoding an invalid token, it should throw a TokenValidationException
            TokenValidationException exception = assertThrows(TokenValidationException.class, () -> parser.decode(invalidToken),
                    message);

            // Verify the exception has a valid event type
            assertNotNull(exception.getEventType(), "Exception should have an event type");
            // The tokens provided don't have valid JWT structure (missing periods), so they fail during decode
            assertTrue(
                    exception.getEventType() == EventType.INVALID_JWT_FORMAT ||
                            exception.getEventType() == EventType.FAILED_TO_DECODE_JWT,
                    "Exception should have INVALID_JWT_FORMAT or FAILED_TO_DECODE_JWT event type");

            // Verify log message - could be either depending on the failure mode
            // Try to assert either message might be present, catch the assertion error
            try {
                LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                        JWTValidationLogMessages.WARN.INVALID_JWT_FORMAT.resolveIdentifierString());
            } catch (AssertionError e) {
                // If first assertion fails, the second must pass
                LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                        JWTValidationLogMessages.WARN.FAILED_TO_DECODE_JWT.resolveIdentifierString());
            }
        }

        @Test
        @DisplayName("Should handle invalid JSON")
        void shouldHandleInvalidJson() {
            String invalidHeader = Base64.getUrlEncoder().withoutPadding().encodeToString("not json".getBytes(StandardCharsets.UTF_8));
            String invalidToken = invalidHeader + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            // When decoding a token with invalid JSON, it should throw a TokenValidationException
            TokenValidationException exception = assertThrows(TokenValidationException.class, () -> parser.decode(invalidToken),
                    "Should throw TokenValidationException for token with invalid JSON");

            // Verify the exception has a valid event type
            assertNotNull(exception.getEventType(), "Exception should have an event type");
        }
    }

    /**
     * The token is split with trailing empty segments kept, so a trailing dot adds a part instead of
     * being silently dropped, and a JWS whose signature segment is empty stays rejected. Both
     * rejections are accounted for according to the decode mode: the normal decode logs one WARN
     * and counts once, a quiet decode only counts, an opaque decode does neither.
     */
    @Nested
    @DisplayName("Empty Segment Tests (V-17b)")
    class EmptySegmentTests {

        static Stream<Arguments> emptySegmentRejections() {
            return Stream.of(
                    Arguments.of("valid token with a trailing dot", VALID_TOKEN + ".",
                            EventType.INVALID_JWT_FORMAT, JWTValidationLogMessages.WARN.INVALID_JWT_FORMAT, ""),
                    Arguments.of("empty signature segment (h.p.)", ENCODED_HEADER + "." + ENCODED_PAYLOAD + ".",
                            EventType.INVALID_JWT_FORMAT, JWTValidationLogMessages.WARN.INVALID_JWT_FORMAT,
                            "empty signature segment"));
        }

        static Stream<Arguments> modeMatrix() {
            return ParserDecodeMode.crossProduct(emptySegmentRejections());
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("modeMatrix")
        @DisplayName("Should reject the token as INVALID_JWT_FORMAT, accounted for according to the decode mode")
        void shouldRejectAndAccountPerDecodeMode(ParserDecodeMode mode, String site, String token,
                EventType eventType, LogRecord warning, String expectedMessageFragment) {
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser countingParser = NonValidatingJwtParser.builder().securityEventCounter(counter).build();

            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> mode.decode(countingParser, token));

            mode.assertAccounted(ex, counter, eventType, warning, site);
            assertTrue(ex.getMessage().contains(expectedMessageFragment),
                    "Rejection for " + site + " must come from its guard, but was: " + ex.getMessage());
        }

        @Test
        @DisplayName("Should pass the part count for an empty header segment and fail at the decode stage")
        void shouldReachDecodeStageForInteriorEmptySegment() {
            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> parser.decode("." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE));

            assertEquals(EventType.FAILED_TO_DECODE_JWT, ex.getEventType(),
                    "A non-trailing empty segment is a decode failure, not a part-count failure");
        }
    }

    @Nested
    @DisplayName("Missing Field Tests")
    class MissingFieldTests {

        @Test
        @DisplayName("Should handle missing issuer")
        void shouldHandleMissingIssuer() {
            String payloadWithoutIssuer = "{\"sub\":\"1234567890\",\"name\":\"John Doe\",\"exp\":1735689600}";
            String encodedPayloadWithoutIssuer = Base64.getUrlEncoder().withoutPadding().encodeToString(payloadWithoutIssuer.getBytes(StandardCharsets.UTF_8));
            String tokenWithoutIssuer = ENCODED_HEADER + "." + encodedPayloadWithoutIssuer + "." + ENCODED_SIGNATURE;

            // When decoding a token without issuer, it should not throw an exception
            DecodedJwt jwt = parser.decode(tokenWithoutIssuer);

            // Verify issuer is not present
            assertFalse(jwt.getIssuer().isPresent(), "Issuer should not be present");
            assertEquals(tokenWithoutIssuer, jwt.rawToken(), "Raw validation should match the original validation");
        }

        @Test
        @DisplayName("Should handle missing kid")
        void shouldHandleMissingKid() {
            String headerWithoutKid = "{\"alg\":\"RS256\",\"typ\":\"JWT\"}";
            String encodedHeaderWithoutKid = Base64.getUrlEncoder().withoutPadding().encodeToString(headerWithoutKid.getBytes(StandardCharsets.UTF_8));
            String tokenWithoutKid = encodedHeaderWithoutKid + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            // When decoding a token without kid, it should not throw an exception
            DecodedJwt jwt = parser.decode(tokenWithoutKid);

            // Verify kid is not present
            assertFalse(jwt.getKid().isPresent(), "Key ID should not be present");
            assertEquals(tokenWithoutKid, jwt.rawToken(), "Raw validation should match the original validation");
        }
    }

    @Nested
    @DisplayName("Token Size Tests")
    class TokenSizeTests {

        // The raw token size limit the parser applies is pinned in EffectiveSizeLimitTests below.

        @Test
        @DisplayName("Should count DECODED_PART_SIZE_EXCEEDED event")
        void shouldCountDecodedPartSizeExceededEvent() {
            // Create a validation with a very large decoded part (header)
            // Make sure it's larger than the max payload size
            String largeJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"test-key-id\",\"data\":\""
                    + "a".repeat(ParserConfig.DEFAULT_MAX_PAYLOAD_SIZE + 1000) + "\"}";

            byte[] decodedBytes = largeJson.getBytes(StandardCharsets.UTF_8);

            String encodedLargeHeader = Base64.getUrlEncoder().withoutPadding().encodeToString(decodedBytes);
            String tokenWithLargeHeader = encodedLargeHeader + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            // Create a parser with a security event counter we can check and a custom config with a small max payload size
            // but a large max validation size to ensure the validation passes the validation size check
            SecurityEventCounter counter = new SecurityEventCounter();
            ParserConfig config = ParserConfig.builder()
                    .maxPayloadSize(1024) // Use a small max payload size to ensure our test data exceeds it
                    .maxTokenSize(100000) // Use a large max validation size to ensure the validation passes the validation size check
                    .build();
            NonValidatingJwtParser testParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(config)
                    .build();

            // When decoding a token with a large decoded part, it should throw a TokenValidationException
            TokenValidationException exception = assertThrows(TokenValidationException.class, () -> testParser.decode(tokenWithLargeHeader),
                    "Should throw TokenValidationException for token with large decoded part");

            // Verify the exception has the correct event type
            assertEquals(EventType.DECODED_PART_SIZE_EXCEEDED, exception.getEventType(),
                    "Exception should have DECODED_PART_SIZE_EXCEEDED event type");

            // Check the event count
            assertEquals(1, counter.getCount(SecurityEventCounter.EventType.DECODED_PART_SIZE_EXCEEDED),
                    "Should count DECODED_PART_SIZE_EXCEEDED event");

            // Verify log message
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.DECODED_PART_SIZE_EXCEEDED.resolveIdentifierString());
        }
    }

    /**
     * A JWS header DSL-JSON cannot bind (a string-valued {@code epk} carrying raw CR/LF and forged
     * log text) fails in the token-parts decode step. DSL-JSON's parse-error message quotes the
     * input around the failure position, so the raw header bytes must stay out of the exception
     * message and the WARN, while the cause chain is kept. The same step decodes the inner JWS of
     * a decrypted JWE.
     */
    @Nested
    @DisplayName("JWS Token-Parts Decode Failure Sanitization")
    class TokenPartsDecodeFailureSanitization {

        /** DSL-JSON quotes about 20 bytes either side of the failure position, so keep the marker short. */
        private static final String FORGED_TEXT = "WARN forged";

        private SecurityEventCounter counter;
        private NonValidatingJwtParser sanitizingParser;
        private String malformedHeaderJws;

        @BeforeEach
        void setUpParser() {
            counter = new SecurityEventCounter();
            sanitizingParser = NonValidatingJwtParser.builder().securityEventCounter(counter).build();
            String headerJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"epk\":\"\r\n" + FORGED_TEXT + "\"}";
            malformedHeaderJws = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                    + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;
        }

        @Test
        @DisplayName("The exception message carries no raw header text while the cause chain is kept")
        void exceptionMessageShouldNotCarryRawHeaderText() {
            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> sanitizingParser.decode(malformedHeaderJws));

            assertEquals(EventType.FAILED_TO_DECODE_JWT, ex.getEventType());
            assertNotNull(ex.getCause(), "The DSL-JSON failure must stay on the cause chain");
            assertTrue(ex.getCause().getMessage().contains("\r\n" + FORGED_TEXT),
                    "Non-vacuity: the DSL-JSON message must quote the raw CR/LF and forged header text: "
                            + ex.getCause().getMessage());
            assertFalse(ex.getMessage().contains(FORGED_TEXT), ex.getMessage());
            assertFalse(ex.getMessage().contains("\r") || ex.getMessage().contains("\n"), ex.getMessage());
        }

        @Test
        @DisplayName("A normal decode logs one WARN free of the raw header text and counts once")
        void normalDecodeShouldLogSanitizedWarnOnce() {
            assertThrows(TokenValidationException.class, () -> sanitizingParser.decode(malformedHeaderJws));

            assertEquals(1, counter.getCount(EventType.FAILED_TO_DECODE_JWT));
            var warnings = TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN);
            assertEquals(1, warnings.size(), "Exactly one WARN");
            var warning = warnings.getFirst();
            assertTrue(warning.getMessage().contains(
                    JWTValidationLogMessages.WARN.FAILED_TO_DECODE_JWT.resolveIdentifierString()), warning.getMessage());
            assertFalse(warning.getMessage().contains(FORGED_TEXT), warning.getMessage());
            assertFalse(warning.getMessage().contains("\r") || warning.getMessage().contains("\n"),
                    warning.getMessage());
            assertNull(warning.getThrown(), "The WARN must not attach the DSL-JSON exception quoting raw header text");
        }

        @Test
        @DisplayName("A quiet decode counts once but does not log")
        void quietDecodeShouldCountButNotLog() {
            assertThrows(TokenValidationException.class, () -> sanitizingParser.decodeQuietly(malformedHeaderJws));

            assertEquals(1, counter.getCount(EventType.FAILED_TO_DECODE_JWT));
            assertTrue(TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN).isEmpty());
        }

        @Test
        @DisplayName("An opaque decode neither logs nor counts")
        void opaqueDecodeShouldNotLogOrCount() {
            assertThrows(TokenValidationException.class, () -> sanitizingParser.decodeOpaqueToken(malformedHeaderJws));

            assertEquals(0, counter.getCount(EventType.FAILED_TO_DECODE_JWT));
            assertTrue(TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN).isEmpty());
        }
    }

    /**
     * A JWS whose header is the JSON literal {@code null}, or whose header or payload part is not
     * valid Base64Url, is rejected as {@code FAILED_TO_DECODE_JWT} and accounted for exactly once
     * according to the decode mode: the normal decode logs and counts, a quiet decode only counts,
     * an opaque decode does neither.
     */
    @Nested
    @DisplayName("Undecodable Part Accounting per Decode Mode")
    class UndecodablePartAccounting {

        /** {@code '*'} lies outside the Base64Url alphabet, so the JDK decoder rejects the part. */
        private static final String INVALID_BASE64URL_PART = "eyJ*bGciOiJSUzI1NiJ9";

        private SecurityEventCounter counter;
        private NonValidatingJwtParser accountingParser;

        @BeforeEach
        void setUpParser() {
            counter = new SecurityEventCounter();
            accountingParser = NonValidatingJwtParser.builder().securityEventCounter(counter).build();
        }

        static Stream<Arguments> undecodableTokens() {
            String nullHeader = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString("null".getBytes(StandardCharsets.UTF_8));
            return Stream.of(
                    Arguments.of("JSON null header",
                            nullHeader + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE, false),
                    Arguments.of("invalid Base64Url header",
                            INVALID_BASE64URL_PART + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE, true),
                    Arguments.of("invalid Base64Url payload",
                            ENCODED_HEADER + "." + INVALID_BASE64URL_PART + "." + ENCODED_SIGNATURE, true));
        }

        private static void assertRejection(TokenValidationException ex, String site, boolean decoderCause) {
            assertEquals(EventType.FAILED_TO_DECODE_JWT, ex.getEventType(), site);
            if (decoderCause) {
                assertInstanceOf(IllegalArgumentException.class, ex.getCause(),
                        "Non-vacuity: the part must be rejected by the Base64Url decoder: " + site);
                assertEquals("Failed to decode Base64Url part: invalid Base64Url encoding", ex.getMessage(), site);
                assertFalse(ex.getMessage().contains(INVALID_BASE64URL_PART), ex.getMessage());
            }
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("undecodableTokens")
        @DisplayName("A normal decode logs one WARN without a throwable and counts once")
        void normalDecodeShouldLogAndCountOnce(String site, String token, boolean decoderCause) {
            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> accountingParser.decode(token));

            assertRejection(ex, site, decoderCause);
            assertEquals(1, counter.getCount(EventType.FAILED_TO_DECODE_JWT), "Counted exactly once: " + site);
            var warnings = TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN);
            assertEquals(1, warnings.size(), "Exactly one WARN: " + site);
            var warning = warnings.getFirst();
            assertTrue(warning.getMessage().contains(
                    JWTValidationLogMessages.WARN.FAILED_TO_DECODE_JWT.resolveIdentifierString()), warning.getMessage());
            assertFalse(warning.getMessage().contains(INVALID_BASE64URL_PART), warning.getMessage());
            assertNull(warning.getThrown(), "The WARN must not attach the decoder exception: " + site);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("undecodableTokens")
        @DisplayName("A quiet decode counts once but does not log")
        void quietDecodeShouldCountButNotLog(String site, String token, boolean decoderCause) {
            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> accountingParser.decodeQuietly(token));

            assertRejection(ex, site, decoderCause);
            assertEquals(1, counter.getCount(EventType.FAILED_TO_DECODE_JWT), "Counted exactly once: " + site);
            assertTrue(TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN).isEmpty(),
                    "No WARN may be written: " + site);
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("undecodableTokens")
        @DisplayName("An opaque decode neither logs nor counts")
        void opaqueDecodeShouldNotLogOrCount(String site, String token, boolean decoderCause) {
            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> accountingParser.decodeOpaqueToken(token));

            assertRejection(ex, site, decoderCause);
            assertEquals(0, counter.getCount(EventType.FAILED_TO_DECODE_JWT), "Not counted: " + site);
            assertTrue(TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN).isEmpty(),
                    "No WARN may be written: " + site);
        }
    }

    /**
     * An oversized decoded part and a nesting-depth or array-size violation are accounted for
     * according to the decode mode: the normal decode logs one WARN and counts once, a quiet decode
     * only counts, an opaque decode does neither. The event type is the same in every mode.
     */
    @Nested
    @DisplayName("Size and Structural-Bounds Accounting per Decode Mode")
    class BoundsRejectionAccounting {

        private static final ParserConfig SMALL_BOUNDS = ParserConfig.builder()
                .maxPayloadSize(5000)
                .maxTokenSize(100000)
                .maxNestingDepth(5)
                .maxArraySize(10)
                .build();

        static Stream<Arguments> boundsRejections() {
            String oversizedHeader = "{\"alg\":\"RS256\",\"data\":\"" + "a".repeat(6000) + "\"}";
            String deepHeader = "{\"alg\":\"RS256\",\"n\":{\"n\":{\"n\":{\"n\":{\"n\":{}}}}}}";
            String hidden = "{\"alg\":\"RS256\",\"zz\":1\",\"epk\":{\"kty\":\"EC\",\"%s\":%s";
            StringBuilder arrayHeader = new StringBuilder("{\"alg\":\"RS256\",\"a\":[0");
            for (int i = 1; i < 20; i++) {
                arrayHeader.append(',').append(i);
            }
            arrayHeader.append("]}");
            return Stream.of(
                    Arguments.of("oversized decoded part", jws(oversizedHeader),
                            EventType.DECODED_PART_SIZE_EXCEEDED,
                            JWTValidationLogMessages.WARN.DECODED_PART_SIZE_EXCEEDED),
                    Arguments.of("nesting depth exceeded", jws(deepHeader),
                            EventType.JSON_STRUCTURE_BOUNDS_EXCEEDED,
                            JWTValidationLogMessages.WARN.JSON_STRUCTURE_BOUNDS_EXCEEDED),
                    Arguments.of("nesting hidden behind a stray quote", jws(hidden.formatted("d", "[".repeat(4000))),
                            EventType.FAILED_TO_DECODE_JWT,
                            JWTValidationLogMessages.WARN.FAILED_TO_DECODE_JWT),
                    Arguments.of("nesting of an unknown member hidden behind a stray quote",
                            jws(hidden.formatted("zz", "[".repeat(4000))),
                            EventType.FAILED_TO_DECODE_JWT,
                            JWTValidationLogMessages.WARN.FAILED_TO_DECODE_JWT),
                    Arguments.of("array size exceeded", jws(arrayHeader.toString()),
                            EventType.JSON_STRUCTURE_BOUNDS_EXCEEDED,
                            JWTValidationLogMessages.WARN.JSON_STRUCTURE_BOUNDS_EXCEEDED));
        }

        static Stream<Arguments> modeMatrix() {
            return ParserDecodeMode.crossProduct(boundsRejections());
        }

        private static String jws(String headerJson) {
            return Base64.getUrlEncoder().withoutPadding().encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
                    + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("modeMatrix")
        @DisplayName("The rejection is logged and counted according to the decode mode")
        void shouldAccountPerDecodeMode(ParserDecodeMode mode, String site, String token,
                EventType eventType, LogRecord warning) {
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser boundedParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(SMALL_BOUNDS)
                    .build();

            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> mode.decode(boundedParser, token));

            mode.assertAccounted(ex, counter, eventType, warning, site);
        }
    }

    /**
     * The parser bounds the raw token by the effective limit: a 5-part compact JWE by
     * {@link JweDecryptionConfig#getMaxEncryptedTokenSize()} when JWE is configured, every other token
     * by {@link ParserConfig#getMaxTokenSize()}. A token above its limit is a typed
     * {@code TOKEN_SIZE_EXCEEDED} rejection accounted for according to the decode mode, never an
     * unchecked exception.
     */
    @Nested
    @DisplayName("Effective Size Limit Tests")
    class EffectiveSizeLimitTests {

        private static final int JWS_LIMIT = ParserConfig.DEFAULT_MAX_TOKEN_SIZE;
        private static final int JWE_LIMIT = JweDecryptionConfig.DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE;

        private static JweDecryptionConfig jweConfig() {
            return JweDecryptionConfig.builder()
                    .defaultDecryptionKey(InMemoryKeyMaterialHandler.getDefaultPrivateKey(
                            InMemoryKeyMaterialHandler.Algorithm.RS256))
                    .build();
        }

        private static NonValidatingJwtParser parser(SecurityEventCounter counter, boolean jweEnabled) {
            var builder = NonValidatingJwtParser.builder().securityEventCounter(counter);
            if (jweEnabled) {
                builder.jweDecryptionConfig(jweConfig());
            }
            return builder.build();
        }

        /**
         * @return a token of exactly {@code totalBytes} ASCII bytes made of {@code parts} dot-separated
         *         segments; only the size and the part count matter, the content is not decodable
         */
        private static String tokenOf(int totalBytes, int parts) {
            String tail = ".b".repeat(parts - 1);
            return "a".repeat(totalBytes - tail.length()) + tail;
        }

        static Stream<Arguments> oversizedTokens() {
            return Stream.of(
                    Arguments.of("3-part JWS above maxTokenSize, JWE configured", true,
                            tokenOf(JWS_LIMIT + 1, 3), JWS_LIMIT),
                    Arguments.of("5-part JWE above maxEncryptedTokenSize", true,
                            tokenOf(JWE_LIMIT + 1, 5), JWE_LIMIT),
                    Arguments.of("5-part token above maxTokenSize, JWE not configured", false,
                            tokenOf(JWS_LIMIT + 1, 5), JWS_LIMIT),
                    Arguments.of("6-part token above maxTokenSize, JWE configured", true,
                            tokenOf(JWS_LIMIT + 1, 6), JWS_LIMIT));
        }

        static Stream<Arguments> modeMatrix() {
            return ParserDecodeMode.crossProduct(oversizedTokens());
        }

        @ParameterizedTest(name = "{0}: {1}")
        @MethodSource("modeMatrix")
        @DisplayName("A token above its effective limit is a typed TOKEN_SIZE_EXCEEDED rejection")
        void shouldRejectTokenAboveEffectiveLimit(ParserDecodeMode mode, String site, boolean jweEnabled,
                String token, int expectedLimit) {
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser sizeParser = parser(counter, jweEnabled);

            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> mode.decode(sizeParser, token),
                    "An oversized token must be a declared rejection, not an IllegalArgumentException: " + site);

            mode.assertAccounted(ex, counter, EventType.TOKEN_SIZE_EXCEEDED,
                    JWTValidationLogMessages.WARN.TOKEN_SIZE_EXCEEDED, site);
            assertEquals("Token size %d exceeds maximum %d".formatted(token.length(), expectedLimit),
                    ex.getMessage(), site);
        }

        @Test
        @DisplayName("A 5-part token at maxEncryptedTokenSize passes the size check when JWE is configured")
        void shouldPassFivePartTokenAtJweLimit() {
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser sizeParser = parser(counter, true);
            String token = tokenOf(JWE_LIMIT, 5);

            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> sizeParser.decode(token),
                    "The undecodable segments must still be rejected after the size check");

            assertNotEquals(EventType.TOKEN_SIZE_EXCEEDED, ex.getEventType(),
                    "A JWE of exactly maxEncryptedTokenSize bytes is within the limit");
            assertEquals(0, counter.getCount(EventType.TOKEN_SIZE_EXCEEDED));
        }

        @Test
        @DisplayName("A valid JWE larger than maxTokenSize and within maxEncryptedTokenSize decodes")
        void shouldDecodeValidJweAboveJwsLimit() {
            StringBuilder payload = new StringBuilder("{\"sub\":\"1234567890\",\"iss\":\"https://example.com\"");
            for (int i = 0; i < 5; i++) {
                payload.append(",\"pad").append(i).append("\":\"").append("p".repeat(1000)).append('"');
            }
            payload.append('}');
            String innerJws = ENCODED_HEADER + "." + Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(payload.toString().getBytes(StandardCharsets.UTF_8)) + "." + ENCODED_SIGNATURE;
            var keyPair = JweTestTokenFactory.generateRsaKeyPair();
            String jwe = JweTestTokenFactory.encryptAsJwe(innerJws, keyPair.getPublic(), "RSA-OAEP", "A256GCM", null);
            assertTrue(innerJws.length() <= JWS_LIMIT,
                    "Non-vacuity: the inner JWS must stay within maxTokenSize, was " + innerJws.length());
            assertTrue(jwe.length() > JWS_LIMIT && jwe.length() <= JWE_LIMIT,
                    "Non-vacuity: the JWE must lie between the two limits, was " + jwe.length());
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser jweParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .jweDecryptionConfig(JweDecryptionConfig.builder()
                            .defaultDecryptionKey(keyPair.getPrivate())
                            .build())
                    .build();

            DecodedJwt decoded = jweParser.decode(jwe);

            assertEquals("1234567890", decoded.body().getString("sub").orElse(""));
            assertEquals(jwe, decoded.rawToken(), "The raw token is the presented JWE");
            assertEquals(0, counter.getCount(EventType.TOKEN_SIZE_EXCEEDED));
        }

        @Test
        @DisplayName("A 3-part token of exactly maxTokenSize passes, and a limit one byte smaller rejects it")
        void shouldBoundThreePartTokenByMaxTokenSize() {
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser atLimit = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(ParserConfig.builder().maxTokenSize(VALID_TOKEN.length()).build())
                    .build();
            NonValidatingJwtParser belowLimit = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(ParserConfig.builder().maxTokenSize(VALID_TOKEN.length() - 1).build())
                    .build();

            assertEquals(VALID_TOKEN, atLimit.decode(VALID_TOKEN).rawToken());
            TokenValidationException ex = assertThrows(TokenValidationException.class,
                    () -> belowLimit.decode(VALID_TOKEN));

            assertEquals(EventType.TOKEN_SIZE_EXCEEDED, ex.getEventType());
            assertEquals(1, counter.getCount(EventType.TOKEN_SIZE_EXCEEDED));
        }
    }

    /**
     * The three decode modes of {@link NonValidatingJwtParser} and the accounting each one owes a
     * rejection: {@code NORMAL} logs one WARN and counts once, {@code QUIET} counts once without a
     * WARN, {@code OPAQUE} neither logs nor counts.
     */
    enum ParserDecodeMode {
        NORMAL(true, true),
        QUIET(false, true),
        OPAQUE(false, false);

        private final boolean logs;
        private final boolean counts;

        ParserDecodeMode(boolean logs, boolean counts) {
            this.logs = logs;
            this.counts = counts;
        }

        /**
         * Prefixes every row of {@code rows} with each decode mode.
         *
         * @param rows the rejection rows
         * @return one row per mode and rejection, the mode first
         */
        static Stream<Arguments> crossProduct(Stream<Arguments> rows) {
            var materialized = rows.toList();
            return Stream.of(values()).flatMap(mode -> materialized.stream().map(row -> {
                Object[] original = row.get();
                Object[] prefixed = new Object[original.length + 1];
                prefixed[0] = mode;
                System.arraycopy(original, 0, prefixed, 1, original.length);
                return Arguments.of(prefixed);
            }));
        }

        DecodedJwt decode(NonValidatingJwtParser parser, String token) {
            return switch (this) {
                case NORMAL -> parser.decode(token);
                case QUIET -> parser.decodeQuietly(token);
                case OPAQUE -> parser.decodeOpaqueToken(token);
            };
        }

        /**
         * Asserts the rejection carries {@code eventType}, is counted exactly once when this mode
         * counts and never otherwise, and is the single WARN when this mode logs and absent otherwise.
         */
        void assertAccounted(TokenValidationException ex, SecurityEventCounter counter, EventType eventType,
                LogRecord warning, String site) {
            assertEquals(eventType, ex.getEventType(), site);
            assertEquals(counts ? 1 : 0, counter.getCount(eventType),
                    (counts ? "Counted exactly once in " : "Not counted in ") + this + ": " + site);
            var warnings = TestLoggerFactory.getTestHandler().resolveLogMessages(TestLogLevel.WARN);
            if (logs) {
                assertEquals(1, warnings.size(), "Exactly one WARN in " + this + ": " + site);
                assertTrue(warnings.getFirst().getMessage().contains(warning.resolveIdentifierString()),
                        warnings.getFirst().getMessage());
            } else {
                assertTrue(warnings.isEmpty(), "No WARN may be written in " + this + ": " + site);
            }
        }
    }

    @Nested
    @DisplayName("Builder Tests")
    class BuilderTests {

        @Test
        @DisplayName("Should throw NullPointerException when securityEventCounter is not set")
        void shouldThrowWhenSecurityEventCounterNotSet() {
            var builder = NonValidatingJwtParser.builder();
            assertThrows(NullPointerException.class, builder::build);
        }
    }

    @Nested
    @DisplayName("Security Event Tests")
    class SecurityEventTests {

        @Test
        @DisplayName("Should count FAILED_TO_DECODE_JWT event")
        void shouldCountFailedToDecodeJwtEvent() {
            // Create a parser with a security event counter we can check
            SecurityEventCounter counter = new SecurityEventCounter();
            NonValidatingJwtParser testParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .build();

            // When - try to decode an invalid validation that will cause a general decoding failure
            // Create a validation with 3 parts but invalid Base64 in the middle part to trigger a JSON parsing exception
            String invalidToken = "eyJhbGciOiJIUzI1NiJ9.invalid_base64_payload.signature";

            // When decoding an invalid token, it should throw a TokenValidationException
            TokenValidationException exception = assertThrows(TokenValidationException.class, () -> testParser.decode(invalidToken),
                    "Should throw TokenValidationException for token with invalid Base64 encoding");

            // Verify the exception has the correct event type
            assertEquals(EventType.FAILED_TO_DECODE_JWT, exception.getEventType(),
                    "Exception should have FAILED_TO_DECODE_JWT event type");

            // Verify the counter was incremented
            assertEquals(1, counter.getCount(SecurityEventCounter.EventType.FAILED_TO_DECODE_JWT),
                    "Should count FAILED_TO_DECODE_JWT event");
        }

        // TOKEN_SIZE_EXCEEDED raised by the parser is pinned per decode mode in EffectiveSizeLimitTests
    }

    @Nested
    @DisplayName("Security Measures Tests")
    class SecurityMeasuresTest {

        @Test
        @DisplayName("Should respect JSON depth limits")
        void shouldRespectJsonDepthLimits() {
            // Create a deeply nested JSON structure that exceeds the max depth
            StringBuilder nestedJson = new StringBuilder("{");
            for (int i = 0; i < 20; i++) { // Create deep nesting
                nestedJson.append("\"level").append(i).append("\":{");
            }
            // Close all the nested objects
            nestedJson.append("}".repeat(20));

            String encodedNestedJson = Base64.getUrlEncoder().withoutPadding().encodeToString(nestedJson.toString().getBytes(StandardCharsets.UTF_8));
            String tokenWithDeepJson = encodedNestedJson + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            // When decoding a token with JSON exceeding max depth, it should throw a TokenValidationException
            TokenValidationException exception = assertThrows(TokenValidationException.class, () -> parser.decode(tokenWithDeepJson),
                    "Should throw TokenValidationException for token with JSON exceeding max depth");

            // Verify the exception has a valid event type
            assertNotNull(exception.getEventType(), "Exception should have an event type");
        }

        @Test
        @DisplayName("Should handle large JSON arrays")
        void shouldHandleLargeJsonArrays() {
            // Create a JSON with a large array and required alg field
            StringBuilder largeArrayJson = new StringBuilder("{\"alg\":\"RS256\",\"array\":[");
            for (int i = 0; i < 99; i++) { // Create reasonably sized array
                if (i > 0) {
                    largeArrayJson.append(",");
                }
                largeArrayJson.append("\"item").append(i).append("\"");
            }
            largeArrayJson.append("]}");

            String encodedLargeArrayJson = Base64.getUrlEncoder().withoutPadding().encodeToString(largeArrayJson.toString().getBytes(StandardCharsets.UTF_8));
            String tokenWithLargeArray = encodedLargeArrayJson + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            // When decoding a token with large JSON array within limits, it should not throw an exception
            DecodedJwt result = parser.decode(tokenWithLargeArray);

            // Verify the array was parsed correctly
            var header = result.header();
            assertNotNull(header, "Header should be present");
            assertNotNull(header.alg(), "Algorithm should be present");
            // Note: With new header structure, the array would be in the body, not header
        }

        @Test
        @DisplayName("Should handle large JSON strings")
        void shouldHandleLargeJsonStrings() {
            // Create a JSON with a large string and required alg field
            String largeStringJson = "{\"alg\":\"RS256\",\"largeString\":\"" + "a".repeat(ParserConfig.DEFAULT_MAX_STRING_LENGTH - 100) + "\"}";

            String encodedLargeStringJson = Base64.getUrlEncoder().withoutPadding().encodeToString(largeStringJson.getBytes(StandardCharsets.UTF_8));
            String tokenWithLargeString = encodedLargeStringJson + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            // When decoding a token with large JSON string within limits, it should not throw an exception
            DecodedJwt result = parser.decode(tokenWithLargeString);

            // Verify the string was parsed correctly
            var header = result.header();
            assertNotNull(header, "Header should be present");
            assertNotNull(header.alg(), "Algorithm should be present");
            // Note: With new header structure, the large string would be in the body, not header
        }

        @Test
        @DisplayName("Should reject a mapped JSON string value longer than maxStringLength")
        void shouldRejectOverLimitJsonString() {
            // A mapped string value (kid) one byte past the DSL-JSON maxStringLength (4 KB) must be
            // rejected. The value goes in a mapped field so DSL-JSON reads it into the string buffer
            // (unmapped fields are skipped without buffering); maxPayloadSize is raised well above the
            // string so the string-length limit — not the payload-size limit — is the check that fires.
            SecurityEventCounter counter = new SecurityEventCounter();
            ParserConfig config = ParserConfig.builder()
                    .maxStringLength(ParserConfig.DEFAULT_MAX_STRING_LENGTH)
                    .maxPayloadSize(ParserConfig.DEFAULT_MAX_STRING_LENGTH * 4)
                    .maxTokenSize(ParserConfig.DEFAULT_MAX_STRING_LENGTH * 8)
                    .build();
            NonValidatingJwtParser overLimitParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(config)
                    .build();

            String overLimitKid = "a".repeat(ParserConfig.DEFAULT_MAX_STRING_LENGTH + 1);
            String overLimitJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"" + overLimitKid + "\"}";
            String encodedOverLimit = Base64.getUrlEncoder().withoutPadding().encodeToString(overLimitJson.getBytes(StandardCharsets.UTF_8));
            String tokenWithOverLimitString = encodedOverLimit + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> overLimitParser.decode(tokenWithOverLimitString),
                    "A JSON string exceeding maxStringLength must be rejected");
            assertEquals(EventType.FAILED_TO_DECODE_JWT, exception.getEventType(),
                    "An over-limit string must be rejected as a decode failure");
            assertEquals(1, counter.getCount(EventType.FAILED_TO_DECODE_JWT),
                    "Should count the FAILED_TO_DECODE_JWT event exactly once");
        }

        @Test
        @DisplayName("Should reject a payload whose nesting depth exceeds maxNestingDepth")
        void shouldRejectJsonExceedingMaxNestingDepth() {
            SecurityEventCounter counter = new SecurityEventCounter();
            ParserConfig config = ParserConfig.builder().maxNestingDepth(3).build();
            NonValidatingJwtParser boundedParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(config)
                    .build();

            // Five levels of object nesting — two past the configured max of 3.
            String deepJson = "{\"a\":{\"b\":{\"c\":{\"d\":{\"e\":1}}}}}";
            String encodedDeep = Base64.getUrlEncoder().withoutPadding().encodeToString(deepJson.getBytes(StandardCharsets.UTF_8));
            String tokenWithDeepHeader = encodedDeep + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> boundedParser.decode(tokenWithDeepHeader),
                    "A payload nested deeper than maxNestingDepth must be rejected");
            assertEquals(EventType.JSON_STRUCTURE_BOUNDS_EXCEEDED, exception.getEventType(),
                    "Over-depth nesting must fail closed with a typed structural-bounds rejection");
            assertEquals(1, counter.getCount(EventType.JSON_STRUCTURE_BOUNDS_EXCEEDED),
                    "Should count the structural-bounds rejection exactly once");
        }

        @Test
        @DisplayName("Should reject a payload whose array size exceeds maxArraySize")
        void shouldRejectJsonArrayExceedingMaxArraySize() {
            SecurityEventCounter counter = new SecurityEventCounter();
            ParserConfig config = ParserConfig.builder().maxArraySize(5).build();
            NonValidatingJwtParser boundedParser = NonValidatingJwtParser.builder()
                    .securityEventCounter(counter)
                    .config(config)
                    .build();

            // A ten-element array — twice the configured max of 5.
            String arrayJson = "{\"arr\":[1,2,3,4,5,6,7,8,9,10]}";
            String encodedArray = Base64.getUrlEncoder().withoutPadding().encodeToString(arrayJson.getBytes(StandardCharsets.UTF_8));
            String tokenWithLargeArrayHeader = encodedArray + "." + ENCODED_PAYLOAD + "." + ENCODED_SIGNATURE;

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> boundedParser.decode(tokenWithLargeArrayHeader),
                    "A payload with an array larger than maxArraySize must be rejected");
            assertEquals(EventType.JSON_STRUCTURE_BOUNDS_EXCEEDED, exception.getEventType(),
                    "Over-size arrays must fail closed with a typed structural-bounds rejection");
            assertEquals(1, counter.getCount(EventType.JSON_STRUCTURE_BOUNDS_EXCEEDED),
                    "Should count the structural-bounds rejection exactly once");
        }
    }
}
