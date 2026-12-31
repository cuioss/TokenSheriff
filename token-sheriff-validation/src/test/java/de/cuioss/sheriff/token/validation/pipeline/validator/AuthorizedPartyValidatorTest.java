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
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test suite for {@link AuthorizedPartyValidator}.
 *
 * @author Oliver Wolff
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("AuthorizedPartyValidator")
class AuthorizedPartyValidatorTest {

    private static final String EXPECTED_CLIENT_ID_1 = "client1";
    private static final String EXPECTED_CLIENT_ID_2 = "client2";
    private static final String UNEXPECTED_CLIENT_ID = "unknown-client";
    private static final Set<String> EXPECTED_CLIENT_IDS = Set.of(EXPECTED_CLIENT_ID_1, EXPECTED_CLIENT_ID_2);
    private static final String MALFORMED_CLIENT_ID_MESSAGE = "Malformed claim 'client_id'";
    private static final String NON_STRING_IDENTIFIER_VALUES =
            "de.cuioss.sheriff.token.validation.pipeline.validator.JsonTypedIdentifierClaimFixture#nonStringIdentifierValues";


    private SecurityEventCounter securityEventCounter;
    private AuthorizedPartyValidator validator;

    @BeforeEach
    void setup() {
        securityEventCounter = new SecurityEventCounter();
        validator = new AuthorizedPartyValidator(EXPECTED_CLIENT_IDS, securityEventCounter, true);
    }

    @Test
    @DisplayName("Should skip validation when no expected client ID configured")
    void shouldSkipValidationWhenNoExpectedClientIdConfigured() {
        AuthorizedPartyValidator emptyValidator = new AuthorizedPartyValidator(Set.of(), securityEventCounter, true);
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        assertDoesNotThrow(() -> emptyValidator.validateAuthorizedParty(token));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
    }

