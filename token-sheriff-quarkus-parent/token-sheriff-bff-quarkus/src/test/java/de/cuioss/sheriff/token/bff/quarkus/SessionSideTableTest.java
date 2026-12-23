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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionEndedEvent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SessionSideTable}: what the extension keeps per session, and every place an entry is dropped.
 */
@DisplayName("Session side table")
class SessionSideTableTest {

    private final GateFixture.TestClock clock = new GateFixture.TestClock(Instant.parse("2026-01-01T00:00:00Z"));
    private static final int BOUND = 100;

    private final SessionSideTable table = new SessionSideTable(clock, BOUND);

    @Test
    @DisplayName("keeps a copy of a session's values")
    void shouldCopyValues() {
        Map<String, Object> values = new HashMap<>(Map.of("tenant", "t-1"));

        table.remember(7, values);
        values.put("tenant", "changed");

        assertEquals(Map.of("tenant", "t-1"), table.valuesOf(7));
        assertNull(table.valuesOf(8));
    }

    @Test
    @DisplayName("allows a refresh until one was sent, then again once the interval has passed")
    void shouldBoundRefreshInterval() {
        boolean fresh = table.mayRefresh(7);
        table.refreshed(7);
        boolean rightAfter = table.mayRefresh(7);
        clock.advance(SessionSideTable.MIN_REFRESH_INTERVAL.minus(Duration.ofNanos(1)));
        boolean justBefore = table.mayRefresh(7);
        clock.advance(Duration.ofNanos(1));

        assertAll(
                () -> assertTrue(fresh),
                () -> assertFalse(rightAfter),
                () -> assertFalse(justBefore),
                () -> assertTrue(table.mayRefresh(7), "at the end of the interval"),
                () -> assertTrue(table.mayRefresh(8), "the interval is per session"));
    }

    @Test
    @DisplayName("drops both entries of a session that ended, and of no other")
    void shouldDropEntriesAtSessionEnd() {
        table.remember(7, Map.of("tenant", "t-1"));
        table.remember(8, Map.of("tenant", "t-2"));
        table.refreshed(7);
        table.refreshed(8);

        table.sessionEnded(new SessionEndedEvent(GateFixture.recordOf(), 7, SessionEndCause.LOGOUT));

        assertAll(
                () -> assertNull(table.valuesOf(7)),
                () -> assertTrue(table.mayRefresh(7)),
                () -> assertEquals(Map.of("tenant", "t-2"), table.valuesOf(8)),
                () -> assertFalse(table.mayRefresh(8)),
                () -> assertEquals(1, table.valueEntries()),
                () -> assertEquals(1, table.refreshEntries()));
    }

    @Test
    @DisplayName("records an instant under the largest bound a session store can be given")
    void shouldRecordUnderLargestBound() {
        SessionSideTable largest = new SessionSideTable(clock, Integer.MAX_VALUE);

        largest.refreshed(1);

        assertFalse(largest.mayRefresh(1));
    }

    @Test
    @DisplayName("records no instant for a session whose end was announced, however late the record comes")
    void shouldRecordNoInstantAfterEnd() {
        table.remember(7, Map.of());
        table.forget(7);

        table.refreshed(7);

        assertEquals(0, table.refreshEntries());
    }

    @Test
    @DisplayName("keeps at most the bound of refresh instants and drops the oldest for a new one")
    void shouldBoundRefreshEntries() {
        for (long reference = 0; reference < BOUND; reference++) {
            table.refreshed(reference);
        }
        // Refreshed again: session 0 is now the youngest entry, session 1 the oldest.
        table.refreshed(0);

        table.refreshed(BOUND);

        assertAll(
                () -> assertEquals(BOUND, table.refreshEntries()),
                () -> assertFalse(table.mayRefresh(0), "a session refreshed again is not the oldest"),
                () -> assertTrue(table.mayRefresh(1), "the oldest entry was dropped: one more refresh, nothing lost"),
                () -> assertFalse(table.mayRefresh(2)));
    }
}
