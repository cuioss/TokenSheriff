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
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The wait for an issuer whose initial key load is still running: bounded in the number of callers,
 * without effect on another issuer, and reported with cause and issuer when the load fails.
 */
@EnableTestLogger
@DisplayName("IssuerConfigCache: waiting for a loading issuer")
class IssuerConfigCacheLoadingWaitTest {

    private static final String LOADING_ISSUER = "https://loading.example.com";
    private static final String LOADED_ISSUER = "https://loaded.example.com";

    /**
     * A loader whose initial load ends when the test calls {@link #finish(LoaderStatus)}. As a real
     * loader does, it publishes its status before the future of the load completes.
     */
    private static final class GatedLoader implements JwksLoader {

        private final CompletableFuture<LoaderStatus> initialLoad = new CompletableFuture<>();
        private final AtomicReference<LoaderStatus> status = new AtomicReference<>(LoaderStatus.LOADING);

        void finish(LoaderStatus loaded) {
            if (!initialLoad.isDone()) {
                status.set(loaded);
                initialLoad.complete(loaded);
            }
        }

        void fail(RuntimeException failure) {
            status.set(LoaderStatus.ERROR);
            initialLoad.completeExceptionally(failure);
        }

        @Override
        public Optional<KeyInfo> getKeyInfo(String kid) {
            return Optional.empty();
        }

        @Override
        public Set<String> getKeyIds() {
            return Set.of();
        }

        @Override
        public JwksType getJwksType() {
            return JwksType.MEMORY;
        }

        @Override
        public Optional<String> getIssuerIdentifier() {
            return Optional.empty();
        }

        @Override
        public CompletableFuture<LoaderStatus> initJWKSLoader(SecurityEventCounter securityEventCounter) {
            return initialLoad;
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return status.get();
        }
    }

    private static IssuerConfig config(String issuer, GatedLoader loader) {
        return IssuerConfig.builder()
                .issuerIdentifier(issuer)
                .expectedAudience("api")
                .jwksLoader(loader)
                .build();
    }

    @Test
    @DisplayName("A caller above the limit is refused without waiting, while another issuer resolves")
    void shouldRefuseACallerAboveTheLimitAtOnce() throws Exception {
        GatedLoader stillLoading = new GatedLoader();
        GatedLoader loadedLoader = new GatedLoader();
        loadedLoader.finish(LoaderStatus.OK);
        IssuerConfig loaded = config(LOADED_ISSUER, loadedLoader);
        IssuerConfigCache cache = new IssuerConfigCache(List.of(config(LOADING_ISSUER, stillLoading), loaded),
                new SecurityEventCounter());
        ExecutorService waiters = Executors.newFixedThreadPool(IssuerConfigCache.MAX_LOADING_WAITERS);
        try {
            List<Future<IssuerConfig>> waiting = new ArrayList<>();
            for (int i = 0; i < IssuerConfigCache.MAX_LOADING_WAITERS; i++) {
                waiting.add(waiters.submit(() -> cache.resolveConfig(LOADING_ISSUER)));
            }
            await("every permitted caller waits").atMost(Duration.ofSeconds(4))
                    .until(() -> cache.waitingCallers(LOADING_ISSUER) == IssuerConfigCache.MAX_LOADING_WAITERS);

            long started = System.nanoTime();
            var refused = assertThrows(TokenValidationException.class, () -> cache.resolveConfig(LOADING_ISSUER));
            Duration refusalTook = Duration.ofNanos(System.nanoTime() - started);

            assertAll(
                    () -> assertEquals(SecurityEventCounter.EventType.NO_ISSUER_CONFIG, refused.getEventType(),
                            "the refusal a caller gets whose wait ran out"),
                    () -> assertTrue(refusalTook.compareTo(Duration.ofSeconds(2)) < 0,
                            () -> "the caller above the limit waited " + refusalTook),
                    () -> assertEquals(IssuerConfigCache.MAX_LOADING_WAITERS, cache.waitingCallers(LOADING_ISSUER),
                            "the refused caller took no permit"),
                    () -> assertSame(loaded, cache.resolveConfig(LOADED_ISSUER), "another issuer is not held up"));

            stillLoading.finish(LoaderStatus.OK);
            for (Future<IssuerConfig> waiter : waiting) {
                assertEquals(LOADING_ISSUER, waiter.get(5, TimeUnit.SECONDS).getIssuerIdentifier(),
                        "a waiting caller gets the issuer once it has loaded");
            }
            assertEquals(0, cache.waitingCallers(LOADING_ISSUER), "every permit is given back");
        } finally {
            stillLoading.finish(LoaderStatus.ERROR);
            waiters.shutdownNow();
        }
    }

    @Test
    @DisplayName("Many threads and several loading issuers: each caller gets its own issuer once it has loaded")
    void shouldResolveEveryLoadingIssuerForManyThreads() throws Exception {
        int issuers = 4;
        int callersPerIssuer = 8;
        List<GatedLoader> loads = new ArrayList<>();
        List<IssuerConfig> configs = new ArrayList<>();
        for (int i = 0; i < issuers; i++) {
            GatedLoader load = new GatedLoader();
            loads.add(load);
            configs.add(config("https://issuer-" + i + ".example.com", load));
        }
        IssuerConfigCache cache = new IssuerConfigCache(configs, new SecurityEventCounter());
        ExecutorService callers = Executors.newFixedThreadPool(issuers * callersPerIssuer);
        try {
            List<Future<IssuerConfig>> results = new ArrayList<>();
            for (int caller = 0; caller < issuers * callersPerIssuer; caller++) {
                String issuer = configs.get(caller % issuers).getIssuerIdentifier();
                results.add(callers.submit(() -> cache.resolveConfig(issuer)));
            }
            await("the race is not over inside the constructor: every caller waits").atMost(Duration.ofSeconds(4))
                    .until(() -> configs.stream()
                            .allMatch(config -> cache.waitingCallers(config.getIssuerIdentifier()) == callersPerIssuer));

            loads.forEach(load -> load.finish(LoaderStatus.OK));

            for (int caller = 0; caller < results.size(); caller++) {
                assertSame(configs.get(caller % issuers), results.get(caller).get(5, TimeUnit.SECONDS));
            }
        } finally {
            loads.forEach(load -> load.finish(LoaderStatus.ERROR));
            callers.shutdownNow();
        }
    }

    @Test
    @DisplayName("TokenSheriff-206 names the sanitised cause first and the issuer second")
    void shouldRenderCauseAndIssuerOfAFailedLoad() {
        GatedLoader failed = new GatedLoader();
        failed.fail(new IllegalStateException("key server said\r\nFORGED \u001b[31mline"));
        IssuerConfigCache cache = new IssuerConfigCache(List.of(config(LOADING_ISSUER, failed)),
                new SecurityEventCounter());

        assertThrows(TokenValidationException.class, () -> cache.resolveConfig(LOADING_ISSUER));

        var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(
                TestLogLevel.ERROR, JWTValidationLogMessages.ERROR.JWKS_LOAD_EXECUTION_FAILED.resolveIdentifierString());
        assertEquals(1, records.size());
        String rendered = records.getFirst().getMessage();
        assertAll(
                () -> assertTrue(rendered.endsWith(" for issuer: " + LOADING_ISSUER), rendered),
                () -> assertTrue(rendered.contains("JWKS load execution failed: ")
                        && rendered.contains("IllegalStateException") && rendered.contains("key server said"), rendered),
                () -> assertTrue(rendered.chars().noneMatch(Character::isISOControl), rendered));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.ERROR, "FORGED \u001b");
    }
}
