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
package de.cuioss.sheriff.token.validation.jwe;

import de.cuioss.sheriff.token.validation.jwks.key.JwkKeyHandler;
import lombok.Getter;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.security.PrivateKey;
import java.security.interfaces.ECKey;
import java.security.interfaces.RSAKey;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Configuration for JWE (JSON Web Encryption) token decryption per RFC 7516.
 * <p>
 * This class holds the decryption keys and algorithm preferences needed to decrypt
 * JWE tokens. It accepts only {@link PrivateKey} objects — key loading from files,
 * keystores, or other sources is the responsibility of the runtime module (e.g., Quarkus).
 * <p>
 * Decryption keys are configured at the {@link de.cuioss.sheriff.token.validation.TokenValidator}
 * level (not per-issuer) because the private key belongs to this Resource Server,
 * regardless of which Authorization Server encrypted the token.
 * <p>
 * A key that is too weak is refused when the configuration is built: an RSA key below 2048 bits, and an EC
 * key on another curve than P-256, P-384 or P-521. A key that does not expose its size, as a key of a
 * hardware token does, cannot be judged and is accepted.
 * <p>
 * This class is immutable after construction and thread-safe. It has no value-based {@code equals}: two
 * configurations with the same key ids can hold different keys.
 *
 * @since 1.0
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc7516">RFC 7516 - JSON Web Encryption</a>
 */
@Getter
@ToString
public class JweDecryptionConfig {

    /**
     * Default and upper bound of the maximum encrypted token size (32 KiB).
     * JWE tokens are larger than JWS due to encryption overhead. The builder refuses a larger value.
     */
    public static final int DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE = 32 * 1024;

    @ToString.Exclude
    private final Map<String, PrivateKey> decryptionKeys;

    @ToString.Exclude
    @Nullable
    private final PrivateKey defaultDecryptionKey;

    private final JweAlgorithmPreferences algorithmPreferences;

    /**
     * Maximum size in bytes of a 5-part compact JWE. This is the limit both the pre-pipeline token
     * string check and the parser apply to a JWE; a 3-part JWS, and the inner JWS after decryption,
     * stay bound by {@code ParserConfig.maxTokenSize}. At most {@value #DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE}.
     */
    private final int maxEncryptedTokenSize;
    private final boolean compressionEnabled;

    private JweDecryptionConfig(Map<String, PrivateKey> decryptionKeys,
            @Nullable PrivateKey defaultDecryptionKey,
            JweAlgorithmPreferences algorithmPreferences,
            int maxEncryptedTokenSize,
            boolean compressionEnabled) {
        this.decryptionKeys = Map.copyOf(decryptionKeys);
        this.defaultDecryptionKey = defaultDecryptionKey;
        this.algorithmPreferences = algorithmPreferences;
        this.maxEncryptedTokenSize = maxEncryptedTokenSize;
        this.compressionEnabled = compressionEnabled;
    }

    /**
     * Resolves a decryption key by kid from the JWE header.
     * Falls back to the default key if no kid matches or kid is null.
     *
     * @param kid the key ID from the JWE header, may be null
     * @return the matching PrivateKey, or empty if no key found
     */
    public Optional<PrivateKey> resolveKey(@Nullable String kid) {
        if (kid != null && decryptionKeys.containsKey(kid)) {
            return Optional.of(decryptionKeys.get(kid));
        }
        return Optional.ofNullable(defaultDecryptionKey);
    }

    /**
     * @return the total number of configured decryption keys
     */
    public int getKeyCount() {
        int count = decryptionKeys.size();
        if (defaultDecryptionKey != null && !decryptionKeys.containsValue(defaultDecryptionKey)) {
            count++;
        }
        return count;
    }

    /**
     * @return a new builder for JweDecryptionConfig
     */
    public static JweDecryptionConfigBuilder builder() {
        return new JweDecryptionConfigBuilder();
    }

    /**
     * Builder for {@link JweDecryptionConfig}.
     */
    public static class JweDecryptionConfigBuilder {
        private final HashMap<String, PrivateKey> decryptionKeys = new HashMap<>();
        private PrivateKey defaultDecryptionKey;
        private JweAlgorithmPreferences algorithmPreferences = new JweAlgorithmPreferences();
        private int maxEncryptedTokenSize = DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE;
        private boolean compressionEnabled = false;

