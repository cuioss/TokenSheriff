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
package de.cuioss.sheriff.token.integration.token;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.TestRealm;
import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;

import static de.cuioss.sheriff.token.integration.TestConstants.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.*;

/**
 * An issuer that expects one audience of access tokens and another of ID tokens tells the two kinds
 * apart, against tokens Keycloak issues for one login.
 * <p>
 * Keycloak gives both tokens the header {@code typ: JWT}, so the {@code typ} check cannot tell them
 * apart. The realm {@code token-kinds} maps the audience {@value #API_AUDIENCE} into the access token;
 * the ID token carries the client id, as
 * <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core, section 2</a>
 * requires. The application issuer {@code token-kinds} sets {@code expected-access-token-audience} and
 * {@code expected-id-token-audience} accordingly. The first test also holds what the documents state
 * of Keycloak: the access token of a user login carries {@code scope} and no {@code client_id}, and
 * the ID token carries no {@code scope}.
 * <p>
 * Verifies requirement VALIDATION-8.8 (an audience per kind of token).
 */
@DisplayName("Token Kind Audience Spec")
class TokenKindAudienceSpecIT extends BaseIntegrationTest {

    private static final String API_AUDIENCE = "https://api.token-kinds.example";
    private static final String CLIENT_ID = "token-kind-client";
    private static final String JWT_VALIDATE_EXPLICIT_PATH = "/jwt/validate-explicit";
    private static final String JWT_VALIDATE_ID_TOKEN_PATH = "/jwt/validate/id-token";
    private static final String AUDIENCE_MISMATCH = "Audience mismatch";

    private static TestRealm.TokenResponse login;

    @BeforeAll
    static void logIn() {
        login = TestRealm.createTokenKindsRealm().obtainValidToken();
    }

    private static JsonPath header(String token) {
        return decode(token.split("\\.")[0]);
    }

    private static JsonPath claims(String token) {
        return decode(token.split("\\.")[1]);
    }

    private static JsonPath decode(String part) {
        return JsonPath.from(new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("Keycloak types both tokens JWT, gives each kind an audience of its own and puts scope into the access token only")
    void shouldReceiveTokensAsTheDocumentsStateThem() {
        assertNotNull(login.idToken(), "the login must return an ID token");

        assertAll(
                () -> assertEquals("JWT", header(login.accessToken()).getString("typ"),
                        "the access token is typed JWT, not at+jwt"),
                () -> assertEquals("JWT", header(login.idToken()).getString("typ"), "the ID token is typed JWT"),
                () -> assertEquals(API_AUDIENCE, claims(login.accessToken()).getString("aud"),
                        "the access token carries the audience of the API"),
                () -> assertEquals(CLIENT_ID, claims(login.idToken()).getString("aud"),
                        "the ID token carries the client id"),
                () -> assertNotNull(claims(login.accessToken()).get("scope"),
                        "the access token of a user login carries scope"),
                () -> assertNull(claims(login.accessToken()).get("client_id"),
                        "the access token of a user login carries no client_id"),
                () -> assertNull(claims(login.idToken()).get("scope"), "the ID token carries no scope"));
    }

    @Test
    @DisplayName("The access token is accepted as a bearer token")
    void shouldAcceptAccessTokenAsBearer() {
        given()
                .contentType(CONTENT_TYPE_JSON)
                .header(AUTHORIZATION, BEARER_PREFIX + login.accessToken())
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true));
    }

    @Test
    @DisplayName("The ID token of the same login is refused as a bearer token")
    void shouldRefuseIdTokenAsBearer() {
        given()
                .contentType(CONTENT_TYPE_JSON)
                .header(AUTHORIZATION, BEARER_PREFIX + login.idToken())
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(401)
                .body("valid", equalTo(false))
                .body("message", containsString(AUDIENCE_MISMATCH));
    }

    @Test
    @DisplayName("The ID token is refused as an access token for its audience")
    void shouldRefuseIdTokenAsAccessTokenForItsAudience() {
        given()
                .contentType(CONTENT_TYPE_JSON)
                .body(Map.of(TOKEN_FIELD_NAME, login.idToken()))
                .when()
                .post(JWT_VALIDATE_EXPLICIT_PATH)
                .then()
                .statusCode(401)
                .body("valid", equalTo(false))
                .body("message", containsString(AUDIENCE_MISMATCH))
                .body("message", containsString(CLIENT_ID))
                .body("message", containsString(API_AUDIENCE));
    }

    @Test
    @DisplayName("The ID token is accepted as an ID token")
    void shouldAcceptIdTokenAsIdToken() {
        given()
                .contentType(CONTENT_TYPE_JSON)
                .body(Map.of(TOKEN_FIELD_NAME, login.idToken()))
                .when()
                .post(JWT_VALIDATE_ID_TOKEN_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true));
    }

    @Test
    @DisplayName("The access token is refused as an ID token for its audience")
    void shouldRefuseAccessTokenAsIdTokenForItsAudience() {
        given()
                .contentType(CONTENT_TYPE_JSON)
                .body(Map.of(TOKEN_FIELD_NAME, login.accessToken()))
                .when()
                .post(JWT_VALIDATE_ID_TOKEN_PATH)
                .then()
                .statusCode(401)
                .body("valid", equalTo(false))
                .body("message", containsString(AUDIENCE_MISMATCH))
                .body("message", containsString(CLIENT_ID))
                .body("message", containsString(API_AUDIENCE));
    }
}