    @Test
    @DisplayName("Should validate authorized party successfully when it matches expected client ID")
    void shouldValidateAuthorizedPartySuccessfullyWhenItMatchesExpectedClientId() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.AUTHORIZED_PARTY.getName(), ClaimValue.forPlainString(EXPECTED_CLIENT_ID_1));
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        assertDoesNotThrow(() -> validator.validateAuthorizedParty(token));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
    }

    @Test
    @DisplayName("Should validate authorized party successfully when it matches one of multiple expected client IDs")
    void shouldValidateAuthorizedPartySuccessfullyWhenItMatchesOneOfMultipleExpectedClientIds() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.AUTHORIZED_PARTY.getName(), ClaimValue.forPlainString(EXPECTED_CLIENT_ID_2));
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        assertDoesNotThrow(() -> validator.validateAuthorizedParty(token));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
    }

    @Test
    @DisplayName("Should fail validation when authorized party claim is missing")
    void shouldFailValidationWhenAuthorizedPartyClaimIsMissing() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        Map<String, ClaimValue> claims = new HashMap<>(tokenHolder.getClaims());
        claims.remove(ClaimName.AUTHORIZED_PARTY.getName());
        claims.remove(ClaimName.CLIENT_ID.getName());
        AccessTokenContent token = new AccessTokenContent(claims, tokenHolder.getRawToken());

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> validator.validateAuthorizedParty(token));
        assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType());
        assertTrue(exception.getMessage().contains("Missing required authorized party claim (azp or client_id)"));
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
    }

    @Test
    @DisplayName("Should fail validation when authorized party claim is empty")
    void shouldFailValidationWhenAuthorizedPartyClaimIsEmpty() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.AUTHORIZED_PARTY.getName(), ClaimValue.forPlainString(""));
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> validator.validateAuthorizedParty(token));
        assertEquals(SecurityEventCounter.EventType.AZP_MISMATCH, exception.getEventType());
        assertTrue(exception.getMessage().contains("Authorized party mismatch"));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                JWTValidationLogMessages.WARN.AZP_MISMATCH.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should fail validation when authorized party does not match expected client ID")
    void shouldFailValidationWhenAuthorizedPartyDoesNotMatchExpectedClientId() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.AUTHORIZED_PARTY.getName(), ClaimValue.forPlainString(UNEXPECTED_CLIENT_ID));
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> validator.validateAuthorizedParty(token));
        assertEquals(SecurityEventCounter.EventType.AZP_MISMATCH, exception.getEventType());
        assertTrue(exception.getMessage().contains("Authorized party mismatch"));
        assertTrue(exception.getMessage().contains(UNEXPECTED_CLIENT_ID));
        assertTrue(exception.getMessage().contains(EXPECTED_CLIENT_IDS.toString()));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                JWTValidationLogMessages.WARN.AZP_MISMATCH.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should include expected client IDs in error message for mismatch")
    void shouldIncludeExpectedClientIdsInErrorMessageForMismatch() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withClaim(ClaimName.AUTHORIZED_PARTY.getName(), ClaimValue.forPlainString(UNEXPECTED_CLIENT_ID));
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> validator.validateAuthorizedParty(token));

        String errorMessage = exception.getMessage();
        assertTrue(errorMessage.contains(EXPECTED_CLIENT_ID_1));
        assertTrue(errorMessage.contains(EXPECTED_CLIENT_ID_2));
        assertTrue(errorMessage.contains("does not match any expected client ID"));
    }

    @Test
    @DisplayName("Should accept client_id fallback when azp absent and fallback enabled")
    void shouldAcceptClientIdFallbackWhenEnabled() {
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        Map<String, ClaimValue> claims = new HashMap<>(tokenHolder.getClaims());
        claims.remove(ClaimName.AUTHORIZED_PARTY.getName());
        claims.put(ClaimName.CLIENT_ID.getName(), ClaimValue.forPlainString(EXPECTED_CLIENT_ID_1));
        AccessTokenContent token = new AccessTokenContent(claims, tokenHolder.getRawToken());

        assertDoesNotThrow(() -> validator.validateAuthorizedParty(token));
        assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
    }

    @Test
    @DisplayName("Should reject client_id fallback when azp absent and clientIdFallbackEnabled=false")
    void shouldRejectClientIdFallbackWhenDisabled() {
        AuthorizedPartyValidator strictValidator = new AuthorizedPartyValidator(EXPECTED_CLIENT_IDS, securityEventCounter, false);
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        Map<String, ClaimValue> claims = new HashMap<>(tokenHolder.getClaims());
        claims.remove(ClaimName.AUTHORIZED_PARTY.getName());
        claims.put(ClaimName.CLIENT_ID.getName(), ClaimValue.forPlainString(EXPECTED_CLIENT_ID_1));
        AccessTokenContent token = new AccessTokenContent(claims, tokenHolder.getRawToken());

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> strictValidator.validateAuthorizedParty(token));
        assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType());
        assertTrue(exception.getMessage().contains("Missing required authorized party claim (azp or client_id)"));
        assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
    }

    @Test
    @DisplayName("Should reject null claim values at token construction")
    void shouldRejectNullClaimValuesAtTokenConstruction() {
        // Since the claims map is defensively copied via Map.copyOf, null claim values are
        // rejected at construction time - a null azp value can never reach the validator.
        // The absent-claim case is covered by shouldFailValidationWhenAuthorizedPartyClaimIsMissing.
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        Map<String, ClaimValue> claims = new HashMap<>(tokenHolder.getClaims());
        claims.put(ClaimName.AUTHORIZED_PARTY.getName(), null);
        claims.remove(ClaimName.CLIENT_ID.getName());
        String rawToken = tokenHolder.getRawToken();

        assertThrows(NullPointerException.class,
                () -> new AccessTokenContent(claims, rawToken),
                "Null claim values must be rejected by the defensive copy");
    }

    @Nested
    @DisplayName("JSON-typed azp built through TokenBuilder")
    class JsonTypedAzp {

        @ParameterizedTest(name = "azp as {0}")
        @MethodSource(NON_STRING_IDENTIFIER_VALUES)
        @DisplayName("Should reject a non-string azp at token build, before any validator runs")
        void shouldNeverAcceptNonStringAzp(String jsonType, String azpJson) {
            MapRepresentation body = JsonTypedIdentifierClaimFixture.bodyWithAzp(azpJson);

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> JsonTypedIdentifierClaimFixture.buildToken(TokenType.ACCESS_TOKEN, body, securityEventCounter),
                    "azp as " + jsonType + " must be rejected at build");

            assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType());
            assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
            assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
        }
    }

    @Nested
    @DisplayName("JSON-typed client_id built through TokenBuilder")
    class JsonTypedClientId {

        /**
         * Builds the token and hands it to a validator whose configured ids match the stringified
         * client_id and whose client_id fallback is enabled, i.e. the validator that would accept the
         * value. The build must throw first, so the validator — and its fallback setting — is never
         * reached.
         */
        private void buildAndValidate(MapRepresentation body) {
            AuthorizedPartyValidator jsonValidator = new AuthorizedPartyValidator(
                    JsonTypedIdentifierClaimFixture.idsMatchingStringifiedValue(body, ClaimName.CLIENT_ID),
                    securityEventCounter, true);
            TokenContent token = JsonTypedIdentifierClaimFixture.buildToken(TokenType.ACCESS_TOKEN, body,
                    securityEventCounter);
            jsonValidator.validateAuthorizedParty(token);
        }

        @ParameterizedTest(name = "client_id as {0}")
        @MethodSource(NON_STRING_IDENTIFIER_VALUES)
        @DisplayName("Should reject a non-string client_id at token build, even when its string form is a configured client id")
        void shouldRejectNonStringClientIdAtBuild(String jsonType, String clientIdJson) {
            MapRepresentation body = JsonTypedIdentifierClaimFixture.bodyWithClientId(clientIdJson);

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> buildAndValidate(body),
                    "client_id as " + jsonType + " must be rejected");

            assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType());
            assertTrue(exception.getMessage().contains(MALFORMED_CLIENT_ID_MESSAGE),
                    "client_id as " + jsonType + " must be rejected by the mapper at build, not by the validator: "
                            + exception.getMessage());
            assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
            assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
        }

        @ParameterizedTest(name = "client_id as {0}")
        @MethodSource(NON_STRING_IDENTIFIER_VALUES)
        @DisplayName("Should reject a non-string client_id even when a valid string azp matches a configured client id")
        void shouldRejectNonStringClientIdBesideMatchingStringAzp(String jsonType, String clientIdJson) {
            MapRepresentation body = JsonTypedIdentifierClaimFixture.bodyWithStringAzpAndClientId(EXPECTED_CLIENT_ID_1,
                    clientIdJson);

            TokenValidationException exception = assertThrows(TokenValidationException.class,
                    () -> JsonTypedIdentifierClaimFixture.buildToken(TokenType.ACCESS_TOKEN, body, securityEventCounter),
                    "client_id as " + jsonType + " must be rejected at build despite a matching azp");

            assertEquals(SecurityEventCounter.EventType.MISSING_CLAIM, exception.getEventType());
            assertTrue(exception.getMessage().contains(MALFORMED_CLIENT_ID_MESSAGE), exception.getMessage());
            assertEquals(1, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
        }

        @Test
        @DisplayName("Should accept a JSON-string client_id matching a configured client id when azp is absent")
        void shouldAcceptStringClientIdFallback() {
            MapRepresentation body = JsonTypedIdentifierClaimFixture.bodyWithClientId("\"" + EXPECTED_CLIENT_ID_1 + "\"");

            TokenContent token = JsonTypedIdentifierClaimFixture.buildToken(TokenType.ACCESS_TOKEN, body,
                    securityEventCounter);

            assertDoesNotThrow(() -> validator.validateAuthorizedParty(token));
            assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.MISSING_CLAIM));
            assertEquals(0, securityEventCounter.getCount(SecurityEventCounter.EventType.AZP_MISMATCH));
        }
    }

    @ParameterizedTest(name = "forged {0}")
    @ValueSource(strings = {"azp", "client_id"})
    @DisplayName("Should escape a forged azp or client_id in the record and in the message (CWE-117)")
    void shouldEscapeForgedAuthorizedParty(String claimName) {
        String forged = "evil\nFORGED \u001b[31m";
        TestTokenHolder tokenHolder = TestTokenGenerators.accessTokens().next();
        tokenHolder.withoutClaim(ClaimName.AUTHORIZED_PARTY.getName());
        tokenHolder.withClaim(claimName, ClaimValue.forPlainString(forged));
        AccessTokenContent token = new AccessTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        TokenValidationException exception = assertThrows(TokenValidationException.class,
                () -> validator.validateAuthorizedParty(token));

        assertEquals(SecurityEventCounter.EventType.AZP_MISMATCH, exception.getEventType());
        assertNoRawControlCharacter(exception.getMessage());
        assertTrue(exception.getMessage().contains("FORGED"), "the value stays readable: " + exception.getMessage());
        var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                JWTValidationLogMessages.WARN.AZP_MISMATCH.resolveIdentifierString());
        assertEquals(1, records.size());
        assertNoRawControlCharacter(records.getFirst().getMessage());
        assertTrue(records.getFirst().getMessage().contains("FORGED"));
    }

    private static void assertNoRawControlCharacter(String text) {
        assertFalse(text.contains("\n") || text.contains("\r") || text.contains("\u001b"),
                () -> "raw control character in: " + text);
    }
}