        /**
         * Adds a decryption key with the given key ID.
         *
         * @param kid the key ID
         * @param key the private decryption key
         * @return this builder
         */
        public JweDecryptionConfigBuilder decryptionKey(String kid, PrivateKey key) {
            this.decryptionKeys.put(kid, key);
            return this;
        }

        /**
         * Sets the default decryption key used when the JWE header has no kid
         * or the kid doesn't match any configured key.
         *
         * @param key the default private decryption key
         * @return this builder
         */
        public JweDecryptionConfigBuilder defaultDecryptionKey(PrivateKey key) {
            this.defaultDecryptionKey = key;
            return this;
        }

        public JweDecryptionConfigBuilder algorithmPreferences(JweAlgorithmPreferences algorithmPreferences) {
            this.algorithmPreferences = algorithmPreferences;
            return this;
        }

        /**
         * Sets the maximum size in bytes of a 5-part compact JWE, applied by the token string check and
         * by the parser alike.
         *
         * @param maxEncryptedTokenSize the limit; positive and at most
         *                              {@value JweDecryptionConfig#DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE}
         *                              (checked by {@link #build()})
         * @return this builder
         */
        public JweDecryptionConfigBuilder maxEncryptedTokenSize(int maxEncryptedTokenSize) {
            this.maxEncryptedTokenSize = maxEncryptedTokenSize;
            return this;
        }

        public JweDecryptionConfigBuilder compressionEnabled(boolean compressionEnabled) {
            this.compressionEnabled = compressionEnabled;
            return this;
        }

        /**
         * Builds the JweDecryptionConfig.
         *
         * @return a new JweDecryptionConfig instance
         * @throws IllegalArgumentException if no decryption keys are configured, a key id or its key is
         *                                  {@code null}, an RSA key has less than 2048 bits, an EC key is not on
         *                                  P-256, P-384 or P-521, or
         *                                  {@code maxEncryptedTokenSize} is not positive or exceeds
         *                                  {@value JweDecryptionConfig#DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE}
         */
        public JweDecryptionConfig build() {
            if (decryptionKeys.isEmpty() && defaultDecryptionKey == null) {
                throw new IllegalArgumentException("At least one decryption key or a default key must be provided");
            }
            if (maxEncryptedTokenSize <= 0) {
                throw new IllegalArgumentException("maxEncryptedTokenSize must be positive, got: " + maxEncryptedTokenSize);
            }
            if (maxEncryptedTokenSize > DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE) {
                throw new IllegalArgumentException("maxEncryptedTokenSize must not exceed %d bytes, got: %d"
                        .formatted(DEFAULT_MAX_ENCRYPTED_TOKEN_SIZE, maxEncryptedTokenSize));
            }
            decryptionKeys.forEach(JweDecryptionConfigBuilder::requireUsableKey);
            if (defaultDecryptionKey != null) {
                requireStrongKey("the default decryption key", defaultDecryptionKey);
            }
            return new JweDecryptionConfig(decryptionKeys, defaultDecryptionKey, algorithmPreferences,
                    maxEncryptedTokenSize, compressionEnabled);
        }

        private static void requireUsableKey(@Nullable String kid, @Nullable PrivateKey key) {
            if (kid == null || key == null) {
                throw new IllegalArgumentException("A decryption key needs a key id and a key, got key id: " + kid);
            }
            requireStrongKey("the decryption key '" + kid + "'", key);
        }

        private static void requireStrongKey(String name, PrivateKey key) {
            if (key instanceof RSAKey rsaKey
                    && rsaKey.getModulus().bitLength() < JwkKeyHandler.MIN_RSA_KEY_SIZE_BITS) {
                throw new IllegalArgumentException("%s has %d bits; minimum accepted for RSA is %d bits".formatted(
                        name, rsaKey.getModulus().bitLength(), JwkKeyHandler.MIN_RSA_KEY_SIZE_BITS));
            }
            if (key instanceof ECKey ecKey && !JwkKeyHandler.isSupportedCurve(ecKey.getParams())) {
                throw new IllegalArgumentException(
                        "%s is on a curve that is not supported; an EC key must be on P-256, P-384 or P-521".formatted(name));
            }
        }
    }
}
