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
package de.cuioss.sheriff.token.client.pending;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.client.pending.PendingAuthorizationLimits.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Validation of {@link PendingAuthorizationLimits} ({@code CLIENT-37}): the ADR-0033 Q3 defaults, every
 * floor and ceiling accepted, one step beyond each refused, the per-source bound never above the total
 * bound, and no value clamped.
 */
@DisplayName("PendingAuthorizationLimits")
class PendingAuthorizationLimitsTest {

    private static final Duration ONE_NANO = Duration.ofNanos(1);

    @Test
    @DisplayName("Should default to 5 minutes, 256 per source and 10,000 in total, each within its range")
    void shouldProvideDefaultsWithinRanges() {
        var defaults = PendingAuthorizationLimits.defaults();

        assertAll("defaults",
                () -> assertEquals(Duration.ofMinutes(5), defaults.lifetime(), "default lifetime"),
                () -> assertEquals(256, defaults.maxPerSource(), "default per-source bound"),
                () -> assertEquals(10_000, defaults.maxTotal(), "default total bound"),
                () -> assertTrue(defaults.lifetime().compareTo(MIN_LIFETIME) >= 0
                        && defaults.lifetime().compareTo(MAX_LIFETIME) <= 0, "lifetime within range"),
                () -> assertTrue(defaults.maxPerSource() >= MIN_MAX_PER_SOURCE
                        && defaults.maxPerSource() <= MAX_MAX_PER_SOURCE, "per source within range"),
                () -> assertTrue(defaults.maxTotal() >= MIN_MAX_TOTAL && defaults.maxTotal() <= MAX_MAX_TOTAL,
                        "total within range"));
    }

    @Test
    @DisplayName("Should state the CLIENT-37 floors and ceilings")
    void shouldStateFloorsAndCeilings() {
        assertAll("bounds",
                () -> assertEquals(Duration.ofMinutes(1), MIN_LIFETIME, "lifetime floor"),
                () -> assertEquals(Duration.ofMinutes(15), MAX_LIFETIME, "lifetime ceiling"),
                () -> assertEquals(1, MIN_MAX_PER_SOURCE, "per-source floor"),
                () -> assertEquals(10_000, MAX_MAX_PER_SOURCE, "per-source ceiling"),
                () -> assertEquals(100, MIN_MAX_TOTAL, "total floor"),
                () -> assertEquals(100_000, MAX_MAX_TOTAL, "total ceiling"));
    }

    static Stream<Arguments> acceptedLimits() {
        return Stream.of(
                Arguments.of("lifetime floor", MIN_LIFETIME, DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("lifetime ceiling", MAX_LIFETIME, DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("per-source floor", DEFAULT_LIFETIME, MIN_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("per-source ceiling", DEFAULT_LIFETIME, MAX_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("total floor", DEFAULT_LIFETIME, MIN_MAX_PER_SOURCE, MIN_MAX_TOTAL),
                Arguments.of("total ceiling", DEFAULT_LIFETIME, DEFAULT_MAX_PER_SOURCE, MAX_MAX_TOTAL),
                Arguments.of("per source equal to total", DEFAULT_LIFETIME, MIN_MAX_TOTAL, MIN_MAX_TOTAL));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("acceptedLimits")
    @DisplayName("Should accept every floor and ceiling and keep the value unchanged")
    void shouldAcceptBoundsUnclamped(String name, Duration lifetime, int maxPerSource, int maxTotal) {
        var limits = new PendingAuthorizationLimits(lifetime, maxPerSource, maxTotal);

        assertAll(name,
                () -> assertEquals(lifetime, limits.lifetime(), "lifetime kept unchanged"),
                () -> assertEquals(maxPerSource, limits.maxPerSource(), "per-source bound kept unchanged"),
                () -> assertEquals(maxTotal, limits.maxTotal(), "total bound kept unchanged"));
    }

    static Stream<Arguments> refusedLimits() {
        return Stream.of(
                Arguments.of("lifetime", MIN_LIFETIME.minus(ONE_NANO), DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("lifetime", MAX_LIFETIME.plus(ONE_NANO), DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("lifetime", Duration.ZERO, DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("lifetime", Duration.ofMinutes(-5), DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                Arguments.of("maxPerSource", DEFAULT_LIFETIME, MIN_MAX_PER_SOURCE - 1, DEFAULT_MAX_TOTAL),
                Arguments.of("maxPerSource", DEFAULT_LIFETIME, MAX_MAX_PER_SOURCE + 1, MAX_MAX_TOTAL),
                Arguments.of("maxTotal", DEFAULT_LIFETIME, MIN_MAX_PER_SOURCE, MIN_MAX_TOTAL - 1),
                Arguments.of("maxTotal", DEFAULT_LIFETIME, DEFAULT_MAX_PER_SOURCE, MAX_MAX_TOTAL + 1),
                Arguments.of("maxPerSource", DEFAULT_LIFETIME, MIN_MAX_TOTAL + 1, MIN_MAX_TOTAL));
    }

    @ParameterizedTest(name = "{0}: {1}, {2}, {3}")
    @MethodSource("refusedLimits")
    @DisplayName("Should refuse a value beyond its floor or ceiling, or a per-source bound above the total")
    void shouldRefuseOutOfRange(String field, Duration lifetime, int maxPerSource, int maxTotal) {
        var refusal = assertThrows(IllegalArgumentException.class,
                () -> new PendingAuthorizationLimits(lifetime, maxPerSource, maxTotal));

        assertTrue(refusal.getMessage().startsWith(field + " must"), "names the field: " + refusal.getMessage());
    }

    @Test
    @DisplayName("Should name the allowed range in the refusal")
    void shouldNameAllowedRange() {
        var refusal = assertThrows(IllegalArgumentException.class,
                () -> new PendingAuthorizationLimits(DEFAULT_LIFETIME, DEFAULT_MAX_PER_SOURCE, MAX_MAX_TOTAL + 1));

        assertTrue(refusal.getMessage().contains(MIN_MAX_TOTAL + " and " + MAX_MAX_TOTAL), refusal.getMessage());
    }

    @Test
    @DisplayName("Should refuse a null lifetime")
    @SuppressWarnings("DataFlowIssue")
    void shouldRefuseNullLifetime() {
        assertThrows(NullPointerException.class,
                () -> new PendingAuthorizationLimits(null, DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL),
                "a null lifetime is refused");
    }
}
