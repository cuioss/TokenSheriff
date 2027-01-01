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
package de.cuioss.sheriff.token.validation.jwks.key;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.JwkKey;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages.WARN;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler.Algorithm;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.tools.logging.LogRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.math.BigInteger;
import java.security.KeyFactory;
import java.security.KeyFactorySpi;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A key the library can never verify a token with is refused with a typed error, and is not installed from a
 * key set: an EC coordinate that does not fit the curve, a point off the curve, an OKP key of the wrong length
 * and an {@code alg} that does not fit the {@code kty} or is no signature algorithm.
 */
@EnableTestLogger
@DisplayName("Keys that can never verify a token are refused")
class UnusableKeyRefusalTest {

    /** The EC key of RFC 7517 appendix A.1. */
    private static final String RFC7517_X = "MKBCTNIcKUSDii11ySs3526iDZ8AiTo7Tu6KPAqv7D4";
    private static final String RFC7517_Y = "4Etl6SRW2YiLUrN5vfvVHuhp7x8PxltmWWlbbM4IFyM";

    private static final String KID = "unusable-key";

    @Nested
    @DisplayName("Parsing an EC key")
    class EcKeyParsing {

        @Test
        @DisplayName("Should parse the key of RFC 7517 appendix A.1")
        void shouldParseRfc7517Key() throws Exception {
            ECPublicKey key = (ECPublicKey) JwkKeyHandler.parseEcKey(ecJwk("P-256", RFC7517_X, RFC7517_Y));

            assertAll(
                    () -> assertEquals(unsignedValue(RFC7517_X), key.getW().getAffineX()),
                    () -> assertEquals(unsignedValue(RFC7517_Y), key.getW().getAffineY()));
        }

        @ParameterizedTest(name = "{0} with {2} extra octet(s) in front of {1}")
        @CsvSource({"P-256, x, 1", "P-256, y, 1", "P-384, x, 1", "P-521, y, 1", "P-256, x, 200"})
        @DisplayName("Should refuse a coordinate longer than the field")
        void shouldRefuseOverLongCoordinate(String curve, String coordinate, int extraOctets) {
            JwkKey valid = validEcJwk(curve);
            JwkKey jwk = "x".equals(coordinate)
                    ? ecJwk(curve, lengthened(valid.x(), extraOctets), valid.y())
                    : ecJwk(curve, valid.x(), lengthened(valid.y(), extraOctets));

            var refusal = assertThrows(InvalidKeySpecException.class, () -> JwkKeyHandler.parseEcKey(jwk));

            assertTrue(refusal.getMessage().contains("EC coordinate '%s'".formatted(coordinate)), refusal.getMessage());
        }

        @Test
        @DisplayName("Should refuse a coordinate longer than the field although the extra octet is zero")
        void shouldRefuseZeroPaddedCoordinate() {
            byte[] padded = new byte[33];
            System.arraycopy(Base64.getUrlDecoder().decode(RFC7517_X), 0, padded, 1, 32);
            JwkKey jwk = ecJwk("P-256", encode(padded), RFC7517_Y);

            var refusal = assertThrows(InvalidKeySpecException.class, () -> JwkKeyHandler.parseEcKey(jwk));

            assertTrue(refusal.getMessage().contains("EC coordinate 'x'"), refusal.getMessage());
        }

        @ParameterizedTest(name = "{0}: {1} is the field prime")
        @CsvSource({"P-256, x", "P-256, y", "P-384, x", "P-521, x", "P-521, y"})
        @DisplayName("Should refuse a coordinate that is not smaller than the field prime")
        void shouldRefuseCoordinateOutsideTheField(String curve, String coordinate) throws Exception {
            JwkKey valid = validEcJwk(curve);
            var parsed = (ECPublicKey) JwkKeyHandler.parseEcKey(valid);
            BigInteger prime = ((ECFieldFp) parsed.getParams().getCurve().getField()).getP();
            String primeText = encode(unsignedOctets(prime));
            JwkKey jwk = "x".equals(coordinate)
                    ? ecJwk(curve, primeText, valid.y())
                    : ecJwk(curve, valid.x(), primeText);

            var refusal = assertThrows(InvalidKeySpecException.class, () -> JwkKeyHandler.parseEcKey(jwk));

            assertTrue(refusal.getMessage().contains("field prime"), refusal.getMessage());
        }

