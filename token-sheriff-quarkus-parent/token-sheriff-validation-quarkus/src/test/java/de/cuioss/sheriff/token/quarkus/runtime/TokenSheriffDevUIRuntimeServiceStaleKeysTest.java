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
package de.cuioss.sheriff.token.quarkus.runtime;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.quarkus.observability.ObservedValidatorResolver;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The health answer of {@link TokenSheriffDevUIRuntimeService} for an issuer whose keys are older than
 * its {@code max-staleness}: the loader reports {@link LoaderStatus#UNDEFINED} and keeps the keys in
 * place, so the answer must not say that the issuer has no usable keys.
 */
@DisplayName("TokenSheriffDevUIRuntimeService: health of an issuer with stale keys")
class TokenSheriffDevUIRuntimeServiceStaleKeysTest {

    private static final String ISSUER = "https://stale-keys.example.com";
    private static final Instant LAST_LOAD = Instant.parse("2026-01-02T03:04:05Z");

    @Test
    @DisplayName("Should say that the key set is not confirmed and that the loaded keys stay in place")
    void shouldNameStaleKeysAsKeptInPlace() {
        Map<String, Object> health = serviceFor(new FixedLoader(LoaderStatus.UNDEFINED, Optional.of(LAST_LOAD)))
                .getHealthInfo();

        assertAll(
                () -> assertEquals("DOWN", health.get("healthStatus")),
                () -> assertEquals("At least one issuer has no confirmed key set (PROPERTY_CONFIGURED)",
                        health.get("message")),
                () -> assertEquals(List.of("Issuer " + ISSUER
                                + ": key loader status is undefined; the keys loaded at 2026-01-02T03:04:05Z stay in place"),
                        health.get("issues")));
    }

    @Test
    @DisplayName("Should name no kept keys for a loader that failed after a load")
    void shouldNameNoKeptKeysForAFailedLoader() {
        Map<String, Object> health = serviceFor(new FixedLoader(LoaderStatus.ERROR, Optional.of(LAST_LOAD)))
                .getHealthInfo();

        assertEquals(List.of("Issuer " + ISSUER + ": key loader status is error"), health.get("issues"));
    }

    @Test
    @DisplayName("Should name no kept keys for a loader that never loaded")
    void shouldNameNoKeptKeysBeforeTheFirstLoad() {
        Map<String, Object> health = serviceFor(new FixedLoader(LoaderStatus.UNDEFINED, Optional.empty()))
                .getHealthInfo();

        assertEquals(List.of("Issuer " + ISSUER + ": key loader status is undefined"), health.get("issues"));
    }

    private static TokenSheriffDevUIRuntimeService serviceFor(JwksLoader loader) {
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksLoader(loader)
                .expectedAudience("https://api.example.com")
                .build();
        return new TokenSheriffDevUIRuntimeService(new ObservedValidatorResolver(
                ObservedValidatorResolver.Outcome.PROPERTY_CONFIGURED, null, List.of(issuerConfig),
                ParserConfig.builder().build()));
    }

    /** A loader that reports a fixed status and a fixed time of its last successful load. */
    private record FixedLoader(LoaderStatus status, Optional<Instant> lastLoad) implements JwksLoader {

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
            return Optional.of(ISSUER);
        }

        @Override
        public CompletableFuture<LoaderStatus> initJWKSLoader(SecurityEventCounter securityEventCounter) {
            return CompletableFuture.completedFuture(status);
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return status;
        }

        @Override
        public Optional<Instant> getLastSuccessfulLoad() {
            return lastLoad;
        }
    }
}
