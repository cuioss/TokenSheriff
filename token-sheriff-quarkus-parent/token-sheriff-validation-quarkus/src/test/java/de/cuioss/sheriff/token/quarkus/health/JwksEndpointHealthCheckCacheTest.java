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
package de.cuioss.sheriff.token.quarkus.health;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.quarkus.observability.ObservedValidatorResolver;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import lombok.NonNull;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.awaitility.Awaitility.await;
import static org.easymock.EasyMock.createNiceMock;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tests the response cache of {@link JwksEndpointHealthCheck} with a loader whose status changes: the
 * answer stays the cached one within the cache time and follows the loader after it.
 */
@EnableTestLogger
@DisplayName("JwksEndpointHealthCheck caches its answer for the configured time")
class JwksEndpointHealthCheckCacheTest {

    @Test
    @DisplayName("Within the cache time the first answer is returned and the loader is not read again")
    void answersFromCacheWithinCacheTime() {
        ChangingStatusJwksLoader loader = new ChangingStatusJwksLoader(LoaderStatus.OK);
        JwksEndpointHealthCheck check = checkOver(loader, 300);

        HealthCheckResponse first = check.call();
        int readsOfFirstCall = loader.statusReads();
        loader.changeTo(LoaderStatus.ERROR);
        HealthCheckResponse second = check.call();

        assertAll("cached answer",
                () -> assertEquals(HealthCheckResponse.Status.UP, first.getStatus(), "the loader was OK"),
                () -> assertEquals(HealthCheckResponse.Status.UP, second.getStatus(),
                        "the changed status must not show within the cache time"),
                () -> assertEquals(1, readsOfFirstCall, "the first call reads the loader status once"),
                () -> assertEquals(readsOfFirstCall, loader.statusReads(),
                        "the second call must not read the loader"));
    }

    @Test
    @DisplayName("After the cache time the answer follows the loader")
    void readsLoaderAgainAfterCacheTime() {
        ChangingStatusJwksLoader loader = new ChangingStatusJwksLoader(LoaderStatus.OK);
        JwksEndpointHealthCheck check = checkOver(loader, 1);

        HealthCheckResponse first = check.call();
        loader.changeTo(LoaderStatus.ERROR);

        assertEquals(HealthCheckResponse.Status.UP, first.getStatus(), "the loader was OK");
        // The cache time is one second, the smallest the check takes. A cache that never expires keeps
        // answering UP and fails here.
        await("the cached UP answer to expire")
                .atMost(Duration.ofSeconds(15))
                .pollInterval(Duration.ofMillis(100))
                .until(() -> check.call().getStatus() == HealthCheckResponse.Status.DOWN);
    }

    private static JwksEndpointHealthCheck checkOver(JwksLoader loader, int cacheSeconds) {
        IssuerConfig issuer = IssuerConfig.builder()
                .issuerIdentifier("cache-test-issuer")
                .jwksLoader(loader)
                .audienceValidationDisabled(true)
                .build();
        return new JwksEndpointHealthCheck(
                new ObservedValidatorResolver(ObservedValidatorResolver.Outcome.PROPERTY_CONFIGURED,
                        createNiceMock(TokenValidator.class), List.of(issuer), null), cacheSeconds);
    }

    /**
     * In-memory JwksLoader whose status a test changes, and which counts how often the status is read.
     */
    private static final class ChangingStatusJwksLoader implements JwksLoader {

        private final AtomicReference<LoaderStatus> status;
        private final AtomicInteger statusReads = new AtomicInteger();

        ChangingStatusJwksLoader(LoaderStatus initial) {
            status = new AtomicReference<>(initial);
        }

        void changeTo(LoaderStatus next) {
            status.set(next);
        }

        int statusReads() {
            return statusReads.get();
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
        public CompletableFuture<LoaderStatus> initJWKSLoader(@NonNull SecurityEventCounter securityEventCounter) {
            return CompletableFuture.completedFuture(status.get());
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            statusReads.incrementAndGet();
            return status.get();
        }
    }
}
