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

import io.smallrye.config.DotEnvConfigSourceProvider;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The names a configuration source lists in the spelling of the environment, read from the sources SmallRye
 * itself builds: the one of a {@code .env} file and the one of the process environment.
 */
@DisplayName("ConfigurationGuard: a .env file and a profile variable are read like the environment")
class ConfigurationGuardEnvironmentSourceTest {

    private static final String UNKNOWN_START = "Unknown Token-Sheriff ";

    @TempDir
    Path directory;

    private Config envFile(String profile, String... lines) throws IOException {
        Path file = Files.write(directory.resolve(".env"), List.of(lines));
        SmallRyeConfigBuilder builder = new SmallRyeConfigBuilder().withSources(DotEnvConfigSourceProvider
                .dotEnvSources(file.toUri().toString(), Thread.currentThread().getContextClassLoader()));
        return profile == null ? builder.build() : builder.withProfile(profile).build();
    }

    private static Config environment(String profile, Map<String, String> variables) {
        return new SmallRyeConfigBuilder().withSources(new EnvConfigSource(variables, 300)).withProfile(profile)
                .build();
    }

    @Nested
    @DisplayName("A .env file")
    class EnvFile {

        @Test
        @DisplayName("Should accept a dashed key and an issuer identifier that only the .env file gives")
        void shouldAcceptKeysOfEnvFile() throws IOException {
            Config config = envFile(null, "SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS=7",
                    "SHERIFF_TOKEN_ISSUERS_DEFAULT_ISSUER_IDENTIFIER=https://issuer.example.org");

            assertAll(
                    () -> assertDoesNotThrow(() -> ConfigurationGuard.check(config)),
                    () -> assertEquals("7", config.getValue(JwtPropertyKeys.RETRY.MAX_ATTEMPTS, String.class)),
                    () -> assertEquals("https://issuer.example.org", config.getValue(
                            JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted("default"), String.class)));
        }

        @Test
        @DisplayName("Should refuse a name in the .env file that names no key")
        void shouldRefuseUnknownNameOfEnvFile() throws IOException {
            Config config = envFile(null, "SHERIFF_TOKEN_RETRY_MAX_ATEMPTS=7");

            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    () -> ConfigurationGuard.check(config));

            assertAll(
                    () -> assertTrue(refusal.getMessage().startsWith(UNKNOWN_START), refusal.getMessage()),
                    () -> assertTrue(refusal.getMessage().contains("sheriff.token.retry.max.atempts"),
                            refusal.getMessage()));
        }

        @Test
        @DisplayName("Should accept a dashed key the .env file gives for the active profile")
        void shouldAcceptProfileKeyOfEnvFile() throws IOException {
            Config config = envFile("prod", "_PROD_SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS=7");

            assertAll(
                    () -> assertDoesNotThrow(() -> ConfigurationGuard.check(config)),
                    () -> assertEquals("7", config.getValue(JwtPropertyKeys.RETRY.MAX_ATTEMPTS, String.class)));
        }
    }

    @Nested
    @DisplayName("A variable of a profile")
    class ProfileVariable {

        @Test
        @DisplayName("Should accept a dashed key the environment gives for the active profile")
        void shouldAcceptProfileVariable() {
            Config config = environment("prod", Map.of("_PROD_SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS", "7"));

            assertAll(
                    () -> assertDoesNotThrow(() -> ConfigurationGuard.check(config)),
                    () -> assertEquals("7", config.getValue(JwtPropertyKeys.RETRY.MAX_ATTEMPTS, String.class)));
        }

        @Test
        @DisplayName("Should refuse a variable of the active profile that names no key")
        void shouldRefuseUnknownProfileVariable() {
            Config config = environment("prod", Map.of("_PROD_SHERIFF_TOKEN_RETRY_MAX_ATEMPTS", "7"));

            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    () -> ConfigurationGuard.check(config));

            assertTrue(refusal.getMessage().contains("sheriff.token.retry.max.atempts"), refusal.getMessage());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"_DEV_SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS", "_X_Y_SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS",
                "_SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS"})
        @DisplayName("Should refuse the dotted spelling of a dashed key when only a variable of no active profile has it")
        void shouldRefuseDottedSpellingBesideVariableOfInactiveProfile(String variable) {
            Config config = new SmallRyeConfigBuilder().withSources(new EnvConfigSource(Map.of(variable, "7"), 300))
                    .withDefaultValue("sheriff.token.retry.max.attempts", "9").withProfile("prod").build();

            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    () -> ConfigurationGuard.check(config));

            assertTrue(refusal.getMessage().contains("sheriff.token.retry.max.attempts"), refusal.getMessage());
        }

        @Test
        @DisplayName("Should leave a variable of another profile alone: SmallRye lists it outside the namespace")
        void shouldIgnoreVariableOfInactiveProfile() {
            Config config = environment("prod", Map.of("_DEV_SHERIFF_TOKEN_RETRY_MAX_ATEMPTS", "7"));

            assertDoesNotThrow(() -> ConfigurationGuard.check(config));
        }
    }
}
