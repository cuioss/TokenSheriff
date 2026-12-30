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

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Arrays;
import java.util.Base64;

/**
 * Keys and signed tokens for the boot tests that send a token to the started application.
 * <p>
 * A boot test creates a key pair while it builds its application, hands the public key over as the
 * issuer's JWKS and the private key as a configuration value, and signs its tokens with the value the
 * started application injects: the started application loads the test class again, so a static field
 * of the first load is not the one the test methods see.
 */
final class BootTestTokens {

    /** The key id of the JWKS and of every signed token. */
    static final String KEY_ID = "boot-test-key";

    private BootTestTokens() {
        // utility class
    }

    /**
     * @return a new RSA key pair
     */
    static KeyPair generateKeys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new AssertionError("every JDK has an RSA key pair generator", e);
        }
    }

    /**
     * @param keys the key pair of the test
     * @return a JWKS holding the public key under {@link #KEY_ID}
     */
    static String jwks(KeyPair keys) {
        RSAPublicKey publicKey = (RSAPublicKey) keys.getPublic();
        return """
                {"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"%s","n":"%s","e":"%s"}]}""".formatted(KEY_ID,
                encode(unsigned(publicKey.getModulus())), encode(unsigned(publicKey.getPublicExponent())));
    }

    /**
     * @param keys the key pair of the test
     * @return the private key as a configuration value for {@link #sign(String, String, String)}
     */
    static String signingKey(KeyPair keys) {
        return encode(keys.getPrivate().getEncoded());
    }

    /**
     * @param signingKey the value of {@link #signingKey(KeyPair)}
     * @param header     the JOSE header as JSON
     * @param payload    the claims as JSON
     * @return the compact JWS, signed with RS256
     * @throws GeneralSecurityException if the key cannot be read or the signature cannot be created
     */
    static String sign(String signingKey, String header, String payload) throws GeneralSecurityException {
        String signed = encode(header.getBytes(StandardCharsets.UTF_8)) + "."
                + encode(payload.getBytes(StandardCharsets.UTF_8));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getUrlDecoder().decode(signingKey))));
        signature.update(signed.getBytes(StandardCharsets.US_ASCII));
        return signed + "." + encode(signature.sign());
    }

    private static byte[] unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
