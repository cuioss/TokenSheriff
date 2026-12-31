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

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.dpop.DpopConfig;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.sheriff.token.validation.security.SignatureAlgorithmPreferences;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.dispatcher.StallingKeyServer;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A {@link TokenValidator} that cannot be built starts no key loading and leaves no refresh thread,
 * and two enabled issuers with one identifier are refused before any loader is started.
 */
@EnableTestLogger
@DisplayName("TokenValidator construction: nothing is left behind by a refused configuration")
class TokenValidatorConstructionTest {

    private static final String REFRESH_THREAD_PREFIX = "jwks-refresh-";

    private static Set<Thread> refreshThreads() {
        return threadsNamed(REFRESH_THREAD_PREFIX);
    }

    private static Set<Thread> threadsNamed(String prefix) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith(prefix))
                .filter(Thread::isAlive)
                .collect(Collectors.toSet());
    }

    /** Counts the initialisations and the closes it is asked for and reports no key. */
    private static final class CountingLoader implements JwksLoader, AutoCloseable {

        private final AtomicInteger initialisations = new AtomicInteger();
        private final AtomicInteger closes = new AtomicInteger();
        private final boolean failsToStart;
        private final boolean failsToClose;

        CountingLoader() {
            this(false);
        }

        CountingLoader(boolean failsToStart) {
            this(failsToStart, false);
        }

        CountingLoader(boolean failsToStart, boolean failsToClose) {
            this.failsToStart = failsToStart;
            this.failsToClose = failsToClose;
        }

        @Override
        public void close() {
            closes.incrementAndGet();
            if (failsToClose) {
                throw new AssertionError("this loader cannot be closed");
            }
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
            initialisations.incrementAndGet();
            if (failsToStart) {
                throw new IllegalStateException("this loader cannot be started");
            }
            return CompletableFuture.completedFuture(LoaderStatus.OK);
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return LoaderStatus.OK;
        }
    }

    @Test
    @DisplayName("A configuration refused late in the constructor starts no key loading and leaves no refresh thread")
    void shouldLeaveNoRefreshThreadWhenConstructionFails() {
        Set<Thread> before = refreshThreads();
        try (StallingKeyServer keyServer = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks())) {
            IssuerConfig loadingOverHttp = IssuerConfig.builder()
                    .issuerIdentifier("https://http-issuer.example.com")
                    .expectedAudience("api")
                    .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                            .allowLoopbackEgress(true)
                            .allowInsecureHttp(true)
                            .jwksUrl(keyServer.url("/jwks"))
                            .issuerIdentifier("https://http-issuer.example.com")
                            .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                            .refreshIntervalSeconds(1)
                            .build())
                    .build();
            IssuerConfig withUnknownAlgorithm = IssuerConfig.builder()
                    .issuerIdentifier("https://broken-issuer.example.com")
                    .expectedAudience("api")
                    .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                    .algorithmPreferences(new SignatureAlgorithmPreferences(List.of("XX999")))
                    .build();
            var builder = TokenValidator.builder()
                    .issuerConfig(loadingOverHttp)
                    .issuerConfig(withUnknownAlgorithm);

            assertThrows(IllegalArgumentException.class, builder::build);

            // A loader that was started would ask the key server and then schedule its refresh
            await("no key loading was started").during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(10))
                    .until(() -> keyServer.requests() == 0 && before.containsAll(refreshThreads()));
        }
    }

    @Test
    @DisplayName("Two enabled issuers with one identifier are refused by name, before any loader is started")
    void shouldRefuseADuplicateIssuerIdentifier() {
        CountingLoader first = new CountingLoader();
        CountingLoader second = new CountingLoader();
        var builder = TokenValidator.builder()
                .issuerConfig(config("https://twice.example.com", first))
                .issuerConfig(config("https://twice.example.com", second));

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertEquals("Two enabled issuer configurations carry the issuer identifier 'https://twice.example.com'. "
                + "Each enabled issuer needs an identifier of its own; remove or disable one of them.",
                refused.getMessage());
        assertEquals(0, first.initialisations.get() + second.initialisations.get(), "no loader was started");
        assertEquals(0, first.closes.get() + second.closes.get(),
                "a loader that was not started is not closed: its configuration can be used for another validator");
    }

    @Test
    @DisplayName("A duplicate identifier of issuers with DPoP is refused without leaving the replay store's thread")
    void shouldLeaveNoEvictionThreadWhenADuplicateIsRefused() {
        Set<Thread> before = threadsNamed("dpop-replay-eviction");
        DpopConfig dpop = DpopConfig.builder().build();
        var builder = TokenValidator.builder()
                .issuerConfig(dpopConfig("https://twice.example.com", dpop))
                .issuerConfig(dpopConfig("https://twice.example.com", dpop));

        assertThrows(IllegalArgumentException.class, builder::build);

        assertEquals(before, threadsNamed("dpop-replay-eviction"), "the check runs before the replay store is created");
    }

    @Test
    @DisplayName("When key loading fails to start, the loaders that were started are closed and the failure passes unchanged")
    void shouldCloseTheLoadersWhenKeyLoadingFailsToStart() {
        CountingLoader started = new CountingLoader();
        CountingLoader failing = new CountingLoader(true);
        var builder = TokenValidator.builder()
                .issuerConfig(config("https://started.example.com", started))
                .issuerConfig(config("https://failing.example.com", failing));

        var failure = assertThrows(IllegalStateException.class, builder::build);

        assertEquals("this loader cannot be started", failure.getMessage());
        assertEquals(1, failing.initialisations.get(), "key loading had begun");
        assertEquals(1, started.closes.get(), "the loader of the other issuer is closed");
        assertEquals(1, failing.closes.get());
    }

    @Test
    @DisplayName("A release that fails too does not replace the failure of the construction")
    void shouldKeepTheConstructionFailureWhenTheReleaseFails() {
        CountingLoader unclosable = new CountingLoader(false, true);
        var builder = TokenValidator.builder()
                .issuerConfig(config("https://unclosable.example.com", unclosable))
                .issuerConfig(config("https://failing.example.com", new CountingLoader(true)));

        var failure = assertThrows(IllegalStateException.class, builder::build);

        assertEquals("this loader cannot be started", failure.getMessage());
        assertEquals(1, unclosable.closes.get(), "the release ran");
        assertEquals(1, failure.getSuppressed().length);
        assertInstanceOf(AssertionError.class, failure.getSuppressed()[0]);
        assertEquals("this loader cannot be closed", failure.getSuppressed()[0].getMessage());
    }

    @Test
    @DisplayName("A disabled issuer may repeat the identifier of an enabled one")
    void shouldAcceptADisabledIssuerWithTheSameIdentifier() {
        CountingLoader enabled = new CountingLoader();
        IssuerConfig disabled = IssuerConfig.builder()
                .enabled(false)
                .issuerIdentifier("https://twice.example.com")
                .build();

        try (TokenValidator validator = TokenValidator.builder()
                     .issuerConfig(config("https://twice.example.com", enabled))
                     .issuerConfig(disabled)
                     .build()) {
            assertEquals(1, validator.getIssuerStatuses().size());
            assertEquals(1, enabled.initialisations.get(), "positive control: the enabled loader was started");
        }
    }

    private static IssuerConfig dpopConfig(String issuer, DpopConfig dpop) {
        return IssuerConfig.builder()
                .issuerIdentifier(issuer)
                .expectedAudience("api")
                .jwksLoader(new CountingLoader())
                .dpopConfig(dpop)
                .build();
    }

    private static IssuerConfig config(String issuer, JwksLoader loader) {
        return IssuerConfig.builder()
                .issuerIdentifier(issuer)
                .expectedAudience("api")
                .jwksLoader(loader)
                .build();
    }
}
