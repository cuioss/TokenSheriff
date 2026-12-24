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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Login through the BFF extension against real Keycloak: the challenge of a request without a session, the
 * login start with its return address, the callback, the session cookie and the identity a protected
 * resource of the application then sees.
 */
@DisplayName("BFF login against real Keycloak")
class BffLoginSpecIT extends BaseIntegrationTest {

    private static final String RETURN_ADDRESS = "/bff-app/me?from=login";

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should redirect a navigation without a session to the login start, with the address it asked for")
    void shouldChallengeNavigationWithRedirect() {
        Response answer = browser.get(BffBrowser.ME_PATH, Map.of("Accept", "text/html", "Sec-Fetch-Mode", "navigate"));

        assertAll("the challenge of a navigation",
                () -> assertEquals(302, answer.statusCode()),
                () -> assertEquals(BffBrowser.LOGIN_PATH + "?return=" + BffBrowser.encode(BffBrowser.ME_PATH),
                        answer.getHeader(BffBrowser.LOCATION)));
    }

    @Test
    @DisplayName("Should answer a scripted request without a session with a 401 problem that names the login start")
    void shouldChallengeScriptedRequestWithProblem() {
        Response answer = browser.get(BffBrowser.ME_PATH);

        assertAll("the challenge of a scripted request",
                () -> assertEquals(401, answer.statusCode()),
                () -> assertTrue(answer.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                        "the challenge must be a problem document, got " + answer.contentType()),
                () -> assertTrue(answer.jsonPath().getString("type").endsWith("/no-session")),
                () -> assertEquals(BffBrowser.LOGIN_PATH, answer.jsonPath().getString("login")));
    }

    @Test
    @DisplayName("Should send the browser to the identity provider and bind the started login to a cookie")
    void shouldStartLoginAtIdentityProvider() {
        Response start = browser.startLogin(RETURN_ADDRESS);

        String pendingCookie = BffBrowser.setCookie(start, BffBrowser.PENDING_LOGIN_COOKIE);
        assertAll("the login start",
                () -> assertEquals(302, start.statusCode()),
                () -> assertTrue(start.getHeader(BffBrowser.LOCATION).startsWith(BffBrowser.AUTHORIZATION_ENDPOINT + "?"),
                        "the browser must be sent to the public authorization endpoint"),
                () -> assertFalse(start.getHeader(BffBrowser.LOCATION).contains(BffBrowser.encode(RETURN_ADDRESS)),
                        "the return address must stay at the application"),
                () -> assertNotNull(pendingCookie, "the started login must be bound to this browser"),
                () -> assertTrue(pendingCookie.endsWith("; Path=/; Secure; HttpOnly; SameSite=Lax"),
                        "pending-login cookie attributes, got " + pendingCookie));

        // Finish the login, so that it does not stay in the pending-login store.
        assertEquals(302, browser.get(browser.authenticateAt(start.getHeader(BffBrowser.LOCATION))).statusCode());
    }

    @Test
    @DisplayName("Should complete the login at the callback: session cookie set, browser returned to its address")
    void shouldCompleteLoginAtCallback() {
        Response callback = browser.login(RETURN_ADDRESS);

        String sessionCookie = BffBrowser.setCookie(callback, BffBrowser.SESSION_COOKIE);
        String pendingCookie = BffBrowser.setCookie(callback, BffBrowser.PENDING_LOGIN_COOKIE);
        assertAll("the callback",
                () -> assertEquals(302, callback.statusCode()),
                () -> assertEquals(RETURN_ADDRESS, callback.getHeader(BffBrowser.LOCATION),
                        "the browser must return to the address the login was started with"),
                () -> assertEquals("no-referrer", callback.getHeader("Referrer-Policy")),
                () -> assertNotNull(sessionCookie, "the callback must set the session cookie"),
                () -> assertTrue(sessionCookie.matches(
                                "__Host-sheriff-session=[^;]+; Max-Age=[1-9]\\d*; Path=/; Secure; HttpOnly; SameSite=Lax"),
                        "session cookie attributes, got " + sessionCookie),
                () -> assertFalse(sessionCookie.contains("Domain="), "a __Host- cookie names no domain"),
                () -> assertNotNull(pendingCookie, "the callback must clear the pending-login cookie"),
                () -> assertTrue(pendingCookie.startsWith(BffBrowser.PENDING_LOGIN_COOKIE + "=; Max-Age=0"),
                        "the pending-login cookie must be cleared, got " + pendingCookie),
                () -> assertFalse(browser.holdsApplicationCookie(BffBrowser.PENDING_LOGIN_COOKIE)));
    }

