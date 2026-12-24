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

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The bounds of the pending-login store against the running application. The test application keeps at
 * most a hundred started logins, two per source address ({@code sheriff.bff.pending-login.max-total=100},
 * {@code max-per-source=2}), each for one minute, and takes the source address from
 * {@code X-Forwarded-For}, so this test starts logins from many sources.
 * <p>
 * Every other class starts its logins from the address of the test host, which is one source and holds
 * at most two started logins. That makes the number of started logins in the store known without a
 * look into it, and the count of the total bound exact.
 * <p>
 * The two bounds answer differently: a source at its own bound loses its oldest started login to the new
 * one, and only the total bound refuses a login start, with {@code 503}.
 * <p>
 * The started logins of the total-bound test are not completed: the test waits one lifetime, until the
 * last of them has expired, so that the tests after it find the store empty.
 */
@DisplayName("BFF pending-login capacity")
class BffPendingLoginCapacitySpecIT extends BaseIntegrationTest {

    private static final String FORWARDED_FOR = "X-Forwarded-For";

    private static final int MAX_TOTAL = 100;
    private static final int MAX_PER_SOURCE = 2;

    /** The lifetime of a started login in the test application. */
    private static final Duration LIFETIME = Duration.ofMinutes(1);

    /** That lifetime with a margin. */
    private static final Duration UNTIL_EXPIRED = Duration.ofSeconds(90);

    /**
     * Addresses of a documentation range of RFC 5737: no request of another test comes from them. The
     * last octet is the number of the source.
     */
    private static final String SOURCE_PREFIX = "198.51.100.";

    /** A source that starts no login while the store is filled. */
    private static final String LATE_SOURCE = "203.0.113.7";

    /** The browsers whose started login is to be completed after the test, with its authorization request. */
    private final Map<BffBrowser, String> started = new LinkedHashMap<>();

    @AfterEach
    void completeStartedLoginsAndSignOut() {
        // A started login left behind would hold its place for the store's lifetime.
        Map<BffBrowser, String> open = new LinkedHashMap<>(started);
        started.clear();
        open.forEach((browser, authorizationUrl) -> {
            browser.get(browser.authenticateAt(authorizationUrl));
            browser.signOut();
        });
    }

    @Test
    @DisplayName("Should answer 503 with Retry-After when the store is full, and accept a login start again once the started logins expired")
    void shouldRefuseLoginStartAtTotalBound() {
        try {
            // What the classes before this one left behind came from this host's own address, so two
            // more starts from it put exactly its bound of started logins into the store.
            for (int login = 0; login < MAX_PER_SOURCE; login++) {
                assertEquals(302, new BffBrowser().startLogin(BffBrowser.ME_PATH).statusCode(),
                        "a login start from the address of the test itself");
            }

            assertEquals(MAX_TOTAL - MAX_PER_SOURCE, fillStore(),
                    "beside the " + MAX_PER_SOURCE + " of this host the store must take logins up to its total bound of "
                            + MAX_TOTAL + " exactly");

            Response refused = new BffBrowser().startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, LATE_SOURCE));

            assertAll("the login start of one more source at the total bound",
                    () -> assertEquals(503, refused.statusCode()),
                    () -> assertTrue(refused.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                            "got " + refused.contentType()),
                    () -> assertTrue(refused.jsonPath().getString("type").endsWith("/capacity-reached")),
                    () -> assertEquals("60", refused.getHeader("Retry-After")),
                    () -> assertNull(BffBrowser.setCookie(refused, BffBrowser.PENDING_LOGIN_COOKIE),
                            "a refused start binds nothing to the browser"),
                    () -> assertNull(refused.getHeader(BffBrowser.LOCATION)));
        } finally {
            // Also after a failure: the tests after this one must find the store empty. The last started
            // login of the fill expires one lifetime from now; a first free place alone would leave the
            // store nearly full for the next test.
            Instant emptyAt = Instant.now().plus(LIFETIME).plusSeconds(2);
            await("the started logins of the fill expire").atMost(UNTIL_EXPIRED)
                    .pollInterval(Duration.ofSeconds(3)).until(() -> Instant.now().isAfter(emptyAt));
            BffBrowser late = new BffBrowser();
            Response accepted = late.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, LATE_SOURCE));
            assertEquals(302, accepted.statusCode(), "the store takes a login start again once the fill expired");
            started.put(late, accepted.getHeader(BffBrowser.LOCATION));
        }
    }

    @Test
    @DisplayName("Should give a source at its own bound a new login in place of its oldest, without refusing it")
    void shouldReplaceOldestLoginOfSourceAtItsBound() {
        String source = SOURCE_PREFIX + 200;
        BffBrowser oldest = start(source);
        String authorizationUrlOfOldest = started.remove(oldest);
        start(source);

        BffBrowser third = new BffBrowser();
        Response accepted = third.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, source));
        assertEquals(302, accepted.statusCode(), "a source at its own bound is not refused");
        started.put(third, accepted.getHeader(BffBrowser.LOCATION));

        // The oldest login of that source gave way: its callback names no started login any more.
        Response callbackOfOldest = oldest.get(oldest.authenticateAt(authorizationUrlOfOldest));
        assertAll("the callback of the replaced login",
                () -> assertEquals(400, callbackOfOldest.statusCode(), "the replaced login must not complete"),
                () -> assertTrue(callbackOfOldest.jsonPath().getString("type").endsWith("/login-refused"),
                        "got " + callbackOfOldest.jsonPath().getString("type")),
                () -> assertNull(BffBrowser.setCookie(callbackOfOldest, BffBrowser.SESSION_COOKIE),
                        "and must set no session cookie"));
    }

    /**
     * Starts logins, two per source, until the store refuses one.
     *
     * @return how many login starts the store took
     */
    private static int fillStore() {
        int accepted = 0;
        for (int source = 1; source <= MAX_TOTAL / MAX_PER_SOURCE; source++) {
            for (int login = 0; login < MAX_PER_SOURCE; login++) {
                int status = new BffBrowser()
                        .startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, SOURCE_PREFIX + source)).statusCode();
                if (status == 503) {
                    return accepted;
                }
                assertEquals(302, status, "a login start of source " + source + " is taken or refused as full");
                accepted++;
            }
        }
        return accepted;
    }

    private BffBrowser start(String source) {
        BffBrowser browser = new BffBrowser();
        Response start = browser.startLogin(BffBrowser.ME_PATH, Map.of(FORWARDED_FOR, source));
        assertEquals(302, start.statusCode(), "a login start within the bounds, from " + source);
        started.put(browser, start.getHeader(BffBrowser.LOCATION));
        return browser;
    }
}
