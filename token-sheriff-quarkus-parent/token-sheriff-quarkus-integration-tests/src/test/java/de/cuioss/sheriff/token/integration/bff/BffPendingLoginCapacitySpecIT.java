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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bound of the pending-login store against the running application: the test application allows four
 * started logins per source address ({@code sheriff.bff.pending-login.max-per-source=4}), and every request
 * of this JVM reaches the container from one address. A login start beyond the bound is answered
 * {@code 503}, and the bound is free again when the started logins are completed.
 */
@DisplayName("BFF pending-login capacity")
class BffPendingLoginCapacitySpecIT extends BaseIntegrationTest {

    private static final int MAX_PER_SOURCE = 4;

    /** The browsers that started a login, with the authorization request each was sent to. */
    private final Map<BffBrowser, String> started = new LinkedHashMap<>();
    private final List<BffBrowser> loggedIn = new ArrayList<>();

    @AfterEach
    void drainAndSignOut() {
        // A started login that a failed test left behind would hold its place for the store's lifetime.
        started.forEach((browser, authorizationUrl) -> browser.get(browser.authenticateAt(authorizationUrl)));
        started.keySet().forEach(BffBrowser::signOut);
        loggedIn.forEach(BffBrowser::signOut);
    }

    @Test
    @DisplayName("Should answer 503 with Retry-After to a login start beyond the bound, and accept one again after the logins completed")
    void shouldRefuseLoginStartBeyondBound() {
        for (int i = 0; i < MAX_PER_SOURCE; i++) {
            BffBrowser browser = new BffBrowser();
            Response start = browser.startLogin(BffBrowser.ME_PATH);
            assertEquals(302, start.statusCode(), "login start " + (i + 1) + " is within the bound");
            started.put(browser, start.getHeader(BffBrowser.LOCATION));
        }
        BffBrowser oneTooMany = new BffBrowser();

        Response refused = oneTooMany.startLogin(BffBrowser.ME_PATH);

        assertAll("the login start beyond the bound",
                () -> assertEquals(503, refused.statusCode()),
                () -> assertTrue(refused.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                        "got " + refused.contentType()),
                () -> assertTrue(refused.jsonPath().getString("type").endsWith("/capacity-reached")),
                () -> assertEquals("60", refused.getHeader("Retry-After")),
                () -> assertNull(BffBrowser.setCookie(refused, BffBrowser.PENDING_LOGIN_COOKIE),
                        "a refused start binds nothing to the browser"),
                () -> assertNull(refused.getHeader(BffBrowser.LOCATION)));

        // Completing the started logins frees the bound.
        Map<BffBrowser, String> toComplete = new LinkedHashMap<>(started);
        started.clear();
        toComplete.forEach((browser, authorizationUrl) -> {
            assertEquals(302, browser.get(browser.authenticateAt(authorizationUrl)).statusCode(),
                    "a login started within the bound must complete");
            loggedIn.add(browser);
        });

        Response accepted = oneTooMany.startLogin(BffBrowser.ME_PATH);
        assertEquals(302, accepted.statusCode(), "the bound must be free once the started logins are completed");
        started.put(oneTooMany, accepted.getHeader(BffBrowser.LOCATION));
    }
}
