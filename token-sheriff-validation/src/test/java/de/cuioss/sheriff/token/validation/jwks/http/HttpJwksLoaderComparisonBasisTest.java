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
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.PublicKey;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The comparison-basis install rule of the opt-in unknown-kid refresh of {@link HttpJwksLoader}
 * (ADR-0032): when the window is claimed the loader captures the key ids of the installed key set and of
 * every retired key set still within the grace period, together with the identity of the installed key
 * set, and installs the fetched key set exactly when it adds a key id that basis lacks and the installed
 * key set is still the captured one. The key id that triggered the fetch plays no part in the decision.
 * <p>
 * Each case ports an adversarial leg of the API Sheriff {@code RetryingJwksLoaderTest}: a rotation that
 * lacks the triggering key id is installed, a key set adding nothing new is discarded (also when its only
 * otherwise-unknown key id belongs to a retired key set in grace), a key set without key ids is discarded,
 * an installed key set replaced between claim and commit discards the fetch, and a flood of forged key
 * ids triggers one fetch per window and installs nothing. Every fetch is counted on the server side by
 * {@link UnknownKidJwksDispatcher}; the unknown-kid fetch runs on a caller-supplied executor the test
 * drains, and the window is measured on an injected monotonic clock.
 */
@EnableTestLogger
@EnableMockWebServer
@DisplayName("HttpJwksLoader unknown-kid comparison basis")
class HttpJwksLoaderComparisonBasisTest {

    private static final String DEFAULT_KID = InMemoryJWKSFactory.DEFAULT_KEY_ID;
    private static final String ROTATED_KID = UnknownKidJwksDispatcher.ROTATED_KEY_ID;
    private static final String THIRD_KID = UnknownKidJwksDispatcher.THIRD_KEY_ID;
    private static final String FORGED_KID = "forged-kid";
    private static final Duration WINDOW = Duration.ofSeconds(30);
    private static final int READ_TIMEOUT_SECONDS = 30;

    @Getter
    private final UnknownKidJwksDispatcher moduleDispatcher = new UnknownKidJwksDispatcher();

    private final AtomicLong clock = new AtomicLong(1_000L);
    private ScheduledExecutorService executor;

    @BeforeEach
    void setUp() {
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_KEY);
        executor = Executors.newSingleThreadScheduledExecutor();
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    private HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder configBuilder(URIBuilder uriBuilder,
            ScheduledExecutorService refreshExecutor) {
        return HttpJwksLoaderConfig.builder()
                .allowLoopbackEgress(true)
                .allowInsecureHttp(true)
                .jwksUrl(uriBuilder.addPathSegment(UnknownKidJwksDispatcher.LOCAL_PATH).buildAsString())
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(3600)
                // Every test counts server requests: one attempt per fetch keeps a transport retry from
                // adding a request, and a generous read timeout keeps a loaded machine from failing one
                .readTimeoutSeconds(READ_TIMEOUT_SECONDS)
                .retryConfig(RetryConfig.builder()
                        .maxAttempts(1)
                        .initialDelay(Duration.ofMillis(1))
                        .maxDelay(Duration.ofMillis(5))
                        .build())
                .scheduledExecutorService(refreshExecutor)
                .unknownKidRefreshWindow(WINDOW);
    }

    private HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder configBuilder(URIBuilder uriBuilder) {
        return configBuilder(uriBuilder, executor);
    }

