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
package de.cuioss.sheriff.token.validation.pipeline.validator;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.RefreshTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.TokenValidationRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the token type check of {@link TokenHeaderValidator}: the refusal of a {@code typ} that names another kind
 * of token, the scope of the issuer's expected token type, and what a refusal logs and counts. The verdicts of
 * the public entry points for every kind of token are stated by
 * {@link de.cuioss.sheriff.token.validation.TokenKindMatrixTest}.
 */
@EnableTestLogger(warn = TokenHeaderValidator.class)
@DisplayName("TokenHeaderValidator token type check")
class TokenHeaderValidatorTokenKindTest {

    private static final AccessTokenRequest ACCESS_TOKEN_REQUEST = AccessTokenRequest.of("test");
    private static final IdTokenRequest ID_TOKEN_REQUEST = IdTokenRequest.of("test");
    private static final RefreshTokenRequest REFRESH_TOKEN_REQUEST = RefreshTokenRequest.of("test");
    private static final String AT_JWT = "at+jwt";
    private static final String LOGOUT_JWT = "logout+jwt";
    private static final String NOT_COUNTED = "No refusal should be counted";

    private final SecurityEventCounter securityEventCounter = new SecurityEventCounter();

    static Stream<TokenValidationRequest> otherRequests() {
        return Stream.of(ID_TOKEN_REQUEST, REFRESH_TOKEN_REQUEST);
    }

    @ParameterizedTest
    @CsvSource({"ACCESS_TOKEN,access token", "ID_TOKEN,ID token", "REFRESH_TOKEN,refresh token"})
    @DisplayName("Names every kind of token by one label, which the check of the logout event uses too")
    void shouldLabelEveryKind(TokenType kind, String label) {
        assertEquals(label, TokenHeaderValidator.labelOf(kind));
    }

    @Test
    @DisplayName("Has a label for every kind of token there is")
    void shouldLabelAllKinds() {
        for (TokenType kind : TokenType.values()) {
            assertFalse(TokenHeaderValidator.labelOf(kind).isBlank(), kind.name());
        }
    }

    private TokenHeaderValidator validator(@Nullable String expectedTokenType) {
        var issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("test-issuer")
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                .audienceValidationDisabled(true);
        if (expectedTokenType != null) {
            issuerConfig.expectedTokenType(expectedTokenType);
        }
        return new TokenHeaderValidator(issuerConfig.build(), securityEventCounter);
    }

    private static DecodedJwt typed(@Nullable String typ) {
        var header = new JwtHeader("RS256", typ, "key-1", null, null, null, null, null, null, null);
        return new DecodedJwt(header, new MapRepresentation(Map.of()), "fake-signature",
                new String[]{"header", "payload", "signature"}, "header.payload.signature");
    }

    private void assertRefused(TokenHeaderValidator validator, DecodedJwt decodedJwt,
            TokenValidationRequest request, String expectedMessage) {
        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> validator.validate(decodedJwt, request), "The token type should be refused");

