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

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Stream;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A step-up through the BFF extension against real Keycloak: an action of the application asks for an
 * authentication that is recent enough, the extension sends the browser to Keycloak, which asks for the
 * credentials again, and the new authentication goes into the same session — the session keeps its
 * reference and gets a new cookie.
 */
@DisplayName("BFF step-up against real Keycloak")
class BffStepUpSpecIT extends BaseIntegrationTest {

    private static final String SENSITIVE_PATH = "/bff-app/sensitive";
    private static final String STEP_UP = "step_up";

    /** The limit of the action, {@code BffApplicationResource#sensitive}. */
    private static final Duration LIMIT_OF_THE_ACTION = Duration.ofSeconds(10);
    private static final Map<String, String> SAME_ORIGIN_NAVIGATION =
            Map.of(BffBrowser.SEC_FETCH_SITE, BffBrowser.SAME_ORIGIN, "Accept", "text/html");

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should take one step-up into the same session: new authentication, new cookie, same session")
    void shouldStepUpIntoSameSession() {
        browser.login(BffBrowser.ME_PATH);
        String cookieBefore = browser.sessionCookie();
        JsonPath before = BffBrowser.liveSession(cookieBefore);
        assertEquals(200, browser.get(SENSITIVE_PATH).statusCode(), "the login just made is recent enough");
        awaitOlderThan(LIMIT_OF_THE_ACTION, before);

        Response denied = browser.get(SENSITIVE_PATH);
        assertEquals(403, denied.statusCode(), "the action must ask for a newer authentication");
        String stepUpAddress = denied.jsonPath().getString(STEP_UP);
        assertTrue(stepUpAddress.startsWith("/auth/step-up?"), "the step-up address, got " + stepUpAddress);

        Response start = browser.get(stepUpAddress, SAME_ORIGIN_NAVIGATION);
        assertEquals(302, start.statusCode(), "the step-up must send the browser to the identity provider");
        String authorizationUrl = start.getHeader(BffBrowser.LOCATION);
        // Keycloak holds a session for this browser; only the max_age of the step-up makes it ask again.
        Response back = browser.get(browser.authenticateAgainAt(authorizationUrl));

        String cookieAfter = browser.sessionCookie();
        JsonPath after = BffBrowser.liveSession(cookieAfter);
        assertAll("the completed step-up",
                () -> assertEquals(302, back.statusCode()),
                () -> assertEquals(SENSITIVE_PATH, back.getHeader(BffBrowser.LOCATION),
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
                () -> assertEquals(200, browser.get(SENSITIVE_PATH).statusCode(),
                        "the action must be served after the step-up"));
    }

    @Test
    @DisplayName("Should ask for the credentials at once for a step-up with max_age=0")
    void shouldAskForCredentialsWithMaxAgeZero() {
        browser.login(BffBrowser.ME_PATH);
        // auth_time counts whole seconds: within the second of the login the session is of age 0.
        awaitOlderThan(Duration.ofSeconds(1), BffBrowser.liveSession(browser.sessionCookie()));

        Response start = browser.get("/auth/step-up?max_age=0&return=" + BffBrowser.encode(BffBrowser.ME_PATH),
                SAME_ORIGIN_NAVIGATION);
        assertEquals(302, start.statusCode(), "no session is recent enough for max_age=0");
        Response back = browser.get(browser.authenticateAgainAt(start.getHeader(BffBrowser.LOCATION)));

        assertAll("the completed step-up",
                () -> assertEquals(302, back.statusCode()),
                () -> assertEquals(BffBrowser.ME_PATH, back.getHeader(BffBrowser.LOCATION)));
    }

    @Test
    @DisplayName("Should refuse the action to an old session, whatever the request carries")
    void shouldNotLetTheRequestLowerTheLimit() {
        browser.login(BffBrowser.ME_PATH);
        awaitOlderThan(LIMIT_OF_THE_ACTION, BffBrowser.liveSession(browser.sessionCookie()));

        assertAll("an action with a limit of its own", Stream.of("", "?confirmed-after=0", "?confirmed-after=-1",
                "?max_age=86400", "?maxAge=86400", "?max_age=0&acr_values=silver").map(query -> () -> {
            Response denied = browser.get(SENSITIVE_PATH + query);
            assertEquals(403, denied.statusCode(), "the request must not lower the limit: " + query);
            assertFalse(denied.jsonPath().getString(STEP_UP).contains("86400"),
                    "nor reach the step-up address: " + query);
        }));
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

    private static void awaitOlderThan(Duration age, JsonPath session) {
        Instant older = Instant.parse(session.getString("auth_time")).plus(age).plusSeconds(1);
        await("the authentication is older than " + age).atMost(age.plusSeconds(5))
                .until(() -> Instant.now().isAfter(older));
    }
}
