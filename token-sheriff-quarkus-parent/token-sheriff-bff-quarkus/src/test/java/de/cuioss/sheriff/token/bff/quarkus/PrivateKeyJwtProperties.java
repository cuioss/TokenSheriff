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
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;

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

/**
 * The configuration of a client that authenticates with {@code private_key_jwt}, over a key generated for the
 * test and written to a PEM file.
 */
final class PrivateKeyJwtProperties {

    private PrivateKeyJwtProperties() {
    }

    /**
     * @param directory the directory the key file is written to
     * @param keyType   {@code EC} for a P-256 key, {@code RSA} for a 2048-bit key
     * @param algorithm the configured signature algorithm
     * @return the properties, to be added to those of a shared-secret client
     */
    static Map<String, String> of(Path directory, String keyType, String algorithm)
            throws IOException, GeneralSecurityException {
        Map<String, String> properties = new HashMap<>();
        properties.put(ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt");
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "");
        properties.put(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, keyFile(directory, keyType).toString());
        properties.put(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "client-key-1");
        properties.put(BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM, algorithm);
        return properties;
    }

    private static Path keyFile(Path directory, String keyType) throws IOException, GeneralSecurityException {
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
}
