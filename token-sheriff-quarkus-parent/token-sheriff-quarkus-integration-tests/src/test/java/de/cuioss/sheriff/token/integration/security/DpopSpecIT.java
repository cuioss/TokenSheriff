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
package de.cuioss.sheriff.token.integration.security;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.TestRealm;
import io.restassured.RestAssured;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.parallel.Isolated;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.integration.TestConstants.*;
import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * DPoP (RFC 9449) spec — parameterized over DPoP-capable providers.
 * Currently only Keycloak's {@code dpop-client} supports DPoP, but the design
 * accommodates future DPoP-capable providers (Zitadel, etc.).
 */
@DisplayName("DPoP Spec (RFC 9449)")
// Alone: the negative cases count security events, which a class running beside this one could raise too
@Isolated
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DpopSpecIT extends BaseIntegrationTest {

    /** RFC 9449 section 7.1: a DPoP-bound token is sent with the DPoP scheme. */
    private static final String DPOP_PREFIX = "DPoP ";

    private static final String CALLER_PATH = "/jwt/caller";

    private static String resourceUri() {
        return RestAssured.baseURI + ":" + RestAssured.port + JWT_VALIDATE_PATH;
    }

    static Stream<TestRealm> dpopProviders() {
        // Add future DPoP-capable providers here
        return Stream.of(TestRealm.createDpopRealm());
    }

    // === Positive Tests ===

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(1)
    @DisplayName("Should obtain DPoP-bound token")
    void shouldObtainDpopBoundToken(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        var tokenResponse = realm.obtainDpopBoundToken(dpopHelper);
        assertNotNull(tokenResponse.accessToken(), "DPoP-bound access token should not be null");
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(2)
    @DisplayName("Should validate DPoP-bound token with valid proof")
    void shouldValidateDpopBoundToken(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        var tokenResponse = realm.obtainDpopBoundToken(dpopHelper);
        String accessToken = tokenResponse.accessToken();
        String resourceProof = dpopHelper.createResourceProof(accessToken, "POST", resourceUri());

        given()
                .contentType("application/json")
                .header(AUTHORIZATION, DPOP_PREFIX + accessToken)
                .header("DPoP", resourceProof)
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true))
                .body("message", equalTo("Access token is valid"));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(3)
    @DisplayName("Should validate multiple requests with fresh DPoP proofs")
    void shouldValidateMultipleRequestsWithFreshProofs(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        var tokenResponse = realm.obtainDpopBoundToken(dpopHelper);
        String accessToken = tokenResponse.accessToken();

        for (int i = 0; i < 3; i++) {
            String freshProof = dpopHelper.createResourceProof(accessToken, "POST", resourceUri());
            given()
                    .contentType("application/json")
                    .header(AUTHORIZATION, DPOP_PREFIX + accessToken)
                    .header("DPoP", freshProof)
                    .when()
                    .post(JWT_VALIDATE_PATH)
                    .then()
                    .statusCode(200)
                    .body("valid", equalTo(true));
        }
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(4)
    @DisplayName("Should show the caller to a method behind @BearerAuth that reads JsonWebToken and calls a bean behind @BearerAuth")
    void shouldShowCallerBehindBearerAuth(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();
        String subject = subjectOf(accessToken);
        double replaysBefore = errorCount("DPOP_REPLAY_DETECTED");

        given()
                .header(AUTHORIZATION, DPOP_PREFIX + accessToken)
                .header("DPoP", dpopHelper.createResourceProof(accessToken, "GET",
                        RestAssured.baseURI + ":" + RestAssured.port + CALLER_PATH))
                .when()
                .get(CALLER_PATH)
                .then()
                .statusCode(200)
                .body("message", equalTo(subject))
                .body("data.nestedSubject", equalTo(subject));

        // The interceptor, the nested interceptor and both injected tokens read one validation
        assertEquals(replaysBefore, errorCount("DPOP_REPLAY_DETECTED"),
                "one request must check its proof once and count no replay");
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(5)
    @DisplayName("Should accept a token that is not bound as Bearer, as before")
    void shouldAcceptPlainBearerToken(TestRealm realm) {
        String plainToken = TestRealm.createIntegrationRealm().obtainValidToken().accessToken();

        given()
                .contentType("application/json")
                .header(AUTHORIZATION, BEARER_PREFIX + plainToken)
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200)
                .body("valid", equalTo(true));
    }

    // === Negative Tests ===
    // Each case differs from an accepted request in one point only and names the security event of that
    // point: a status of 401 alone would also be met by a proof that is refused for another reason.

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(10)
    @DisplayName("Should reject DPoP-bound token without DPoP header")
    void shouldRejectDpopTokenWithoutDpopHeader(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();

        assertRefusedWith("DPOP_PROOF_MISSING", accessToken, null);
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(11)
    @DisplayName("Should reject DPoP proof signed with wrong key")
    void shouldRejectDpopTokenWithWrongKey(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();
        var wrongKeyHelper = DpopProofHelper.createWithDifferentKey();

        assertRefusedWith("DPOP_THUMBPRINT_MISMATCH", accessToken,
                wrongKeyHelper.createResourceProof(accessToken, "POST", resourceUri()));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(12)
    @DisplayName("Should reject replayed DPoP proof (same jti)")
    void shouldRejectReplayedDpopProof(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();
        String fixedJti = "replay-test-" + UUID.randomUUID();
        String proof = dpopHelper.createResourceProofWithJti(accessToken, fixedJti, "POST", resourceUri());

        // First request — should succeed
        given()
                .contentType("application/json")
                .header(AUTHORIZATION, DPOP_PREFIX + accessToken)
                .header("DPoP", proof)
                .when()
                .post(JWT_VALIDATE_PATH)
                .then()
                .statusCode(200);

        // Second request with same proof (same jti) — should be rejected
        assertRefusedWith("DPOP_REPLAY_DETECTED", accessToken, proof);
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(13)
    @DisplayName("Should reject stale DPoP proof (iat too old)")
    void shouldRejectStaleDpopProof(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();
        // dpop.proof-max-age-seconds of the issuer is 300
        long staleIat = (System.currentTimeMillis() / 1000) - 600;

        assertRefusedWith("DPOP_PROOF_EXPIRED", accessToken,
                dpopHelper.createResourceProofWithIat(accessToken, staleIat, "POST", resourceUri()));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(14)
    @DisplayName("Should reject DPoP proof with wrong ath")
    void shouldRejectDpopProofWithWrongAth(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();
        String wrongAth = "dGhpc19pc19hX3dyb25nX2F0aF92YWx1ZQ";

        assertRefusedWith("DPOP_ATH_MISMATCH", accessToken,
                dpopHelper.createResourceProofWithAth(wrongAth, "POST", resourceUri()));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(15)
    @DisplayName("Should reject DPoP proof for another method (RFC 9449 section 4.3, htm)")
    void shouldRejectDpopProofForAnotherMethod(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();

        assertRefusedWith("DPOP_HTM_MISMATCH", accessToken,
                dpopHelper.createResourceProof(accessToken, "GET", resourceUri()));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(16)
    @DisplayName("Should reject DPoP proof for another address (RFC 9449 section 4.3, htu)")
    void shouldRejectDpopProofForAnotherAddress(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();

        assertAll(
                () -> assertRefusedWith("DPOP_HTU_MISMATCH", accessToken,
                        dpopHelper.createResourceProof(accessToken, "POST", resourceUri() + "/other")),
                // The port is a part of the address: the same path at the default port is another address
                () -> assertRefusedWith("DPOP_HTU_MISMATCH", accessToken,
                        dpopHelper.createResourceProof(accessToken, "POST", RestAssured.baseURI + JWT_VALIDATE_PATH)));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(20)
    @DisplayName("Should reject a bound token sent as Bearer, with a valid proof (RFC 9449 section 7.2)")
    void shouldRejectBoundTokenAsBearer(TestRealm realm) {
        var dpopHelper = new DpopProofHelper();
        String accessToken = realm.obtainDpopBoundToken(dpopHelper).accessToken();

        assertRefusedWith("DPOP_SCHEME_MISMATCH", BEARER_PREFIX, accessToken,
                dpopHelper.createResourceProof(accessToken, "POST", resourceUri()));
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(21)
    @DisplayName("Should reject the DPoP scheme with a token that is not bound (RFC 9449 section 7.1)")
    void shouldRejectDpopSchemeWithPlainToken(TestRealm realm) {
        String plainToken = TestRealm.createIntegrationRealm().obtainValidToken().accessToken();

        assertRefusedWith("DPOP_SCHEME_MISMATCH", DPOP_PREFIX, plainToken, null);
    }

    @ParameterizedTest(name = "[{0}]")
    @MethodSource("dpopProviders")
    @Order(22)
    @DisplayName("Should name the DPoP scheme and its algorithms in a 401 (RFC 9449 section 7.1)")
    void shouldChallengeWithDpopScheme(TestRealm realm) {
        var challenges = given().when().get(CALLER_PATH).then().statusCode(401)
                .extract().headers().getValues("WWW-Authenticate");

        assertAll(
                () -> assertTrue(challenges.stream().anyMatch(value -> value.startsWith("Bearer realm=")),
                        "the Bearer challenge stays: " + challenges),
                () -> assertTrue(challenges.stream()
                        .anyMatch(value -> value.startsWith("DPoP realm=") && value.contains("algs=\"")),
                        "an application with a DPoP issuer names the DPoP scheme and its algorithms: "
                                + challenges));
    }

    /** The {@code sub} claim of a token, read from its payload without any validation. */
    private static String subjectOf(String accessToken) {
        String payload = new String(Base64.getUrlDecoder().decode(accessToken.split("\\.")[1]),
                StandardCharsets.UTF_8);
        Matcher sub = Pattern.compile("\"sub\"\\s*:\\s*\"([^\"]+)\"").matcher(payload);
        assertTrue(sub.find(), "the access token must carry a sub claim");
        return sub.group(1);
    }

    private static void assertRefusedWith(String eventType, String accessToken, String proof) {
        assertRefusedWith(eventType, DPOP_PREFIX, accessToken, proof);
    }

    /**
     * Sends the token to the validation endpoint with the given scheme, with the proof if there is one,
     * and asserts that the request is answered with 401 and that the security event of the reason is
     * counted.
     */
    private static void assertRefusedWith(String eventType, String scheme, String accessToken, String proof) {
        double before = errorCount(eventType);
        var request = given()
                .contentType("application/json")
                .header(AUTHORIZATION, scheme + accessToken);
        if (proof != null) {
            request = request.header("DPoP", proof);
        }

        request.when().post(JWT_VALIDATE_PATH).then().statusCode(401);

        // The metrics are collected from the event counter every two seconds
        await("security event " + eventType)
                .atMost(Duration.ofSeconds(20))
                .pollInterval(Duration.ofMillis(500))
                .untilAsserted(() -> assertEquals(before + 1, errorCount(eventType),
                        "the refusal must be counted as " + eventType + " and as nothing else"));
    }

    /** The count of validation errors of one event type, as the metrics endpoint reports it. */
    private static double errorCount(String eventType) {
        String metrics = given().when().get("/q/metrics").then().statusCode(200).extract().body().asString();
        double count = 0;
        for (String line : metrics.split("\n")) {
            if (line.startsWith("sheriff_token_validation_errors_total")
                    && line.contains("event_type=\"" + eventType + "\"")) {
                count += Double.parseDouble(line.substring(line.lastIndexOf(' ') + 1).trim());
            }
        }
        return count;
    }
}
