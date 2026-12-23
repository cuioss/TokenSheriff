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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.session.SessionInfoOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The edge of the session-info endpoint of {@code BFF-9}: the outcome of the session module's view reaches
 * the answer unchanged. What the view decides is the session module's and is not tested here.
 */
@DisplayName("Session-info edge")
class BffEndpointsSessionInfoTest {

    private static final Map<String, String> CLAIMS = Map.of(
            BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, "name,email",
            BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW, "name");

    private static final String PROFILE = "\"sid\":\"sid-1\",\"name\":\"Alice <Example>\",\"email\":\"alice@example.com\"";

    private static List<BffResponse.Header> headersOf(SessionInfoOutcome outcome) {
        return outcome.headers().entrySet().stream()
                .map(header -> new BffResponse.Header(header.getKey(), header.getValue())).toList();
    }

    @Test
    @DisplayName("renders the 401 of the view unchanged, no-store included")
    void shouldRender401Unchanged() {
        BffFixture fixture = new BffFixture(CLAIMS);
        SessionInfoOutcome outcome = fixture.sessionInfo.view(null, null);

        BffResponse response = fixture.endpoints.sessionInfo(get(null, null));

        assertAll(
                () -> assertEquals(401, outcome.status(), "the view refuses a request without a session"),
                () -> assertEquals(outcome.status(), response.status()),
                () -> assertEquals(headersOf(outcome), response.headers(),
                        "the answer carries the view's headers and no other"),
                () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                () -> assertEquals(JsonWriter.write(outcome.body()), response.body()));
    }

    @Test
    @DisplayName("renders the 403 of the view unchanged, no-store included")
    void shouldRender403Unchanged() {
        BffFixture fixture = new BffFixture(CLAIMS);
        fixture.engine.idTokenMembers = PROFILE;
        String session = fixture.login();
        SessionInfoOutcome outcome = fixture.sessionInfo.view(session, "phone_number");

        BffResponse response = fixture.endpoints.sessionInfo(get(session, "claims=phone_number"));

        assertAll(
                () -> assertEquals(403, outcome.status(), "the view refuses a claim outside the allowlist"),
                () -> assertEquals(outcome.status(), response.status()),
                () -> assertEquals(headersOf(outcome), response.headers()),
                () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                () -> assertEquals(JsonWriter.write(outcome.body()), response.body()));
    }

    @Test
    @DisplayName("renders the view of a session unchanged: the configured default view")
    void shouldRenderDefaultViewUnchanged() {
        BffFixture fixture = new BffFixture(CLAIMS);
        fixture.engine.idTokenMembers = PROFILE;
        String session = fixture.login();
        SessionInfoOutcome outcome = fixture.sessionInfo.view(session, null);

        BffResponse response = fixture.endpoints.sessionInfo(get(session, null));

        assertAll(
                () -> assertEquals(200, response.status()),
                () -> assertEquals(headersOf(outcome), response.headers()),
                () -> assertEquals(JsonWriter.write(outcome.body()), response.body()));
    }

    @Test
    @DisplayName("hands the claims parameter to the view")
    void shouldHandClaimsParameterToView() {
        BffFixture fixture = new BffFixture(CLAIMS);
        fixture.engine.idTokenMembers = PROFILE;
        String session = fixture.login();

        BffResponse byDefault = fixture.endpoints.sessionInfo(get(session, null));
        BffResponse selected = fixture.endpoints.sessionInfo(get(session, "claims=email"));

        assertEquals(JsonWriter.write(fixture.sessionInfo.view(session, "email").body()), selected.body());
        assertEquals(JsonWriter.write(fixture.sessionInfo.view(session, null).body()), byDefault.body());
    }
}
