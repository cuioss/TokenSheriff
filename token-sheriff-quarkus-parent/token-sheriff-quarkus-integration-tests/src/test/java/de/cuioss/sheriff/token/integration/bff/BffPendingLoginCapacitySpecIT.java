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

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bounds of the pending-login store against the running application. The test application keeps at
 * most four started logins, two per source address ({@code sheriff.bff.pending-login.max-total=4},
 * {@code max-per-source=2}), and takes the source address from {@code X-Forwarded-For}, so this test
 * starts logins from several sources.
 * <p>
 * The two bounds answer differently: a source at its own bound loses its oldest started login to the new
 * one, and only the total bound refuses a login start, with {@code 503}.
 */
@DisplayName("BFF pending-login capacity")
class BffPendingLoginCapacitySpecIT extends BaseIntegrationTest {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    /** Addresses of the documentation range of RFC 5737: no request of another test comes from them. */
    private static final String SOURCE_A = "198.51.100.11";
    private static final String SOURCE_B = "198.51.100.12";
    private static final String SOURCE_C = "198.51.100.13";

    /** The browsers whose started login is still in the store, with the authorization request of each. */
    private final Map<BffBrowser, String> started = new LinkedHashMap<>();

    @AfterEach
    void completeStartedLoginsAndSignOut() {
        // A started login a failed test left behind would hold its place for the store's lifetime.
        Map<BffBrowser, String> open = new LinkedHashMap<>(started);
        started.clear();
        open.forEach((browser, authorizationUrl) -> {
            browser.get(browser.authenticateAt(authorizationUrl));
            browser.signOut();
        });
    }

    @Test
    @DisplayName("Should answer 503 with Retry-After when the store is full, and accept a login start again once logins completed")
    void shouldRefuseLoginStartAtTotalBound() {
        start(SOURCE_A);
        start(SOURCE_A);
        start(SOURCE_B);
        start(SOURCE_B);
        BffBrowser oneTooMany = new BffBrowser();

        Response refused = oneTooMany.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, SOURCE_C));

        assertAll("the login start of a third source at the total bound",
                () -> assertEquals(503, refused.statusCode()),
                () -> assertTrue(refused.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                        "got " + refused.contentType()),
                () -> assertTrue(refused.jsonPath().getString("type").endsWith("/capacity-reached")),
                () -> assertEquals("60", refused.getHeader("Retry-After")),
                () -> assertNull(BffBrowser.setCookie(refused, BffBrowser.PENDING_LOGIN_COOKIE),
                        "a refused start binds nothing to the browser"),
                () -> assertNull(refused.getHeader(BffBrowser.LOCATION)));

        // Every started login is still usable, and completing them frees the store.
        Map<BffBrowser, String> open = new LinkedHashMap<>(started);
        started.clear();
        open.forEach((browser, authorizationUrl) -> {
            assertEquals(302, browser.get(browser.authenticateAt(authorizationUrl)).statusCode(),
                    "a login started within the bounds must complete");
            browser.signOut();
        });

        Response accepted = oneTooMany.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, SOURCE_C));
        assertEquals(302, accepted.statusCode(), "the store must take a login again once the others completed");
        started.put(oneTooMany, accepted.getHeader(BffBrowser.LOCATION));
    }

    @Test
    @DisplayName("Should give a source at its own bound a new login in place of its oldest, without refusing it")
    void shouldReplaceOldestLoginOfSourceAtItsBound() {
        BffBrowser oldest = start(SOURCE_A);
        String authorizationUrlOfOldest = started.remove(oldest);
        start(SOURCE_A);

        BffBrowser third = new BffBrowser();
        Response accepted = third.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, SOURCE_A));
        assertEquals(302, accepted.statusCode(), "a source at its own bound is not refused");
        started.put(third, accepted.getHeader(BffBrowser.LOCATION));

        // The oldest login of that source gave way: its callback names no started login any more.
        Response callbackOfOldest = oldest.get(oldest.authenticateAt(authorizationUrlOfOldest));
        assertAll("the callback of the replaced login",
                () -> assertTrue(callbackOfOldest.statusCode() == 400 || callbackOfOldest.statusCode() == 401,
                        "the replaced login must not complete, got " + callbackOfOldest.statusCode()),
                () -> assertNull(BffBrowser.setCookie(callbackOfOldest, BffBrowser.SESSION_COOKIE),
                        "and must set no session cookie"));
    }

    private BffBrowser start(String source) {
        BffBrowser browser = new BffBrowser();
        Response start = browser.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, source));
        assertEquals(302, start.statusCode(), "a login start within the bounds, from " + source);
        started.put(browser, start.getHeader(BffBrowser.LOCATION));
        return browser;
    }
}
