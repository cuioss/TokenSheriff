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
package de.cuioss.sheriff.token.quarkus.jwe;

import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import de.cuioss.sheriff.token.validation.jwe.JweDecryptionConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins how {@link JweDecryptionConfigResolver} reads the decryption key from a PKCS#12 store: with a key
 * password, and without one, where the password of the store is the one of the key.
 * <p>
 * Each test compares the loaded key with the one read from the store directly, so a key from another
 * source does not pass.
 */
@DisplayName("JweDecryptionConfigResolver reads the key of a PKCS#12 store")
class JweDecryptionConfigResolverKeystoreTest {

    private static final String ALIAS = "decryption";
    private static final String STORE_PASSWORD = "store-password";

    @TempDir
    Path tempDir;

    private Path keystore;
    private PrivateKey keyOfStore;

    @BeforeEach
    void createKeystore() throws Exception {
        keystore = tempDir.resolve("decryption.p12");
        // keytool protects the key of a PKCS#12 store with the password of the store
        // The keytool of the JDK that runs the test, whatever the PATH holds
        String keytoolOfThisJdk = Path.of(System.getProperty("java.home"), "bin", "keytool").toString();
        Process keytool = new ProcessBuilder(keytoolOfThisJdk, "-genkeypair", "-alias", ALIAS, "-keyalg", "RSA", "-keysize",
                "2048", "-validity", "1", "-dname", "CN=Test", "-storetype", "PKCS12", "-keystore", keystore.toString(),
                "-storepass", STORE_PASSWORD, "-keypass", STORE_PASSWORD).redirectErrorStream(true).start();
        String output = new String(keytool.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, keytool.waitFor(), "keytool should create the store: " + output);

        KeyStore store = KeyStore.getInstance("PKCS12");
        try (InputStream input = Files.newInputStream(keystore)) {
            store.load(input, STORE_PASSWORD.toCharArray());
        }
        keyOfStore = (PrivateKey) store.getKey(ALIAS, STORE_PASSWORD.toCharArray());
    }

    @Test
    @DisplayName("Should read the key with the password of the store when no key password is set")
    void shouldFallBackToStorePassword() {
        JweDecryptionConfig result = resolve(Map.of());

        assertEquals(Optional.of(keyOfStore), result.resolveKey(null),
                "Without key-password the password of the store opens the key");
    }

    @Test
    @DisplayName("Should read the key with the key password that is set")
    void shouldUseKeyPassword() {
        JweDecryptionConfig result = resolve(Map.of(JwtPropertyKeys.JWE.KEY_PASSWORD, STORE_PASSWORD));

        assertEquals(Optional.of(keyOfStore), result.resolveKey(null), "The key password opens the key");
    }

    @Test
    @DisplayName("Should refuse a key password that does not open the key, and not fall back")
    void shouldNotFallBackFromWrongKeyPassword() {
        Map<String, String> wrongKeyPassword = Map.of(JwtPropertyKeys.JWE.KEY_PASSWORD, "another-password");

        var refusal = assertThrows(IllegalStateException.class, () -> resolve(wrongKeyPassword),
                "A key password that is set is the one used: the password of the store is no second try");

        assertTrue(refusal.getMessage().startsWith("JWE decryption is explicitly configured but key loading failed."),
                "The refusal is the one of the key loading, was: " + refusal.getMessage());
    }

    @Test
    @DisplayName("Should register the key under decryption-key-id as well")
    void shouldRegisterKeyId() {
        JweDecryptionConfig result = resolve(Map.of(JwtPropertyKeys.JWE.DECRYPTION_KEY_ID, "store-key"));

        assertEquals(Optional.of(keyOfStore), result.resolveKey("store-key"));
    }

    private JweDecryptionConfig resolve(Map<String, String> further) {
        Map<String, String> properties = new HashMap<>(further);
        properties.put(JwtPropertyKeys.JWE.KEYSTORE_PATH, keystore.toString());
        properties.put(JwtPropertyKeys.JWE.KEYSTORE_PASSWORD, STORE_PASSWORD);
        properties.put(JwtPropertyKeys.JWE.KEY_ALIAS, ALIAS);
        return new JweDecryptionConfigResolver(new TestConfig(properties)).resolveJweDecryptionConfig();
    }
}
