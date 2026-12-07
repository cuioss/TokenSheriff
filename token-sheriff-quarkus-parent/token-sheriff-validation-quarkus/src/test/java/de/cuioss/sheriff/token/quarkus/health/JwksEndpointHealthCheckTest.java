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
import de.cuioss.sheriff.token.quarkus.config.JwtTestProfile;
import de.cuioss.sheriff.token.quarkus.observability.ObservedValidatorResolver;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.key.KeyInfo;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import lombok.NonNull;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.awaitility.Awaitility.await;
import static org.easymock.EasyMock.createNiceMock;
import static org.easymock.EasyMock.expect;
import static org.easymock.EasyMock.replay;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests {@link JwksEndpointHealthCheck} over configured issuers: the injected readiness check of the booted
 * application, and checks built over property-configured issuer configurations.
 * <p>
 * The outcomes without configured issuers (an external validator, nothing configured) are tested in
 * {@code JwksEndpointHealthCheckExternalValidatorTest}, and the loader-check failures in
 * {@code JwksEndpointHealthCheckIssuerStatusFailureTest}.
 */
@QuarkusTest
@Tag("quarkus-boot")
@TestProfile(JwtTestProfile.class)
@EnableTestLogger
class JwksEndpointHealthCheckTest {

    @Inject
    @Readiness
    JwksEndpointHealthCheck healthCheck;

    @Test
    @DisplayName("Health check should return UP status with valid configuration")
    void healthCheckShouldReturnUpStatus() {
        HealthCheckResponse response = healthCheck.call();
        assertNotNull(response, "HealthCheckResponse should not be null");
        assertEquals(HealthCheckResponse.Status.UP, response.getStatus(),
                "Health check status should be UP with valid configuration");
    }

    @Test
    @DisplayName("Health check should have correct name")
    void healthCheckName() {
        HealthCheckResponse response = healthCheck.call();
        assertEquals("jwks-endpoints", response.getName(),
                "Health check should have correct name");
    }

    @Test
    @DisplayName("Health check should include correct data for UP status")
    void healthCheckDataForUpStatus() {
        HealthCheckResponse response = healthCheck.call();

        // Verify response has data
        assertTrue(response.getData().isPresent(),
                "Health check data should be present for UP status");

        Map<String, Object> data = response.getData().get();

        // UP status should have endpoint count and issuer data
        assertTrue(data.containsKey("checkedEndpoints"),
                "Health check data should contain checkedEndpoints count when UP");

        Object endpointCountValue = data.get("checkedEndpoints");
        assertNotNull(endpointCountValue, "checkedEndpoints should not be null");

        assertInstanceOf(Number.class, endpointCountValue,
                "checkedEndpoints should be a Number, but was: " + endpointCountValue.getClass().getSimpleName());

        int endpointCount = ((Number) endpointCountValue).intValue();
        assertTrue(endpointCount > 0,
                "checkedEndpoints should be greater than 0 when UP, but was: " + endpointCount);

        // Check for issuer-specific data
        boolean hasIssuerData = data.keySet().stream()
                .anyMatch(key -> key.startsWith("issuer."));
        assertTrue(hasIssuerData, "Should contain issuer-specific data when UP");
    }

    @Test
    @DisplayName("Health check should contain issuer endpoint details")
    void issuerEndpointDetails() {
        HealthCheckResponse response = healthCheck.call();

        // With valid configuration, we expect UP status and data to be present
        assertEquals(HealthCheckResponse.Status.UP, response.getStatus(),
                "Health check status should be UP with valid configuration");
        assertTrue(response.getData().isPresent(),
                "Health check data should be present with valid configuration");

        Map<String, Object> data = response.getData().get();

        // Look for issuer-specific data patterns
        data.entrySet().stream()
                .filter(entry -> entry.getKey().startsWith("issuer.") && entry.getKey().endsWith(".url"))
                .forEach(entry -> {
                    String issuerPrefix = entry.getKey().substring(0, entry.getKey().lastIndexOf(".url"));

                    // Check that each issuer has required fields
                    assertTrue(data.containsKey(issuerPrefix + ".url"),
                            "Should contain URL for " + issuerPrefix);
                    assertTrue(data.containsKey(issuerPrefix + ".jwksType"),
                            "Should contain jwksType for " + issuerPrefix);
                    assertTrue(data.containsKey(issuerPrefix + ".status"),
                            "Should contain status for " + issuerPrefix);

                    // Verify status values
                    Object statusValue = data.get(issuerPrefix + ".status");
                    assertTrue("UP".equals(statusValue) || "DOWN".equals(statusValue),
                            "Issuer status should be UP or DOWN");
                });
    }

