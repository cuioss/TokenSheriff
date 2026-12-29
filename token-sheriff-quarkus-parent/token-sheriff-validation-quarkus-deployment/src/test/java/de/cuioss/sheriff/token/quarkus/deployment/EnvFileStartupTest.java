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
package de.cuioss.sheriff.token.quarkus.deployment;

import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import io.quarkus.test.QuarkusExtensionTest;
import io.smallrye.config.DotEnvConfigSourceProvider;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.eclipse.microprofile.config.spi.ConfigSourceProvider;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Verifies that an application starts when a key with a dash and the identifier of an issuer are set only in
 * a {@code .env} file.
 * <p>
 * SmallRye reads the file with the source class of the environment and lists each variable under its dotted
 * name as well ({@code sheriff.token.retry.max.attempts}). The check of the configuration took such a name
 * for an unknown key as long as it knew the variables of the process only, and the start failed.
 * <p>
 * The file is read from a temporary directory by the source SmallRye itself builds for a {@code .env} file.
 * The file Quarkus reads on its own lies in the working directory, where it would reach every other test of
 * the module.
 */
@Tag("quarkus-boot")
@DisplayName("Startup succeeds with Token-Sheriff keys that only a .env file gives")
class EnvFileStartupTest {

    private static final String ISSUER_IDENTIFIER = "https://env-file.example.org";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClass(EnvFileSources.class)
                    .addAsServiceProvider(ConfigSourceProvider.class, EnvFileSources.class));

    @Inject
    Config config;

    @Test
    @DisplayName("Should start and read the values from the .env file, the one of the active profile included")
    void shouldStartWithKeysOfEnvFile() {
        assertAll(
                () -> assertEquals("7", config.getValue(JwtPropertyKeys.RETRY.MAX_ATTEMPTS, String.class)),
                () -> assertEquals(ISSUER_IDENTIFIER, config.getValue(
                        JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted("envfile"), String.class)),
                () -> assertEquals("250", config.getValue(JwtPropertyKeys.RETRY.INITIAL_DELAY_MS, String.class),
                        "the variable of the active profile test"));
    }

    /** Gives the configuration the source of a {@code .env} file that lies in a temporary directory. */
    public static class EnvFileSources implements ConfigSourceProvider {

        @Override
        public Iterable<ConfigSource> getConfigSources(ClassLoader forClassLoader) {
            try {
                Path directory = Files.createTempDirectory("token-sheriff-env-file");
                Path file = Files.write(directory.resolve(".env"), List.of(
                        "SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS=7",
                        "SHERIFF_TOKEN_ISSUERS_ENVFILE_ISSUER_IDENTIFIER=" + ISSUER_IDENTIFIER,
                        "SHERIFF_TOKEN_ISSUERS_ENVFILE_ENABLED=false",
                        "_TEST_SHERIFF_TOKEN_RETRY_INITIAL_DELAY_MS=250"));
                // Deleted in reverse order: the file first, then the directory
                directory.toFile().deleteOnExit();
                file.toFile().deleteOnExit();
                return DotEnvConfigSourceProvider.dotEnvSources(file.toUri().toString(), forClassLoader);
            } catch (IOException e) {
                throw new UncheckedIOException("Cannot write the .env file of the test", e);
            }
        }
    }
}
