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
package de.cuioss.sheriff.token.session;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the limits of step-up transactions ({@code SESSION-8}): the defaults, which are those of a pending
 * login, the range of each limit, and the value types of a step-up's outcome, whose components must match
 * their kind.
 */
@DisplayName("SessionStepUpLimits and step-up outcomes")
class SessionStepUpLimitsTest {

    @Test
    @DisplayName("Should default to five minutes, 10,000 transactions, four per end-user and 2,048 chars")
    void shouldApplyDefaults() {
        SessionStepUpLimits limits = SessionStepUpLimits.defaults();

        assertAll("defaults",
                () -> assertEquals(Duration.ofMinutes(5), limits.getLifetime()),
                () -> assertEquals(10_000, limits.getMaxTransactions()),
                () -> assertEquals(4, limits.getMaxTransactionsPerSubject()),
                () -> assertEquals(2_048, limits.getMaxPendingActionLength()),
                () -> assertEquals(limits, SessionStepUpLimits.builder().build()),
                () -> assertEquals(limits.hashCode(), SessionStepUpLimits.builder().build().hashCode()));
    }

    @Test
    @DisplayName("Should accept every limit at the edges of its range")
    void shouldAcceptRangeEdges() {
        SessionStepUpLimits lowest = SessionStepUpLimits.builder().lifetime(Duration.ofMinutes(1))
                .maxTransactions(1).maxTransactionsPerSubject(1).maxPendingActionLength(1).build();
        SessionStepUpLimits highest = SessionStepUpLimits.builder().lifetime(Duration.ofMinutes(15))
                .maxTransactions(100_000).maxTransactionsPerSubject(100_000).maxPendingActionLength(65_536).build();

        assertAll("edges",
                () -> assertEquals(Duration.ofMinutes(1), lowest.getLifetime()),
                () -> assertEquals(1, lowest.getMaxTransactionsPerSubject()),
                () -> assertEquals(100_000, highest.getMaxTransactionsPerSubject()),
                () -> assertEquals(65_536, highest.getMaxPendingActionLength()));
    }

    @Test
    @DisplayName("Should cap the default bound per end-user at a smaller total bound")
    void shouldCapDefaultPerSubjectBound() {
        SessionStepUpLimits limits = SessionStepUpLimits.builder().maxTransactions(2).build();

        assertEquals(2, limits.getMaxTransactionsPerSubject());
    }

    @ParameterizedTest(name = "[{index}] lifetime {0}")
    @ValueSource(strings = {"PT59.999S", "PT15M0.001S", "PT0S", "-PT5M", "PT1H"})
    @DisplayName("Should refuse a lifetime outside one to fifteen minutes")
    void shouldRefuseLifetimeOutsideRange(String lifetime) {
        var builder = SessionStepUpLimits.builder().lifetime(Duration.parse(lifetime));

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class, builder::build);

        assertTrue(refusal.getMessage().startsWith("lifetime "), refusal.getMessage());
    }

    @ParameterizedTest(name = "[{index}] {0}={1} (total {2})")
    @CsvSource({
            "maxTransactions, 0, 10000",
            "maxTransactions, -1, 10000",
            "maxTransactions, 100001, 10000",
            "maxTransactionsPerSubject, 0, 10000",
            "maxTransactionsPerSubject, 11, 10",
            "maxPendingActionLength, 0, 10000",
            "maxPendingActionLength, 65537, 10000"})
    @DisplayName("Should refuse a count outside its range, naming the limit")
    void shouldRefuseCountOutsideRange(String limit, int value, int total) {
        var builder = SessionStepUpLimits.builder();
        switch (limit) {
            case "maxTransactions" -> builder.maxTransactions(value);
            case "maxTransactionsPerSubject" -> builder.maxTransactions(total).maxTransactionsPerSubject(value);
            default -> builder.maxPendingActionLength(value);
        }

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class, builder::build);

        assertTrue(refusal.getMessage().startsWith(limit + " "), refusal.getMessage());
    }

    @Test
    @DisplayName("Should refuse a start whose components do not match its kind")
    void shouldRefuseMismatchedStart() {
        VerifiedStepUp verified = new VerifiedStepUp("action", null, List.of(), null);

        assertAll("start invariants",
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpStart(StepUpStart.Kind.SATISFIED, null, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpStart(StepUpStart.Kind.REDIRECT, null, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpStart(StepUpStart.Kind.NO_SESSION, verified, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpStart(StepUpStart.Kind.OTHER_ISSUER, null, "https://as.example.com")),
                () -> assertThrows(NullPointerException.class, () -> new StepUpStart(null, null, null)),
                () -> assertEquals(verified, new StepUpStart(StepUpStart.Kind.SATISFIED, verified, null).verified()));
    }

    @Test
    @DisplayName("Should refuse a completion whose components do not match its kind")
    void shouldRefuseMismatchedCompletion() {
        VerifiedStepUp verified = new VerifiedStepUp("action", "acr", List.of("otp"), null);
        List<String> cookie = List.of("name=value");
        List<String> none = List.of();

        assertAll("completion invariants",
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpCompletion(StepUpCompletion.Kind.COMPLETED, null, cookie, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpCompletion(StepUpCompletion.Kind.SESSION_GONE, verified, none, null)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new StepUpCompletion(StepUpCompletion.Kind.SUPERSEDED, null, cookie, null)),
                () -> assertThrows(NullPointerException.class, () -> new StepUpCompletion(null, null, none, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> new StepUpCompletion(StepUpCompletion.Kind.NO_SESSION, null, null, null)),
                () -> assertThrows(NullPointerException.class, () -> new VerifiedStepUp(null, null, none, null)),
                () -> assertThrows(NullPointerException.class, () -> new VerifiedStepUp("action", null, null, null)),
                () -> assertEquals(cookie,
                        new StepUpCompletion(StepUpCompletion.Kind.COMPLETED, verified, cookie, null).setCookieHeaders()));
    }
}