        assertEquals(EventType.TOKEN_TYPE_MISMATCH, refused.getEventType(), "The refusal should name the token type");
        assertEquals(expectedMessage, refused.getMessage(), "The message should name both types");
        assertEquals(1, securityEventCounter.getCount(EventType.TOKEN_TYPE_MISMATCH),
                "The refusal should be counted once");
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                JWTValidationLogMessages.WARN.TOKEN_TYPE_MISMATCH.resolveIdentifierString() + ": " + expectedMessage);
    }

    @Nested
    @DisplayName("A typ that names another kind of token")
    class ForeignType {

        @ParameterizedTest(name = "typ \"{0}\"")
        @ValueSource(strings = {"logout+jwt", "dpop+jwt", "secevent+jwt", "token-introspection+jwt"})
        @DisplayName("is refused for an access token request and names the expected kind")
        void shouldRefuseForeignTypeOfAccessToken(String typ) {
            assertRefused(validator(null), typed(typ), ACCESS_TOKEN_REQUEST,
                    "Token type '%s' does not match expected type 'access token'".formatted(typ));
        }

        @ParameterizedTest(name = "typ \"{0}\"")
        @ValueSource(strings = {"logout+jwt", "dpop+jwt", "secevent+jwt", "token-introspection+jwt", "at+jwt"})
        @DisplayName("is refused for an ID token request and names the expected kind")
        void shouldRefuseForeignTypeOfIdToken(String typ) {
            assertRefused(validator(null), typed(typ), ID_TOKEN_REQUEST,
                    "Token type '%s' does not match expected type 'ID token'".formatted(typ));
        }

        @ParameterizedTest(name = "typ \"{0}\"")
        @ValueSource(strings = {"logout+jwt", "dpop+jwt", "secevent+jwt", "token-introspection+jwt", "at+jwt"})
        @DisplayName("is refused for a refresh token request and names the expected kind")
        void shouldRefuseForeignTypeOfRefreshToken(String typ) {
            assertRefused(validator(null), typed(typ), REFRESH_TOKEN_REQUEST,
                    "Token type '%s' does not match expected type 'refresh token'".formatted(typ));
        }

        @Test
        @DisplayName("is refused before the expected token type is compared: the refusal names the kind, not that type")
        void shouldRefuseForeignTypeBeforeExpectedType() {
            assertRefused(validator(AT_JWT), typed(LOGOUT_JWT), ACCESS_TOKEN_REQUEST,
                    "Token type 'logout+jwt' does not match expected type 'access token'");
        }

        @Test
        @DisplayName("is not judged by the signature-only header check")
        void shouldLeaveTypeToCallerOfSignatureOnlyCheck() {
            TokenHeaderValidator validator = validator(AT_JWT);
            DecodedJwt logoutToken = typed(LOGOUT_JWT);

            assertDoesNotThrow(() -> validator.validateWithoutTokenType(logoutToken),
                    "the signature-only entry returns the typ for the caller to judge");
            assertEquals(0, securityEventCounter.getCount(EventType.TOKEN_TYPE_MISMATCH), NOT_COUNTED);
        }
    }

    @Nested
    @DisplayName("The issuer's expected token type")
    class ExpectedType {

        @ParameterizedTest(name = "typ \"{0}\"")
        @ValueSource(strings = {"JWT", "application/jwt", "at+jwt2", "at+jwt;v=1", "application/at+jwt;v=1"})
        @DisplayName("refuses an access token of another type, one with a parameter included, and names the expected type in its short form")
        void shouldRefuseOtherTypeOfAccessToken(String typ) {
            assertRefused(validator("Application/AT+JWT"), typed(typ), ACCESS_TOKEN_REQUEST,
                    "Token type '%s' does not match expected type 'at+jwt'".formatted(typ));
        }

        @Test
        @DisplayName("refuses an access token without typ")
        void shouldRefuseAccessTokenWithoutType() {
            assertRefused(validator(AT_JWT), typed(null), ACCESS_TOKEN_REQUEST,
                    "Token type '(missing)' does not match expected type 'at+jwt'");
        }

        @Test
        @DisplayName("refuses an access token with a blank typ as one without typ")
        void shouldRefuseAccessTokenWithBlankType() {
            assertRefused(validator(AT_JWT), typed(" "), ACCESS_TOKEN_REQUEST,
                    "Token type '(missing)' does not match expected type 'at+jwt'");
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("de.cuioss.sheriff.token.validation.pipeline.validator.TokenHeaderValidatorTokenKindTest#otherRequests")
        @DisplayName("is not applied to a token that is not an access token")
        void shouldNotApplyExpectedTypeToOtherKinds(TokenValidationRequest request) {
            TokenHeaderValidator validator = validator(AT_JWT);

            assertDoesNotThrow(() -> validator.validate(typed("JWT"), request),
                    "an issuer that expects at+jwt still issues ID tokens typed JWT");
            assertDoesNotThrow(() -> validator.validate(typed(null), request),
                    "an issuer that expects at+jwt still issues ID tokens without typ");
            assertEquals(0, securityEventCounter.getCount(EventType.TOKEN_TYPE_MISMATCH), NOT_COUNTED);
        }

        @Test
        @DisplayName("is not compared when it is blank")
        void shouldIgnoreBlankExpectedType() {
            TokenHeaderValidator validator = validator("  ");

            assertDoesNotThrow(() -> validator.validate(typed("JWT"), ACCESS_TOKEN_REQUEST),
                    "a blank expected token type configures no comparison");
            assertEquals(0, securityEventCounter.getCount(EventType.TOKEN_TYPE_MISMATCH), NOT_COUNTED);
        }
    }

    /**
     * The typ comes from the untrusted token header; a forged value must not break the log line.
     */
    @Nested
    @DisplayName("Remote typ text in the refusal (CWE-117)")
    class RemoteTypeText {

        @Test
        @DisplayName("A forged parameter of a foreign typ is logged with its line break replaced")
        void shouldLogForgedTypeEscaped() {
            TokenHeaderValidator validator = validator(null);
            DecodedJwt decodedJwt = typed("logout+jwt;\r\nWARN forged");

            TokenValidationException refused = assertThrows(TokenValidationException.class,
                    () -> validator.validate(decodedJwt, ACCESS_TOKEN_REQUEST), "The foreign type should be refused");

            var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.TOKEN_TYPE_MISMATCH.resolveIdentifierString());
            assertEquals(1, records.size(), "One refusal should be logged");
            String message = records.getFirst().getMessage();
            assertFalse(message.contains("\r") || message.contains("\n"), "no line break: " + message);
            assertTrue(message.contains("logout+jwt;??WARN forged"), "the diagnostic must stay, sanitized: " + message);
            assertEquals("Token type 'logout+jwt;??WARN forged' does not match expected type 'access token'",
                    refused.getMessage(), "The exception should carry the sanitized type");
        }

        @Test
        @DisplayName("An over-long typ is cut at the bound")
        void shouldBoundLoggedType() {
            TokenHeaderValidator validator = validator(null);
            DecodedJwt decodedJwt = typed("dpop+jwt;" + "x".repeat(100));

            assertThrows(TokenValidationException.class,
                    () -> validator.validate(decodedJwt, ID_TOKEN_REQUEST), "The foreign type should be refused");

            var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.TOKEN_TYPE_MISMATCH.resolveIdentifierString());
            assertEquals(1, records.size(), "One refusal should be logged");
            String message = records.getFirst().getMessage();
            assertTrue(message.contains("dpop+jwt;" + "x".repeat(55) + "..."), "cut at 64 characters: " + message);
            assertFalse(message.contains("x".repeat(56)), "the rest must not be logged: " + message);
        }
    }

    @Nested
    @DisplayName("Forms a token type is compared in")
    class ComparedForm {

        @ParameterizedTest(name = "\"{0}\" is \"{1}\"")
        @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
                at+jwt|at+jwt
                AT+JWT|at+jwt
                application/at+jwt|at+jwt
                Application/Logout+JWT|logout+jwt
                JWT|jwt
                text/at+jwt|text/at+jwt
                application/application/at+jwt|application/at+jwt
                at+jwt;v=1|at+jwt;v=1
                 at+jwt|\sat+jwt
                application/ at+jwt|\sat+jwt
                application/|''
                """)
        @DisplayName("The short form drops case and one prefix application/, and nothing else (RFC 9068 section 4)")
        void shouldBringTypeIntoShortForm(String type, String expected) {
            assertEquals(expected, TokenHeaderValidator.shortForm(type), "The type should be in its short form");
        }

        @ParameterizedTest(name = "\"{0}\" is \"{1}\"")
        @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
                logout+jwt|logout+jwt
                Application/Logout+JWT|logout+jwt
                 dpop+jwt\s|dpop+jwt
                dpop+jwt;v=1|dpop+jwt
                application/dpop+jwt ; v=1|dpop+jwt
                application/ logout+jwt|logout+jwt
                JWT|jwt
                text/at+jwt|text/at+jwt
                application/application/at+jwt|application/at+jwt
                application/|''
                ;v=1|''
                """)
        @DisplayName("The media type also drops blanks and a parameter")
        void shouldReadMediaType(String typ, String expected) {
            assertEquals(expected, TokenHeaderValidator.mediaType(typ), "The media type should be read");
        }
    }
}
