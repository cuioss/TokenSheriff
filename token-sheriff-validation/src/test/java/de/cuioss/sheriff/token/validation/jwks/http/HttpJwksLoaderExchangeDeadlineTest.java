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
package de.cuioss.sheriff.token.validation.jwks.http;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ExchangeDeadline;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.dispatcher.StallingKeyServer;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A key server that sends the response headers and then stops in the middle of the body: the read
 * timeout of the HTTP client is over by then, so only a deadline for the whole exchange ends the
 * fetch. Without it the first load stays {@code LOADING} for good and a refresh keeps the one refresh
 * thread, so no further request is sent and the configured staleness is never reported.
 * <p>
 * The timeouts are one second each with a single attempt, which makes the deadline two seconds; the
 * waits of the tests are several times longer and only run out when the deadline does not fire.
 */
@EnableTestLogger
@DisplayName("HttpJwksLoader bounds a whole JWKS exchange")
class HttpJwksLoaderExchangeDeadlineTest {

    private static final Duration WAIT = Duration.ofSeconds(20);

    private static HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder config(StallingKeyServer server) {
        return HttpJwksLoaderConfig.builder()
                .allowLoopbackEgress(true)
                .allowInsecureHttp(true)
                .jwksUrl(server.url("/jwks"))
                .issuerIdentifier("test-issuer")
                .connectTimeoutSeconds(1)
                .readTimeoutSeconds(1)
                .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                .refreshIntervalSeconds(1);
    }

    @Test
    @DisplayName("Should leave LOADING and fetch again when the body of the first load stalls")
    void shouldEndAStalledInitialLoad() throws Exception {
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
                HttpJwksLoader loader = new HttpJwksLoader(config(server).build())) {
            server.stall(true);

            LoaderStatus initial = loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(),
                    TimeUnit.SECONDS);

            assertEquals(LoaderStatus.UNDEFINED, initial, "a stalled first load is a failed load");
            assertNotEquals(LoaderStatus.LOADING, loader.getLoaderStatus());
            assertFalse(TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.ERROR,
                    JWTValidationLogMessages.ERROR.JWKS_LOAD_FAILED.resolveIdentifierString()).isEmpty(),
                    "the expired exchange is logged as a failed load");
            await("the refresh cycle asks again").atMost(WAIT).until(() -> server.requests() >= 3);

            server.stall(false);
            await("the loader recovers once the server answers").atMost(WAIT)
                    .until(() -> loader.getLoaderStatus() == LoaderStatus.OK);
        }
    }

    @Test
    @DisplayName("Should keep refreshing and report the configured staleness when the body of a refresh stalls")
    void shouldEndAStalledRefreshAndReportStaleness() throws Exception {
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
                HttpJwksLoader loader = new HttpJwksLoader(
                        config(server).maxStaleness(Duration.ofSeconds(3)).build())) {
            assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(),
                    TimeUnit.SECONDS), "positive control: the first load succeeds");

            server.stall(true);
            int requestsWhenStalled = server.requests();

            await("further cycles are started although one stalled").atMost(WAIT)
                    .until(() -> server.requests() >= requestsWhenStalled + 3);
            await("the keys are reported stale").atMost(WAIT)
                    .until(() -> loader.getLoaderStatus() == LoaderStatus.UNDEFINED);
            assertFalse(TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.JWKS_KEYS_STALE.resolveIdentifierString()).isEmpty());
        }
    }

    @Test
    @DisplayName("A status line with control characters reaches TokenSheriff-203 without them (CWE-117)")
    void shouldKeepControlCharactersOfABrokenStatusLineOutOfJwksLoadFailed() throws Exception {
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
                HttpJwksLoader loader = new HttpJwksLoader(config(server).build())) {
            server.answerWith("HTTP/1.1 2\u001b[31m00 forged\u0007 line\r\nContent-Length: 0\r\n\r\n"
                    .getBytes(StandardCharsets.ISO_8859_1));

            loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(), TimeUnit.SECONDS);

            var loadFailures = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.ERROR,
                    JWTValidationLogMessages.ERROR.JWKS_LOAD_FAILED.resolveIdentifierString());
            assertFalse(loadFailures.isEmpty(), "the broken answer is a failed load");
            String rendered = loadFailures.getFirst().getMessage();
            assertTrue(rendered.chars().noneMatch(Character::isISOControl), () -> "control character in: " + rendered);
        }
    }

    @Test
    @DisplayName("The deadline covers every attempt and the longest pause after each of them but the last")
    void shouldDeriveTheDeadlineFromTimeoutsAndRetries() {
        HttpHandler handler = HttpHandler.builder()
                .url("https://example.com/jwks")
                .connectionTimeoutSeconds(2)
                .readTimeoutSeconds(3)
                .build();
        RetryConfig threeAttempts = RetryConfig.builder()
                .maxAttempts(3)
                .initialDelay(Duration.ofSeconds(3))
                .multiplier(2.0)
                .maxDelay(Duration.ofSeconds(4))
                .jitter(0.5)
                .build();

        // 3 * (2 s + 3 s) + (3 s + 4 s, the second pause capped at the maximum delay) * 1.5
        assertEquals(Duration.ofMillis(25_500), ExchangeDeadline.of(handler, threeAttempts));
        // cui-http defaults: 5 attempts, pauses of 1, 2, 4 and 8 s, jitter 0.1
        assertEquals(Duration.ofMillis(5 * 5_000 + 16_500), ExchangeDeadline.of(handler, RetryConfig.defaults()));
        assertEquals(Duration.ofSeconds(5),
                ExchangeDeadline.of(handler, RetryConfig.builder().maxAttempts(1).build()),
                "a single attempt has no pause");
    }
}
