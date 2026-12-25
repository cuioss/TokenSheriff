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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.sheriff.token.session.SessionCapacityExceededException;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the store's behaviour at the end of the time line ({@code SESSION-1}, {@code SESSION-2}): an absolute
 * deadline that would pass {@link Instant#MAX} at creation saturates there, the creation succeeds and both
 * capacity bounds apply to it as to any other, and an idle deadline that would pass {@link Instant#MAX}
 * after an accepted access saturates there instead of making later lookups and sweeps fail.
 */
@DisplayName("InMemorySessionStore capacity handling and deadlines at the end of the time line")
class InMemorySessionStoreCapacityAndDeadlineTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final String ISS = "https://issuer.example.com";

    private final SecureRandom random = new SecureRandom();
    private final List<String> ended = Collections.synchronizedList(new ArrayList<>());
    private final List<SessionEndCause> causes = Collections.synchronizedList(new ArrayList<>());

    private InMemorySessionStore newStore(Duration lifetime, Duration idleTimeout, int maxSessions,
            int maxSessionsPerSubject) {
        return new InMemorySessionStore(SessionConfiguration.builder()
                .lifetime(lifetime).idleTimeout(idleTimeout)
                .maxSessions(maxSessions).maxSessionsPerSubject(maxSessionsPerSubject)
                .build(), (entry, cause) -> {
            ended.add(entry.internalSessionId());
            causes.add(cause);
        });
    }

    private static SessionRecord sessionRecord(String sub) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid(null).amr(List.of("pwd")).groups(List.of()).build();
    }

    @Test
    @DisplayName("Should not examine every session for each login a full store refuses")
    void shouldRefuseAtAFullStoreWithoutAScan() {
        int bound = 100_000;
        InMemorySessionStore store = newStore(Duration.ofHours(1), Duration.ofMinutes(10), bound, 1);
        for (int index = 0;index < bound;index++) {
            store.create("s" + index, sessionRecord("sub" + index), SessionHandle.generate(random), T0);
        }
        SessionRecord oneTooMany = sessionRecord("one-too-many");
        SessionHandle handle = SessionHandle.generate(random);

        // A scan per refusal examines 2,000,000,000 entries here
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            for (int attempt = 0;attempt < 20_000;attempt++) {
                assertThrows(SessionCapacityExceededException.class,
                        () -> store.create("refused", oneTooMany, handle, T0));
            }
        });
        store.create("admitted", oneTooMany, handle, T0.plus(Duration.ofMinutes(10)));

        assertAll("an expired session still makes room",
                () -> assertEquals(1, store.size(), "every session had expired"),
                () -> assertEquals(bound, ended.size()));
    }

    @Nested
    @DisplayName("A creation whose absolute deadline would lie past Instant.MAX")
    class SaturatedAbsoluteDeadline {

        private static final Duration ONE_HOUR = Duration.ofHours(1);

        @Test
        @DisplayName("Should create the session with the absolute deadline Instant.MAX and apply the per-subject bound")
        void shouldSaturateAndApplySubjectBound() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1_000, 1);
            Instant created = Instant.MAX.minus(ONE_HOUR);
            store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), created);
            Instant oneSecondLater = created.plusSeconds(1);

            SessionEntry entry = store.create("s2", sessionRecord("sub1"), SessionHandle.generate(random),
                    oneSecondLater);

            assertAll("saturated creation at the per-subject bound",
                    () -> assertEquals(Instant.MAX, entry.absoluteDeadline(), "the deadline saturates"),
                    () -> assertEquals(Instant.MAX, entry.idleDeadline(ONE_HOUR), "so does the idle deadline"),
                    () -> assertTrue(store.isHeld("s2"), "the new session is stored"),
                    () -> assertFalse(store.isHeld("s1"), "the subject's oldest session ends at its bound"),
                    () -> assertEquals(1, store.size()),
                    () -> assertEquals(List.of("s1"), List.copyOf(ended), "the ended session is reported"),
                    () -> assertEquals(List.of(SessionEndCause.BOUND), List.copyOf(causes),
                            "a live session ended at the per-subject bound"));
        }

        @Test
        @DisplayName("Should create the session with the absolute deadline Instant.MAX and sweep at the total bound")
        void shouldSaturateAndSweepAtTotalBound() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1, 10);
            Instant created = Instant.MAX.minus(ONE_HOUR.multipliedBy(2));
            store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), created);
            // s1 is expired here, so the total bound reclaims its slot by the sweep.
            Instant afterExpiry = Instant.MAX.minus(ONE_HOUR).plusSeconds(1);

            SessionEntry entry = store.create("s2", sessionRecord("sub2"), SessionHandle.generate(random),
                    afterExpiry);

            assertAll("saturated creation at the total bound",
                    () -> assertEquals(Instant.MAX, entry.absoluteDeadline(), "the deadline saturates"),
                    () -> assertTrue(store.isHeld("s2"), "the new session is stored"),
                    () -> assertFalse(store.isHeld("s1"), "the expired session is swept"),
                    () -> assertEquals(1, store.size()),
                    () -> assertEquals(List.of("s1"), List.copyOf(ended), "the swept session is reported"),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), List.copyOf(causes),
                            "the sweep at the total bound reports an expiry"));
        }

        @Test
        @DisplayName("Should keep the session live up to Instant.MAX and expire it there")
        void shouldExpireAtInstantMax() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1_000, 10);
            SessionHandle handle = SessionHandle.generate(random);
            store.create("s1", sessionRecord("sub1"), handle, Instant.MAX.minus(ONE_HOUR).plusSeconds(1));

            assertAll("saturated deadline is inclusive",
                    () -> assertTrue(store.resolve(handle, Instant.MAX.minusNanos(1)).isPresent(),
                            "live before Instant.MAX"),
                    () -> assertTrue(store.resolve(handle, Instant.MAX).isEmpty(), "expired at Instant.MAX"),
                    () -> assertEquals(List.of("s1"), List.copyOf(ended)),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), List.copyOf(causes)));
        }

        @Test
        @DisplayName("Should still create a session whose absolute deadline is exactly Instant.MAX")
        void shouldCreateAtTheLastRepresentableDeadline() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1_000, 1);
            Instant created = Instant.MAX.minus(ONE_HOUR);

            SessionEntry entry = store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random),
                    created);

            assertEquals(Instant.MAX, entry.absoluteDeadline());
        }

        @Test
        @DisplayName("Should compute a deadline one nanosecond short of Instant.MAX exactly")
        void shouldKeepTheDeadlineJustBelowInstantMax() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1_000, 1);
            Instant created = Instant.MAX.minus(ONE_HOUR).minusNanos(1);

            SessionEntry entry = store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random),
                    created);

            assertEquals(Instant.MAX.minusNanos(1), entry.absoluteDeadline());
        }
    }

    @Nested
    @DisplayName("An idle deadline past Instant.MAX after an accepted access")
    class SaturatedIdleDeadline {

        private static final Instant T0 = Instant.parse("2026-12-15T00:00:00Z");
        private static final Duration LONGEST = Duration.between(T0, Instant.MAX).minusSeconds(1);

        @Test
        @DisplayName("Should keep the session resolvable and sweepable after the access")
        void shouldStayEvaluableAfterAccess() {
            InMemorySessionStore store = newStore(LONGEST, LONGEST, 1_000, 10);
            SessionHandle handle = SessionHandle.generate(random);
            store.create("s1", sessionRecord("sub1"), handle, T0);
            Instant accessed = T0.plusSeconds(2);

            boolean recorded = store.recordAccess(handle, accessed);

            assertAll("access past the representable idle deadline",
                    () -> assertTrue(recorded),
                    () -> assertTrue(store.resolve(handle, accessed.plusSeconds(1)).isPresent()),
                    () -> assertEquals(0, store.sweep(accessed.plusSeconds(1))),
                    () -> assertEquals(List.of(), List.copyOf(ended)));
        }

        @Test
        @DisplayName("Should saturate the idle deadline at Instant.MAX")
        void shouldSaturateIdleDeadline() {
            InMemorySessionStore store = newStore(LONGEST, LONGEST, 1_000, 10);
            SessionHandle handle = SessionHandle.generate(random);
            store.create("s1", sessionRecord("sub1"), handle, T0);
            store.recordAccess(handle, T0.plusSeconds(2));

            SessionEntry entry = store.resolve(handle, T0.plusSeconds(3)).orElseThrow();

            assertEquals(Instant.MAX, entry.idleDeadline(LONGEST));
        }

        @Test
        @DisplayName("Should still expire the session at its absolute deadline")
        void shouldKeepTheAbsoluteDeadline() {
            InMemorySessionStore store = newStore(LONGEST, LONGEST, 1_000, 10);
            SessionHandle handle = SessionHandle.generate(random);
            SessionEntry created = store.create("s1", sessionRecord("sub1"), handle, T0);
            store.recordAccess(handle, T0.plusSeconds(2));

            assertAll("absolute deadline still binds",
                    () -> assertTrue(store.resolve(handle, created.absoluteDeadline()).isEmpty()),
                    () -> assertEquals(List.of("s1"), List.copyOf(ended)),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), List.copyOf(causes)));
        }

        @Test
        @DisplayName("Should compute an ordinary idle deadline unchanged")
        void shouldKeepOrdinaryIdleDeadline() {
            Duration idleTimeout = Duration.ofMinutes(30);
            InMemorySessionStore store = newStore(Duration.ofHours(1), idleTimeout, 1_000, 10);

            SessionEntry entry = store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), T0);

            assertEquals(T0.plus(idleTimeout), entry.idleDeadline(idleTimeout));
        }
    }
}
