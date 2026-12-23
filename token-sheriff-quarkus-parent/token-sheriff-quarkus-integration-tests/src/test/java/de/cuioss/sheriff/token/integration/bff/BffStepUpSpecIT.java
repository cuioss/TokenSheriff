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
import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A step-up through the BFF extension against real Keycloak: an action of the application asks for an
 * authentication newer than the session's, the extension sends the browser to Keycloak with
 * {@code max_age=0}, and the new authentication goes into the same session — the session keeps its
 * reference and gets a new cookie.
 */
@DisplayName("BFF step-up against real Keycloak")
class BffStepUpSpecIT extends BaseIntegrationTest {

    private static final String SENSITIVE_PATH = "/bff-app/sensitive?confirmed-after=";
    private static final Map<String, String> SAME_ORIGIN_NAVIGATION =
            Map.of(BffBrowser.SEC_FETCH_SITE, BffBrowser.SAME_ORIGIN, "Accept", "text/html");

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should take one step-up into the same session: new authentication, new cookie, same session")
    void shouldStepUpIntoSameSession() throws InterruptedException {
        browser.login(BffBrowser.ME_PATH);
        String cookieBefore = browser.sessionCookie();
        JsonPath before = BffBrowser.liveSession(cookieBefore);
        // The action asks for an authentication made from now on; the login is older by more than a second.
        Thread.sleep(1_100);
        String sensitive = SENSITIVE_PATH + Instant.now().getEpochSecond();

        Response denied = browser.get(sensitive);
        assertEquals(403, denied.statusCode(), "the action must ask for a newer authentication");
        String stepUpAddress = denied.jsonPath().getString("step_up");
        assertTrue(stepUpAddress.startsWith("/auth/step-up?"), "the step-up address, got " + stepUpAddress);

        Response start = browser.get(stepUpAddress, SAME_ORIGIN_NAVIGATION);
        assertEquals(302, start.statusCode(), "the step-up must send the browser to the identity provider");
        String authorizationUrl = start.getHeader(BffBrowser.LOCATION);
        // Keycloak holds a session for this browser; only max_age=0 makes it ask again. authenticateAt
        // submits the credentials when asked and fails when Keycloak answers anything else.
        Response back = browser.get(browser.authenticateAt(authorizationUrl));

        String cookieAfter = browser.sessionCookie();
        JsonPath after = BffBrowser.liveSession(cookieAfter);
        assertAll("the completed step-up",
                () -> assertEquals(302, back.statusCode()),
                () -> assertEquals(sensitive, back.getHeader(BffBrowser.LOCATION),
                        "the browser must return to the action that asked for the step-up"),
                () -> assertNotEquals(cookieBefore, cookieAfter, "the session must get a new cookie"),
                () -> assertEquals(404, BffBrowser.probe(cookieBefore).statusCode(),
                        "the cookie from before the step-up must name no session any more"),
                () -> assertEquals(before.getString("reference"), after.getString("reference"),
                        "it must be the same session"),
                () -> assertEquals(before.getString("sid"), after.getString("sid"),
                        "and the same session at the identity provider"),
                () -> assertTrue(Instant.parse(after.getString("auth_time"))
                                .isAfter(Instant.parse(before.getString("auth_time"))),
                        "the session must hold the new authentication: " + before.getString("auth_time")
                                + " -> " + after.getString("auth_time")),
                () -> assertEquals(200, browser.get(sensitive).statusCode(),
                        "the action must be served after the step-up"));
    }

    @Test
    @DisplayName("Should refuse a step-up start that is not marked same-origin, and one without a session")
    void shouldRefuseStepUpStartFromElsewhere() {
        String stepUp = "/auth/step-up?max_age=0&return=" + BffBrowser.encode(BffBrowser.ME_PATH);
        Response withoutSession = new BffBrowser().get(stepUp, SAME_ORIGIN_NAVIGATION);
        browser.login(BffBrowser.ME_PATH);
        String cookie = browser.sessionCookie();

        Response crossSite = browser.get(stepUp, Map.of(BffBrowser.SEC_FETCH_SITE, "cross-site"));
        Response unmarked = browser.get(stepUp, Map.of());

        assertAll("refused step-up starts",
                () -> assertEquals(401, withoutSession.statusCode(), "no session, no step-up"),
                () -> assertEquals(403, crossSite.statusCode()),
                () -> assertTrue(crossSite.jsonPath().getString("type").endsWith("/cross-site-request")),
                () -> assertEquals(403, unmarked.statusCode()),
                () -> assertEquals(cookie, browser.sessionCookie(), "a refused start leaves the session as it is"),
                () -> assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode()));
    }
}
