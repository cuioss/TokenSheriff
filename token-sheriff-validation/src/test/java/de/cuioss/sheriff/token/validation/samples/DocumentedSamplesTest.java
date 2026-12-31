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
package de.cuioss.sheriff.token.validation.samples;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.ClaimControlParameter;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.awaitility.Awaitility;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the samples of the user documents that need no network: a sample that compiles can still be
 * refused by {@code build()}, as the samples without an audience were.
 */
@EnableTestLogger
@DisplayName("The samples of the user documents run")
class DocumentedSamplesTest {

    private static final String JWKS = InMemoryJWKSFactory.createDefaultJwks();

    private static TestTokenHolder tokenFor(String issuer, String audience) {
        return new TestTokenHolder(TokenType.ACCESS_TOKEN, ClaimControlParameter.defaultForTokenType(TokenType.ACCESS_TOKEN))
                .withClaim("iss", ClaimValue.forPlainString(issuer))
                .withAudience(List.of(audience));
    }

    @Test
    @DisplayName("The basic sample accepts a token of its issuer and audience and refuses another text")
    void shouldRunTheBasicSample() {
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        DocumentedSamples accepted = new DocumentedSamples();
        DocumentedSamples refused = new DocumentedSamples();

        accepted.basic(JWKS, token.getRawToken());
        refused.basic(JWKS, "no token");

        assertEquals(List.of(token.getSubject(), token.asAccessTokenContent().getRoles()), accepted.used());
        assertEquals(1, refused.used().size());
        assertInstanceOf(SecurityEventCounter.EventType.class, refused.used().getFirst());
    }

    @Test
    @DisplayName("The cache sample and the sample of custom mappers validate a token")
    void shouldRunTheValidatingSamples() {
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        DocumentedSamples samples = new DocumentedSamples();
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://example.com").expectedAudience("my-api").jwksContent(JWKS).build();

        samples.cache(issuerConfig, token.getRawToken());
        samples.customMappers(JWKS, token.getRawToken(), new CustomRoleMapper(), new CustomRoleMapper());

        assertEquals(4, samples.used().size());
        assertInstanceOf(AccessTokenContent.class, samples.used().getFirst());
    }

    @Test
    @DisplayName("The accessor sample reads a token")
    void shouldReadTheAccessors() {
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        DocumentedSamples samples = new DocumentedSamples();

        samples.tokenAccessors(token.asAccessTokenContent());

        assertEquals(14, samples.used().size());
        assertEquals("https://example.com", samples.used().getFirst());
    }

