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
import de.cuioss.sheriff.token.integration.client.BackChannelLogoutReceiver;
import de.cuioss.sheriff.token.integration.client.KeycloakAdminSupport;
import io.restassured.response.Response;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * OIDC back-channel logout through the BFF extension against real Keycloak. The realm's {@code bff-client}
 * names the application's {@code /auth/backchannel-logout} as its back-channel logout URL, so Keycloak posts
 * a logout token to the application under test when an administrator ends the user's session.
 * <p>
 * The refusals are shown with a logout token Keycloak really signed, for another client: that client is
 * created at runtime and points at the back-channel sink, as in {@code BackChannelLogoutSpecIT}, and its
 * captured token is then posted to the application.
 */
@DisplayName("BFF back-channel logout against real Keycloak")
class BffBackChannelLogoutSpecIT extends BaseIntegrationTest {

    private static final String REALM = "integration";
    private static final String BACK_CHANNEL_PATH = "/auth/backchannel-logout";
    private static final String TOKEN_ENDPOINT =
            "https://localhost:1443/realms/integration/protocol/openid-connect/token";
    private static final String FORM = "application/x-www-form-urlencoded";
    private static final String LOGOUT_TOKEN = "logout_token";
    private static final String REFUSED = "/logout-token-refused";

    /** Unique per run, so a client left behind by an aborted run never collides with this one. */
    private static final String OTHER_CLIENT_ID = "bff-foreign-bcl-" + UUID.randomUUID();
    private static final String OTHER_CLIENT_SECRET = "bff-foreign-bcl-secret";

    private static final Pattern SID = Pattern.compile("\"sid\"\\s*:\\s*\"([^\"]+)\"");
    private static final Duration PROPAGATION = Duration.ofSeconds(20);

    private static BackChannelLogoutReceiver receiver;
    private static boolean otherClientCreated;

    private final BffBrowser browser = new BffBrowser();

    @BeforeAll
    static void createForeignClient() {
        receiver = new BackChannelLogoutReceiver();
        KeycloakAdminSupport.createBackChannelLogoutClient(REALM, OTHER_CLIENT_ID, OTHER_CLIENT_SECRET,
                receiver.url(OTHER_CLIENT_ID), true);
        otherClientCreated = true;
    }

    @AfterAll
    static void deleteForeignClient() {
        try {
            if (otherClientCreated) {
                KeycloakAdminSupport.deleteClient(REALM, OTHER_CLIENT_ID);
            }
        } finally {
            if (receiver != null) {
                receiver.close();
            }
        }
    }

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    @Test
    @DisplayName("Should end the session when the identity provider reports the end of its session")
    void shouldEndSessionOnBackChannelLogout() {
        browser.login(BffBrowser.ME_PATH);
        String sessionCookie = browser.sessionCookie();
        String sid = BffBrowser.liveSession(sessionCookie).getString("sid");
        int endedBefore = BffBrowser.endedSessions("BACK_CHANNEL");
        BffBrowser bystander = new BffBrowser();
        try {
            bystander.login(BffBrowser.ME_PATH);

            KeycloakAdminSupport.endSession(REALM, sid);

            await("the logout token reaches the application").atMost(PROPAGATION)
                    .pollInterval(Duration.ofMillis(250))
                    .until(() -> BffBrowser.probe(sessionCookie).statusCode() == 404);
            assertAll("after the back-channel logout",
                    () -> assertEquals(401, browser.get(BffBrowser.SESSION_INFO_PATH).statusCode(),
                            "the browser's cookie names no session any more"),
                    () -> assertEquals(401, browser.get(BffBrowser.ME_PATH).statusCode()),
                    () -> assertEquals(endedBefore + 1, BffBrowser.endedSessions("BACK_CHANNEL"),
                            "the application's SessionEndedListener must be told once, with the cause BACK_CHANNEL"),
                    () -> assertEquals(200, bystander.get(BffBrowser.ME_PATH).statusCode(),
                            "a session of another identity-provider session must live on"));
        } finally {
            bystander.signOut();
        }
    }

