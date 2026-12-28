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
package de.cuioss.sheriff.token.quarkus.config;

import de.cuioss.sheriff.token.quarkus.health.JwksEndpointHealthCheck;
import de.cuioss.sheriff.token.quarkus.mapper.keycloak.KeycloakGroupsMapperBean;
import de.cuioss.sheriff.token.quarkus.mapper.keycloak.KeycloakRolesMapperBean;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Every boolean of the extension that is no setting of an issuer is {@code true} or {@code false}; the
 * ones of an issuer are in {@link IssuerConfigResolverStrictSettingsTest}.
 */
@DisplayName("Booleans of the extension accept true and false only")
class StrictBooleanSettingsTest {

    private static final String[] MISTYPED = {"ture", "\"true\"", "enabled", "1", "yes", "on"};

    static Stream<Arguments> readers() {
        return Stream.of(
                reader(JwtPropertyKeys.RETRY.ENABLED, config -> new RetryStrategyConfigResolver(config).resolveRetryConfig()),
                reader(JwtPropertyKeys.ACCESSLOG.ENABLED, config -> new AccessLogFilterConfigResolver(config).resolveConfig()),
                reader(JwtPropertyKeys.KEYCLOAK.DEFAULT_ROLES_MAPPER_ENABLED, KeycloakRolesMapperBean::new),
                reader(JwtPropertyKeys.KEYCLOAK.DEFAULT_GROUPS_MAPPER_ENABLED, KeycloakGroupsMapperBean::new),
                reader(JwtPropertyKeys.HEALTH.JWKS.DISCLOSE_ISSUER, config -> new JwksEndpointHealthCheck(null, 30,
                        config.getValue(JwtPropertyKeys.HEALTH.JWKS.DISCLOSE_ISSUER, String.class))));
    }

    private static Arguments reader(String key, Consumer<Config> reader) {
        return Arguments.of(key, reader);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("readers")
    @DisplayName("should refuse a mistyped or quoted value where the setting is read, naming the property")
    void shouldRefuseMistypedValue(String key, Consumer<Config> reader) {
        for (String value : MISTYPED) {
            Config config = new TestConfig(Map.of(key, value));

            IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> reader.accept(config), value);

            assertEquals("Property '" + key + "' must be 'true' or 'false', but was '" + value + "'",
                    refusal.getMessage());
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("readers")
    @DisplayName("should read true and false")
    void shouldReadValidValue(String key, Consumer<Config> reader) {
        for (String value : new String[]{"true", "false", "True", " FALSE "}) {
            Config config = new TestConfig(Map.of(key, value));

            assertDoesNotThrow(() -> reader.accept(config), value);
        }
    }

    @ParameterizedTest(name = "\"{0}\"")
    @ValueSource(strings = {"true", "TRUE", " true ", "false", "False"})
    @DisplayName("should parse the value itself")
    void shouldParse(String value) {
        Config config = new TestConfig(Map.of("some.key", value));

        assertEquals(Optional.of("true".equalsIgnoreCase(value.trim())), ConfigValueParser.readBoolean(config, "some.key"));
    }

    @Test
    @DisplayName("should read an unset property as empty and escape a line break in the refused value")
    void shouldHandleUnsetAndHostileValue() {
        Config config = new TestConfig(Map.of("some.key", "a\nb"));

        assertAll(
                () -> assertEquals(Optional.empty(), ConfigValueParser.readBoolean(config, "other.key")),
                () -> assertEquals("Property 'some.key' must be 'true' or 'false', but was 'a\\nb'",
                        assertThrows(IllegalStateException.class, () -> ConfigValueParser.readBoolean(config, "some.key"))
                                .getMessage()));
    }
}
