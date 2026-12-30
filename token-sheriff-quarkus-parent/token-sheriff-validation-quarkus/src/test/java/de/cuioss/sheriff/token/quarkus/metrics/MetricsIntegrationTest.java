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
package de.cuioss.sheriff.token.quarkus.metrics;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.metrics.MetricIdentifier;
import de.cuioss.sheriff.token.quarkus.config.JwtTestProfile;
import de.cuioss.sheriff.token.quarkus.observability.ObservedValidatorResolver;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins, in a started application, that a refused token is counted once and under the event of its refusal:
 * the validator of the application and the Micrometer counters are the same pair the application uses.
 */
@QuarkusTest
@Tag("quarkus-boot")
@TestProfile(JwtTestProfile.class)
@EnableTestLogger
class MetricsIntegrationTest {

    private static final String EVENT_TYPE_TAG = "event_type";

    @Inject
    TokenValidator tokenValidator;

    @Inject
    MeterRegistry meterRegistry;

    @Inject
    ObservedValidatorResolver observedValidatorResolver;

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
            empty token|''|TOKEN_EMPTY
            one segment|invalid|INVALID_JWT_FORMAT
            two segments|header.payload|INVALID_JWT_FORMAT
            three segments that are no Base64 JSON|header.payload.signature|FAILED_TO_DECODE_JWT
            """)
    @DisplayName("Should count a refused token once, under the event of its refusal")
    void shouldCountRefusalUnderItsEvent(String description, String invalidToken, EventType expectedEvent) {
        assertRefusalCounted(invalidToken, expectedEvent, description);
    }

    @Test
    @DisplayName("Should count a token above the size limit as TOKEN_SIZE_EXCEEDED")
    void shouldCountOversizedToken() {
        assertRefusalCounted("a".repeat(10000) + ".payload.signature", EventType.TOKEN_SIZE_EXCEEDED, "too long token");
    }

    /**
     * The registry of the test application has no backend, so its counters keep no value. A collector
     * of its own, on a registry that counts, exports what the validator of the application records.
     */
    private void assertRefusalCounted(String invalidToken, EventType expectedEvent, String description) {
        var countingRegistry = new SimpleMeterRegistry();
        var collector = new JwtMetricsCollector(countingRegistry, observedValidatorResolver);
        collector.initialize();
        double before = errorCount(countingRegistry, expectedEvent);
        var request = AccessTokenRequest.of(invalidToken);

        var refusal = assertThrows(TokenValidationException.class, () -> tokenValidator.createAccessToken(request),
                "The validator should refuse: " + description);
        collector.updateCounters();

        assertEquals(expectedEvent, refusal.getEventType(), "The refusal names its event: " + description);
        assertEquals(before + 1, errorCount(countingRegistry, expectedEvent),
                "The counter of the event rises by the one refusal: " + description);
        assertNotNull(meterRegistry.find(MetricIdentifier.VALIDATION.ERRORS).tag(EVENT_TYPE_TAG, expectedEvent.name())
                .counter(), "The registry of the application holds a counter for " + expectedEvent);
    }

    private static double errorCount(MeterRegistry registry, EventType eventType) {
        var counter = registry.find(MetricIdentifier.VALIDATION.ERRORS).tag(EVENT_TYPE_TAG, eventType.name()).counter();
        assertNotNull(counter, "A counter is registered for every event, also for " + eventType);
        return counter.count();
    }
}