    @Test
    @DisplayName("Health check should handle concurrent calls properly")
    void concurrentHealthCheckCalls() {
        // Make multiple concurrent calls to test thread safety and caching
        HealthCheckResponse response1 = healthCheck.call();
        HealthCheckResponse response2 = healthCheck.call();
        HealthCheckResponse response3 = healthCheck.call();

        assertNotNull(response1, "First response should not be null");
        assertNotNull(response2, "Second response should not be null");
        assertNotNull(response3, "Third response should not be null");

        // All responses should have the same status (due to caching)
        assertEquals(response1.getStatus(), response2.getStatus(),
                "Concurrent calls should return same status");
        assertEquals(response1.getStatus(), response3.getStatus(),
                "Concurrent calls should return same status");
    }

    @Test
    @DisplayName("Health check should handle error in JwksLoader")
    void healthCheckJwksLoaderError() {
        // Create a mock IssuerConfig with a JwksLoader that throws an exception once the
        // configuration is built: IssuerConfig.build() itself reads the loader type
        ErrorJwksLoader errorJwksLoader = new ErrorJwksLoader();
        IssuerConfig errorIssuerConfig = IssuerConfig.builder()
                .issuerIdentifier("error-issuer")
                .jwksLoader(errorJwksLoader)
                .audienceValidationDisabled(true)
                .build();
        errorJwksLoader.startFailing();

        // Create a health check with the error issuer config
        JwksEndpointHealthCheck errorHealthCheck = new JwksEndpointHealthCheck(
                observing(errorIssuerConfig), 30);

        // Call the health check
        HealthCheckResponse response = errorHealthCheck.call();

        // Verify response
        assertNotNull(response, "Response should not be null");
        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus(),
                "Health check status should be DOWN with error in JwksLoader");
        assertEquals("jwks-endpoints", response.getName(),
                "Health check should have correct name");

        assertTrue(response.getData().isPresent(), "Data should be present");
        Map<String, Object> data = response.getData().get();
        assertTrue(data.containsKey("checkedEndpoints"),
                "Should contain endpoint count");
        assertEquals(1, ((Number) data.get("checkedEndpoints")).intValue(),
                "Should have checked 1 endpoint");

