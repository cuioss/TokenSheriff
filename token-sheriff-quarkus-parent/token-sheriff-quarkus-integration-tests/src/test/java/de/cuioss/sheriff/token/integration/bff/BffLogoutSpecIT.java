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
import io.restassured.RestAssured;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Logout through the BFF extension against real Keycloak: the session ends at the application, the cookie
 * is cleared, and the answer names the address that ends the session at the identity provider.
 */
@DisplayName("BFF logout against real Keycloak")
class BffLogoutSpecIT extends BaseIntegrationTest {

    private static final String END_SESSION_ENDPOINT =
            "https://localhost:1443/realms/integration/protocol/openid-connect/logout";
    private static final String SIGNED_OUT = BffBrowser.ORIGIN + "/bff-app/signed-out";

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should end the session, clear the cookie and name the identity provider's end-session address")
    void shouldEndSessionOnLogout() {
        browser.login(BffBrowser.ME_PATH);
        String sessionCookie = browser.sessionCookie();
        int endedBefore = BffBrowser.endedSessions("LOGOUT");

        Response logout = browser.post(BffBrowser.LOGOUT_PATH, Map.of(BffBrowser.ORIGIN_HEADER, BffBrowser.ORIGIN));

        String cleared = BffBrowser.setCookie(logout, BffBrowser.SESSION_COOKIE);
        String redirect = logout.jsonPath().getString("redirect");
        assertAll("the logout",
                () -> assertEquals(200, logout.statusCode()),
                () -> assertNotNull(cleared, "the logout must clear the session cookie"),
                () -> assertTrue(cleared.startsWith(BffBrowser.SESSION_COOKIE + "=; Max-Age=0"),
                        "the session cookie must be cleared, got " + cleared),
                () -> assertNotNull(redirect, "the answer must name where the browser goes next"),
                () -> assertTrue(redirect.startsWith(END_SESSION_ENDPOINT + "?"),
                        "the redirect must be the public end-session endpoint, got " + redirect),
                () -> assertTrue(redirect.contains("post_logout_redirect_uri=" + BffBrowser.encode(SIGNED_OUT)),
                        "the configured post-logout redirect URI must be sent"),
                () -> assertEquals(404, BffBrowser.probe(sessionCookie).statusCode(),
                        "the session must be gone from the store"),
                () -> assertEquals(401, browser.get(BffBrowser.SESSION_INFO_PATH).statusCode()),
                () -> assertEquals(endedBefore + 1, BffBrowser.endedSessions("LOGOUT"),
                        "the application's SessionEndedListener must be told once, with the cause LOGOUT"));
    }

    @Test
    @DisplayName("Should make a replayed session cookie useless after the logout")
    void shouldRefuseSessionCookieAfterLogout() {
        browser.login(BffBrowser.ME_PATH);
        String sessionCookie = browser.sessionCookie();
        browser.post(BffBrowser.LOGOUT_PATH, Map.of(BffBrowser.ORIGIN_HEADER, BffBrowser.ORIGIN));

        Response replay = RestAssured.given()
                .header("Cookie", sessionCookie).header("Accept", "application/json")
                .get(BffBrowser.ME_PATH);

        assertEquals(401, replay.statusCode(), "a cookie of an ended session must not authenticate");
    }

    @Test
    @DisplayName("Should end the session at the identity provider when the browser follows the redirect")
    void shouldEndProviderSessionThroughRedirect() {
        browser.login(BffBrowser.ME_PATH);
        Response logout = browser.post(BffBrowser.LOGOUT_PATH, Map.of(BffBrowser.ORIGIN_HEADER, BffBrowser.ORIGIN));

        Response endSession = browser.getAtProvider(logout.jsonPath().getString("redirect"));

        assertAll("the identity provider's end-session answer",
                () -> assertEquals(302, endSession.statusCode(),
                        "an id_token_hint with a registered post-logout redirect URI needs no confirmation"),
                () -> assertTrue(endSession.getHeader(BffBrowser.LOCATION).startsWith(SIGNED_OUT),
                        "the browser must return to the application's public page"),
                () -> assertEquals(200, browser.get("/bff-app/signed-out").statusCode(),
                        "the public page needs no session"));
        Response nextLogin = browser.startLogin(BffBrowser.ME_PATH);
        boolean asked = browser.asksForCredentialsAt(nextLogin.getHeader(BffBrowser.LOCATION));
        assertTrue(asked, "the identity provider holds no session for the browser any more");
    }

    @Test
    @DisplayName("Should refuse a logout by GET with 405 and keep the session")
    void shouldRefuseLogoutByGet() {
        browser.login(BffBrowser.ME_PATH);

        Response answer = browser.get(BffBrowser.LOGOUT_PATH);

        assertAll("a logout by GET",
                () -> assertEquals(405, answer.statusCode()),
                () -> assertEquals("POST", answer.getHeader("Allow")),
                () -> assertNull(BffBrowser.setCookie(answer, BffBrowser.SESSION_COOKIE),
                        "the cookie must not be cleared"),
                () -> assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode(), "the session must live on"));
    }
}
