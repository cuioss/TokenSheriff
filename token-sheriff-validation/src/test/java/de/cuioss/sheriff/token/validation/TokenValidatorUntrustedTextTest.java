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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Validates whole tokens whose text an attacker chose and reads what the library writes about them
 * (CWE-117, ADR-0022): the unverified {@code iss} reaches a log record and an exception message
 * before any signature check, and the claims of a valid token must not reach the log at any level.
 */
@EnableTestLogger(rootLevel = TestLogLevel.TRACE)
@EnableGeneratorController
@DisplayName("Untrusted token text in records and messages of a whole validation")
class TokenValidatorUntrustedTextTest {

    /** An issuer with a line feed and an escape character. */
    private static final String FORGED_ISSUER = "https://evil.example\nWARN forged line \u001b[31m";
    private static final String CLAIM_VALUE = "claim-value-that-must-not-be-logged-4711";

    @Test
    @DisplayName("Should escape an unknown issuer with control characters in TokenSheriff-114 and in the message")
    void shouldEscapeForgedIssuer() {
        TestTokenHolder holder = TestTokenGenerators.accessTokens().next();
        IssuerConfig issuerConfig = holder.getIssuerConfig();
        holder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(FORGED_ISSUER));
        var request = AccessTokenRequest.of(holder.getRawToken());

        try (TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig).build()) {
            var exception = assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertEquals(SecurityEventCounter.EventType.NO_ISSUER_CONFIG, exception.getEventType());
            assertNoRawControlCharacter(exception.getMessage());
            assertTrue(exception.getMessage().contains("forged line"), exception.getMessage());
            var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.NO_ISSUER_CONFIG.resolveIdentifierString());
            assertEquals(1, records.size());
            assertNoRawControlCharacter(records.getFirst().getMessage());
            assertTrue(records.getFirst().getMessage().contains("forged line"), records.getFirst().getMessage());
        }
    }

    @Test
    @DisplayName("Should write no claim value into the log of a successful validation at the lowest level")
    void shouldLogNoClaimValueAtTrace() {
        TestTokenHolder holder = TestTokenGenerators.accessTokens().next();
        holder.withClaim("custom-claim", ClaimValue.forPlainString(CLAIM_VALUE));
        var request = AccessTokenRequest.of(holder.getRawToken());

        try (TokenValidator validator = TokenValidator.builder().issuerConfig(holder.getIssuerConfig()).build()) {
            var token = validator.createAccessToken(request);

            assertEquals(CLAIM_VALUE, token.getClaims().get("custom-claim").getOriginalString(),
                    "positive control: the claim is part of the validated token");
            List<LogRecord> records = List.copyOf(TestLoggerFactory.getTestHandler().getRecords());
            assertTrue(records.stream().anyMatch(logged -> logged.getLevel().intValue() <= TestLogLevel.DEBUG
                    .getJuliLevel().intValue()), "positive control: DEBUG or TRACE records were captured");
            List<String> leaking = records.stream().map(LogRecord::getMessage)
                    .filter(message -> message != null && message.contains(CLAIM_VALUE)).toList();
            assertTrue(leaking.isEmpty(), () -> "records hold a claim value: " + leaking);
        }
    }

    private static void assertNoRawControlCharacter(String text) {
        assertFalse(text.contains("\n") || text.contains("\r") || text.contains("\u001b"),
                () -> "raw control character in: " + text);
    }
}
