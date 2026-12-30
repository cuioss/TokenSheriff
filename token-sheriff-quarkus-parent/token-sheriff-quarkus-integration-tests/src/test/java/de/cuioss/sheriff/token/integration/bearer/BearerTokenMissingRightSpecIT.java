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
package de.cuioss.sheriff.token.integration.bearer;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.TestRealm;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static de.cuioss.sheriff.token.integration.TestConstants.AUTHORIZATION;
import static de.cuioss.sheriff.token.integration.TestConstants.BEARER_PREFIX;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.equalTo;
import static org.hamcrest.Matchers.startsWith;

/**
 * The {@code /jwt/bearer-token/*} endpoints, called with a valid token that carries no right: the
 * token of a Keycloak user without role and group, issued to a client without the {@code read} scope.
 * <p>
 * The endpoint without a requirement accepts the token, which shows that nothing but the missing
 * right refuses it at the others. An endpoint that loses its requirement answers 200 and fails its
 * test here. A missing scope is answered with 401 and an RFC 6750 {@code insufficient_scope}
 * challenge, a missing role or group with 403 and the challenge that names what is missing.
 */
@DisplayName("Bearer token endpoints refuse a valid token without the required right")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BearerTokenMissingRightSpecIT extends BaseIntegrationTest {

    private static final String PROBLEM_JSON = "application/problem+json";
    private static final String PROBLEM_TYPE = "https://cuioss.github.io/TokenSheriff/problems/insufficient-rights";
    private static final String WWW_AUTHENTICATE = "WWW-Authenticate";
    private static final String CACHE_CONTROL = "Cache-Control";
    private static final String NO_STORE = "no-store, no-cache, must-revalidate";
    private static final String CHALLENGE_START = "Bearer realm=\"protected-resource\", error=\"%s\", "
            + "error_description=\"The request requires higher privileges than provided by the access token\", ";

    private String tokenWithoutRights;

    @BeforeAll
    void obtainTokenWithoutRights() {
        tokenWithoutRights = TestRealm.createNoRightsRealm().obtainValidToken().accessToken();
    }

    @Test
    @DisplayName("The endpoint without a requirement accepts the token")
    void shouldAcceptTokenWhereNothingIsRequired() {
        given()
                .header(AUTHORIZATION, BEARER_PREFIX + tokenWithoutRights)
                .when()
                .get("/jwt/bearer-token/basic")
                .then()
                .statusCode(200)
                .body("valid", equalTo(true));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"/jwt/bearer-token/with-scopes", "/jwt/bearer-token/with-all"})
    @DisplayName("A missing scope is answered with 401 and the insufficient_scope challenge")
    void shouldChallengeForMissingScope(String path) {
        given()
                .header(AUTHORIZATION, BEARER_PREFIX + tokenWithoutRights)
                .when()
                .get(path)
                .then()
                .statusCode(401)
                .header(WWW_AUTHENTICATE, equalTo(CHALLENGE_START.formatted("insufficient_scope") + "scope=\"read\""))
                .header(CACHE_CONTROL, equalTo(NO_STORE))
                .contentType(startsWith(PROBLEM_JSON))
                .body("type", equalTo(PROBLEM_TYPE))
                .body("status", equalTo(401))
                .body("detail", equalTo("The token does not grant a scope this request requires."));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource({
            "/jwt/bearer-token/with-roles, required_roles=\"user\"",
            "/jwt/bearer-token/with-groups, required_groups=\"test-group\""
    })
    @DisplayName("A missing role or group is answered with 403 and the challenge naming it")
    void shouldForbidForMissingRoleOrGroup(String path, String missingRight) {
        given()
                .header(AUTHORIZATION, BEARER_PREFIX + tokenWithoutRights)
                .when()
                .get(path)
                .then()
                .statusCode(403)
                .header(WWW_AUTHENTICATE,
                        equalTo(CHALLENGE_START.formatted("insufficient_privileges") + missingRight))
                .header(CACHE_CONTROL, equalTo(NO_STORE))
                .contentType(startsWith(PROBLEM_JSON))
                .body("type", equalTo(PROBLEM_TYPE))
                .body("status", equalTo(403))
                .body("detail", equalTo("The token does not carry a role or group this request requires."));
    }

    @Test
    @DisplayName("With the scope granted, the endpoint that asks for all three refuses for the role and the group")
    void shouldForbidForMissingRoleAndGroupWhereAllAreRequired() {
        // The scope is checked first and answered with 401. Only a token that has it shows that the
        // role and the group of this endpoint are required as well.
        String tokenWithScopeOnly = TestRealm.createScopeOnlyRealm().obtainValidToken().accessToken();

        given()
                .header(AUTHORIZATION, BEARER_PREFIX + tokenWithScopeOnly)
                .when()
                .get("/jwt/bearer-token/with-scopes")
                .then()
                .statusCode(200);
        given()
                .header(AUTHORIZATION, BEARER_PREFIX + tokenWithScopeOnly)
                .when()
                .get("/jwt/bearer-token/with-all")
                .then()
                .statusCode(403)
                .header(WWW_AUTHENTICATE, allOf(
                        startsWith(CHALLENGE_START.formatted("insufficient_privileges")),
                        containsString("required_roles=\"user\""),
                        containsString("required_groups=\"test-group\"")))
                .body("status", equalTo(403));
    }
}
