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
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.test.dispatcher.JwksResolveDispatcher;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The non-fetching load-state readings of {@link HttpJwksLoader}
 * ({@link HttpJwksLoader#isEverLoaded()} and {@link HttpJwksLoader#getLastSuccessfulLoad()}): never loaded
 * before initialization and after a failed first load, loaded with the instant of the installing load,
 * kept through a refresh failure that degrades the status, advanced by a refresh that confirms the key
 * set, and cleared by {@link HttpJwksLoader#close()}. The test drives every refresh cycle itself; the
 * scheduled interval never fires.
 */
@EnableTestLogger
@EnableMockWebServer
@DisplayName("HttpJwksLoader load-state readings")
class HttpJwksLoaderLoadStateTest {

    private static final Duration SHORT_STALENESS_BOUND = Duration.ofMillis(50);

    @Getter
    private final JwksResolveDispatcher moduleDispatcher = new JwksResolveDispatcher();

    @BeforeEach
    void setUp() {
        moduleDispatcher.setCallCounter(0);
        moduleDispatcher.returnDefault();
    }

    @Test
    @DisplayName("A loader that was never initialized reports never loaded")
    void shouldReportNeverLoadedBeforeInitialization(URIBuilder uriBuilder) {
        HttpJwksLoader loader = new HttpJwksLoader(config(uriBuilder, null));

        assertAll("never loaded before initialization",
                () -> assertFalse(loader.isEverLoaded()),
                () -> assertTrue(loader.getLastSuccessfulLoad().isEmpty()),
                () -> assertEquals(0, moduleDispatcher.getCallCounter(), "reading the state must not fetch"));
        loader.close();
    }

    @Test
    @DisplayName("A loader whose first load failed reports never loaded")
    void shouldReportNeverLoadedAfterFailedFirstLoad(URIBuilder uriBuilder) {
        moduleDispatcher.returnError();
        HttpJwksLoader loader = new HttpJwksLoader(config(uriBuilder, null));
        loader.initJWKSLoader(new SecurityEventCounter()).join();

        assertAll("a failed first load installs nothing",
                () -> assertNotEquals(LoaderStatus.OK, loader.getLoaderStatus()),
                () -> assertFalse(loader.isEverLoaded()),
                () -> assertTrue(loader.getLastSuccessfulLoad().isEmpty()));
        loader.close();
    }

    @Test
    @DisplayName("A successful first load reports loaded with the instant of that load")
    void shouldReportLoadedWithInstantOfFirstLoad(URIBuilder uriBuilder) {
        HttpJwksLoader loader = new HttpJwksLoader(config(uriBuilder, null));
        Instant beforeLoad = Instant.now();
        assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join());
        Instant afterLoad = Instant.now();
        int callsAfterLoad = moduleDispatcher.getCallCounter();

        Instant loadedAt = loader.getLastSuccessfulLoad().orElseThrow();
        assertAll("loaded, and the reading is a pure read",
                () -> assertTrue(loader.isEverLoaded()),
                () -> assertFalse(loadedAt.isBefore(beforeLoad), "the instant must not precede the load"),
                () -> assertFalse(loadedAt.isAfter(afterLoad), "the instant must not follow the load"),
                () -> assertEquals(loadedAt, loader.getLastSuccessfulLoad().orElseThrow(), "repeated reads agree"));
        moduleDispatcher.assertCallsAnswered(callsAfterLoad);
        loader.close();
    }

    @Test
    @DisplayName("A refresh failure that degrades the status keeps loaded and the last successful instant")
    void shouldKeepLoadStateWhenRefreshFailureDegradesStatus(URIBuilder uriBuilder) {
        HttpJwksLoader loader = new HttpJwksLoader(config(uriBuilder, SHORT_STALENESS_BOUND));
        assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join());
        Instant loadedAt = loader.getLastSuccessfulLoad().orElseThrow();
        awaitElapsedBeyond(loadedAt, SHORT_STALENESS_BOUND);
        moduleDispatcher.returnError();

        loader.performBackgroundRefresh();
        loader.performBackgroundRefresh();

        assertAll("degraded, yet the load history is kept",
                () -> assertEquals(LoaderStatus.UNDEFINED, loader.getLoaderStatus(), "the status left OK"),
                () -> assertTrue(loader.isEverLoaded(), "a loader that loaded stays loaded"),
                () -> assertEquals(loadedAt, loader.getLastSuccessfulLoad().orElseThrow(),
                        "a failed refresh must not move the last successful instant"));
        loader.close();
    }

    @Test
    @DisplayName("A refresh that confirms the key set advances the last successful instant")
    void shouldAdvanceInstantOnConfirmingRefresh(URIBuilder uriBuilder) {
        HttpJwksLoader loader = new HttpJwksLoader(config(uriBuilder, null));
        assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join());
        Instant loadedAt = loader.getLastSuccessfulLoad().orElseThrow();
        await("the clock to move past the first load")
                .atMost(2, SECONDS)
                .until(() -> Instant.now().isAfter(loadedAt));

        loader.performBackgroundRefresh();

        Instant confirmedAt = loader.getLastSuccessfulLoad().orElseThrow();
        assertTrue(confirmedAt.isAfter(loadedAt), "the confirming refresh must advance the instant");
        loader.close();
    }

    @Test
    @DisplayName("close() clears the load state, and a new initialization loads again")
    void shouldClearLoadStateOnClose(URIBuilder uriBuilder) throws Exception {
        // A caller-supplied executor survives close(), so the same loader can be initialized again
        ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();
        // shutdownNow, not close(): close() would wait for the loader's delayed tasks
        try (AutoCloseable stopExecutor = executor::shutdownNow) {
            HttpJwksLoader loader = new HttpJwksLoader(configBuilder(uriBuilder, null)
                    .scheduledExecutorService(executor)
                    .build());
            assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join());
            assertTrue(loader.isEverLoaded());

            loader.close();

            assertAll("a closed loader starts again from never loaded",
                    () -> assertFalse(loader.isEverLoaded()),
                    () -> assertTrue(loader.getLastSuccessfulLoad().isEmpty()));

            assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join());
            assertAll("the new generation reports its own load",
                    () -> assertTrue(loader.isEverLoaded()),
                    () -> assertTrue(loader.getLastSuccessfulLoad().isPresent()));
            loader.close();
        }
    }

    private HttpJwksLoaderConfig config(URIBuilder uriBuilder, @Nullable Duration maxStaleness) {
        return configBuilder(uriBuilder, maxStaleness).build();
    }

    private HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder configBuilder(URIBuilder uriBuilder,
            @Nullable Duration maxStaleness) {
        HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder = HttpJwksLoaderConfig.builder()
                .allowLoopbackEgress(true)
                .allowInsecureHttp(true)
                .jwksUrl(uriBuilder.addPathSegment(JwksResolveDispatcher.LOCAL_PATH).buildAsString())
                .issuerIdentifier("test-issuer")
                // Long interval: the scheduled task never fires, the test drives every cycle itself
                .refreshIntervalSeconds(3600)
                .retryConfig(RetryConfig.builder()
                        .maxAttempts(1)
                        .initialDelay(Duration.ofMillis(1))
                        .maxDelay(Duration.ofMillis(5))
                        .build());
        if (maxStaleness != null) {
            builder.maxStaleness(maxStaleness);
        }
        return builder;
    }

    /**
     * Waits until twice {@code bound} has elapsed since {@code since}, so the time since the last
     * successful load certainly exceeds {@code bound}.
     */
    private static void awaitElapsedBeyond(Instant since, Duration bound) {
        await("the staleness bound to elapse")
                .atMost(2, SECONDS)
                .until(() -> Duration.between(since, Instant.now()).compareTo(bound.multipliedBy(2)) > 0);
    }
}
