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
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The anti-CSRF check of the BFF extension against the running application: a state-changing request that
 * carries the session cookie is served only when the browser says it comes from the application's own
 * origin. The check covers the application's own requests and the extension's logout alike.
 */
@DisplayName("BFF anti-CSRF check")
class BffCsrfSpecIT extends BaseIntegrationTest {

    private static final String NOTES_PATH = "/bff-app/notes";

    private final BffBrowser browser = new BffBrowser();

    @BeforeEach
    void login() {
        browser.login(BffBrowser.ME_PATH);
    }

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    static Stream<Arguments> crossSiteRequests() {
        return Stream.of(
                Arguments.of("no Origin and no Sec-Fetch-Site", Map.of()),
                Arguments.of("a foreign Origin", Map.of(BffBrowser.ORIGIN_HEADER, "https://attacker.example")),
                Arguments.of("the Origin 'null'", Map.of(BffBrowser.ORIGIN_HEADER, "null")),
                Arguments.of("the own host on another port",
                        Map.of(BffBrowser.ORIGIN_HEADER, "https://localhost:9")),
                Arguments.of("Sec-Fetch-Site: cross-site", Map.of(BffBrowser.SEC_FETCH_SITE, "cross-site")),
                Arguments.of("Sec-Fetch-Site: same-site", Map.of(BffBrowser.SEC_FETCH_SITE, "same-site")),
                Arguments.of("a foreign Origin beside Sec-Fetch-Site: cross-site",
                        Map.of(BffBrowser.ORIGIN_HEADER, "https://attacker.example",
                                BffBrowser.SEC_FETCH_SITE, "cross-site")));
    }

    @ParameterizedTest(name = "refuses a state-changing request with {0}")
    @MethodSource("crossSiteRequests")
    @DisplayName("Should refuse a state-changing request that is not shown to be same-origin")
    void shouldRefuseCrossSiteRequest(String description, Map<String, String> headers) {
        Response answer = browser.post(NOTES_PATH, headers);

        assertAll(description,
                () -> assertEquals(403, answer.statusCode()),
                () -> assertTrue(answer.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                        "got " + answer.contentType()),
                () -> assertTrue(answer.jsonPath().getString("type").endsWith("/cross-site-request")),
                () -> assertNull(BffBrowser.setCookie(answer, BffBrowser.SESSION_COOKIE),
                        "a refused request must not touch the cookie"));
    }

    @Test
    @DisplayName("Should serve a state-changing request whose Origin is the application's own")
    void shouldServeRequestWithOwnOrigin() {
        Response answer = browser.post(NOTES_PATH, Map.of(BffBrowser.ORIGIN_HEADER, BffBrowser.ORIGIN));

        assertAll("a same-origin request by Origin",
                () -> assertEquals(200, answer.statusCode()),
                () -> assertEquals(Boolean.TRUE, answer.jsonPath().get("accepted")));
    }

    @Test
    @DisplayName("Should serve a state-changing request the browser marks as same-origin")
    void shouldServeRequestMarkedSameOrigin() {
        Response answer = browser.post(NOTES_PATH, Map.of(BffBrowser.SEC_FETCH_SITE, BffBrowser.SAME_ORIGIN));

        assertEquals(200, answer.statusCode());
    }

    @Test
    @DisplayName("Should not count a refused request as a use of the session")
    void shouldNotMoveIdleDeadlineByRefusedRequest() throws InterruptedException {
        String sessionCookie = browser.sessionCookie();
        String before = BffBrowser.liveSession(sessionCookie).getString("idle_deadline");
        // Longer than the resolution of the deadline, so that a counted access would show.
        Thread.sleep(1_100);

        Response refused = browser.post(NOTES_PATH, Map.of(BffBrowser.ORIGIN_HEADER, "https://attacker.example"));

        assertAll("a refused request",
                () -> assertEquals(403, refused.statusCode()),
                () -> assertEquals(before, BffBrowser.liveSession(sessionCookie).getString("idle_deadline"),
                        "the idle deadline must stay where it was"));
    }

    @Test
    @DisplayName("Should refuse a cross-site logout and keep the session")
    void shouldRefuseCrossSiteLogout() {
        Response answer = browser.post(BffBrowser.LOGOUT_PATH,
                Map.of(BffBrowser.ORIGIN_HEADER, "https://attacker.example"));

        assertAll("a cross-site logout",
                () -> assertEquals(403, answer.statusCode()),
                () -> assertTrue(answer.jsonPath().getString("type").endsWith("/cross-site-request")),
                () -> assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode(), "the session must live on"));
    }

    @Test
    @DisplayName("Should serve a safe request without any origin header")
    void shouldServeSafeRequestWithoutOrigin() {
        assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode(),
                "a GET is no state-changing request and needs no origin");
    }
}
