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
package de.cuioss.sheriff.token.client.dpop;

import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import jakarta.json.Json;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.StringReader;
import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.EllipticCurve;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests {@link PublishableJwk} and the public {@link JwkPublicMembers#requireP256Curve(ECParameterSpec)}.
 */
@DisplayName("PublishableJwk")
class PublishableJwkTest {

    private static PublicKey rsaKey;
    private static ECPublicKey ecKey;
    private static PublicKey ed25519Key;

    @BeforeAll
    static void generateKeys() throws GeneralSecurityException {
        KeyPairGenerator rsa = KeyPairGenerator.getInstance("RSA");
        rsa.initialize(2048);
        rsaKey = rsa.generateKeyPair().getPublic();
        KeyPairGenerator ec = KeyPairGenerator.getInstance("EC");
        ec.initialize(new ECGenParameterSpec("secp256r1"));
        ecKey = (ECPublicKey) ec.generateKeyPair().getPublic();
        ed25519Key = KeyPairGenerator.getInstance("Ed25519").generateKeyPair().getPublic();
    }

    static Stream<Arguments> keysWithMemberOrder() {
        return Stream.of(
                Arguments.of("RSA", rsaKey, List.of("kty", "kid", "n", "e")),
                Arguments.of("EC", ecKey, List.of("kty", "kid", "crv", "x", "y")),
                Arguments.of("OKP", ed25519Key, List.of("kty", "kid", "crv", "x")));
    }

    @Nested
    @DisplayName("Members")
    class Members {

        @ParameterizedTest(name = "{0}")
        @MethodSource("de.cuioss.sheriff.token.client.dpop.PublishableJwkTest#keysWithMemberOrder")
        @DisplayName("Should order the default members kty, kid, then the key members")
        void shouldOrderDefaultMembers(String kty, PublicKey key, List<String> expectedOrder) {
            PublishableJwk jwk = PublishableJwk.builder(key).build();

            assertAll(kty,
                    () -> assertEquals(expectedOrder, List.copyOf(jwk.members().keySet()), "member order"),
                    () -> assertEquals(kty, jwk.members().get("kty"), "kty"));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("de.cuioss.sheriff.token.client.dpop.PublishableJwkTest#keysWithMemberOrder")
        @DisplayName("Should default kid to the RFC 7638 thumbprint and carry the JwkPublicMembers values")
        void shouldDefaultKidToThumbprint(String kty, PublicKey key, List<String> expectedOrder) {
            Map<String, Object> keyMembers = JwkPublicMembers.of(key);

            PublishableJwk jwk = PublishableJwk.builder(key).build();

            assertEquals(JwkThumbprintUtil.computeThumbprint(keyMembers), jwk.members().get("kid"),
                    "kid must default to the RFC 7638 thumbprint");
            for (Map.Entry<String, Object> member : keyMembers.entrySet()) {
                assertEquals(member.getValue(), jwk.members().get(member.getKey()),
                        "member " + member.getKey() + " must equal the JwkPublicMembers value");
            }
        }

        @Test
        @DisplayName("Should place explicit use, alg and kid between kty and the key members")
        void shouldOrderExplicitMembers() {
            PublishableJwk jwk = PublishableJwk.builder(ecKey).kid("key-1").alg("ES256").use("sig").build();

            assertAll("explicit members",
                    () -> assertEquals(List.of("kty", "use", "alg", "kid", "crv", "x", "y"),
                            List.copyOf(jwk.members().keySet()), "member order"),
                    () -> assertEquals("sig", jwk.members().get("use"), "use"),
                    () -> assertEquals("ES256", jwk.members().get("alg"), "alg"),
                    () -> assertEquals("key-1", jwk.members().get("kid"), "kid"));
        }

        @Test
        @DisplayName("Should accept alg of the key family for RSA and OKP keys")
        void shouldAcceptAlgOfKeyFamily() {
            assertAll("key family",
                    () -> assertEquals("PS256",
                            PublishableJwk.builder(rsaKey).alg("PS256").build().members().get("alg"), "RSA"),
                    () -> assertEquals("EdDSA",
                            PublishableJwk.builder(ed25519Key).alg("EdDSA").build().members().get("alg"), "OKP"));
        }

        @Test
        @DisplayName("Should expose an unmodifiable member map")
        void shouldExposeUnmodifiableMembers() {
            Map<String, String> members = PublishableJwk.builder(ecKey).build().members();

            assertThrows(UnsupportedOperationException.class, () -> members.put("d", "x"),
                    "the member map must not be modifiable");
        }

        @Test
        @DisplayName("Should render JSON that parses back to the same members in the same order")
        void shouldRoundTripJson() {
            PublishableJwk jwk = PublishableJwk.builder(rsaKey).use("sig").alg("RS256").kid("rsa \"1\"").build();

            JsonObject parsed;
            try (JsonReader reader = Json.createReader(new StringReader(jwk.toJson()))) {
                parsed = reader.readObject();
            }

            assertEquals(List.copyOf(jwk.members().keySet()), List.copyOf(parsed.keySet()), "member order");
            for (Map.Entry<String, String> member : jwk.members().entrySet()) {
                assertEquals(member.getValue(), parsed.getString(member.getKey()),
                        "member " + member.getKey() + " must round-trip");
            }
        }

        @Test
        @DisplayName("Should compare equal for equal members")
        void shouldCompareByMembers() {
            PublishableJwk first = PublishableJwk.builder(ecKey).use("sig").build();
            PublishableJwk second = PublishableJwk.builder(ecKey).use("sig").build();

            assertAll("value semantics",
                    () -> assertEquals(first, second, "equal members"),
                    () -> assertEquals(first.hashCode(), second.hashCode(), "equal hash codes"),
                    () -> assertNotEquals(first, PublishableJwk.builder(ecKey).use("enc").build(), "different use"));
        }
    }

    @Nested
    @DisplayName("Refusals")
    class Refusals {

        @ParameterizedTest
        @ValueSource(strings = {"RS256", "PS256", "EdDSA", "ES384", "ES512", "none", "HS256", "es256"})
        @DisplayName("Should refuse an alg other than ES256 on an EC P-256 key")
        void shouldRefuseWrongAlgOnEcKey(String alg) {
            PublishableJwk.Builder builder = PublishableJwk.builder(ecKey);

            var thrown = assertThrows(IllegalArgumentException.class, () -> builder.alg(alg));

            assertEquals(PublishableJwk.ALG_NOT_ALLOWED, thrown.getMessage(), "fixed refusal text");
        }

        @Test
        @DisplayName("Should refuse an alg of another key family on RSA and OKP keys")
        void shouldRefuseWrongFamily() {
            PublishableJwk.Builder rsa = PublishableJwk.builder(rsaKey);
            PublishableJwk.Builder okp = PublishableJwk.builder(ed25519Key);

            assertAll("wrong family",
                    () -> assertThrows(IllegalArgumentException.class, () -> rsa.alg("ES256"), "ES256 on RSA"),
                    () -> assertThrows(IllegalArgumentException.class, () -> rsa.alg("EdDSA"), "EdDSA on RSA"),
                    () -> assertThrows(IllegalArgumentException.class, () -> okp.alg("RS256"), "RS256 on OKP"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "SIG", "verify", "sig ", "enc,sig"})
        @DisplayName("Should refuse a use other than sig or enc")
        void shouldRefuseUse(String use) {
            PublishableJwk.Builder builder = PublishableJwk.builder(ecKey);

            var thrown = assertThrows(IllegalArgumentException.class, () -> builder.use(use));

            assertEquals(PublishableJwk.USE_NOT_ALLOWED, thrown.getMessage(), "fixed refusal text");
        }

        @Test
        @DisplayName("Should refuse use enc beside a signature algorithm, in either order")
        void shouldRefuseContradictingUseAndAlg() {
            PublishableJwk.Builder useFirst = PublishableJwk.builder(ecKey).use("enc").alg("ES256");
            PublishableJwk.Builder algFirst = PublishableJwk.builder(rsaKey).alg("RS256").use("enc");

            assertAll("every alg of the catalog signs",
                    () -> assertEquals(PublishableJwk.USE_CONTRADICTS_ALG,
                            assertThrows(IllegalArgumentException.class, useFirst::build).getMessage()),
                    () -> assertEquals(PublishableJwk.USE_CONTRADICTS_ALG,
                            assertThrows(IllegalArgumentException.class, algFirst::build).getMessage()));
        }

        @Test
        @DisplayName("Should refuse an RSA key every validator of the library refuses as too short")
        void shouldRefuseAShortRsaKey() throws Exception {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(1024);
            PublicKey shortKey = generator.generateKeyPair().getPublic();

            var thrown = assertThrows(IllegalArgumentException.class, () -> PublishableJwk.builder(shortKey));

            assertEquals(PublishableJwk.RSA_KEY_TOO_SHORT, thrown.getMessage(), "fixed refusal text");
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "   ", "key\n1", "kidé", "tab\tkid"})
        @DisplayName("Should refuse a blank or non-printable kid")
        void shouldRefuseKid(String kid) {
            PublishableJwk.Builder builder = PublishableJwk.builder(ecKey);

            var thrown = assertThrows(IllegalArgumentException.class, () -> builder.kid(kid));

            assertEquals(PublishableJwk.KID_INVALID, thrown.getMessage(), "fixed refusal text");
        }

        @Test
        @DisplayName("Should build only once")
        void shouldBuildOnlyOnce() {
            PublishableJwk.Builder builder = PublishableJwk.builder(ecKey);
            builder.build();

            var thrown = assertThrows(IllegalStateException.class, builder::build);

            assertEquals(PublishableJwk.BUILDER_ALREADY_USED, thrown.getMessage(), "fixed refusal text");
        }

        @Test
        @DisplayName("Should reject null arguments with NullPointerException")
        void shouldRejectNulls() {
            PublishableJwk.Builder builder = PublishableJwk.builder(ecKey);

            assertAll("null arguments",
                    () -> assertThrows(NullPointerException.class, () -> PublishableJwk.builder(null), "key"),
                    () -> assertThrows(NullPointerException.class, () -> builder.use(null), "use"),
                    () -> assertThrows(NullPointerException.class, () -> builder.alg(null), "alg"),
                    () -> assertThrows(NullPointerException.class, () -> builder.kid(null), "kid"),
                    () -> assertThrows(NullPointerException.class,
                            () -> PublishableJwk.requireNoPrivateMembers(null), "jwk"));
        }
    }

    @Nested
    @DisplayName("Private-member guard")
    class PrivateMemberGuard {

        static Stream<Arguments> privateMembersOnKeyShapes() {
            return Stream.of("d", "p", "q", "dp", "dq", "qi", "oth", "k")
                    .flatMap(name -> Stream.of(
                            Arguments.of("RSA", rsaKey, name),
                            Arguments.of("EC", ecKey, name)));
        }

        @ParameterizedTest(name = "{0} with {2}")
        @MethodSource("privateMembersOnKeyShapes")
        @DisplayName("Should refuse each private member on RSA- and EC-shaped JWKs without naming its value")
        void shouldRefusePrivateMember(String shape, PublicKey key, String privateMember) {
            Map<String, Object> jwk = new HashMap<>(JwkPublicMembers.of(key));
            jwk.put(privateMember, "c2VjcmV0LWtleS1tYXRlcmlhbA");

            var thrown = assertThrows(IllegalArgumentException.class,
                    () -> PublishableJwk.requireNoPrivateMembers(jwk));

            assertAll(shape + " " + privateMember,
                    () -> assertEquals(PublishableJwk.PRIVATE_MEMBER_PRESENT, thrown.getMessage(), "fixed text"),
                    () -> assertFalse(thrown.getMessage().contains("c2VjcmV0"), "the value must not be named"));
        }

        @Test
        @DisplayName("Should accept public-only JWKs, including every built JWK")
        void shouldAcceptPublicOnly() {
            assertAll("public only",
                    () -> assertDoesNotThrow(() -> PublishableJwk.requireNoPrivateMembers(JwkPublicMembers.of(rsaKey))),
                    () -> assertDoesNotThrow(() -> PublishableJwk.requireNoPrivateMembers(JwkPublicMembers.of(ecKey))),
                    () -> assertDoesNotThrow(() -> PublishableJwk.requireNoPrivateMembers(
                            PublishableJwk.builder(ed25519Key).use("sig").build().members())));
        }
    }

    @Nested
    @DisplayName("P-256 curve check")
    class P256CurveCheck {

        /** The published domain parameters of secp256k1 (SEC 2 §2.4.1), a 256-bit curve that is not P-256. */
        private static final ECParameterSpec SECP256K1 = new ECParameterSpec(
                new EllipticCurve(new ECFieldFp(new BigInteger(
                                "FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEFFFFFC2F", 16)),
                        BigInteger.ZERO, BigInteger.valueOf(7)),
                new ECPoint(
                        new BigInteger("79BE667EF9DCBBAC55A06295CE870B07029BFCDB2DCE28D959F2815B16F81798", 16),
                        new BigInteger("483ADA7726A3C4655DA4FBFC0E1108A8FD17B448A68554199C47D08FFB10D4B8", 16)),
                new BigInteger("FFFFFFFFFFFFFFFFFFFFFFFFFFFFFFFEBAAEDCE6AF48A03BBFD25E8CD0364141", 16),
                1);

        @Test
        @DisplayName("Should accept the domain parameters of a P-256 key")
        void shouldAcceptP256() {
            ECParameterSpec params = ecKey.getParams();

            assertDoesNotThrow(() -> JwkPublicMembers.requireP256Curve(params));
        }

        @Test
        @DisplayName("Should refuse secp256k1 parameters with the CURVE_NOT_P256 text")
        void shouldRefuseSecp256k1() {
            var thrown = assertThrows(IllegalArgumentException.class,
                    () -> JwkPublicMembers.requireP256Curve(SECP256K1));

            assertEquals(JwkPublicMembers.CURVE_NOT_P256, thrown.getMessage(), "fixed refusal text");
        }

        @Test
        @DisplayName("Should reject null parameters with NullPointerException")
        void shouldRejectNull() {
            assertThrows(NullPointerException.class, () -> JwkPublicMembers.requireP256Curve(null));
        }
    }
}