    @Test
    @DisplayName("Should give a protected resource the identity of the session: subject, groups as roles, augmentor value")
    void shouldGiveProtectedResourceTheIdentity() {
        browser.login(RETURN_ADDRESS);

        Response answer = browser.get(BffBrowser.ME_PATH);

        assertEquals(200, answer.statusCode(), "a request with the session cookie must reach the resource");
        JsonPath me = answer.jsonPath();
        JsonPath stored = BffBrowser.liveSession(browser.sessionCookie());
        List<String> roles = me.getList("roles", String.class);
        assertAll("the identity the resource sees",
                () -> assertFalse(me.getString("sub").isBlank(), "the resource must see a principal"),
                () -> assertEquals(sessionInfoClaim("sub"), me.getString("sub"), "the principal is the subject"),
                () -> assertEquals("silver", me.getString("acr"),
                        "the realm's acr.loa.map names the level of a password login"),
                () -> assertEquals(BffBrowser.USERNAME, sessionInfoClaim("preferred_username"),
                        "the session belongs to the user who logged in"),
                () -> assertTrue(roles.contains("bff-readers"), "the groups of the user are the roles, got " + roles),
                () -> assertEquals("readers", me.getString("tenant"), "the augmentor's value is an attribute"),
                () -> assertEquals(stored.getString("acr"), me.getString("acr")),
                () -> assertEquals(stored.getString("auth_time"), me.getString("auth_time")));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"https://attacker.example/landing", "/q/health", "/bff-app/../q/health",
            "/bff-app/%2e%2e/q/health", "/bff-app/a/%2E./q/health", "/bff-app/..%2fq/health"})
    @DisplayName("Should return to the application's start page when the return address is not one of its own")
    void shouldReplaceForeignReturnAddress(String returnAddress) {
        Response callback = browser.login(returnAddress);

        assertAll("the callback of a login started with the return address " + returnAddress,
                () -> assertEquals(302, callback.statusCode()),
                () -> assertEquals(BffBrowser.ME_PATH, callback.getHeader(BffBrowser.LOCATION),
                        "the application's ReturnAddressPolicy must replace the address"));
    }

    @Test
    @DisplayName("Should refuse a callback this browser started no login for, and set no session")
    void shouldRefuseCallbackWithoutStartedLogin() {
        BffBrowser victim = new BffBrowser();
        Response start = browser.startLogin(RETURN_ADDRESS);
        String callbackOfAttacker = browser.authenticateAt(start.getHeader(BffBrowser.LOCATION));

        // The victim's browser is sent to a callback address of a login another browser started.
        Response answer = victim.get(callbackOfAttacker);

        assertAll("the callback in a browser that started no login",
                // With the step-up on, a callback that belongs to no started login of this browser is taken
                // as the return of a step-up, and that needs a session.
                () -> assertEquals(401, answer.statusCode(), "the callback must be refused"),
                () -> assertTrue(answer.jsonPath().getString("type").endsWith("/no-session"),
                        "got " + answer.jsonPath().getString("type")),
                () -> assertNull(BffBrowser.setCookie(answer, BffBrowser.SESSION_COOKIE),
                        "a refused callback must set no session cookie"),
                () -> assertFalse(victim.holdsApplicationCookie(BffBrowser.SESSION_COOKIE)));

        // The login is still the first browser's: it completes there.
        assertEquals(302, browser.get(callbackOfAttacker).statusCode());
    }

    private String sessionInfoClaim(String name) {
        return browser.get(BffBrowser.SESSION_INFO_PATH).jsonPath().getString("claims." + name);
    }
}