        @ParameterizedTest
        @CsvSource({"P-256", "P-384", "P-521"})
        @DisplayName("Should refuse a point off the curve")
        void shouldRefusePointOffTheCurve(String curve) {
            JwkKey valid = validEcJwk(curve);
            JwkKey jwk = ecJwk(curve, valid.y(), valid.x());

            var refusal = assertThrows(InvalidKeySpecException.class, () -> JwkKeyHandler.parseEcKey(jwk));

            assertTrue(refusal.getMessage().contains("does not lie on curve " + curve), refusal.getMessage());
        }

        @Test
        @DisplayName("Should accept a coordinate whose leading zero octets were dropped")
        void shouldAcceptShortCoordinate() throws Exception {
            var params = ((ECPublicKey) JwkKeyHandler.parseEcKey(ecJwk("P-256", RFC7517_X, RFC7517_Y))).getParams();
            BigInteger prime = ((ECFieldFp) params.getCurve().getField()).getP();
            // The first point whose x fits one octet; p is 3 mod 4, so a root is rhs^((p+1)/4)
            BigInteger x = BigInteger.ZERO;
            BigInteger y;
            BigInteger square;
            do {
                x = x.add(BigInteger.ONE);
                square = x.pow(3).add(params.getCurve().getA().multiply(x)).add(params.getCurve().getB()).mod(prime);
                y = square.modPow(prime.add(BigInteger.ONE).shiftRight(2), prime);
            } while (!y.multiply(y).mod(prime).equals(square));
            byte[] shortX = unsignedOctets(x);
            assertEquals(1, shortX.length, "the coordinate under test must be shorter than the field");

            var key = (ECPublicKey) JwkKeyHandler.parseEcKey(ecJwk("P-256", encode(shortX), encode(unsignedOctets(y))));

            assertEquals(x, key.getW().getAffineX());
        }

        @Test
        @DisplayName("Should translate an unchecked exception of the key factory")
        void shouldTranslateUncheckedFactoryFailure() {
            var providerFailure = new IllegalStateException("provider failure");
            KeyFactory failing = new KeyFactory(new FailingKeyFactorySpi(providerFailure), null, "EC") {
            };
            KeySpec spec = new RSAPublicKeySpec(BigInteger.TEN, BigInteger.TWO);

            var refusal = assertThrows(InvalidKeySpecException.class,
                    () -> JwkKeyHandler.generatePublicKey(failing, spec));

            assertSame(providerFailure, refusal.getCause());
        }
    }

    @Nested
    @DisplayName("Loading a key set")
    class KeySetLoading {