        // Check for issuer-specific data
        assertTrue(data.containsKey("issuer.0.url"),
                "Should contain URL for issuer.0");
        assertEquals("error-issuer", data.get("issuer.0.url"),
                "URL should match issuer identifier");
        assertTrue(data.containsKey("issuer.0.jwksType"),
                "Should contain jwksType for issuer.0");
        assertEquals("none", data.get("issuer.0.jwksType"),
                "jwksType should be 'none'");
        assertTrue(data.containsKey("issuer.0.status"),
                "Should contain status for issuer.0");
        assertEquals("DOWN", data.get("issuer.0.status"),
                "Status should be DOWN");
        assertFalse(data.containsKey("issuer.0.loadState"),
                "a failed loader check reports no load state");
    }

    @Test
    @DisplayName("Health check should handle mixed healthy and unhealthy endpoints")
    void healthCheckMixedEndpoints() {
        // Create a healthy issuer config
        IssuerConfig healthyIssuerConfig = IssuerConfig.builder()
                .issuerIdentifier("healthy-issuer")
                .jwksLoader(new FixedStatusJwksLoader(LoaderStatus.OK))
                .audienceValidationDisabled(true)
                .build();

        // Create an unhealthy issuer config
        IssuerConfig unhealthyIssuerConfig = IssuerConfig.builder()
                .issuerIdentifier("unhealthy-issuer")
                .jwksLoader(new FixedStatusJwksLoader(LoaderStatus.ERROR))
                .audienceValidationDisabled(true)
                .build();

        // Create a health check with both issuer configs
        JwksEndpointHealthCheck mixedHealthCheck = new JwksEndpointHealthCheck(
                observing(healthyIssuerConfig, unhealthyIssuerConfig), 30);

        // Call the health check
        HealthCheckResponse response = mixedHealthCheck.call();

        // Verify response
        assertNotNull(response, "Response should not be null");
        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus(),
                "Health check status should be DOWN with mixed endpoints");
        assertEquals("jwks-endpoints", response.getName(),
                "Health check should have correct name");

        assertTrue(response.getData().isPresent(), "Data should be present");
        Map<String, Object> data = response.getData().get();
        assertTrue(data.containsKey("checkedEndpoints"),
                "Should contain endpoint count");
        assertEquals(2, ((Number) data.get("checkedEndpoints")).intValue(),
                "Should have checked 2 endpoints");

        // Check for healthy issuer data
        assertTrue(data.containsKey("issuer.0.url"),
                "Should contain URL for issuer.0");
        assertEquals("healthy-issuer", data.get("issuer.0.url"),
                "URL should match healthy issuer identifier");
        assertTrue(data.containsKey("issuer.0.jwksType"),
                "Should contain jwksType for issuer.0");
        assertEquals("memory", data.get("issuer.0.jwksType"),
                "jwksType should be 'memory'");
        assertTrue(data.containsKey("issuer.0.status"),
                "Should contain status for issuer.0");
        assertEquals("UP", data.get("issuer.0.status"),
                "Status should be UP");

        // Check for unhealthy issuer data
        assertTrue(data.containsKey("issuer.1.url"),
                "Should contain URL for issuer.1");
        assertEquals("unhealthy-issuer", data.get("issuer.1.url"),
                "URL should match unhealthy issuer identifier");
        assertTrue(data.containsKey("issuer.1.jwksType"),
                "Should contain jwksType for issuer.1");
        assertEquals("memory", data.get("issuer.1.jwksType"),
                "jwksType should be 'memory'");
        assertTrue(data.containsKey("issuer.1.status"),
                "Should contain status for issuer.1");
        assertEquals("DOWN", data.get("issuer.1.status"),
                "Status should be DOWN");
    }

    @Test
    @DisplayName("Health check should handle cache expiration")
    void healthCheckCacheExpiration() {
        // Create a health check with a very short cache timeout (1 millisecond)
        JwksEndpointHealthCheck shortCacheHealthCheck = new JwksEndpointHealthCheck(
                observing(IssuerConfig.builder()
                        .issuerIdentifier("cache-test-issuer")
                        .jwksLoader(new FixedStatusJwksLoader(LoaderStatus.OK))
                        .audienceValidationDisabled(true)
                        .build()),
                1);

        // First call should create a new response
        HealthCheckResponse response1 = shortCacheHealthCheck.call();
        assertNotNull(response1, "First response should not be null");

        // Wait for cache to expire using Awaitility
        await().atLeast(10, TimeUnit.MILLISECONDS);

        // Second call should create a new response after cache expiration
        HealthCheckResponse response2 = shortCacheHealthCheck.call();
        assertNotNull(response2, "Second response should not be null");

        // Both responses should have the same status and data structure
        assertEquals(response1.getStatus(), response2.getStatus(),
                "Both responses should have the same status");
        assertEquals(response1.getName(), response2.getName(),
                "Both responses should have the same name");
    }

    @Test
    @DisplayName("Health check should be fail-fast and non-blocking (getLoaderStatus() behavior)")
    void healthCheckShouldBeFailFastAndNonBlocking() {
        // A loader whose getLoaderStatus() returns at once, in the initial state before any loading attempt
        JwksLoader failFastLoader = new FixedStatusJwksLoader(LoaderStatus.UNDEFINED);

        // Create issuer config with fail-fast loader
        IssuerConfig failFastIssuerConfig = IssuerConfig.builder()
                .issuerIdentifier("fail-fast-issuer")
                .jwksLoader(failFastLoader)
                .audienceValidationDisabled(true)
                .build();

        // Create health check with fail-fast loader
        JwksEndpointHealthCheck failFastHealthCheck = new JwksEndpointHealthCheck(
                observing(failFastIssuerConfig), 30);

        // Measure execution time to ensure it's fail-fast
        long startTime = System.currentTimeMillis();
        HealthCheckResponse response = failFastHealthCheck.call();
        long executionTime = System.currentTimeMillis() - startTime;

        // Verify response
        assertNotNull(response, "Response should not be null");
        assertEquals("jwks-endpoints", response.getName(),
                "Health check should have correct name");

        // Verify fail-fast behavior - should complete very quickly (< 100ms)
        assertTrue(executionTime < 100,
                "Health check should be fail-fast (< 100ms), but took: " + executionTime + "ms");

        // Verify response contains data about the UNDEFINED status
        assertTrue(response.getData().isPresent(), "Data should be present");
        Map<String, Object> data = response.getData().get();

        // UNDEFINED status should be reported as DOWN in health check
        assertEquals("DOWN", data.get("issuer.0.status"),
                "UNDEFINED status should be reported as DOWN");
        assertEquals("fail-fast-issuer", data.get("issuer.0.url"),
                "URL should match issuer identifier");
        assertEquals("memory", data.get("issuer.0.jwksType"),
                "jwksType should be 'memory'");

        // Overall status should be DOWN due to UNDEFINED loader status
        assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus(),
                "Health check status should be DOWN with UNDEFINED loader status");
    }

    @Test
    @DisplayName("disclose-issuer=false omits issuer.N.url for configured issuers, the default discloses it")
    void nonDisclosingPayloadForConfiguredIssuers() {
        IssuerConfig healthy = IssuerConfig.builder()
                .issuerIdentifier("configured-secret")
                .jwksLoader(new FixedStatusJwksLoader(LoaderStatus.OK))
                .audienceValidationDisabled(true)
                .build();
        IssuerConfig unhealthy = IssuerConfig.builder()
                .issuerIdentifier("configured-failing")
                .jwksLoader(new FixedStatusJwksLoader(LoaderStatus.ERROR))
                .audienceValidationDisabled(true)
                .build();

        HealthCheckResponse nonDisclosing =
                new JwksEndpointHealthCheck(observing(healthy, unhealthy), 30, false).call();
        HealthCheckResponse disclosing =
                new JwksEndpointHealthCheck(observing(healthy, unhealthy), 30, true).call();

        Map<String, Object> nonDisclosingData = nonDisclosing.getData().orElseThrow();
        Map<String, Object> disclosingData = disclosing.getData().orElseThrow();
        assertAll("non-disclosing configured payload",
                () -> assertEquals(HealthCheckResponse.Status.DOWN, nonDisclosing.getStatus()),
                () -> assertFalse(nonDisclosingData.containsKey("issuer.0.url"),
                        "the configured issuer identifier must not be disclosed"),
                () -> assertFalse(nonDisclosingData.containsKey("issuer.1.url"),
                        "the configured issuer identifier must not be disclosed"),
                () -> assertFalse(nonDisclosingData.containsValue("configured-secret"),
                        "the configured issuer identifier must appear nowhere in the payload"),
                () -> assertFalse(nonDisclosingData.containsValue("configured-failing"),
                        "the configured issuer identifier must appear nowhere in the payload"),
                () -> assertEquals("memory", nonDisclosingData.get("issuer.0.jwksType")),
                () -> assertEquals("UP", nonDisclosingData.get("issuer.0.status")),
                () -> assertEquals("DOWN", nonDisclosingData.get("issuer.1.status")),
                () -> assertEquals(2, ((Number) nonDisclosingData.get("checkedEndpoints")).intValue()),
                () -> assertEquals("NOT_READY", nonDisclosingData.get("readiness")),
                () -> assertEquals("COMPLETE", nonDisclosingData.get("loading")),
                () -> assertEquals("configured-secret", disclosingData.get("issuer.0.url"),
                        "positive control: the default discloses the configured issuer identifier"),
                () -> assertEquals("configured-failing", disclosingData.get("issuer.1.url"),
                        "positive control: the default discloses the configured issuer identifier"));
    }

    @Test
    @DisplayName("issuer.N.loadState is LOADED for an OK loader, whatever its load history, and adds only that key")
    void loadStateLoadedForConfiguredIssuer() {
        IssuerConfig everLoaded = configuredIssuer("loaded-issuer", new LoadHistoryJwksLoader(LoaderStatus.OK, true));
        IssuerConfig noHistory = configuredIssuer("ok-without-history",
                new LoadHistoryJwksLoader(LoaderStatus.OK, false));

        HealthCheckResponse response = new JwksEndpointHealthCheck(observing(everLoaded, noHistory), 30).call();

        Map<String, Object> data = response.getData().orElseThrow();
        assertAll("configured issuers, loaded",
                () -> assertEquals(HealthCheckResponse.Status.UP, response.getStatus()),
                () -> assertEquals("LOADED", data.get("issuer.0.loadState")),
                () -> assertEquals("LOADED", data.get("issuer.1.loadState"),
                        "an OK loader is LOADED even when it reports no load history"),
                () -> assertEquals("UP", data.get("issuer.0.status")),
                () -> assertEquals("UP", data.get("issuer.1.status")),
                () -> assertEquals("READY", data.get("readiness")),
                () -> assertEquals("COMPLETE", data.get("loading")),
                () -> assertEquals(Set.of("checkedEndpoints", "readiness", "loading",
                        "issuer.0.url", "issuer.0.jwksType", "issuer.0.status", "issuer.0.loadState",
                        "issuer.1.url", "issuer.1.jwksType", "issuer.1.status", "issuer.1.loadState"),
                        data.keySet(), "loadState is the only key added to the existing payload"));
    }

    @Test
    @DisplayName("issuer.N.loadState is DEGRADED for a failing loader that loaded before, and the check stays DOWN")
    void loadStateDegradedForConfiguredIssuer() {
        IssuerConfig degraded = configuredIssuer("degraded-issuer",
                new LoadHistoryJwksLoader(LoaderStatus.ERROR, true));

        HealthCheckResponse response = new JwksEndpointHealthCheck(observing(degraded), 30).call();

        Map<String, Object> data = response.getData().orElseThrow();
        assertAll("configured issuer, degraded",
                () -> assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus()),
                () -> assertEquals("DEGRADED", data.get("issuer.0.loadState")),
                () -> assertEquals("DOWN", data.get("issuer.0.status")),
                () -> assertEquals("memory", data.get("issuer.0.jwksType")),
                () -> assertEquals("degraded-issuer", data.get("issuer.0.url")),
                () -> assertEquals("NOT_READY", data.get("readiness")),
                () -> assertEquals("COMPLETE", data.get("loading")));
    }

    @Test
    @DisplayName("issuer.N.loadState is NEVER_LOADED for a loader that never loaded, failing or still loading")
    void loadStateNeverLoadedForConfiguredIssuer() {
        IssuerConfig loading = configuredIssuer("loading-issuer",
                new LoadHistoryJwksLoader(LoaderStatus.UNDEFINED, false));
        IssuerConfig failing = configuredIssuer("failing-issuer",
                new LoadHistoryJwksLoader(LoaderStatus.ERROR, false));

        HealthCheckResponse response = new JwksEndpointHealthCheck(observing(loading, failing), 30).call();

        Map<String, Object> data = response.getData().orElseThrow();
        assertAll("configured issuers, never loaded",
                () -> assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus()),
                () -> assertEquals("NEVER_LOADED", data.get("issuer.0.loadState")),
                () -> assertEquals("NEVER_LOADED", data.get("issuer.1.loadState")),
                () -> assertEquals("DOWN", data.get("issuer.0.status")),
                () -> assertEquals("DOWN", data.get("issuer.1.status")),
                () -> assertEquals("NOT_READY", data.get("readiness")),
                () -> assertEquals("IN_PROGRESS", data.get("loading")));
    }

    @Test
    @DisplayName("An issuer without a loader reports issuer.N.loadState NEVER_LOADED")
    void loadStateNeverLoadedWithoutLoader() {
        IssuerConfig withoutLoader = createNiceMock(IssuerConfig.class);
        expect(withoutLoader.getIssuerIdentifier()).andReturn("issuer-without-loader").anyTimes();
        expect(withoutLoader.getJwksLoader()).andReturn(null).anyTimes();
        replay(withoutLoader);

        HealthCheckResponse response = new JwksEndpointHealthCheck(observing(withoutLoader), 30).call();

        Map<String, Object> data = response.getData().orElseThrow();
        assertAll("configured issuer without loader",
                () -> assertEquals(HealthCheckResponse.Status.DOWN, response.getStatus()),
                () -> assertEquals("NEVER_LOADED", data.get("issuer.0.loadState")),
                () -> assertEquals("none", data.get("issuer.0.jwksType")),
                () -> assertEquals("DOWN", data.get("issuer.0.status")),
                () -> assertEquals("IN_PROGRESS", data.get("loading")));
    }

    private static IssuerConfig configuredIssuer(String identifier, JwksLoader loader) {
        return IssuerConfig.builder()
                .issuerIdentifier(identifier)
                .jwksLoader(loader)
                .audienceValidationDisabled(true)
                .build();
    }

    /**
     * Pins a resolver to the property-configured outcome over the supplied issuer configurations.
     */
    private static ObservedValidatorResolver observing(IssuerConfig... issuerConfigs) {
        return new ObservedValidatorResolver(ObservedValidatorResolver.Outcome.PROPERTY_CONFIGURED,
                createNiceMock(TokenValidator.class), List.of(issuerConfigs), null);
    }

    // Mock JwksLoader implementations for testing

    /**
     * JwksLoader that throws an exception when getJwksType() is called after {@link #startFailing()}.
     */
    private static class ErrorJwksLoader implements JwksLoader {
        private boolean failing;

        void startFailing() {
            failing = true;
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
            if (failing) {
                throw new IllegalStateException("Simulated error in JwksLoader");
            }
            return JwksType.MEMORY;
        }

        @Override
        public Optional<String> getIssuerIdentifier() {
            return Optional.empty();
        }

        @Override
        public CompletableFuture<LoaderStatus> initJWKSLoader(@NonNull SecurityEventCounter securityEventCounter) {
            // Do nothing
            return CompletableFuture.completedFuture(LoaderStatus.ERROR);
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return LoaderStatus.ERROR;
        }

    }

    /**
     * In-memory JwksLoader reporting a fixed status: {@link LoaderStatus#OK} is healthy, {@link LoaderStatus#ERROR}
     * unhealthy, and {@link LoaderStatus#UNDEFINED} the state before any loading attempt.
     */
    private record FixedStatusJwksLoader(LoaderStatus status) implements JwksLoader {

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
            return CompletableFuture.completedFuture(status);
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return status;
        }
    }

    /**
     * In-memory JwksLoader reporting a fixed status and a fixed load history.
     */
    private record LoadHistoryJwksLoader(LoaderStatus status, boolean everLoaded) implements JwksLoader {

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
            return CompletableFuture.completedFuture(status);
        }

        @Override
        public LoaderStatus getLoaderStatus() {
            return status;
        }

        @Override
        public boolean isEverLoaded() {
            return everLoaded;
        }
    }
}
