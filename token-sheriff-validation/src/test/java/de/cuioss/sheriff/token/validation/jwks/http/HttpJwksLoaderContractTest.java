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
import de.cuioss.sheriff.token.commons.transport.HttpWellKnownResolver;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.commons.transport.WellKnownConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.dispatcher.StallingKeyServer;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.logging.LogRecord;
import java.util.stream.Collectors;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What a key loader does with a configuration it shares, with an answer that carries no document, and
 * with a second or an invalid call of {@code initJWKSLoader}.
 */
@EnableTestLogger
@DisplayName("HttpJwksLoader: shared configuration, empty answers and the initialisation contract")
class HttpJwksLoaderContractTest {

    private static final Duration WAIT = Duration.ofSeconds(20);
    private static final String NO_DOCUMENT = "the key server answered without a key set";
    private static final String REFRESH_THREAD_PREFIX = "jwks-refresh-";

    private static HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder config(StallingKeyServer server) {
        return HttpJwksLoaderConfig.builder()
                .allowLoopbackEgress(true)
                .allowInsecureHttp(true)
                .jwksUrl(server.url("/jwks"))
                .issuerIdentifier("test-issuer")
                .connectTimeoutSeconds(2)
                .readTimeoutSeconds(2)
                .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                .refreshIntervalSeconds(1);
    }

