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
import io.restassured.response.ValidatableResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static de.cuioss.sheriff.token.integration.TestConstants.AUTHORIZATION;
import static de.cuioss.sheriff.token.integration.TestConstants.BEARER_PREFIX;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Well-formed tokens the running application must refuse: tokens Keycloak really issued, which
 * differ from an accepted one in a single point.
 * <ul>
 *   <li>A changed payload under the unchanged signature (RFC 7515 section 5.2: the signature must be
 *       validated over the received header and payload).</li>
 *   <li>A token of an issuer the application has no configuration for (RFC 7519 section 4.1.1 with
 *       RFC 8725 section 3.8: the issuer must be one the application trusts).</li>
 *   <li>A token of the client the application's own validation rule refuses, which shows that a rule
 *       found as a CDI bean reaches the validator of the native application.</li>
 * </ul>
 * A token whose expiry has passed is the subject of {@code ExpiredTokenSpecIT}, and a wrong audience
 * that of {@code TokenKindAudienceSpecIT}.
 */
@DisplayName("Genuine tokens that differ in one point are refused")
class RefusedGenuineTokenSpecIT extends BaseIntegrationTest {

    static final String BASIC_PATH = "/jwt/bearer-token/basic";
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    @Test
    @DisplayName("should refuse a genuine token whose payload was changed under the same signature")
    void shouldRefuseChangedPayload() {
        String genuineToken = TestRealm.createIntegrationRealm().obtainValidToken().accessToken();
        assertAccepted(genuineToken);

        assertRefusedAsInvalidToken(withChangedPayload(genuineToken));
    }

    @Test
    @DisplayName("should refuse a genuine token of an issuer the application does not configure")
    void shouldRefuseForeignIssuer() {
        // The client-engine realm is served by the same Keycloak, but the application configures no
        // issuer for it
        String foreignToken = TestRealm.createClientEngineRealm().obtainValidToken().accessToken();

        assertRefusedAsInvalidToken(foreignToken);
    }

    @Test
    @DisplayName("should refuse a genuine token the application's own validation rule names")
    void shouldRefuseTokenOfRuleRefusedClient() {
        // The token differs from an accepted one in its authorized party only, the mark the rule of the
        // application refuses. shouldRefuseChangedPayload shows a token of another client accepted.
        String ruleRefusedToken = TestRealm.createRuleRefusedRealm().obtainValidToken().accessToken();

        assertRefusedAsInvalidToken(ruleRefusedToken);
        // The answer above is the same for every invalid token. This endpoint adds the reason, and the
        // reason is the sentence of the rule: no other check refused the token before the rule was asked.
        given()
                .contentType("application/json")
                .header(AUTHORIZATION, BEARER_PREFIX + ruleRefusedToken)
                .when()
                .post("/jwt/validate")
                .then()
                .statusCode(401)
                .body("valid", equalTo(false))
                .body("message", equalTo("Bearer token validation failed: Access tokens of the client "
                        + "rule-refused-client are refused (status=PARSING_ERROR)"));
    }

    static void assertAccepted(String accessToken) {
        call(accessToken)
                .statusCode(200)
                .body("valid", equalTo(true));
    }

    static void assertRefusedAsInvalidToken(String accessToken) {
        call(accessToken)
                .statusCode(401)
                .header("WWW-Authenticate", equalTo("Bearer realm=\"protected-resource\", error=\"invalid_token\","
                        + " error_description=\"The access token is invalid\""))
                .contentType(startsWith("application/problem+json"))
                .body("type", equalTo("https://cuioss.github.io/TokenSheriff/problems/token-invalid"))
                .body("status", equalTo(401));
    }

    static ValidatableResponse call(String accessToken) {
        return given()
                .header(AUTHORIZATION, BEARER_PREFIX + accessToken)
                .when()
                .get(BASIC_PATH)
                .then();
    }

    /**
     * Changes the subject claim of the token payload, keeping header and signature unchanged.
     *
     * @param token the compact JWS
     * @return the token with the changed payload
     */
    private static String withChangedPayload(String token) {
        String[] parts = token.split("\\.");
        String payload = new String(URL_DECODER.decode(parts[1]), StandardCharsets.UTF_8);
        assertTrue(payload.contains("\"sub\":\""), "The genuine token must carry a subject: " + payload);

        String changedPayload = payload.replace("\"sub\":\"", "\"sub\":\"changed-");
        assertNotEquals(payload, changedPayload, "The payload must actually have been changed");

        return parts[0] + "." + URL_ENCODER.encodeToString(changedPayload.getBytes(StandardCharsets.UTF_8))
                + "." + parts[2];
    }
}