        static Stream<Arguments> unusableKeys() {
            JwkKey ec = validEcJwk("P-256");
            String rsa = rsaMembers();
            return Stream.of(
                    Arguments.of("EC x longer than the field",
                            ecMembers("P-256", lengthened(ec.x(), 1), ec.y()), WARN.EC_KEY_PARSE_FAILED),
                    Arguments.of("EC point off the curve",
                            ecMembers("P-256", ec.y(), ec.x()), WARN.EC_KEY_PARSE_FAILED),
                    Arguments.of("RSA modulus of 8193 bits",
                            rsaMembers(RsaKeySize.rsaJwk(8193, 17)), WARN.RSA_KEY_PARSE_FAILED),
                    Arguments.of("RSA exponent of 33 bits",
                            rsaMembers(RsaKeySize.rsaJwk(2048, 33)), WARN.RSA_KEY_PARSE_FAILED),
                    Arguments.of("RSA key with an EC algorithm",
                            rsa + ",\"alg\":\"ES256\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("RSA key with EdDSA",
                            rsa + ",\"alg\":\"EdDSA\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("RSA key with the encryption algorithm RSA-OAEP",
                            rsa + ",\"alg\":\"RSA-OAEP\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("RSA key with the encryption algorithm RSA-OAEP-256",
                            rsa + ",\"alg\":\"RSA-OAEP-256\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("EC key with the encryption algorithm ECDH-ES",
                            ecMembers("P-256", ec.x(), ec.y()) + ",\"alg\":\"ECDH-ES\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("EC key with an RSA algorithm",
                            ecMembers("P-256", ec.x(), ec.y()) + ",\"alg\":\"RS256\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("OKP key with an RSA algorithm",
                            okpMembers("Ed25519", 32) + ",\"alg\":\"RS256\"", WARN.JWK_INVALID_ALGORITHM),
                    Arguments.of("RSA key with an even modulus",
                            rsaMembers(RsaKeySize.rsaJwk(BigInteger.ONE.shiftLeft(2047), BigInteger.valueOf(65537))),
                            WARN.RSA_KEY_PARSE_FAILED),
                    Arguments.of("RSA key with an even exponent",
                            rsaMembers(RsaKeySize.rsaJwk(BigInteger.ONE.shiftLeft(2047).setBit(0), BigInteger.valueOf(65536))),
                            WARN.RSA_KEY_PARSE_FAILED),
                    Arguments.of("Ed25519 x that is no point", okpMembers("Ed25519", 32, 2), WARN.OKP_KEY_PARSE_FAILED),
                    Arguments.of("Ed25519 x above the field", okpMembers("Ed25519", 32, 0xFF), WARN.OKP_KEY_PARSE_FAILED),
                    Arguments.of("Ed448 x above the field", okpMembers("Ed448", 57, 0xFF), WARN.OKP_KEY_PARSE_FAILED),
                    Arguments.of("Ed25519 x of 31 octets", okpMembers("Ed25519", 31), WARN.OKP_KEY_PARSE_FAILED),
                    Arguments.of("Ed25519 x of 33 octets", okpMembers("Ed25519", 33), WARN.OKP_KEY_PARSE_FAILED),
                    Arguments.of("Ed448 x of 56 octets", okpMembers("Ed448", 56), WARN.OKP_KEY_PARSE_FAILED),
                    Arguments.of("Ed448 x of 58 octets", okpMembers("Ed448", 58), WARN.OKP_KEY_PARSE_FAILED));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("unusableKeys")
        @DisplayName("Should not install the key, name its kid and not report OK")
        void shouldNotInstallUnusableKey(String kind, String members, LogRecord expectedRecord) {
            var counter = new SecurityEventCounter();
            JWKSKeyLoader loader = JWKSKeyLoader.builder().jwksContent(keySet(key(KID, members))).build();

            loader.initJWKSLoader(counter);

            assertAll(kind,
                    () -> assertTrue(loader.getKeyInfo(KID).isEmpty(), "the key must not be installed"),
                    () -> assertEquals(LoaderStatus.ERROR, loader.getLoaderStatus()),
                    () -> assertEquals(1, counter.getCount(EventType.JWKS_JSON_PARSE_FAILED)));
            var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                    expectedRecord.resolveIdentifierString());
            assertEquals(1, records.size(), "exactly one " + expectedRecord.resolveIdentifierString());
            assertTrue(records.getFirst().getMessage().contains(KID), records.getFirst().getMessage());
        }

        @ParameterizedTest(name = "{0} x of {1} octets")
        @CsvSource({"Ed25519, 32", "Ed448, 57"})
        @DisplayName("Should install an OKP key of the length of its curve")
        void shouldInstallOkpKeyOfTheRightLength(String curve, int length) {
            JWKSKeyLoader loader = JWKSKeyLoader.builder()
                    .jwksContent(keySet(key(KID, okpMembers(curve, length)))).build();

            loader.initJWKSLoader(new SecurityEventCounter());

            assertEquals("EdDSA", loader.getKeyInfo(KID).orElseThrow().algorithm());
        }