    @Test
    @DisplayName("Every sample that only builds a configuration is accepted by build()")
    void shouldBuildTheConfigurations() {
        DocumentedSamples samples = new DocumentedSamples();

        assertAll(
                () -> assertEquals("https://issuer.com", samples.claimMapper(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://issuer.com", samples.splitterMappers(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://example.com", samples.lambdaMapper(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://issuer.com", samples.classMapper(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://accounts.google.com", samples.discovery().getIssuerIdentifier()));
    }

    @Test
    @DisplayName("The samples that build a validator are accepted, with a rule and with parser limits")
    void shouldBuildTheValidators() {
        DocumentedSamples samples = new DocumentedSamples();

        try (TokenValidator withRule = samples.validationRule(samples.claimMapper(JWKS));
             TokenValidator withLimits = samples.parserLimits(samples.lambdaMapper(JWKS))) {
            assertNotNull(withRule);
            assertNotNull(withLimits);
        }
    }

    @Test
    @DisplayName("The reload sample builds a validator from new configurations and closes the previous one later")
    void shouldReloadAndCloseThePreviousValidator() {
        AtomicInteger builds = new AtomicInteger();
        List<Runnable> scheduled = new ArrayList<>();
        ScheduledExecutorService scheduler = recordingScheduler(scheduled);
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        try (DynamicTokenValidator dynamic = new DynamicTokenValidator(() -> {
                 builds.incrementAndGet();
                 return exampleIssuers();
             }, scheduler)) {
            Optional<String> before = dynamic.validate(token.getRawToken()).getSubject();

            dynamic.reloadIssuers();

            assertEquals(2, builds.get(), "each validator gets configurations of its own");
            assertEquals(1, scheduled.size(), "the close of the previous validator is scheduled");
            scheduled.getFirst().run();
            assertEquals(before, dynamic.validate(token.getRawToken()).getSubject(),
                    "closing the previous validator leaves the current one in use");
        } finally {
            scheduler.shutdownNow();
        }
    }

    @Test
    @DisplayName("close() of the reload sample waits for a running reload, and no reload follows it")
    void shouldCloseAfterARunningReload() throws Exception {
        AtomicInteger builds = new AtomicInteger();
        CountDownLatch reloading = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        List<Runnable> retired = new ArrayList<>();
        ScheduledExecutorService scheduler = recordingScheduler(retired);
        DynamicTokenValidator dynamic = new DynamicTokenValidator(() -> {
            if (builds.incrementAndGet() == 2) {
                reloading.countDown();
                awaitUninterruptibly(release);
            }
            return exampleIssuers();
        }, scheduler);
        Thread reload = new Thread(dynamic::reloadIssuers);
        Thread close = new Thread(dynamic::close);
        try {
            reload.start();
            assertTrue(reloading.await(10, TimeUnit.SECONDS), "the reload reached the source");

            close.start();
            Awaitility.await().atMost(Duration.ofSeconds(10))
                    .until(() -> close.getState() == Thread.State.BLOCKED || close.getState() == Thread.State.TERMINATED);

            assertEquals(Thread.State.BLOCKED, close.getState(), "close() waits for the reload");
            release.countDown();
            reload.join(10_000);
            close.join(10_000);
            assertThrows(IllegalStateException.class, dynamic::reloadIssuers);
            assertEquals(2, builds.get(), "a closed sample asks its source no more");
        } finally {
            release.countDown();
            reload.join(10_000);
            close.join(10_000);
            // The close of the validator the reload replaced, without the grace time
            retired.forEach(Runnable::run);
            scheduler.shutdownNow();
        }
    }

    @Test
    @DisplayName("The reload sample keeps a validator whose close the scheduler refuses, and closes it with its own")
    void shouldCloseTheValidatorTheSchedulerRefused() {
        List<AtomicInteger> closes = new ArrayList<>();
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        scheduler.shutdown(); // refuses every task from now on
        try (DynamicTokenValidator dynamic = new DynamicTokenValidator(() -> {
                 closes.add(new AtomicInteger());
                 return List.of(IssuerConfig.builder()
                         .issuerIdentifier("https://example.com").expectedAudience("my-api")
                         .jwksLoader(new CountingLoader(closes.getLast())).build());
             }, scheduler)) {
            dynamic.reloadIssuers();

            assertEquals(List.of(0, 0), closes.stream().map(AtomicInteger::get).toList(),
                    "a call may still run on the previous validator");
        }

        assertEquals(List.of(1, 1), closes.stream().map(AtomicInteger::get).toList(),
                "close() closes the previous validator and the current one, each once");
    }

    /** A loader without keys that counts its closes. */
    private static final class CountingLoader implements JwksLoader, AutoCloseable {
        private final AtomicInteger closes;

        private CountingLoader(AtomicInteger closes) {
            this.closes = closes;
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
            return Optional.of("https://example.com");
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return LoaderStatus.OK;
        }

        @Override
        public CompletableFuture<LoaderStatus> initJWKSLoader(SecurityEventCounter securityEventCounter) {
            return CompletableFuture.completedFuture(LoaderStatus.OK);
        }

        @Override
        public void close() {
            closes.incrementAndGet();
        }
    }

    private static List<IssuerConfig> exampleIssuers() {
        return List.of(IssuerConfig.builder()
                .issuerIdentifier("https://example.com").expectedAudience("my-api").jwksContent(JWKS).build());
    }

    private static void awaitUninterruptibly(CountDownLatch latch) {
        Awaitility.await().atMost(Duration.ofSeconds(20)).until(() -> latch.getCount() == 0);
    }

    /** A scheduler that also keeps what it was given, so a test can run it without the grace time. */
    private static ScheduledExecutorService recordingScheduler(List<Runnable> scheduled) {
        return new ScheduledThreadPoolExecutor(1) {
            @Override
            public ScheduledFuture<?> schedule(Runnable command, long delay, TimeUnit unit) {
                scheduled.add(command);
                return super.schedule(command, delay, unit);
            }
        };
    }
}