    @Test
    @DisplayName("Should refuse a logout token Keycloak issued to another client, and keep the session")
    void shouldRefuseLogoutTokenOfAnotherClient() throws Exception {
        browser.login(BffBrowser.ME_PATH);
        String logoutTokenOfOtherClient = logoutTokenOfOtherClient();

        Response answer = postLogoutToken(logoutTokenOfOtherClient);

        assertAll("a logout token for another audience",
                () -> assertEquals(400, answer.statusCode()),
                () -> assertTrue(answer.contentType().startsWith(BffBrowser.PROBLEM_JSON),
                        "got " + answer.contentType()),
                () -> assertTrue(answer.jsonPath().getString("type").endsWith(REFUSED)),
                () -> assertEquals("no-store", answer.getHeader("Cache-Control")),
                () -> assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode(), "the session must live on"));
    }

    @Test
    @DisplayName("Should refuse a logout token that is no signed token, and keep the session")
    void shouldRefuseUnsignedLogoutToken() {
        browser.login(BffBrowser.ME_PATH);
        String sid = BffBrowser.liveSession(browser.sessionCookie()).getString("sid");
        String forged = unsigned("{\"alg\":\"none\",\"typ\":\"logout+jwt\"}") + "."
                + unsigned("{\"iss\":\"https://localhost:1443/realms/integration\",\"aud\":\"bff-client\","
                        + "\"iat\":" + System.currentTimeMillis() / 1000 + ",\"jti\":\"" + UUID.randomUUID()
                        + "\",\"sid\":\"" + sid + "\","
                        + "\"events\":{\"http://schemas.openid.net/event/backchannel-logout\":{}}}")
                + ".";

        Response answer = postLogoutToken(forged);

        assertAll("a forged logout token that names the live session",
                () -> assertEquals(400, answer.statusCode()),
                () -> assertTrue(answer.jsonPath().getString("type").endsWith(REFUSED)),
                () -> assertEquals(200, browser.get(BffBrowser.ME_PATH).statusCode(), "the session must live on"));
    }

    @Test
    @DisplayName("Should answer a GET of the back-channel logout path with 405")
    void shouldRefuseOtherMethods() {
        Response answer = given().get(BACK_CHANNEL_PATH);

        assertAll("a GET of the back-channel logout path",
                () -> assertEquals(405, answer.statusCode()),
                () -> assertEquals("POST", answer.getHeader("Allow")));
    }

    /** The endpoint is called by the identity provider: no cookie, no origin. */
    private static Response postLogoutToken(String logoutToken) {
        return given().contentType(FORM).formParam(LOGOUT_TOKEN, logoutToken).post(BACK_CHANNEL_PATH);
    }

    /**
     * Opens a Keycloak session of the test user for the other client, ends it, and returns the logout token
     * Keycloak delivered for it to the sink.
     */
    private static String logoutTokenOfOtherClient() throws Exception {
        receiver.clear(OTHER_CLIENT_ID);
        String idToken = given().contentType(FORM)
                .formParam("grant_type", "password")
                .formParam("client_id", OTHER_CLIENT_ID)
                .formParam("client_secret", OTHER_CLIENT_SECRET)
                .formParam("username", BffBrowser.USERNAME)
                .formParam("password", BffBrowser.PASSWORD)
                .formParam("scope", "openid")
                .post(TOKEN_ENDPOINT)
                .then().statusCode(200)
                .extract().jsonPath().getString("id_token");
        String payload = new String(Base64.getUrlDecoder().decode(idToken.split("\\.")[1]), StandardCharsets.UTF_8);
        Matcher sid = SID.matcher(payload);
        assertTrue(sid.find(), "the ID token of the other client must carry a sid");
        KeycloakAdminSupport.endSession(REALM, sid.group(1));
        return receiver.awaitToken(OTHER_CLIENT_ID, PROPAGATION);
    }

    private static String unsigned(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