        @Test
        @DisplayName("Should build a TokenValidator from a key set that holds one over-long EC coordinate")
        void shouldKeepUsableKeyBesideUnusableOne() {
            JwkKey ec = validEcJwk("P-256");
            String jwks = keySet(key(KID, ecMembers("P-256", lengthened(ec.x(), 1), ec.y())),
                    key("usable-key", ecMembers("P-256", ec.x(), ec.y())));
            IssuerConfig issuerConfig = IssuerConfig.builder()
                    .issuerIdentifier("https://issuer.example.com")
                    .audienceValidationDisabled(true)
                    .jwksContent(jwks)
                    .build();

            try (TokenValidator validator = assertDoesNotThrow(
                    () -> TokenValidator.builder().issuerConfig(issuerConfig).build())) {
                assertNotNull(validator);
                assertAll(
                        () -> assertEquals(LoaderStatus.OK, issuerConfig.getJwksLoader().getLoaderStatus()),
                        () -> assertTrue(issuerConfig.getJwksLoader().getKeyInfo("usable-key").isPresent()),
                        () -> assertTrue(issuerConfig.getJwksLoader().getKeyInfo(KID).isEmpty()));
            }
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                    WARN.EC_KEY_PARSE_FAILED.resolveIdentifierString());
        }
    }

    private static String keySet(String... keys) {
        return "{\"keys\":[" + String.join(",", keys) + "]}";
    }

    private static String key(String kid, String members) {
        return "{\"kid\":\"" + kid + "\"," + members + "}";
    }

    private static String ecMembers(String curve, String x, String y) {
        return "\"kty\":\"EC\",\"crv\":\"%s\",\"x\":\"%s\",\"y\":\"%s\"".formatted(curve, x, y);
    }

    private static String okpMembers(String curve, int length) {
        return okpMembers(curve, length, 1);
    }

    /** First octet 1 encodes the point with y = 1, 2 a y without a point, and 0xFF fills x to a y above the field. */
    private static String okpMembers(String curve, int length, int firstOctet) {
        byte[] x = new byte[length];
        if (firstOctet == 0xFF) {
            Arrays.fill(x, (byte) 0xFF);
        }
        x[0] = (byte) firstOctet;
        return "\"kty\":\"OKP\",\"crv\":\"%s\",\"x\":\"%s\"".formatted(curve, encode(x));
    }

    private static String rsaMembers() {
        var rsa = (RSAPublicKey) InMemoryKeyMaterialHandler.getDefaultPublicKey(Algorithm.RS256);
        return "\"kty\":\"RSA\",\"n\":\"%s\",\"e\":\"%s\"".formatted(
                encode(unsignedOctets(rsa.getModulus())), encode(unsignedOctets(rsa.getPublicExponent())));
    }

    private static JwkKey ecJwk(String curve, String x, String y) {
        return new JwkKey("EC", KID, null, null, null, curve, x, y);
    }

    private static String rsaMembers(JwkKey jwk) {
        return "\"kty\":\"RSA\",\"n\":\"%s\",\"e\":\"%s\"".formatted(jwk.n(), jwk.e());
    }

    private static JwkKey validEcJwk(String curve) {
        Algorithm algorithm = switch (curve) {
            case "P-256" -> Algorithm.ES256;
            case "P-384" -> Algorithm.ES384;
            default -> Algorithm.ES512;
        };
        var point = ((ECPublicKey) InMemoryKeyMaterialHandler.getDefaultPublicKey(algorithm)).getW();
        return ecJwk(curve, encode(unsignedOctets(point.getAffineX())), encode(unsignedOctets(point.getAffineY())));
    }

    /** Puts non-zero octets in front of a coordinate until it is longer than the field by the given count. */
    private static String lengthened(String coordinate, int extraOctets) {
        byte[] octets = Base64.getUrlDecoder().decode(coordinate);
        // A coordinate with dropped leading zeros is first filled up to the longest field, P-521 (66 octets)
        int fieldLength = IntStream.of(32, 48, 66).filter(length -> length >= octets.length).findFirst().orElseThrow();
        byte[] result = new byte[fieldLength + extraOctets];
        Arrays.fill(result, 0, result.length - octets.length, (byte) 1);
        System.arraycopy(octets, 0, result, result.length - octets.length, octets.length);
        return encode(result);
    }

    private static byte[] unsignedOctets(BigInteger value) {
        byte[] octets = value.toByteArray();
        return octets.length > 1 && octets[0] == 0 ? Arrays.copyOfRange(octets, 1, octets.length) : octets;
    }

    private static BigInteger unsignedValue(String base64Url) {
        return new BigInteger(1, Base64.getUrlDecoder().decode(base64Url));
    }

    private static String encode(byte[] octets) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(octets);
    }

    /** A provider whose key generation fails with an exception its contract does not name. */
    private static final class FailingKeyFactorySpi extends KeyFactorySpi {

        private final RuntimeException failure;

        private FailingKeyFactorySpi(RuntimeException failure) {
            this.failure = failure;
        }

        @Override
        protected java.security.PublicKey engineGeneratePublic(KeySpec keySpec) {
            throw failure;
        }

        @Override
        protected java.security.PrivateKey engineGeneratePrivate(KeySpec keySpec) {
            throw failure;
        }

        @Override
        protected <T extends KeySpec> T engineGetKeySpec(java.security.Key key, Class<T> keySpec) {
            throw failure;
        }

        @Override
        protected java.security.Key engineTranslateKey(java.security.Key key) {
            throw failure;
        }
    }

    @Nested
    @DisplayName("The size of an RSA key")
    class RsaKeySize {

        @ParameterizedTest(name = "modulus {0} bits, exponent {1} bits")
        @CsvSource({"8193, 17, modulus is 8193 bits", "2048, 33, exponent is 33 bits"})
        @DisplayName("Should refuse a value one bit above the limit")
        void shouldRefuseOversizedKey(int modulusBits, int exponentBits, String expected) {
            JwkKey jwk = rsaJwk(modulusBits, exponentBits);

            var refusal = assertThrows(InvalidKeySpecException.class, () -> JwkKeyHandler.parseRsaKey(jwk));

            assertTrue(refusal.getMessage().contains(expected), refusal.getMessage());
        }

        @ParameterizedTest(name = "modulus {0} bits, exponent {1} bits")
        @CsvSource({"8192, 17", "2048, 32"})
        @DisplayName("Should parse a key at the limit")
        void shouldParseKeyAtTheLimit(int modulusBits, int exponentBits) throws Exception {
            var key = (RSAPublicKey) JwkKeyHandler.parseRsaKey(rsaJwk(modulusBits, exponentBits));

            assertAll(
                    () -> assertEquals(modulusBits, key.getModulus().bitLength()),
                    () -> assertEquals(exponentBits, key.getPublicExponent().bitLength()));
        }

        /** Odd numbers of exactly the given lengths; no check asks whether the modulus is a product of primes. */
        private static JwkKey rsaJwk(int modulusBits, int exponentBits) {
            return rsaJwk(BigInteger.ONE.shiftLeft(modulusBits - 1).setBit(0),
                    BigInteger.ONE.shiftLeft(exponentBits - 1).setBit(0));
        }

        private static JwkKey rsaJwk(BigInteger modulus, BigInteger exponent) {
            return new JwkKey("RSA", KID, "RS256", encode(unsignedOctets(modulus)), encode(unsignedOctets(exponent)),
                    null, null, null);
        }
    }
}
