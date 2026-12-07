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

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.easymock.EasyMock.createNiceMock;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins the order in which {@link JwksEndpointHealthCheck} reads an issuer's load history and loader status.
 * <p>
 * A loader publishes {@link LoaderStatus#OK} before it records the load that reached it (the ordering contract
 * of {@link de.cuioss.sheriff.token.validation.jwks.JwksLoadState}). The check reads the history first and the
 * status second, so a probe racing the first load never pairs a recorded load with the status that preceded
 * it and never reports {@code DEGRADED} for an issuer still loading. Reading the status first would break
 * that; these tests turn red if the read order is reversed on either the configured or the external path.
 */
@EnableTestLogger
@DisplayName("JwksEndpointHealthCheck reads the load history before the loader status")
class JwksEndpointHealthCheckLoadOrderTest {

    private static final String EVER_LOADED = "everLoaded";
    private static final String STATUS = "status";

    @Test
    @DisplayName("A configured issuer's load history is read before its loader status")
    void configuredIssuerReadsHistoryBeforeStatus() {
        ReadRecordingJwksLoader loader = new ReadRecordingJwksLoader();
        IssuerConfig issuer = IssuerConfig.builder()
                .issuerIdentifier("configured-issuer")
                .jwksLoader(loader)
                .audienceValidationDisabled(true)
                .build();

        HealthCheckResponse response = new JwksEndpointHealthCheck(
                new ObservedValidatorResolver(ObservedValidatorResolver.Outcome.PROPERTY_CONFIGURED,
                        createNiceMock(TokenValidator.class), List.of(issuer), null), 30).call();

        assertAll("configured issuer read order",
                () -> assertEquals("LOADED", response.getData().orElseThrow().get("issuer.0.loadState")),
                () -> assertHistoryReadBeforeStatus(loader.reads()));
    }

    @Test
    @DisplayName("An opted-in external validator's issuer load history is read before its loader status")
    void externalIssuerReadsHistoryBeforeStatus() {
        ReadRecordingJwksLoader loader = new ReadRecordingJwksLoader();
        try (TokenValidator external = TokenValidator.builder()
                     .issuerConfig(IssuerConfig.builder()
                             .issuerIdentifier("external-issuer")
                             .jwksLoader(loader)
                             .audienceValidationDisabled(true)
                             .build())
                     .build()) {
            loader.reads().clear();

            HealthCheckResponse response = new JwksEndpointHealthCheck(
                    new ObservedValidatorResolver(ObservedValidatorResolver.Outcome.EXTERNAL_VALIDATOR,
                            external, List.of(), null, true), 30).call();

            assertAll("external issuer read order",
                    () -> assertEquals("LOADED", response.getData().orElseThrow().get("issuer.0.loadState")),
                    () -> assertHistoryReadBeforeStatus(loader.reads()));
        }
    }

    private static void assertHistoryReadBeforeStatus(List<String> reads) {
        assertEquals(List.of(EVER_LOADED, STATUS), reads,
                "the load history is read once, then the status the load state is derived from");
    }

    /**
     * An OK loader with a load history that records every read of its history and status, in order.
     */
    private static final class ReadRecordingJwksLoader implements JwksLoader {

        private final List<String> reads = new CopyOnWriteArrayList<>();

        List<String> reads() {
            return reads;
        }

        @Override
        public boolean isEverLoaded() {
            reads.add(EVER_LOADED);
            return true;
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            reads.add(STATUS);
            return LoaderStatus.OK;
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
            return CompletableFuture.completedFuture(LoaderStatus.OK);
        }
    }
}
