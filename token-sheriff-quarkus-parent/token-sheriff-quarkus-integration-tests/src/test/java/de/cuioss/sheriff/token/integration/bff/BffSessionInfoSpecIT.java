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
import java.util.Set;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The session-info endpoint of the BFF extension against real Keycloak: {@code 401} before a login, the
 * curated view after it, and the rule that reading it is no use of the session — repeated polls leave the
 * idle deadline where it is.
 */
@DisplayName("BFF session-info against real Keycloak")
class BffSessionInfoSpecIT extends BaseIntegrationTest {

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should answer 401 with a problem document before a login")
    void shouldAnswerUnauthorizedBeforeLogin() {
        Response answer = browser.get(BffBrowser.SESSION_INFO_PATH);

        assertAll("session-info without a session",
                () -> assertEquals(401, answer.statusCode()),
                () -> assertTrue(answer.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                        "got " + answer.contentType()),
                () -> assertEquals(401, answer.jsonPath().getInt("status")),
                () -> assertNull(answer.jsonPath().get("login"),
                        "the view is read by a script: it is told the state, not where to navigate"),
                () -> assertEquals("no-store", answer.getHeader("Cache-Control")));
    }

    @Test
    @DisplayName("Should disclose the configured default view after a login, and nothing else")
    void shouldDiscloseDefaultViewAfterLogin() {
        browser.login(BffBrowser.ME_PATH);

        Response answer = browser.get(BffBrowser.SESSION_INFO_PATH);

        assertEquals(200, answer.statusCode());
        JsonPath view = answer.jsonPath();
        Map<String, Object> claims = view.getMap("claims");
        Map<String, Object> session = view.getMap("session");
        assertAll("the default view",
                () -> assertEquals(Set.of("sub", "preferred_username"), claims.keySet(),
                        "the default view is sheriff.bff.session-info.default-view"),
                () -> assertEquals(BffBrowser.USERNAME, claims.get("preferred_username")),
                () -> assertTrue(session.containsKey("expires_at"), "session members, got " + session.keySet()),
                () -> assertTrue(session.containsKey("auth_time"), "session members, got " + session.keySet()),
                () -> assertFalse(answer.asString().contains("access_token"), "the view holds no token"),
                () -> assertFalse(answer.asString().contains("refresh_token"), "the view holds no token"),
                () -> assertEquals("no-store", answer.getHeader("Cache-Control")));
    }

    @Test
    @DisplayName("Should disclose an allowed claim and a contributed member on request, and refuse one that is not allowed")
    void shouldDiscloseOnlyAllowedClaims() {
        browser.login(BffBrowser.ME_PATH);

        Response allowed = browser.get(BffBrowser.SESSION_INFO_PATH + "?claims=groups,display_name");
        Response refused = browser.get(BffBrowser.SESSION_INFO_PATH + "?claims=email");

        assertAll("the requested views",
                () -> assertEquals(200, allowed.statusCode()),
                () -> assertTrue(allowed.jsonPath().getList("claims.groups", String.class).contains("bff-readers"),
                        "the groups claim must be disclosed, got " + allowed.asString()),
                () -> assertTrue(allowed.jsonPath().getString("claims.display_name").startsWith("Member of "),
                        "the SessionViewContributor's member must be disclosed, got " + allowed.asString()),
                () -> assertEquals(403, refused.statusCode(),
                        "a claim outside sheriff.bff.session-info.allowed-claims must be refused"));
    }

    @Test
    @DisplayName("Should leave the idle deadline unchanged over repeated polls, while a use of the session moves it")
    void shouldNotMoveIdleDeadlineByPolling() {
        browser.login(BffBrowser.ME_PATH);
        String sessionCookie = browser.sessionCookie();
        Instant afterLogin = idleDeadline(sessionCookie);

        // Poll for longer than the resolution of the deadline: a poll that counted as an access would move it.
        Instant pollUntil = Instant.now().plusMillis(2_500);
        await("polls spread over more than two seconds").atMost(Duration.ofSeconds(10))
                .pollInterval(Duration.ofMillis(400))
                .until(() -> {
                    assertEquals(200, browser.get(BffBrowser.SESSION_INFO_PATH).statusCode());
                    return Instant.now().isAfter(pollUntil);
                });
        Instant afterPolls = idleDeadline(sessionCookie);

        // Positive control: the same session, used by a request of the application, does move.
        assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode());
        Instant afterUse = idleDeadline(sessionCookie);

        assertAll("the idle deadline",
                () -> assertEquals(afterLogin, afterPolls, "session-info polls must not move the idle deadline"),
                () -> assertTrue(afterUse.isAfter(afterPolls),
                        "a request to the application must move it: " + afterPolls + " -> " + afterUse));
    }

    private static Instant idleDeadline(String sessionCookie) {
        return Instant.parse(BffBrowser.liveSession(sessionCookie).getString("idle_deadline"));
    }
}
