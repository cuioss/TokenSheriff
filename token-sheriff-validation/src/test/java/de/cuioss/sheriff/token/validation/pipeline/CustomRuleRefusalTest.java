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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.cache.AccessTokenCacheConfig;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.pipeline.validator.TokenValidationRule;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A refusal by a custom {@link TokenValidationRule} is logged as {@code TokenSheriff-159} and counted under
 * the event type of its exception, at the first validation of a token and at a later one that is answered
 * from the cache.
 */
@EnableTestLogger
@DisplayName("A refusal by a custom rule is logged and counted")
class CustomRuleRefusalTest {

    private static final String RECORD_ID = JWTValidationLogMessages.WARN.CUSTOM_RULE_REJECTED.resolveIdentifierString();

    @Test
    @DisplayName("At the first validation: one record and one count")
    void shouldLogAndCountARefusalAtTheFirstValidation() {
        TestTokenHolder token = TestTokenGenerators.accessTokens().next();
        String rawToken = token.getRawToken();

        try (TokenValidator validator = TokenValidator.builder().issuerConfig(token.getIssuerConfig())
                     .tokenValidationRule(refusing(new AtomicBoolean(true), EventType.CUSTOM_RULE_REJECTED, "not today"))
                     .build()) {
            AccessTokenRequest request = AccessTokenRequest.of(rawToken);

            TokenValidationException refusal =
                    assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertEquals(EventType.CUSTOM_RULE_REJECTED, refusal.getEventType());
            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.CUSTOM_RULE_REJECTED));
        }
        assertEquals(1, records().size());
        assertTrue(records().getFirst().getMessage().endsWith("Custom validation rule rejected token: not today"),
                records().getFirst().getMessage());
    }

    @Test
    @DisplayName("At a validation answered from the cache: one record and one count")
    void shouldLogAndCountARefusalOnACacheHit() {
        TestTokenHolder token = TestTokenGenerators.accessTokens().next();
        String rawToken = token.getRawToken();
        AtomicBoolean refuse = new AtomicBoolean(false);

        try (TokenValidator validator = TokenValidator.builder().issuerConfig(token.getIssuerConfig())
                     .tokenValidationRule(refusing(refuse, EventType.CUSTOM_RULE_REJECTED, "revoked"))
                     .cacheConfig(AccessTokenCacheConfig.defaultConfig())
                     .build()) {
            AccessTokenRequest request = AccessTokenRequest.of(rawToken);
            assertNotNull(validator.createAccessToken(request));
            assertEquals(0, validator.getSecurityEventCounter().getCount(EventType.CUSTOM_RULE_REJECTED));
            assertEquals(0, records().size(), "positive control: an accepting rule leaves no record");
            refuse.set(true);

            assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_CACHE_HIT),
                    "the second validation was answered from the cache");
            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.CUSTOM_RULE_REJECTED));
        }
        assertEquals(1, records().size());
    }

    @Test
    @DisplayName("The count is that of the event type the rule names, and the text is sanitised")
    void shouldCountTheEventTypeOfTheRuleAndSanitiseItsText() {
        TestTokenHolder token = TestTokenGenerators.accessTokens().next();
        String rawToken = token.getRawToken();

        try (TokenValidator validator = TokenValidator.builder().issuerConfig(token.getIssuerConfig())
                     .tokenValidationRule(refusing(new AtomicBoolean(true), EventType.MISSING_CLAIM,
                             "tenant\r\nTokenSheriff-1: forged line"))
                     .build()) {
            AccessTokenRequest request = AccessTokenRequest.of(rawToken);

            assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.MISSING_CLAIM));
            assertEquals(0, validator.getSecurityEventCounter().getCount(EventType.CUSTOM_RULE_REJECTED));
        }
        assertEquals(1, records().size());
        String message = records().getFirst().getMessage();
        assertFalse(message.contains("\r") || message.contains("\n"), "no line break from the rule: " + message);
        assertNull(records().getFirst().getThrown(), "the exception, whose text is unsanitised, is not attached");
    }

    @Test
    @DisplayName("A refusal without an event type stays the refusal of the rule")
    void shouldKeepARefusalWithoutAnEventType() {
        TestTokenHolder token = TestTokenGenerators.accessTokens().next();
        String rawToken = token.getRawToken();

        try (TokenValidator validator = TokenValidator.builder().issuerConfig(token.getIssuerConfig())
                     .tokenValidationRule(refusing(new AtomicBoolean(true), null, "no type"))
                     .build()) {
            AccessTokenRequest request = AccessTokenRequest.of(rawToken);

            TokenValidationException refusal =
                    assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

            assertEquals("no type", refusal.getMessage());
            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.CUSTOM_RULE_REJECTED));
        }
        assertEquals(1, records().size());
    }

    private static TokenValidationRule refusing(AtomicBoolean refuse, EventType eventType, String message) {
        return (accessToken, context) -> {
            if (refuse.get()) {
                throw new TokenValidationException(eventType, message);
            }
        };
    }

    private static List<LogRecord> records() {
        return TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN, RECORD_ID);
    }
}
