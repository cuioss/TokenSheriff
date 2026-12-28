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
package de.cuioss.sheriff.token.client.quarkus;

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.quarkus.config.ClientConfigMapper;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.runtime.StartupEvent;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins the mapping and the startup validation of {@code sheriff.client.resources} (RFC 8707 resource
 * indicators): a valid list maps in the configured order onto the produced {@link ClientConfiguration},
 * no property leaves the list empty, and a value the engine would refuse fails
 * {@link TokenSheriffClientProducer#validateConfigurationOnStartup(StartupEvent)} with an
 * {@link IllegalStateException} naming the property and the entry index, but never the refused value
 * (ADR-0026).
 */
@EnableTestLogger
@DisplayName("TokenSheriffClientProducer resource indicator configuration")
class TokenSheriffClientResourceConfigTest {

    private static final String ISSUER = "https://issuer.example.com/realms/demo";
    private static final String CLIENT_ID = "demo-client";
    private static final String CLIENT_SECRET = "demo-secret";

    private static final String FIRST = "https://api.example.com/orders";
    private static final String SECOND = "https://api.example.com/billing";
    private static final String THIRD = "https://reports.example.com";

    private static Config configOf(Map<String, String> properties) {
        return new SmallRyeConfigBuilder().withDefaultValues(properties).build();
    }

    private static Map<String, String> clientWithResources(String resources) {
        Map<String, String> properties = new HashMap<>(Map.of(
                ClientRuntimeConfig.ISSUER, ISSUER,
                ClientRuntimeConfig.CLIENT_ID, CLIENT_ID,
                ClientRuntimeConfig.CLIENT_SECRET, CLIENT_SECRET));
        properties.put(ClientRuntimeConfig.RESOURCES, resources);
        return properties;
    }

    private static void startUp(Config config) {
        new TokenSheriffClientProducer(config).validateConfigurationOnStartup(new StartupEvent());
    }

    @Nested
    @DisplayName("Mapping")
    class Mapping {

        @Test
        @DisplayName("Should map a valid list onto the configuration in the configured order")
        void shouldMapValidListInOrder() {
            Config config = configOf(clientWithResources(THIRD + "," + FIRST + "," + SECOND));

            assertDoesNotThrow(() -> startUp(config), "a valid resource list must start");
            ClientConfiguration configuration = new TokenSheriffClientProducer(config).clientConfiguration();
            assertEquals(List.of(THIRD, FIRST, SECOND), configuration.getResources(),
                    "the resources keep the configured order");
        }

        @Test
        @DisplayName("Should leave the resource list empty when the property is not set")
        void shouldLeaveListEmptyWithoutProperty() {
            Config config = configOf(Map.of(
                    ClientRuntimeConfig.ISSUER, ISSUER,
                    ClientRuntimeConfig.CLIENT_ID, CLIENT_ID,
                    ClientRuntimeConfig.CLIENT_SECRET, CLIENT_SECRET));

            assertDoesNotThrow(() -> startUp(config), "a configuration without resources must start");
            assertTrue(new TokenSheriffClientProducer(config).clientConfiguration().getResources().isEmpty(),
                    "no property means no resource parameter");
        }

        @Test
        @DisplayName("Should pass startup validation when the client is not configured at all")
        void shouldPassWithoutAnyClientProperty() {
            assertDoesNotThrow(() -> ClientConfigMapper.validateResources(configOf(Map.of())),
                    "an application without the client configuration is unaffected");
        }

        @Test
        @DisplayName("Should accept an http resource when insecure http is allowed")
        void shouldAcceptHttpWithOptIn() {
            Map<String, String> properties = clientWithResources("http://localhost:8080/api");
            properties.put(ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true");
            Config config = configOf(properties);

            assertDoesNotThrow(() -> startUp(config), "http is tolerated with the explicit opt-in");
            assertEquals(List.of("http://localhost:8080/api"),
                    new TokenSheriffClientProducer(config).clientConfiguration().getResources(),
                    "the opted-in http resource maps through");
        }

        @Test
        @DisplayName("Should accept a list at the upper bound of entries")
        void shouldAcceptListAtBound() {
            String atBound = IntStream.range(0, 16)
                    .mapToObj(index -> "https://api.example.com/r" + index)
                    .collect(Collectors.joining(","));

            assertDoesNotThrow(() -> startUp(configOf(clientWithResources(atBound))),
                    "sixteen entries is the inclusive upper bound");
        }
    }

    /** One row per refused value: the configured list, the refused value, its index and the rule. */
    static Stream<Arguments> refusedValues() {
        return Stream.of(
                Arguments.of("/relative/path", "/relative/path", 0, "relative URI"),
                Arguments.of(FIRST + ",https://api.example.com/secret#fragment-token",
                        "https://api.example.com/secret#fragment-token", 1, "fragment"),
                Arguments.of(FIRST + "," + SECOND + ",http://internal.example.com/api",
                        "http://internal.example.com/api", 2, "http without opt-in"),
                Arguments.of("urn:example:resource", "urn:example:resource", 0, "non-http scheme"),
                Arguments.of(FIRST + "," + FIRST, FIRST, 1, "duplicate entry"));
    }

    @Nested
    @DisplayName("Startup refusal")
    class StartupRefusal {

        @ParameterizedTest(name = "{3}")
        @MethodSource("de.cuioss.sheriff.token.client.quarkus.TokenSheriffClientResourceConfigTest#refusedValues")
        @DisplayName("Should fail startup naming the property and index but not the value")
        void shouldFailStartupWithoutEchoingValue(String configured, String refused, int index, String rule) {
            Config config = configOf(clientWithResources(configured));

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> startUp(config),
                    "a " + rule + " must fail the start, not the first injection");
            String message = failure.getMessage();
            assertAll(rule + " refusal",
                    () -> assertTrue(message.contains("'" + ClientRuntimeConfig.RESOURCES + "'"),
                            "the failure names the property: " + message),
                    () -> assertTrue(message.contains("entry " + index),
                            "the failure names the entry index: " + message),
                    () -> assertFalse(message.contains(refused),
                            "the failure never echoes the refused value: " + message),
                    () -> assertInstanceOf(IllegalArgumentException.class, failure.getCause(),
                            "the validator refusal is kept as the cause"));
        }

        @Test
        @DisplayName("Should fail startup when the list exceeds the upper bound of entries")
        void shouldFailAboveBound() {
            String aboveBound = IntStream.range(0, 17)
                    .mapToObj(index -> "https://api.example.com/r" + index)
                    .collect(Collectors.joining(","));
            Config config = configOf(clientWithResources(aboveBound));

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> startUp(config),
                    "seventeen entries exceed the bound");
            assertAll("bound refusal",
                    () -> assertTrue(failure.getMessage().contains("'" + ClientRuntimeConfig.RESOURCES + "'"),
                            "the failure names the property: " + failure.getMessage()),
                    () -> assertFalse(failure.getMessage().contains("https://api.example.com"),
                            "the failure echoes no entry: " + failure.getMessage()));
        }

        @Test
        @DisplayName("Should refuse an invalid list even when the client is otherwise not configured")
        void shouldRefuseWithoutIssuer() {
            Config config = configOf(Map.of(ClientRuntimeConfig.RESOURCES, "/relative"));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> ClientConfigMapper.validateResources(config),
                    "a refused resource is reported regardless of the rest of the configuration");
            assertTrue(failure.getMessage().contains(ClientRuntimeConfig.RESOURCES),
                    "the failure names the property: " + failure.getMessage());
        }
    }
}
