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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;

import static de.cuioss.sheriff.token.integration.TestConstants.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The two tokens of one login through the BFF extension, each sent as a bearer token to the application
 * that logged the user in, against real Keycloak.
 * <p>
 * The application takes bearer tokens beside its sessions, and its issuer expects one audience,
 * {@value #API_AUDIENCE}, which the realm maps into every access token. The ID token of a login names the
 * client as its audience, as
 * <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core, section 2</a>
 * requires, and Keycloak types both tokens {@code JWT}: the audience is what tells them apart. The bearer
 * endpoint {@code /jwt/validate} requires no scope, so nothing but the audience check stands between the
 * ID token and the endpoint.
 * <p>
 * Verifies requirement BFF-12 (the client id is no audience of bearer tokens).
 */
@DisplayName("BFF token kinds against real Keycloak")
class BffTokenKindSpecIT extends BaseIntegrationTest {

    private static final String API_AUDIENCE = "https://api.integration.example";
    private static final String CLIENT_ID = "bff-client";
    private static final String AUDIENCE = "aud";

    private final BffBrowser browser = new BffBrowser();

    @AfterEach
    void signOut() {
        browser.signOut();
    }

    private JsonPath tokensOfLogin() {
        browser.login(BffBrowser.ME_PATH);
        return BffBrowser.tokensOf(browser.sessionCookie());
    }

    /** @return the audiences of a token; Keycloak writes a single audience as a string and several as an array */
    private static List<String> audiencesOf(String token) {
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        Object audience = JsonPath.from(payload).get(AUDIENCE);
        if (audience instanceof List<?> several) {
            return several.stream().map(String::valueOf).toList();
        }
        return List.of(String.valueOf(audience));
    }

    @Test
    @DisplayName("Keycloak names the client in the ID token of the login and the API in its access token")
    void shouldReceiveAnAudiencePerKindOfToken() {
        JsonPath tokens = tokensOfLogin();

        List<String> ofIdToken = audiencesOf(tokens.getString("id_token"));
        List<String> ofAccessToken = audiencesOf(tokens.getString("access_token"));

        assertAll("the audiences of the two tokens of one login",
                () -> assertEquals(List.of(CLIENT_ID), ofIdToken, "the ID token names the client alone"),
                () -> assertTrue(ofAccessToken.contains(API_AUDIENCE),
                        "the access token names the API, got " + ofAccessToken),
                () -> assertFalse(ofAccessToken.contains(CLIENT_ID),
                        "the access token does not name the client, got " + ofAccessToken));
    }

    @Test
    @DisplayName("The ID token of a login is refused as a bearer token on an endpoint that requires no scope")
    void shouldRefuseIdTokenOfLoginAsBearer() {
        String idToken = tokensOfLogin().getString("id_token");

        given()
                .contentType(CONTENT_TYPE_JSON)
                .header(AUTHORIZATION, BEARER_PREFIX + idToken)
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(401)
                .body("valid", equalTo(false))
                .body("message", containsString("Audience mismatch"));
    }

    @Test
    @DisplayName("The access token of the same login, issued for the API, is accepted as a bearer token")
    void shouldAcceptAccessTokenOfLoginAsBearer() {
        String accessToken = tokensOfLogin().getString("access_token");

        given()
                .contentType(CONTENT_TYPE_JSON)
                .header(AUTHORIZATION, BEARER_PREFIX + accessToken)
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true));
    }
}
