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
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.Base64;
import java.util.HashMap;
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

    private Path keyFile(String keyType) throws IOException, GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance(keyType);
        if ("EC".equals(keyType)) {
            generator.initialize(new ECGenParameterSpec("secp256r1"));
        } else {
            generator.initialize(2048);
        }
        KeyPair keyPair = generator.generateKeyPair();
        Base64.Encoder encoder = Base64.getMimeEncoder(64, new byte[]{'\n'});
        Path file = directory.resolve("client-key.pem");
        Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n"
                + encoder.encodeToString(keyPair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n"
                + "-----BEGIN PUBLIC KEY-----\n" + encoder.encodeToString(keyPair.getPublic().getEncoded())
                + "\n-----END PUBLIC KEY-----\n");
        return file;
    }

    private Map<String, String> privateKeyJwt(String keyType, String algorithm)
            throws IOException, GeneralSecurityException {
        Map<String, String> properties = new HashMap<>();
        properties.put(ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt");
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "");
        properties.put(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, keyFile(keyType).toString());
        properties.put(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "client-key-1");
        properties.put(BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM, algorithm);
        return properties;
    }

    @ParameterizedTest(name = "{0} key, {1}")
    @CsvSource({"RSA, RS256", "RSA, PS384", "EC, ES256"})
    @DisplayName("creates the authentication for a key of the algorithm's type")
    void shouldAcceptKeyOfAlgorithm(String keyType, String algorithm) throws Exception {
        ProducedBff bff = new ProducedBff(ISSUER, privateKeyJwt(keyType, algorithm));

        assertInstanceOf(PrivateKeyJwtAuth.class, bff.flow.clientAuthentication());
    }

    @ParameterizedTest(name = "{0} key, {1}")
    @CsvSource({"RSA, ES256, EC key", "EC, RS256, RSA key", "EC, PS256, RSA key", "EC, ES384, P-256", "EC, ES512, P-256"})
    @DisplayName("refuses a key the algorithm cannot sign with, naming the keys to check")
    void shouldRefuseKeyOfAnotherAlgorithm(String keyType, String algorithm, String reason) throws Exception {
        Map<String, String> properties = privateKeyJwt(keyType, algorithm);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> new ProducedBff(ISSUER, properties));

        assertTrue(failure.getMessage().contains(reason), failure.getMessage());
        assertTrue(failure.getMessage().contains(BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM), failure.getMessage());
        assertTrue(failure.getMessage().contains(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE), failure.getMessage());
        assertFalse(failure.getMessage().contains("BEGIN"), "no key material is quoted");
    }
}
