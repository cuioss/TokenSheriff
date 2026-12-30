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

import java.util.HashMap;
import java.util.Map;

import static io.restassured.RestAssured.given;

/**
 * A reading of the two validation counters of the running application, taken from {@code /q/metrics}.
 * <p>
 * The application copies the counts into the metrics on a schedule
 * ({@code sheriff.token.metrics.collection.interval}, two seconds in this module), so a test compares
 * two readings and waits for the second one to show the requests it sent.
 *
 * @param errors    the count per event type of {@value #ERRORS_SERIES}
 * @param successes the count per event type of {@value #SUCCESS_SERIES}
 */
record ValidationMetrics(Map<String, Double> errors, Map<String, Double> successes) {

    /** The series the Prometheus registry exports for {@code sheriff.token.validation.errors}. */
    static final String ERRORS_SERIES = "sheriff_token_validation_errors_total";

    /** The series the Prometheus registry exports for {@code sheriff.token.validation.success}. */
    static final String SUCCESS_SERIES = "sheriff_token_validation_success_operations_total";

    private static final String EVENT_TYPE_LABEL = "event_type=\"";

    /**
     * Reads the counters of the running application.
     *
     * @return the reading
     */
    static ValidationMetrics read() {
        String body = given()
                .when()
                .get("/q/metrics")
                .then()
                .statusCode(200)
                .extract()
                .body()
                .asString();
        Map<String, Double> errors = new HashMap<>();
        Map<String, Double> successes = new HashMap<>();
        for (String line : body.split("\n")) {
            if (line.startsWith(ERRORS_SERIES + "{")) {
                put(errors, line);
            } else if (line.startsWith(SUCCESS_SERIES + "{")) {
                put(successes, line);
            }
        }
        return new ValidationMetrics(Map.copyOf(errors), Map.copyOf(successes));
    }

    /**
     * @param eventType the event type of a success event
     * @return how much the count of that event grew since {@code earlier}
     */
    double successesSince(ValidationMetrics earlier, String eventType) {
        return successes.getOrDefault(eventType, 0.0) - earlier.successes.getOrDefault(eventType, 0.0);
    }

    /**
     * @param eventType the event type of an error event
     * @return how much the count of that event grew since {@code earlier}
     */
    double errorsSince(ValidationMetrics earlier, String eventType) {
        return errors.getOrDefault(eventType, 0.0) - earlier.errors.getOrDefault(eventType, 0.0);
    }

    /**
     * @return how much the count of all error events together grew since {@code earlier}
     */
    double errorsSince(ValidationMetrics earlier) {
        return total(errors) - total(earlier.errors);
    }

    private static double total(Map<String, Double> counts) {
        return counts.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    private static void put(Map<String, Double> counts, String line) {
        int labelStart = line.indexOf(EVENT_TYPE_LABEL);
        int valueStart = line.lastIndexOf(' ');
        if (labelStart < 0 || valueStart < 0) {
            throw new IllegalStateException("Unexpected metrics line: " + line);
        }
        int nameStart = labelStart + EVENT_TYPE_LABEL.length();
        String eventType = line.substring(nameStart, line.indexOf('"', nameStart));
        counts.put(eventType, Double.parseDouble(line.substring(valueStart + 1)));
    }
}
