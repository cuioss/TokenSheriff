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
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.Map;

import static de.cuioss.sheriff.token.integration.TestConstants.*;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Token validation spec — parameterized over all available OIDC providers.
 * Each {@code @ParameterizedTest} receives a {@link TestRealm} from
 * {@link de.cuioss.sheriff.token.integration.TestProviders#allProviders()}.
 * <p>
 * Tests cover provider-agnostic JWT validation: access tokens, ID tokens,
 * refresh tokens and the basic interceptor. The missing-token and invalid-token
 * rejections of the validation endpoint are covered by {@code ApiValidationSpecIT}.
 * <p>
 * {@link #verifySecurityEventCounterMetrics()} compares the counters of the one running application
 * before and after a known number of requests. The class is the last one of the run and does not
 * opt into concurrent execution, and that method is the last one of the class: the class order comes from
 * {@link Order} (the failsafe configuration of the module selects the annotation-based class
 * orderer), the method order from {@link TestMethodOrder}.
 */
@DisplayName("Token Validation Spec")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@Order(Integer.MAX_VALUE)
@Execution(ExecutionMode.SAME_THREAD)
class TokenValidationSpecIT extends BaseIntegrationTest {

    private static final String ACCESS_TOKEN_CREATED = "ACCESS_TOKEN_CREATED";
    private static final String ACCESS_TOKEN_CACHE_HIT = "ACCESS_TOKEN_CACHE_HIT";
    private static final int FRESH_TOKEN_REQUESTS = 10;
    /** Every repeat but one: see the comment at the requests. */
    private static final int MINIMUM_CACHE_HITS = FRESH_TOKEN_REQUESTS - 2;
    private static final int REFUSED_REQUESTS = 2;
    /** The event of a token without the three parts of a JWT. */
    private static final String NO_JWT_EVENT = "INVALID_JWT_FORMAT";
    /** {@code sheriff.token.metrics.collection.interval} of the application under test. */
    private static final Duration METRICS_COPY_INTERVAL = Duration.ofSeconds(2);

    static final String JWT_VALIDATE_ID_TOKEN_PATH = "/jwt/validate/id-token";
    static final String JWT_VALIDATE_REFRESH_TOKEN_PATH = "/jwt/validate/refresh-token";
    static final String ACCESS_TOKEN_VALID_MESSAGE = "Access token is valid";

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("de.cuioss.sheriff.token.integration.TestProviders#jwtAccessTokenProviders")
    @Order(1)
    @DisplayName("Validate access token via Authorization header")
    void validateAccessToken(TestRealm realm) {
        var tokenResponse = realm.obtainValidToken();

        given()
                .contentType(CONTENT_TYPE_JSON)
                .header(AUTHORIZATION, BEARER_PREFIX + tokenResponse.accessToken())
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true))
                .body("message", equalTo(ACCESS_TOKEN_VALID_MESSAGE));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("de.cuioss.sheriff.token.integration.TestProviders#allProviders")
    @Order(2)
    @DisplayName("Validate ID token via request body")
    void validateIdToken(TestRealm realm) {
        var tokenResponse = realm.obtainValidToken();
        // client_credentials grant (Zitadel) doesn't return an ID token
        Assumptions.assumeTrue(tokenResponse.idToken() != null,
                "Skipping ID token validation — " + realm + " did not return an ID token");

        given()
                .contentType(CONTENT_TYPE_JSON)
                .body(Map.of(TOKEN_FIELD_NAME, tokenResponse.idToken()))
                .when()
                .post(JWT_VALIDATE_ID_TOKEN_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true))
                .body("message", equalTo("ID token is valid"));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("de.cuioss.sheriff.token.integration.TestProviders#allProviders")
    @Order(3)
    @DisplayName("Validate refresh token — skip if provider doesn't issue one")
    void validateRefreshToken(TestRealm realm) {
        var tokenResponse = realm.obtainValidToken();

        Assumptions.assumeTrue(tokenResponse.refreshToken() != null,
                realm + " did not issue a refresh token");

        given()
                .contentType(CONTENT_TYPE_JSON)
                .body(Map.of(TOKEN_FIELD_NAME, tokenResponse.refreshToken()))
                .when()
                .post(JWT_VALIDATE_REFRESH_TOKEN_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true))
                .body("message", equalTo("Refresh token is valid"));
    }

    /**
     * Runs once per provider that offers {@code offline_access}. No provider of the default profile
     * does, so the method then reports no invocation; {@code allowZeroInvocations} keeps that from
     * being a failure.
     */
    @ParameterizedTest(name = "[{0}]", allowZeroInvocations = true)
    @MethodSource("de.cuioss.sheriff.token.integration.TestProviders#offlineAccessProviders")
    @Order(4)
    @DisplayName("Validate refresh token with offline_access scope")
    void validateRefreshTokenWithOfflineAccess(TestRealm realm) {
        var tokenResponse = realm.obtainValidTokenWithScopes("openid profile email offline_access");
        assertNotNull(tokenResponse.refreshToken(),
                realm + " should issue refresh token with offline_access scope");

        given()
                .contentType(CONTENT_TYPE_JSON)
                .body(Map.of(TOKEN_FIELD_NAME, tokenResponse.refreshToken()))
                .when()
                .post(JWT_VALIDATE_REFRESH_TOKEN_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true))
                .body("message", equalTo("Refresh token is valid"));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("de.cuioss.sheriff.token.integration.TestProviders#jwtAccessTokenProviders")
    @Order(5)
    @DisplayName("Validate access token with multiple consecutive requests")
    void validateAccessTokenMultipleRequests(TestRealm realm) {
        var tokenResponse = realm.obtainValidToken();

        for (int i = 0; i < 3; i++) {
            given()
                    .contentType(CONTENT_TYPE_JSON)
                    .header(AUTHORIZATION, BEARER_PREFIX + tokenResponse.accessToken())
                    .when()
                    .post(JWT_VALIDATE_PATH)
                    .then()
                    .statusCode(200)
                    .body("valid", equalTo(true))
                    .body("message", equalTo(ACCESS_TOKEN_VALID_MESSAGE));
        }
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("de.cuioss.sheriff.token.integration.TestProviders#jwtAccessTokenProviders")
    @Order(6)
    @DisplayName("Basic interceptor validation — any valid token")
    void interceptorValidationBasic(TestRealm realm) {
        var tokenResponse = realm.obtainValidToken();

        given()
                .header(AUTHORIZATION, BEARER_PREFIX + tokenResponse.accessToken())
                .when()
                .get("/jwt/interceptor/basic")
                .then()
                .statusCode(200)
                .body("valid", equalTo(true))
                .body("message", equalTo("Interceptor validation successful (basic)"));
    }

    @Test
    @Order(99)
    @DisplayName("The counters grow by the tokens created, the cache hits and the refusals of known requests")
    void verifySecurityEventCounterMetrics() {
        // The requests of the tests before this one reach the metrics with the next copy, up to two
        // seconds later. They must be in the first reading, or they would count as requests of this test.
        await("the counts of the earlier tests to reach the metrics")
                .pollDelay(METRICS_COPY_INTERVAL.plusSeconds(1))
                .atMost(METRICS_COPY_INTERVAL.plusSeconds(5))
                .until(() -> true);
        ValidationMetrics before = ValidationMetrics.read();
        assertFalse(before.successes().isEmpty(),
                "the success counter %s must be exported".formatted(ValidationMetrics.SUCCESS_SERIES));
        assertFalse(before.errors().isEmpty(),
                "the error counter %s must be exported".formatted(ValidationMetrics.ERRORS_SERIES));

        // A token no test has sent before: the first request creates it, the later ones hit the cache.
        // The cache of the application holds 20 tokens. A store that overflows it drops two entries in
        // the iteration order of the map, the entry just stored possibly among them. The second request
        // then stores the token again, into a cache that is no longer full, so at most one repeat misses.
        String freshToken = TestRealm.createIntegrationRealm().obtainValidToken().accessToken();
        for (int i = 0; i < FRESH_TOKEN_REQUESTS; i++) {
            given()
                    .contentType(CONTENT_TYPE_JSON)
                    .header(AUTHORIZATION, BEARER_PREFIX + freshToken)
                    .when()
                    .post(JWT_VALIDATE_PATH)
                    .then()
                    .statusCode(200)
                    .body("valid", equalTo(true));
        }
        for (int i = 0; i < REFUSED_REQUESTS; i++) {
            given()
                    .contentType(CONTENT_TYPE_JSON)
                    .header(AUTHORIZATION, BEARER_PREFIX + "not-a-token-" + i)
                    .when()
                    .post(JWT_VALIDATE_PATH)
                    .then()
                    .statusCode(401);
        }

        // A class that runs concurrently may count beside this one, so each difference is a lower
        // bound. The refusals are counted under the event of a token that is no JWT, which no
        // concurrent class sends.
        await("the counters to show a created token, %d cache hits and %d refusals"
                .formatted(MINIMUM_CACHE_HITS, REFUSED_REQUESTS))
                .atMost(Duration.ofSeconds(20))
                .pollInterval(Duration.ofMillis(500))
                .until(ValidationMetrics::read, reading -> reading.errorsSince(before, NO_JWT_EVENT) >= REFUSED_REQUESTS
                        && reading.successesSince(before, ACCESS_TOKEN_CREATED) >= 1
                        && reading.successesSince(before, ACCESS_TOKEN_CACHE_HIT) >= MINIMUM_CACHE_HITS);
    }
}