    private HttpJwksLoader initializedLoader(HttpJwksLoaderConfig config) {
        HttpJwksLoader loader = new HttpJwksLoader(config, config.getEgressPolicy(), clock::get);
        assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join(),
                "the initial load must install the default key set");
        return loader;
    }

    private void drainExecutor() throws Exception {
        executor.submit(() -> {
        }).get(30, TimeUnit.SECONDS);
    }

    /**
     * Rotates the loader on demand from the default key set to the rotated one, so the default key set
     * is retired, and moves the clock past the window the rotation claimed.
     */
    private void rotateToRotatedKeySet(HttpJwksLoader loader) throws Exception {
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.ROTATED_KEY);
        assertTrue(loader.getKeyInfo(ROTATED_KID).isEmpty(), "the triggering lookup is refused");
        drainExecutor();
        assertEquals(Set.of(ROTATED_KID), loader.getKeyIds(), "the rotated key set is installed");
        clock.addAndGet(WINDOW.toNanos());
    }

    @Test
    @DisplayName("A rotated key set that adds a new key id is installed although it lacks the triggering kid")
    void shouldInstallKeySetAddingNewKeyIdWithoutTriggeringKid(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_AND_ROTATED_KEYS);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty(), "the triggering lookup is refused");
        drainExecutor();

        assertAll("the key set adding the rotated kid is installed, the triggering kid stays unknown",
                () -> assertEquals(2, moduleDispatcher.getRequestCount(), "exactly one unknown-kid fetch"),
                () -> assertEquals(Set.of(DEFAULT_KID, ROTATED_KID), loader.getKeyIds()),
                () -> assertTrue(loader.getKeyInfo(ROTATED_KID).isPresent(), "the new key id resolves"),
                () -> assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty(), "the triggering kid was never served"),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN,
                JWTValidationLogMessages.WARN.UNKNOWN_KID_REFRESH_DISCARDED.resolveIdentifierString());
        loader.close();
    }

    @Test
    @DisplayName("A key set that drops an installed key id and adds none is discarded")
    void shouldDiscardKeySetThatDropsKeyIds(URIBuilder uriBuilder) throws Exception {
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_AND_ROTATED_KEYS);
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_KEY);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
        drainExecutor();

        assertAll("a forged key id removes no key; the periodic refresh does",
                () -> assertEquals(2, moduleDispatcher.getRequestCount(), "the fetch did reach the server"),
                () -> assertEquals(Set.of(DEFAULT_KID, ROTATED_KID), loader.getKeyIds(), "both key ids stay"),
                () -> assertTrue(loader.getKeyInfo(ROTATED_KID).isPresent(), "the dropped key still resolves"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                HttpJwksLoader.DISCARD_NO_NEW_KEY_ID);
        loader.close();
    }

    @Test
    @DisplayName("A key set whose key ids are all in the basis, one only through a retired set in grace, is discarded")
    void shouldDiscardKeySetAddingNoKeyIdBeyondRetiredSetInGrace(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        rotateToRotatedKeySet(loader);
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_AND_ROTATED_KEYS);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
        drainExecutor();

        assertAll("the default kid is known through the retired set, so nothing new is added",
                () -> assertEquals(3, moduleDispatcher.getRequestCount(), "the fetch did reach the server"),
                () -> assertEquals(Set.of(ROTATED_KID), loader.getKeyIds(), "the installed key set is kept"),
                () -> assertTrue(loader.getKeyInfo(DEFAULT_KID).isPresent(), "the retired set stays in grace"),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, HttpJwksLoader.DISCARD_NO_NEW_KEY_ID);
        loader.close();
    }

    @Test
    @DisplayName("Positive control: without a grace period the same key set adds the default kid and is installed")
    void shouldInstallSameKeySetWhenRetiredSetIsOutsideBasis(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder)
                .keyRotationGracePeriod(Duration.ZERO).build());
        rotateToRotatedKeySet(loader);
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_AND_ROTATED_KEYS);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
        drainExecutor();

        assertAll("no retired set is in the basis, so the default kid is new again",
                () -> assertEquals(3, moduleDispatcher.getRequestCount()),
                () -> assertEquals(Set.of(DEFAULT_KID, ROTATED_KID), loader.getKeyIds()),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, HttpJwksLoader.DISCARD_NO_NEW_KEY_ID);
        loader.close();
    }

    @Test
    @DisplayName("A key set with changed material under the installed kid adds no key id and is discarded")
    void shouldDiscardChangedMaterialUnderInstalledKid(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        PublicKey original = loader.getKeyInfo(DEFAULT_KID).map(KeyInfo::key).orElseThrow();
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_KEY_CHANGED_MATERIAL);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
        drainExecutor();

        assertAll("the installed material is kept",
                () -> assertEquals(2, moduleDispatcher.getRequestCount(), "the fetch did reach the server"),
                () -> assertEquals(original, loader.getKeyInfo(DEFAULT_KID).map(KeyInfo::key).orElseThrow()),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, HttpJwksLoader.DISCARD_NO_NEW_KEY_ID);
        loader.close();
    }

    @Test
    @DisplayName("A key set whose only key carries no key id is discarded and changes nothing")
    void shouldDiscardKeySetWithoutKeyId(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.NO_KEY_ID);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
        drainExecutor();

        assertAll("a kid-less key is dropped, so the key set yields no usable key",
                () -> assertEquals(2, moduleDispatcher.getRequestCount(), "the fetch did reach the server"),
                () -> assertEquals(Set.of(DEFAULT_KID), loader.getKeyIds()),
                () -> assertTrue(loader.getKeyInfo(DEFAULT_KID).isPresent()),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, HttpJwksLoader.DISCARD_NO_USABLE_KEY);
        loader.close();
    }

    @Test
    @DisplayName("A key set whose only key carries a blank key id yields no key id and is discarded")
    void shouldDiscardKeySetWithBlankKeyId(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.BLANK_KEY_ID);

        assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
        drainExecutor();

        assertAll("a blank kid builds a usable key but adds no key id, so nothing is installed",
                () -> assertEquals(2, moduleDispatcher.getRequestCount(), "the fetch did reach the server"),
                () -> assertEquals(Set.of(DEFAULT_KID), loader.getKeyIds()),
                () -> assertTrue(loader.getKeyInfo(DEFAULT_KID).isPresent()),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, HttpJwksLoader.DISCARD_NO_KEY_ID);
        loader.close();
    }

    @Test
    @DisplayName("An installed key set replaced between claim and commit by the initial load discards the fetch")
    void shouldDiscardFetchWhenInitialLoadReplacesCapturedKeySet(URIBuilder uriBuilder) throws Exception {
        InitializationRaceExecutor raceExecutor = new InitializationRaceExecutor();
        // shutdownNow, not close(): close() would wait for a held-back task and hang a failing test
        try (AutoCloseable stopRaceExecutor = raceExecutor::shutdownNow) {
            HttpJwksLoaderConfig config = configBuilder(uriBuilder, raceExecutor).build();
            HttpJwksLoader loader = new HttpJwksLoader(config, config.getEgressPolicy(), clock::get);
            // The initial fetch has returned the default key set but not installed it yet when the
            // background refresh is scheduled: one periodic cycle installs the rotated key set, a miss
            // captures it as the basis and its fetch is held back, then a third key set is published.
            raceExecutor.onFirstSchedule(periodicCycle -> {
                moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.ROTATED_KEY);
                periodicCycle.run();
                loader.getKeyInfo(FORGED_KID);
                moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.THIRD_KEY);
            });
            assertEquals(LoaderStatus.OK, loader.initJWKSLoader(new SecurityEventCounter()).join());
            Set<String> afterInitialization = loader.getKeyIds();
            Runnable heldFetch = raceExecutor.heldTask();
            assertNotNull(heldFetch, "the unknown-kid fetch was handed to the executor and held back");

            heldFetch.run();

            assertAll("the captured key set is no longer installed, so the third key set is not",
                    () -> assertEquals(Set.of(DEFAULT_KID), afterInitialization,
                            "the initial load committed after the periodic cycle"),
                    () -> assertEquals(3, moduleDispatcher.getRequestCount(),
                            "initial load, periodic cycle and the unknown-kid fetch"),
                    () -> assertEquals(Set.of(DEFAULT_KID), loader.getKeyIds(), "the installed key set is kept"),
                    () -> assertTrue(loader.getKeyInfo(THIRD_KID).isEmpty(), "the third key set was not installed"),
                    () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, HttpJwksLoader.DISCARD_INSTALLED_MOVED);

            clock.addAndGet(WINDOW.toNanos());
            assertTrue(loader.getKeyInfo(FORGED_KID).isEmpty());
            raceExecutor.submit(() -> {
            }).get(30, TimeUnit.SECONDS);

            assertAll("positive control: with the installed key set unchanged the third key set is installed",
                    () -> assertEquals(4, moduleDispatcher.getRequestCount()),
                    () -> assertEquals(Set.of(THIRD_KID), loader.getKeyIds()));
            loader.close();
        }
    }

    @Test
    @DisplayName("A flood of forged kids reaches the server once per window and installs nothing new")
    void shouldBoundForgedKidFloodAndInstallNothingNew(URIBuilder uriBuilder) throws Exception {
        HttpJwksLoader loader = initializedLoader(configBuilder(uriBuilder).build());
        PublicKey original = loader.getKeyInfo(DEFAULT_KID).map(KeyInfo::key).orElseThrow();
        moduleDispatcher.serve(UnknownKidJwksDispatcher.Mode.DEFAULT_KEY_CHANGED_MATERIAL);
        int threads = 8;
        int kidsPerThread = 50;
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService callers = Executors.newFixedThreadPool(threads);
        try {
            List<Future<?>> lookups = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int thread = t;
                lookups.add(callers.submit(() -> {
                    start.await();
                    for (int k = 0; k < kidsPerThread; k++) {
                        assertTrue(loader.getKeyInfo("forged-" + thread + "-" + k).isEmpty());
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> lookup : lookups) {
                lookup.get(30, TimeUnit.SECONDS);
            }
        } finally {
            // A failed lookup throws out of get; the callers must not outlive the test either way
            callers.shutdownNow();
        }
        drainExecutor();

        assertAll("one fetch per window, and the fetched key set adds no key id",
                () -> assertEquals(2, moduleDispatcher.getRequestCount(), "the initial load and one unknown-kid fetch"),
                () -> assertEquals(Set.of(DEFAULT_KID), loader.getKeyIds()),
                () -> assertEquals(original, loader.getKeyInfo(DEFAULT_KID).map(KeyInfo::key).orElseThrow(),
                        "the installed material is kept"),
                () -> assertEquals(LoaderStatus.OK, loader.getLoaderStatus()));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, HttpJwksLoader.DISCARD_NO_NEW_KEY_ID);
        loader.close();
    }

    /**
     * A refresh executor that stages the initialization race: on the first {@code scheduleAtFixedRate}
     * call it hands the periodic cycle to a test action before scheduling it, and it holds back the first
     * task handed to {@link #execute(Runnable)}, the unknown-kid fetch, until the test runs it.
     */
    private static final class InitializationRaceExecutor extends ScheduledThreadPoolExecutor {

        private final AtomicBoolean scheduled = new AtomicBoolean(false);
        private final AtomicBoolean holding = new AtomicBoolean(true);
        private final AtomicReference<@Nullable Runnable> held = new AtomicReference<>();
        private volatile Consumer<Runnable> firstScheduleAction = periodicCycle -> {
        };

        InitializationRaceExecutor() {
            super(1);
        }

        void onFirstSchedule(Consumer<Runnable> action) {
            this.firstScheduleAction = action;
        }

        @Nullable
        Runnable heldTask() {
            return held.get();
        }

        @Override
        public ScheduledFuture<?> scheduleAtFixedRate(Runnable command, long initialDelay, long period,
                TimeUnit unit) {
            if (scheduled.compareAndSet(false, true)) {
                firstScheduleAction.accept(command);
            }
            return super.scheduleAtFixedRate(command, initialDelay, period, unit);
        }

        @Override
        public void execute(Runnable command) {
            if (holding.compareAndSet(true, false)) {
                held.set(command);
                return;
            }
            super.execute(command);
        }
    }
}
