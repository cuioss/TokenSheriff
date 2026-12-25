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
package de.cuioss.sheriff.token.client.auth;

import de.cuioss.sheriff.token.client.auth.PemKeyPairRefusedException.Reason;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.Serial;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.InvalidKeyException;
import java.security.Key;
import java.security.KeyFactorySpi;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.Provider;
import java.security.PublicKey;
import java.security.Security;
import java.security.spec.EncodedKeySpec;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
import java.util.Arrays;

import static de.cuioss.sheriff.token.client.auth.PemKeyPairLoaderTest.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link PemKeyPairLoader} beside a security provider the application registered: the key types of that provider are
 * told apart from a corrupt block, and an unchecked exception of its parser does not escape ({@code CLIENT-32}).
 */
@DisplayName("PemKeyPairLoader beside another security provider")
class PemKeyPairLoaderProviderTest {

    private static final String PROVIDER = "TokenSheriffTest";
    private static final String OWN_KEY_TYPE = "TokenSheriffTestKey";
    private static final byte[] OWN_KEY = "a key of another provider".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] UNREADABLE = "a key that fails its parser".getBytes(StandardCharsets.US_ASCII);

    private static KeyPair ecP256;

    @BeforeAll
    static void generateKeyPair() throws GeneralSecurityException {
        ecP256 = ecKeyPair("secp256r1");
    }

    @AfterEach
    void removeProvider() {
        Security.removeProvider(PROVIDER);
    }

    @Test
    @DisplayName("Should not call a key corrupt that a registered key factory can read")
    void shouldAskEveryRegisteredKeyFactory() {
        byte[] content = content(ecP256.getPrivate().getEncoded(), OWN_KEY);

        PemKeyPairRefusedException unknown = refusalOf(content);
        Security.addProvider(new TestProvider());
        PemKeyPairRefusedException known = refusalOf(content);

        assertAll("the same block without and with a factory that reads it",
                () -> assertEquals(Reason.PUBLIC_KEY_NOT_DECODABLE, unknown.reason()),
                () -> assertEquals(Reason.KEY_TYPE_NOT_ALLOWED, known.reason()),
                () -> assertTrue(known.detectedKeyType().isEmpty(), "it is no key type of this library"));
    }

    @Test
    @DisplayName("Should refuse with its own exception when a key factory fails with an unchecked one")
    void shouldRefuseWhenAKeyFactoryFailsUnchecked() {
        Security.insertProviderAt(new TestProvider(), 1);

        PemKeyPairRefusedException ofPublic = refusalOf(content(ecP256.getPrivate().getEncoded(), UNREADABLE));
        PemKeyPairRefusedException ofPrivate = refusalOf(content(UNREADABLE, ecP256.getPublic().getEncoded()));

        assertAll("a provider outside the contract of a key factory",
                () -> assertEquals(Reason.PUBLIC_KEY_NOT_DECODABLE, ofPublic.reason()),
                () -> assertNull(ofPublic.getCause(), "the refusal must not attach a cause"),
                () -> assertEquals(Reason.KEY_PAIR_MISMATCH, ofPrivate.reason()),
                () -> assertNull(ofPrivate.getCause(), "the refusal must not attach a cause"));
    }

    @Test
    @DisplayName("Should still load a key pair when the provider in front cannot read it")
    void shouldLoadBesideTheProvider() {
        Security.insertProviderAt(new TestProvider(), 1);

        KeyPair loaded = PemKeyPairLoader.loadContent(pemFile(ecP256, LF).getBytes(StandardCharsets.US_ASCII),
                KeyPairPolicy.defaults());

        assertArrayEquals(ecP256.getPublic().getEncoded(), loaded.getPublic().getEncoded());
    }

    private static PemKeyPairRefusedException refusalOf(byte[] content) {
        KeyPairPolicy defaults = KeyPairPolicy.defaults();
        return assertThrows(PemKeyPairRefusedException.class, () -> PemKeyPairLoader.loadContent(content, defaults));
    }

    private static byte[] content(byte[] privateDer, byte[] publicDer) {
        return (pem(PRIVATE_KEY, privateDer, LF) + pem(PUBLIC_KEY, publicDer, LF)).getBytes(StandardCharsets.US_ASCII);
    }

    /** Has a key factory for a key type of its own and one for EC, as a general provider does. */
    private static final class TestProvider extends Provider {

        @Serial
        private static final long serialVersionUID = 1L;

        TestProvider() {
            super(PROVIDER, "1.0", "a key type the JDK does not know");
            for (String algorithm : new String[]{OWN_KEY_TYPE, "EC"}) {
                putService(new Service(this, "KeyFactory", algorithm, "none", null, null) {
                    @Override
                    public Object newInstance(Object constructorParameter) {
                        return new TestKeyFactory(getAlgorithm());
                    }
                });
            }
        }
    }

    private static final class TestKeyFactory extends KeyFactorySpi {

        private final String algorithm;

        TestKeyFactory(String algorithm) {
            this.algorithm = algorithm;
        }

        @Override
        protected PublicKey engineGeneratePublic(KeySpec keySpec) throws InvalidKeySpecException {
            byte[] der = ((EncodedKeySpec) keySpec).getEncoded();
            if (OWN_KEY_TYPE.equals(algorithm) && Arrays.equals(OWN_KEY, der)) {
                return ecP256.getPublic();
            }
            throw refusalOf(der);
        }

        @Override
        protected PrivateKey engineGeneratePrivate(KeySpec keySpec) throws InvalidKeySpecException {
            throw refusalOf(((EncodedKeySpec) keySpec).getEncoded());
        }

        /** The declared exception, or the unchecked one that the parser of a provider lets through. */
        private static InvalidKeySpecException refusalOf(byte[] der) {
            if (Arrays.equals(UNREADABLE, der)) {
                throw new IllegalStateException("unknown object");
            }
            return new InvalidKeySpecException("not a key of this type");
        }

        @Override
        protected <T extends KeySpec> T engineGetKeySpec(Key key, Class<T> keySpec) throws InvalidKeySpecException {
            throw new InvalidKeySpecException("not used");
        }

        @Override
        protected Key engineTranslateKey(Key key) throws InvalidKeyException {
            throw new InvalidKeyException("not used");
        }
    }
}
