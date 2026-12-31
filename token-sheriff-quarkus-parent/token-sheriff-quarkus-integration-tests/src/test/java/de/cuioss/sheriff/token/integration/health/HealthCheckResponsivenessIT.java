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
package de.cuioss.sheriff.token.integration.health;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import io.restassured.RestAssured;
import io.restassured.config.HttpClientConfig;
import io.restassured.config.RestAssuredConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Integration test of the health endpoints of the running application: each answers {@code UP}, and
 * each answers within the response-time limit, also when several requests arrive at once.
 * <p>
 * A request that times out, fails or answers anything but {@code UP} fails the test: none of them is
 * recorded as a result. Every request has a connection and a read timeout of the response-time limit,
 * so an endpoint that never answers fails its test and does not hold the run.
 */
class HealthCheckResponsivenessIT extends BaseIntegrationTest {

    private static final String STATUS_UP = "UP";
    static final Duration MAX_ACCEPTABLE_RESPONSE_TIME = Duration.ofSeconds(5);
    private static final int CONCURRENT_HEALTH_CHECKS = 10;

    @Test
    void shouldAnswerConcurrentReadinessChecksUpAndInTime() throws Exception {
        List<HealthAnswer> answers = new ArrayList<>();
        ExecutorService executor = Executors.newFixedThreadPool(CONCURRENT_HEALTH_CHECKS);
        try {
            List<Future<HealthAnswer>> futures = new ArrayList<>();
            for (int i = 0; i < CONCURRENT_HEALTH_CHECKS; i++) {
                futures.add(executor.submit(() -> timedHealthCheck("/q/health/ready")));
            }
            for (int i = 0; i < futures.size(); i++) {
                answers.add(awaitAnswer(futures.get(i), i + 1));
            }
        } finally {
            executor.shutdownNow();
        }

        assertEquals(CONCURRENT_HEALTH_CHECKS, answers.size(), "every readiness check must have answered");
        assertAll(answers.stream().map(answer -> () -> assertUpAndInTime("/q/health/ready", answer)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/q/health/live", "/q/health/ready", "/q/health/started", "/q/health"})
    void shouldAnswerUpAndInTime(String path) {
        HealthAnswer answer = timedHealthCheck(path);

        assertUpAndInTime(path, answer);
    }

    private static HealthAnswer awaitAnswer(Future<HealthAnswer> future, int checkId) throws InterruptedException {
        try {
            return future.get(MAX_ACCEPTABLE_RESPONSE_TIME.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException _) {
            return fail("readiness check %d did not answer within %s".formatted(checkId, MAX_ACCEPTABLE_RESPONSE_TIME));
        } catch (ExecutionException e) {
            return fail("readiness check %d failed".formatted(checkId), e.getCause());
        }
    }

    /**
     * Asks a health endpoint and measures the answer. The request gives up when no connection is made or
     * no byte arrives within {@link #MAX_ACCEPTABLE_RESPONSE_TIME}.
     */
    static HealthAnswer timedHealthCheck(String path) {
        int timeoutMillis = Math.toIntExact(MAX_ACCEPTABLE_RESPONSE_TIME.toMillis());
        // Derived from the static configuration at the time of the call, which holds the relaxed HTTPS
        // validation of BaseIntegrationTest
        RestAssuredConfig bounded = RestAssured.config().httpClient(HttpClientConfig.httpClientConfig()
                .setParam("http.connection.timeout", timeoutMillis)
                .setParam("http.socket.timeout", timeoutMillis));
        long start = System.nanoTime();
        String status = given()
                .config(bounded)
                .when()
                .get(path)
                .then()
                .extract().path("status");
        return new HealthAnswer(status, Duration.ofNanos(System.nanoTime() - start));
    }

    private static void assertUpAndInTime(String path, HealthAnswer answer) {
        assertEquals(STATUS_UP, answer.status(), "%s must answer UP".formatted(path));
        assertTrue(answer.responseTime().compareTo(MAX_ACCEPTABLE_RESPONSE_TIME) < 0,
                "%s answered after %s, the limit is %s".formatted(path, answer.responseTime(),
                        MAX_ACCEPTABLE_RESPONSE_TIME));
    }

    record HealthAnswer(String status, Duration responseTime) {
    }
}
