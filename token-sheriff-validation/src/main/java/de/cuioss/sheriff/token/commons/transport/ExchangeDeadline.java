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
package de.cuioss.sheriff.token.commons.transport;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.http.client.handler.HttpHandler;

import java.time.Duration;

/**
 * Derives the deadline of one whole discovery or JWKS exchange from the timeouts that are configured
 * anyway, so that no further setting is needed (COMMONS-4).
 * <p>
 * The read timeout of the HTTP client ends when the response headers have arrived. A server that
 * sends the headers and then stops in the middle of the body is therefore not ended by it, and a
 * blocking fetch without a deadline waits for good. The deadline bounds the exchange as a whole, with
 * every attempt of the retry configuration and the pauses between them:
 *
 * <pre>
 * attempts * (connect timeout + read timeout) + the longest pause after each attempt but the last
 * </pre>
 *
 * where the longest pause after attempt {@code n} is the initial delay of the retry configuration
 * times its multiplier to the power of {@code n - 1}, at most its maximum delay, lengthened by its
 * jitter. With the defaults of cui-http (five attempts, pauses of 1, 2, 4 and 8 seconds, a jitter
 * of 0.1) the pauses add 16.5 seconds to the five attempts. An exchange that is still running when the deadline expires is cancelled by the HTTP
 * library and reported as a failed result; the caller counts it as a failed load.
 * <p>
 * The class is stateless and thread-safe.
 *
 * @since 1.0
 */
public final class ExchangeDeadline {

    private ExchangeDeadline() {
        // utility class
    }

    /**
     * Derives the deadline for exchanges through the given handler under the given retry
     * configuration.
     *
     * @param httpHandler the handler whose connection and read timeout bound one attempt
     * @param retryConfig the retry configuration that gives the number of attempts and the pauses
     * @return the deadline of the whole exchange, always positive
     */
    public static Duration of(HttpHandler httpHandler, RetryConfig retryConfig) {
        int attempts = Math.max(1, retryConfig.maxAttempts());
        Duration attempt = Duration.ofSeconds(
                (long) httpHandler.getConnectionTimeoutSeconds() + httpHandler.getReadTimeoutSeconds());
        double maxDelayMillis = (double) retryConfig.maxDelay().toMillis();
        double pauseMillis = (double) retryConfig.initialDelay().toMillis();
        double pausesMillis = 0;
        for (int pause = 1; pause < attempts; pause++) {
            pausesMillis += Math.min(pauseMillis, maxDelayMillis);
            // Capped, so that many attempts cannot make the factor overflow
            pauseMillis = Math.min(pauseMillis * retryConfig.multiplier(), maxDelayMillis);
        }
        return attempt.multipliedBy(attempts)
                .plus(Duration.ofMillis(Math.round(pausesMillis * (1.0 + retryConfig.jitter()))));
    }
}
