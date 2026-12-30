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
import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import org.junit.jupiter.api.*;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static de.cuioss.sheriff.token.integration.TestConstants.*;
import static io.restassured.RestAssured.given;
import static org.awaitility.Awaitility.await;
import static org.hamcrest.Matchers.equalTo;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Burst of tokens with invented {@code kid} values against the opted-in {@code integration} issuer
 * (ADR-0030).
 * <p>
 * The running native application configures the issuer with
 * {@code jwks.http.unknown-kid-refresh-window-seconds=5} and {@code jwks.http.initial-load-retry=true}.
 * A burst of Keycloak tokens of the integration realm whose header {@code kid} is replaced by invented
 * values must be refused on every request for the missing key, within a time limit for the whole
 * burst, and must not degrade the issuer: a genuine token of the same realm is accepted before and
 * after the burst, and the readiness check keeps reporting the JWKS endpoints {@code UP}.
 * <p>
 * What the spec does not show is how many key fetches the burst causes: the stack shows them to no
 * test, and a refusal looks the same with and without the setting. That the window bounds the
 * fetches is asserted by the unit tests of the loader ({@code HttpJwksLoaderUnknownKidRefreshTest}).
 * <p>
 * Each genuine token is freshly acquired, so its acceptance is a real key lookup and not a hit of the
 * access-token cache.
 */
@DisplayName("Unknown-kid Refresh Spec")
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class UnknownKidRefreshSpecIT extends BaseIntegrationTest {

    private static final int BURST_SIZE = 50;
    private static final Duration BURST_TIME_LIMIT = Duration.ofSeconds(30);
    /** Shorter than the limit of the burst: a request that gets no answer fails the test instead of holding it. */
    private static final Duration BURST_REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final String KEY_NOT_FOUND = "KEY_NOT_FOUND";
    private static final Pattern KID_PATTERN = Pattern.compile("\"kid\"\\s*:\\s*\"[^\"]*\"");
    private static final Base64.Decoder URL_DECODER = Base64.getUrlDecoder();
    private static final Base64.Encoder URL_ENCODER = Base64.getUrlEncoder().withoutPadding();

    private final TestRealm realm = TestRealm.createIntegrationRealm();

    @Test
    @Order(1)
    @DisplayName("should accept a genuine token of the opted-in issuer before the burst")
    void shouldAcceptGenuineTokenBeforeBurst() {
        assertAccepted(realm.obtainValidToken().accessToken());
    }

    @Test
    @Order(2)
    @DisplayName("should refuse every token of a burst carrying invented kid values, in time, for the missing key")
    void shouldRefuseEveryTokenWithInventedKid() {
        String genuineToken = realm.obtainValidToken().accessToken();
        ValidationMetrics before = ValidationMetrics.read();

        int timeoutMillis = (int) BURST_REQUEST_TIMEOUT.toMillis();
        RestAssuredConfig bounded = RestAssured.config().httpClient(HttpClientConfig.httpClientConfig()
                .setParam("http.connection.timeout", timeoutMillis)
                .setParam("http.socket.timeout", timeoutMillis));

        long start = System.nanoTime();
        for (int i = 0; i < BURST_SIZE; i++) {
            String forgedToken = withKid(genuineToken, "invented-kid-" + i);

            given()
                    .config(bounded)
                    .contentType(CONTENT_TYPE_JSON)
                    .header(AUTHORIZATION, BEARER_PREFIX + forgedToken)
                    .when()
                    .post(JWT_VALIDATE_PATH)
                    .then()
                    .statusCode(401)
                    .body(VALID, equalTo(false));
        }
        Duration burstDuration = Duration.ofNanos(System.nanoTime() - start);

        assertTrue(burstDuration.compareTo(BURST_TIME_LIMIT) < 0,
                "the burst of %d requests took %s, the limit is %s: the application must stay responsive under it"
                        .formatted(BURST_SIZE, burstDuration, BURST_TIME_LIMIT));
        // Other classes may run beside this one and count the event too, so the difference is a lower bound
        await("the error counter to show the burst")
                .atMost(Duration.ofSeconds(20))
                .pollInterval(Duration.ofMillis(500))
                .until(() -> ValidationMetrics.read().errorsSince(before, KEY_NOT_FOUND) >= BURST_SIZE);
    }

    @Test
    @Order(3)
    @DisplayName("should accept a genuine token of the opted-in issuer after the burst")
    void shouldAcceptGenuineTokenAfterBurst() {
        assertAccepted(realm.obtainValidToken().accessToken());
    }

    @Test
    @Order(4)
    @DisplayName("should keep reporting the JWKS endpoints UP after the burst")
    void shouldKeepReadinessUpAfterBurst() {
        given()
                .when()
                .get("/q/health/ready")
                .then()
                .statusCode(200)
                .body("status", equalTo("UP"));
    }

    private static void assertAccepted(String accessToken) {
        given()
                .contentType(CONTENT_TYPE_JSON)
                .header(AUTHORIZATION, BEARER_PREFIX + accessToken)
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200)
                .body(VALID, equalTo(true));
    }

    /**
     * Replaces the {@code kid} of the token header, keeping payload and signature unchanged.
     *
     * @param token the compact JWS
     * @param kid   the {@code kid} to write into the header
     * @return the token with the replaced header
     */
    private static String withKid(String token, String kid) {
        int headerEnd = token.indexOf('.');
        String header = new String(URL_DECODER.decode(token.substring(0, headerEnd)), StandardCharsets.UTF_8);
        Matcher matcher = KID_PATTERN.matcher(header);
        assertTrue(matcher.find(), "The genuine token header must carry a kid: " + header);

        String replacedHeader = matcher.replaceFirst(Matcher.quoteReplacement("\"kid\":\"" + kid + "\""));
        assertNotEquals(header, replacedHeader, "The kid must actually have been replaced");

        return URL_ENCODER.encodeToString(replacedHeader.getBytes(StandardCharsets.UTF_8))
                + token.substring(headerEnd);
    }
}
