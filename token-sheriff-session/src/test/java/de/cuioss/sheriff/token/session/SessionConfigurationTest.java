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

import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldImplementEqualsAndHashCode;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldImplementToString;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link SessionConfiguration} contract ({@code SESSION-1}, {@code SESSION-2}): every limit left
 * unset takes its ADR-0033 Q4 default (1 hour, 30 minutes, 10,000, 10), every set limit is kept as given,
 * and a non-positive limit, a duration longer than {@link SessionConfiguration#MAX_DURATION} or an idle
 * timeout longer than the lifetime is refused naming the limit — never clamped. The longest accepted durations
 * bind and resolve on a real clock, their deadlines held at {@link Instant#MAX}.
 */
@EnableGeneratorController
@DisplayName("SessionConfiguration")
class SessionConfigurationTest implements ShouldImplementEqualsAndHashCode<SessionConfiguration>,
        ShouldImplementToString<SessionConfiguration> {

    @Override
    public SessionConfiguration getUnderTest() {
        return SessionConfiguration.builder()
                .maxSessions(Generators.integers(1, 100_000).next())
                .maxSessionsPerSubject(Generators.integers(1, 100).next())
                .build();
    }

    @Nested
    @DisplayName("Defaults")
    class Defaults {

        @Test
        @DisplayName("Should apply the ADR-0033 Q4 defaults to a configuration with no limit set")
        void shouldApplyTheAdrDefaults() {
            SessionConfiguration configuration = SessionConfiguration.defaults();

            assertAll("ADR-0033 Q4 defaults",
                    () -> assertEquals(Duration.ofHours(1), configuration.getLifetime()),
                    () -> assertEquals(Duration.ofMinutes(30), configuration.getIdleTimeout()),
                    () -> assertEquals(10_000, configuration.getMaxSessions()),
                    () -> assertEquals(10, configuration.getMaxSessionsPerSubject()));
        }

        @Test
        @DisplayName("Should build the same configuration from an empty builder as from defaults()")
        void shouldMatchAnEmptyBuilder() {
            assertEquals(SessionConfiguration.defaults(), SessionConfiguration.builder().build());
        }

        @Test
        @DisplayName("Should default only the limits left unset")
        void shouldDefaultOnlyUnsetLimits() {
            int maxSessions = Generators.integers(1, 100_000).next();

            SessionConfiguration configuration = SessionConfiguration.builder().maxSessions(maxSessions).build();

            assertAll("one limit set",
                    () -> assertEquals(maxSessions, configuration.getMaxSessions(), "the set limit is kept"),
                    () -> assertEquals(Duration.ofHours(1), configuration.getLifetime()),
                    () -> assertEquals(Duration.ofMinutes(30), configuration.getIdleTimeout()),
                    () -> assertEquals(10, configuration.getMaxSessionsPerSubject()));
        }
    }

    @Nested
    @DisplayName("Configured limits")
    class ConfiguredLimits {

        @Test
        @DisplayName("Should keep every limit as given")
        void shouldKeepEveryLimit() {
            Duration lifetime = Duration.ofMinutes(Generators.integers(2, 600).next());
            Duration idleTimeout = lifetime.dividedBy(2);
            int maxSessions = Generators.integers(1, 100_000).next();
            int maxSessionsPerSubject = Generators.integers(1, 100).next();

            SessionConfiguration configuration = SessionConfiguration.builder()
                    .lifetime(lifetime)
                    .idleTimeout(idleTimeout)
                    .maxSessions(maxSessions)
                    .maxSessionsPerSubject(maxSessionsPerSubject)
                    .build();

            assertAll("configured limits",
                    () -> assertEquals(lifetime, configuration.getLifetime()),
                    () -> assertEquals(idleTimeout, configuration.getIdleTimeout()),
                    () -> assertEquals(maxSessions, configuration.getMaxSessions()),
                    () -> assertEquals(maxSessionsPerSubject, configuration.getMaxSessionsPerSubject()));
        }

        @Test
        @DisplayName("Should accept an idle timeout equal to the lifetime")
        void shouldAcceptIdleTimeoutEqualToLifetime() {
            Duration lifetime = Duration.ofMinutes(10);

            SessionConfiguration configuration = SessionConfiguration.builder()
                    .lifetime(lifetime).idleTimeout(lifetime).build();

            assertEquals(lifetime, configuration.getIdleTimeout());
        }

        @Test
        @DisplayName("Should accept the smallest positive limits")
        void shouldAcceptSmallestPositiveLimits() {
            SessionConfiguration configuration = SessionConfiguration.builder()
                    .lifetime(Duration.ofNanos(1)).idleTimeout(Duration.ofNanos(1))
                    .maxSessions(1).maxSessionsPerSubject(1).build();

            assertAll("smallest limits",
                    () -> assertEquals(1, configuration.getMaxSessions()),
                    () -> assertEquals(1, configuration.getMaxSessionsPerSubject()));
        }

        @Test
        @DisplayName("Should accept the longest representable lifetime and idle timeout")
        void shouldAcceptLongestRepresentableDurations() {
            SessionConfiguration configuration = SessionConfiguration.builder()
                    .lifetime(SessionConfiguration.MAX_DURATION).idleTimeout(SessionConfiguration.MAX_DURATION)
                    .build();

            assertAll("longest durations",
                    () -> assertEquals(SessionConfiguration.MAX_DURATION, configuration.getLifetime()),
                    () -> assertEquals(SessionConfiguration.MAX_DURATION, configuration.getIdleTimeout()),
                    () -> assertEquals(Instant.MAX, Instant.EPOCH.plus(configuration.getLifetime()),
                            "the longest lifetime still yields a deadline from the epoch"));
        }
    }

    @Nested
    @DisplayName("The longest durations at bind on a real clock")
    class LongestDurationsAtBind {

        private ServerSessionBinding bindingWith(Duration duration) {
            return new ServerSessionBinding(SessionConfiguration.builder()
                            .lifetime(duration).idleTimeout(duration).build(),
                    new TokenLifecycleManager(new RecordingTokenStore(), new RefreshScheduler()), Clock.systemUTC());
        }

        private void assertBindsAndResolves(Duration duration) {
            ServerSessionBinding binding = bindingWith(duration);
            Instant before = Instant.now();
            assertTrue(before.isAfter(Instant.EPOCH.plusSeconds(1)),
                    "the clock lies far enough past the epoch for the deadline to pass Instant.MAX");

            SessionHandle handle = assertDoesNotThrow(() -> binding.bind(sessionRecord("sub1", "sid1")),
                    "an accepted duration never makes a bind fail");

            ResolvedSession resolved = binding.resolve(handle).orElseThrow();
            assertAll("session under a deadline past Instant.MAX",
                    () -> assertEquals(Instant.MAX, resolved.absoluteDeadline(),
                            "the absolute deadline saturates at Instant.MAX"),
                    () -> assertEquals(Instant.MAX, resolved.idleDeadline(),
                            "the idle deadline saturates at Instant.MAX"),
                    () -> assertTrue(binding.recordAccess(handle), "an access is recorded"),
                    () -> assertTrue(binding.resolve(handle).isPresent(), "the session still resolves"));
        }

        @Test
        @DisplayName("Should bind and resolve a session under a lifetime and idle timeout of MAX_DURATION")
        void shouldBindUnderMaxDuration() {
            assertBindsAndResolves(SessionConfiguration.MAX_DURATION);
        }

        @Test
        @DisplayName("Should bind and resolve a session under a lifetime and idle timeout one second below MAX_DURATION")
        void shouldBindJustBelowMaxDuration() {
            assertBindsAndResolves(SessionConfiguration.MAX_DURATION.minusSeconds(1));
        }
    }

    @Nested
    @DisplayName("Rejections")
    class Rejections {

        @ParameterizedTest(name = "lifetime of {0} seconds")
        @ValueSource(longs = {0, -1})
        @DisplayName("Should reject a lifetime that is not positive")
        void shouldRejectNonPositiveLifetime(long seconds) {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .lifetime(Duration.ofSeconds(seconds));

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertTrue(exception.getMessage().startsWith("lifetime must be positive"), exception.getMessage());
        }

        @ParameterizedTest(name = "idle timeout of {0} seconds")
        @ValueSource(longs = {0, -1})
        @DisplayName("Should reject an idle timeout that is not positive")
        void shouldRejectNonPositiveIdleTimeout(long seconds) {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .idleTimeout(Duration.ofSeconds(seconds));

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertTrue(exception.getMessage().startsWith("idleTimeout must be positive"), exception.getMessage());
        }

        @ParameterizedTest(name = "total bound {0}")
        @ValueSource(ints = {0, -1})
        @DisplayName("Should reject a total bound that is not positive")
        void shouldRejectNonPositiveMaxSessions(int maxSessions) {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .maxSessions(maxSessions);

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertEquals("maxSessions must be positive, but was " + maxSessions, exception.getMessage());
        }

        @ParameterizedTest(name = "per-subject bound {0}")
        @ValueSource(ints = {0, -1})
        @DisplayName("Should reject a per-subject bound that is not positive")
        void shouldRejectNonPositiveMaxSessionsPerSubject(int maxSessionsPerSubject) {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .maxSessionsPerSubject(maxSessionsPerSubject);

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertEquals("maxSessionsPerSubject must be positive, but was " + maxSessionsPerSubject,
                    exception.getMessage());
        }

        @Test
        @DisplayName("Should reject an idle timeout longer than the lifetime instead of clamping it")
        void shouldRejectIdleTimeoutAboveLifetime() {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .lifetime(Duration.ofMinutes(10)).idleTimeout(Duration.ofMinutes(10).plusNanos(1));

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertTrue(exception.getMessage().startsWith("idleTimeout must not exceed lifetime"),
                    exception.getMessage());
        }

        @Test
        @DisplayName("Should reject a lifetime that cannot produce a session deadline")
        void shouldRejectUnrepresentableLifetime() {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .lifetime(Duration.ofSeconds(Long.MAX_VALUE));

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertTrue(exception.getMessage().startsWith("lifetime must not exceed"), exception.getMessage());
        }

        @Test
        @DisplayName("Should reject a lifetime one nanosecond above the longest representable duration")
        void shouldRejectLifetimeJustAboveMaxDuration() {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .lifetime(SessionConfiguration.MAX_DURATION.plusNanos(1));

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertTrue(exception.getMessage().startsWith("lifetime must not exceed"), exception.getMessage());
        }

        @Test
        @DisplayName("Should reject an idle timeout that cannot produce a session deadline")
        void shouldRejectUnrepresentableIdleTimeout() {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .lifetime(SessionConfiguration.MAX_DURATION)
                    .idleTimeout(Duration.ofSeconds(Long.MAX_VALUE));

            IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);

            assertTrue(exception.getMessage().startsWith("idleTimeout must not exceed"), exception.getMessage());
        }

        @Test
        @DisplayName("Should reject the default idle timeout against a configured lifetime shorter than it")
        void shouldRejectDefaultIdleTimeoutAboveConfiguredLifetime() {
            SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder()
                    .lifetime(Duration.ofMinutes(10));

            assertThrows(IllegalArgumentException.class, builder::build,
                    "the 30 minute default idle timeout exceeds a 10 minute lifetime");
        }
    }
}
