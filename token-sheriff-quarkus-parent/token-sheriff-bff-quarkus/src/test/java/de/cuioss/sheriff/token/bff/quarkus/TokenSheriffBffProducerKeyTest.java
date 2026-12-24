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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.auth.PrivateKeyJwtAuth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The key of {@code private_key_jwt} against its algorithm (ADR-0033 Q9): the authentication signs first at
 * the first login, so a key the algorithm cannot sign with is refused when the beans are created, at the
 * start of the application.
 */
@DisplayName("The private_key_jwt key and its algorithm")
class TokenSheriffBffProducerKeyTest {

    /** No request is sent while the beans are created. */
    private static final String ISSUER = "http://127.0.0.1:1";

    @TempDir
    Path directory;

    @ParameterizedTest(name = "{0} key, {1}")
    @CsvSource({"RSA, RS256", "RSA, PS384", "EC, ES256"})
    @DisplayName("creates the authentication for a key of the algorithm's type")
    void shouldAcceptKeyOfAlgorithm(String keyType, String algorithm) throws Exception {
        ProducedBff bff = new ProducedBff(ISSUER, PrivateKeyJwtProperties.of(directory, keyType, algorithm));

        assertInstanceOf(PrivateKeyJwtAuth.class, bff.flow.clientAuthentication());
    }

    @ParameterizedTest(name = "{0} key, {1}")
    @CsvSource({"RSA, ES256, EC key", "EC, RS256, RSA key", "EC, PS256, RSA key", "EC, ES384, P-256", "EC, ES512, P-256"})
    @DisplayName("refuses a key the algorithm cannot sign with, naming the keys to check")
    void shouldRefuseKeyOfAnotherAlgorithm(String keyType, String algorithm, String reason) throws Exception {
        Map<String, String> properties = PrivateKeyJwtProperties.of(directory, keyType, algorithm);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new ProducedBff(ISSUER, properties));

        assertTrue(failure.getMessage().contains(reason), failure.getMessage());
        assertTrue(failure.getMessage().contains(BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM), failure.getMessage());
        assertTrue(failure.getMessage().contains(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE), failure.getMessage());
        assertFalse(failure.getMessage().contains("BEGIN"), "no key material is quoted");
    }
}