    private static Set<Thread> refreshThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> thread.getName().startsWith(REFRESH_THREAD_PREFIX))
                .filter(Thread::isAlive)
                .collect(Collectors.toSet());
    }

    private static List<String> messages(TestLogLevel level, String identifier) {
        return TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(level, identifier).stream()
                .map(LogRecord::getMessage)
                .toList();
    }

    @Test
    @DisplayName("Closing one loader of a shared configuration leaves the other refreshing, closing both leaves no thread")
    void shouldKeepRefreshingWhenALoaderOfTheSameConfigurationIsClosed() throws Exception {
        Set<Thread> before = refreshThreads();
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks())) {
            HttpJwksLoaderConfig shared = config(server).build();
            HttpJwksLoader first = new HttpJwksLoader(shared);
            try (HttpJwksLoader second = new HttpJwksLoader(shared.withIssuerIdentifier("second-issuer"))) {
                assertEquals(LoaderStatus.OK,
                        first.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(), TimeUnit.SECONDS));
                assertEquals(LoaderStatus.OK,
                        second.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(), TimeUnit.SECONDS));

                first.close();
                // The thread of the closed loader has ended, so that loader sends no further request:
                // every request counted from here on is one of the second loader
                await("the refresh thread of the closed loader has ended").atMost(WAIT).until(() -> {
                    Set<Thread> added = refreshThreads();
                    added.removeAll(before);
                    return added.size() == 1;
                });
                int afterClose = server.requests();

                await("the second loader still refreshes").atMost(WAIT)
                        .until(() -> server.requests() >= afterClose + 2);
                assertEquals(LoaderStatus.OK, second.getLoaderStatus());
            }
        }
        await("no refresh thread is left").atMost(WAIT).until(() -> before.containsAll(refreshThreads()));
    }

    @Test
    @DisplayName("A caller's executor is used by the loader and never shut down by it")
    void shouldNotShutDownTheExecutorOfTheCaller() throws Exception {
        var executor = Executors.newSingleThreadScheduledExecutor();
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks())) {
            HttpJwksLoader loader = new HttpJwksLoader(config(server).scheduledExecutorService(executor).build());
            assertEquals(LoaderStatus.OK,
                    loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(), TimeUnit.SECONDS));
            await("the refresh runs on the caller's executor").atMost(WAIT).until(() -> server.requests() >= 2);

            loader.close();

            assertFalse(executor.isShutdown(), "the executor belongs to the caller");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    @DisplayName("A 204 at the first load is a failed load with a record")
    void shouldReportAnInitialAnswerWithoutContent() throws Exception {
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
             HttpJwksLoader loader = new HttpJwksLoader(config(server).build())) {
            server.answerNoContent();

            LoaderStatus status = loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(),
                    TimeUnit.SECONDS);

            assertEquals(LoaderStatus.UNDEFINED, status);
            List<String> failures = messages(TestLogLevel.ERROR,
                    JWTValidationLogMessages.ERROR.JWKS_LOAD_FAILED.resolveIdentifierString());
            assertFalse(failures.isEmpty(), "an answer without content leaves a record");
            assertTrue(failures.getFirst().contains(NO_DOCUMENT), failures::toString);
        }
    }

    @Test
    @DisplayName("A 204 in the refresh cycle is a failed refresh with a record")
    void shouldReportARefreshAnswerWithoutContent() throws Exception {
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
             HttpJwksLoader loader = new HttpJwksLoader(config(server).build())) {
            assertEquals(LoaderStatus.OK,
                    loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(), TimeUnit.SECONDS));
            server.answerNoContent();
            int before = server.requests();

            await("two further cycles have asked").atMost(WAIT).until(() -> server.requests() >= before + 2);

            await("the refresh without content is reported").atMost(WAIT).until(() -> messages(TestLogLevel.WARN,
                    JWTValidationLogMessages.WARN.BACKGROUND_REFRESH_FAILED.resolveIdentifierString()).stream()
                    .anyMatch(message -> message.contains(NO_DOCUMENT)));
        }
    }

    @Test
    @DisplayName("A 204 from the discovery endpoint is UNAVAILABLE and asked again")
    void shouldNotCacheADiscoveryAnswerWithoutContent() {
        try (StallingKeyServer server = new StallingKeyServer("{}")) {
            server.answerNoContent();
            HttpWellKnownResolver resolver = WellKnownConfig.builder()
                    .allowLoopbackEgress(true)
                    .allowInsecureHttp(true)
                    .wellKnownUrl(server.url("/.well-known/openid-configuration"))
                    .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                    .build()
                    .createResolver(new SecurityEventCounter());

            assertEquals(Optional.empty(), resolver.getJwksUri());
            assertEquals(1, server.requests(), "positive control: the endpoint was asked");
            assertEquals(Optional.of(HttpWellKnownResolver.FailureReason.UNAVAILABLE), resolver.getFailureReason());
            assertEquals(LoaderStatus.ERROR, resolver.getLoaderStatus());

            assertEquals(Optional.empty(), resolver.getJwksUri());
            assertEquals(2, server.requests(), "an answer without a document is not cached");
        }
    }

    @Test
    @DisplayName("A second initJWKSLoader call keeps the counter of the first")
    void shouldKeepTheCounterOfTheWinningInitialisation() throws Exception {
        String discovery = "{\"issuer\":\"https://other.example\",\"jwks_uri\":\"https://other.example/jwks\"}";
        try (StallingKeyServer server = new StallingKeyServer(discovery)) {
            server.answerUnavailable();
            SecurityEventCounter first = new SecurityEventCounter();
            SecurityEventCounter second = new SecurityEventCounter();
            try (HttpJwksLoader loader = new HttpJwksLoader(HttpJwksLoaderConfig.builder()
                         .allowLoopbackEgress(true)
                         .allowInsecureHttp(true)
                         .wellKnownUrl(server.url("/.well-known/openid-configuration"))
                         .issuerIdentifier("https://expected.example")
                         .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                         .refreshIntervalSeconds(1)
                         .build())) {
                var winning = loader.initJWKSLoader(first);
                assertEquals(LoaderStatus.UNDEFINED, winning.get(WAIT.toSeconds(), TimeUnit.SECONDS));

                assertSame(winning, loader.initJWKSLoader(second), "the second call is ignored");
                server.serveDocument();

                await("the issuer mismatch of the later discovery is counted").atMost(WAIT)
                        .until(() -> first.getCount(SecurityEventCounter.EventType.ISSUER_MISMATCH)
                                + second.getCount(SecurityEventCounter.EventType.ISSUER_MISMATCH) > 0);
                assertEquals(1, first.getCount(SecurityEventCounter.EventType.ISSUER_MISMATCH));
                assertEquals(0, second.getCount(SecurityEventCounter.EventType.ISSUER_MISMATCH));
            }
        }
    }

    @Test
    @DisplayName("initJWKSLoader refuses null")
    void shouldRefuseANullCounter() {
        try (StallingKeyServer server = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
             HttpJwksLoader loader = new HttpJwksLoader(config(server).build())) {
            assertThrows(NullPointerException.class, () -> loader.initJWKSLoader(null));
            assertEquals(0, server.requests(), "nothing was started");
            assertEquals(LoaderStatus.UNDEFINED, loader.getLoaderStatus());
        }
    }

    @Test
    @DisplayName("A redirect of the JWKS endpoint to another origin is not followed")
    void shouldNotFollowAJwksRedirectToAnotherOrigin() throws Exception {
        try (StallingKeyServer configured = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
             StallingKeyServer other = new StallingKeyServer(InMemoryJWKSFactory.createDefaultJwks());
             HttpJwksLoader loader = new HttpJwksLoader(config(configured).build())) {
            configured.answerRedirectTo(other.url("/jwks"));

            LoaderStatus status = loader.initJWKSLoader(new SecurityEventCounter()).get(WAIT.toSeconds(),
                    TimeUnit.SECONDS);

            assertTrue(configured.requests() >= 1, "positive control: the configured endpoint was asked");
            assertEquals(0, other.requests(), "the other origin gets no request");
            assertEquals(LoaderStatus.UNDEFINED, status);
            assertTrue(loader.getKeyIds().isEmpty(), "no key of the other origin is installed");
        }
    }

    @Test
    @DisplayName("A redirect of the discovery endpoint to another origin is not followed")
    void shouldNotFollowADiscoveryRedirectToAnotherOrigin() {
        String discovery = "{\"issuer\":\"https://other.example\",\"jwks_uri\":\"https://other.example/jwks\"}";
        try (StallingKeyServer configured = new StallingKeyServer(discovery);
             StallingKeyServer other = new StallingKeyServer(discovery)) {
            configured.answerRedirectTo(other.url("/.well-known/openid-configuration"));
            HttpWellKnownResolver resolver = WellKnownConfig.builder()
                    .allowLoopbackEgress(true)
                    .allowInsecureHttp(true)
                    .wellKnownUrl(configured.url("/.well-known/openid-configuration"))
                    .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                    .build()
                    .createResolver(new SecurityEventCounter());

            assertEquals(Optional.empty(), resolver.getJwksUri());

            assertTrue(configured.requests() >= 1, "positive control: the configured endpoint was asked");
            assertEquals(0, other.requests(), "the other origin gets no request");
            assertEquals(LoaderStatus.ERROR, resolver.getLoaderStatus());
        }
    }
}
