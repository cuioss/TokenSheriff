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

import de.cuioss.sheriff.token.session.ResolvedSession;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link LoginAugmentation}: what the application's augmentors add to a session at login, and that nothing
 * is kept for a session that ended while it was added ({@code BFF-6}).
 */
@DisplayName("Login augmentation")
class LoginAugmentationTest {

    private final GateFixture fixture = new GateFixture();

    @Test
    @DisplayName("is inactive without an augmentor: asks nothing and keeps nothing")
    void shouldBeInactiveWithoutAugmentor() {
        LoginAugmentation augmentation = new LoginAugmentation(List.of(), fixture.sideTable);
        ResolvedSession session = fixture.resolved(fixture.login());

        Map<String, Object> values = augmentation.valuesOf(session.sessionRecord());
        augmentation.remember(session, values, fixture.sessions);

        assertFalse(augmentation.isActive());
        assertEquals(Map.of(), values);
        assertNull(fixture.sideTable.valuesOf(session.sessionReference()));
    }

    @Test
    @DisplayName("keeps the values of a session that is live")
    void shouldKeepValuesOfLiveSession() {
        LoginAugmentation augmentation = new LoginAugmentation(List.of(_ -> Map.of("tenant", "t-1")),
                fixture.sideTable);
        ResolvedSession session = fixture.resolved(fixture.login());

        augmentation.remember(session, augmentation.valuesOf(session.sessionRecord()), fixture.sessions);

        assertTrue(augmentation.isActive());
        assertEquals(Map.of("tenant", "t-1"), fixture.sideTable.valuesOf(session.sessionReference()));
    }

    @Test
    @DisplayName("keeps nothing for a session that ended before its values were stored")
    void shouldKeepNothingForEndedSession() {
        LoginAugmentation augmentation = new LoginAugmentation(List.of(_ -> Map.of("tenant", "t-1")),
                fixture.sideTable);
        String cookie = fixture.login();
        ResolvedSession session = fixture.resolved(cookie);
        Map<String, Object> values = augmentation.valuesOf(session.sessionRecord());
        // The end is announced now, before the values exist: no later announcement would remove them.
        fixture.sessions.end(cookie);

        augmentation.remember(session, values, fixture.sessions);

        assertNull(fixture.sideTable.valuesOf(session.sessionReference()));
        assertEquals(0, fixture.sideTable.valueEntries());
    }
}
