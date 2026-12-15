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

import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the store's behaviour at the end of the time line ({@code SESSION-1}, {@code SESSION-2}): a creation
 * whose absolute deadline cannot be represented is refused before either capacity bound ends a session, and
 * an idle deadline that would pass {@link Instant#MAX} after an accepted access saturates there instead of
 * making later lookups and sweeps fail.
 */
@DisplayName("InMemorySessionStore capacity handling and deadlines at the end of the time line")
class InMemorySessionStoreCapacityAndDeadlineTest {

    private static final String ISS = "https://issuer.example.com";

    private final SecureRandom random = new SecureRandom();
    private final List<String> ended = Collections.synchronizedList(new ArrayList<>());

    private InMemorySessionStore newStore(Duration lifetime, Duration idleTimeout, int maxSessions,
            int maxSessionsPerSubject) {
        return new InMemorySessionStore(SessionConfiguration.builder()
                .lifetime(lifetime).idleTimeout(idleTimeout)
                .maxSessions(maxSessions).maxSessionsPerSubject(maxSessionsPerSubject)
                .build(), ended::add);
    }

    private static SessionRecord sessionRecord(String sub) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid(null).amr(List.of("pwd")).groups(List.of()).build();
    }

    @Nested
    @DisplayName("A creation whose absolute deadline lies past Instant.MAX")
    class UnrepresentableCreation {

        private static final Duration ONE_HOUR = Duration.ofHours(1);

        @Test
        @DisplayName("Should leave the subject's live session alone at the per-subject bound")
        void shouldNotEvictAtSubjectBound() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1_000, 1);
            Instant created = Instant.MAX.minus(ONE_HOUR);
            store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), created);
            SessionHandle refusedHandle = SessionHandle.generate(random);
            SessionRecord refusedRecord = sessionRecord("sub1");
            Instant oneSecondLater = created.plusSeconds(1);

            assertThrows(DateTimeException.class,
                    () -> store.create("s2", refusedRecord, refusedHandle, oneSecondLater));

            assertAll("refused creation ends nothing",
                    () -> assertTrue(store.isHeld("s1"), "the live session survives"),
                    () -> assertFalse(store.isHeld("s2"), "no replacement was stored"),
                    () -> assertEquals(1, store.size()),
                    () -> assertEquals(List.of(), List.copyOf(ended), "no end is reported"));
        }

        @Test
        @DisplayName("Should leave an expired session unswept at the total bound")
        void shouldNotSweepAtTotalBound() {
            InMemorySessionStore store = newStore(ONE_HOUR, ONE_HOUR, 1, 10);
            Instant created = Instant.MAX.minus(ONE_HOUR.multipliedBy(2));
            store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), created);
            SessionHandle refusedHandle = SessionHandle.generate(random);
            SessionRecord refusedRecord = sessionRecord("sub2");
            // s1 is expired here, so the old order would have swept it before the deadline failed.
            Instant afterExpiry = Instant.MAX.minus(ONE_HOUR).plusSeconds(1);

            assertThrows(DateTimeException.class,
                    () -> store.create("s2", refusedRecord, refusedHandle, afterExpiry));

            assertAll("refused creation sweeps nothing",
                    () -> assertTrue(store.isHeld("s1"), "the expired session is still held"),
                    () -> assertEquals(1, store.size()),
                    () -> assertEquals(List.of(), List.copyOf(ended)));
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
    }

    @Nested
    @DisplayName("The liveness check a token write runs under the session lock")
    class LivenessCheck {

        private static final Instant T0 = Instant.parse("2026-12-15T00:00:00Z");
        private static final Duration IDLE = Duration.ofMinutes(10);

        @Test
        @DisplayName("Should report a held session live before its deadline and evict it at the deadline")
        void shouldEvictAtTheDeadline() {
            InMemorySessionStore store = newStore(Duration.ofHours(1), IDLE, 1_000, 10);
            store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), T0);

            boolean liveBefore = store.isLiveAt("s1", T0.plus(IDLE).minusNanos(1));
            boolean liveAt = store.isLiveAt("s1", T0.plus(IDLE));

            assertAll("liveness at the idle deadline",
                    () -> assertTrue(liveBefore),
                    () -> assertFalse(liveAt),
                    () -> assertFalse(store.isHeld("s1"), "evicted"),
                    () -> assertEquals(List.of("s1"), List.copyOf(ended), "reported once"));
        }

        @Test
        @DisplayName("Should report an unknown session not live and end nothing")
        void shouldReportUnknownSessionNotLive() {
            InMemorySessionStore store = newStore(Duration.ofHours(1), IDLE, 1_000, 10);

            assertFalse(store.isLiveAt("unknown", T0));
            assertEquals(List.of(), List.copyOf(ended));
        }

        @Test
        @DisplayName("Should reject null arguments")
        void shouldRejectNulls() {
            InMemorySessionStore store = newStore(Duration.ofHours(1), IDLE, 1_000, 10);

            assertAll("null arguments",
                    () -> assertThrows(NullPointerException.class, () -> store.isLiveAt(null, T0)),
                    () -> assertThrows(NullPointerException.class, () -> store.isLiveAt("s1", null)));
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
                    () -> assertEquals(List.of("s1"), List.copyOf(ended)));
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
