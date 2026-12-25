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
package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.client.KeycloakLevelOfAuthenticationFlow;
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import org.junit.jupiter.api.*;

import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A step-up that asks for a stronger authentication, with {@code acr_values}, against a Keycloak flow with
 * two levels: {@code silver} is reached by a login, {@code gold} only on request.
 */
@DisplayName("BFF step-up to a stronger authentication context against real Keycloak")
class BffStepUpLevelSpecIT extends BaseIntegrationTest {

    private static final String GOLD = "gold";
    private static final Map<String, String> SAME_ORIGIN_NAVIGATION =
            Map.of(BffBrowser.SEC_FETCH_SITE, BffBrowser.SAME_ORIGIN, "Accept", "text/html");

    private static KeycloakLevelOfAuthenticationFlow flow;

    private final BffBrowser browser = new BffBrowser();

    @BeforeAll
    static void createFlow() {
        flow = KeycloakLevelOfAuthenticationFlow.bindTo("integration", "bff-client", "levels-" + UUID.randomUUID());
    }

    @AfterAll
    static void deleteFlow() {
        if (flow != null) {
            flow.close();
        }
    }

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should raise the session from silver to gold, with a new prompt for the credentials")
    void shouldStepUpToTheRequestedContext() {
        browser.login(BffBrowser.ME_PATH);
        JsonPath before = BffBrowser.liveSession(browser.sessionCookie());
        assertEquals("silver", before.getString("acr"), "a login reaches the first level");

        Response start = stepUpToGold();
        assertEquals(302, start.statusCode(), "the session does not satisfy the requested context");
        // The request is pushed, so the address does not show the acr_values; the acr of the session does.
        Response back = browser.get(browser.authenticateAgainAt(start.getHeader(BffBrowser.LOCATION)));

        JsonPath after = BffBrowser.liveSession(browser.sessionCookie());
        assertAll("the completed step-up",
                () -> assertEquals(302, back.statusCode()),
                () -> assertEquals(BffBrowser.ME_PATH, back.getHeader(BffBrowser.LOCATION)),
                () -> assertEquals(GOLD, after.getString("acr")),
                () -> assertEquals(before.getString("reference"), after.getString("reference"),
                        "it must be the same session"),
                () -> assertEquals(GOLD, browser.get(BffBrowser.ME_PATH).jsonPath().getString("acr"),
                        "the application must see the new context"),
                () -> assertEquals(BffBrowser.ME_PATH, stepUpToGold().getHeader(BffBrowser.LOCATION),
                        "a session that holds the context owes no step-up"));
    }

    private Response stepUpToGold() {
        return browser.get("/auth/step-up?acr_values=" + GOLD + "&return=" + BffBrowser.encode(BffBrowser.ME_PATH),
                SAME_ORIGIN_NAVIGATION);
    }
}
