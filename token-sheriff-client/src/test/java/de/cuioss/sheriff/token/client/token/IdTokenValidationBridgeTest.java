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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.flow.NearMiss;
import de.cuioss.sheriff.token.client.internal.AccessTokenHash;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.jwe.JweDecryptionConfig;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.JweTestTokenFactory;
import de.cuioss.sheriff.token.validation.test.JwtTokenTamperingUtil;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.jsonwebtoken.Jwts;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.EdECPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@EnableGeneratorController
@DisplayName("IdTokenValidationBridge pipeline validation with nonce binding")
class IdTokenValidationBridgeTest {

    private static final String NONCE_CLAIM = "nonce";
    private static final String AT_HASH_CLAIM = "at_hash";
    private static final String SHA_256 = "SHA-256";
    private static final String SHA_512 = "SHA-512";

    private static final String MISMATCH_RECORD =
            ClientLogMessages.WARN.ID_TOKEN_AT_HASH_MISMATCH.resolveIdentifierString();
    private static final String UNCHECKABLE_RECORD =
            ClientLogMessages.WARN.ID_TOKEN_AT_HASH_UNCHECKABLE.resolveIdentifierString();

    /** An access token value that is no JWT: {@code at_hash} is taken over its ASCII octets as received. */
    private static final String FIXED_ACCESS_TOKEN = "jHkWEdUXMU1BwAsC4vtUsZwnNvTIxEl0z9K3vx5KF0Y";

    /**
     * The {@code at_hash} of {@link #FIXED_ACCESS_TOKEN} by hash: the base64url of the left half of the
     * digest. The values were computed outside this code base, with {@code hashlib} of Python 3
     * ({@code sha256}, {@code sha384}, {@code sha512}, and {@code shake_256} with 114 octets of output,
     * the hash the OpenID Connect Token Hash Algorithm Implementer's Guide 1.0 names for Ed448), so that a
     * wrong rule in the production code is not repeated here.
     */
    private static final Map<String, String> FIXED_AT_HASH = Map.of(
            SHA_256, "77QmUPtjPfzWtF2AnpK9RQ",
            "SHA-384", "jtAeDp945y1dDqU3nkIVGNZP1HjH_MFs",
            SHA_512, "q7nS86GgvvFaZkzALLWqJYaJIKw2wCDAVfCAsm5CrBM",
            "SHAKE256", "W6Ie3EoycJT-JESJ2WSAWX7LRP3FuHvmvNycBMeL-NngYGhJXChp7YRUBdOXcrKGZD4qnhCAstjO");

    private TestTokenHolder holder;
    private IdTokenValidationBridge bridge;

    @BeforeEach
    void setUp() {
        holder = TestTokenGenerators.idTokens().next();
        TokenValidator validator = TokenValidator.builder().issuerConfig(holder.getIssuerConfig()).build();
        bridge = new IdTokenValidationBridge(validator);
    }

    @Test
    @DisplayName("Should validate an ID token whose nonce matches the flow nonce")
    void shouldValidateMatchingNonce() {
        String nonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));

        IdTokenContent content = bridge.validateIdToken(holder.getRawToken(), nonce);

        assertNotNull(content, "the validated ID token content must be returned on a nonce match");
    }

    @Test
    @DisplayName("Should reject an ID token whose nonce does not match the flow nonce")
    void shouldRejectNonceMismatch() {
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(Generators.letterStrings(20, 40).next()));
        String rawToken = holder.getRawToken();
        String expectedNonce = Generators.letterStrings(20, 40).next();

        var thrown = assertThrows(ClientProtocolException.class,
                () -> bridge.validateIdToken(rawToken, expectedNonce));
        assertNotNull(thrown.getMessage(), "the fail-closed rejection must carry a message");
    }

    @ParameterizedTest
    @EnumSource(NearMiss.class)
    @DisplayName("Should reject a nonce that differs in the case of one letter or by a trailing space")
    void shouldRejectNearMissOfNonce(NearMiss nearMiss) {
        String expectedNonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nearMiss.of(expectedNonce)));
        String rawToken = holder.getRawToken();

        var thrown = assertThrows(ClientProtocolException.class,
                () -> bridge.validateIdToken(rawToken, expectedNonce));

        assertTrue(thrown.getMessage().contains("nonce"), "the nonce is compared exactly: " + thrown.getMessage());
    }

    @Test
    @DisplayName("Should reject an ID token that carries no nonce claim")
    void shouldRejectMissingNonce() {
        holder.withoutClaim(NONCE_CLAIM);
        String rawToken = holder.getRawToken();
        String expectedNonce = Generators.letterStrings(20, 40).next();

        assertThrows(ClientProtocolException.class,
                () -> bridge.validateIdToken(rawToken, expectedNonce));
    }

    @Test
    @DisplayName("Should reject an ID token minted for a foreign issuer")
    void shouldRejectForeignIssuer() {
        String nonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));
        holder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString("https://attacker.example.com"));
        String rawToken = holder.getRawToken();

        assertThrows(TokenValidationException.class, () -> bridge.validateIdToken(rawToken, nonce));
    }

    @ParameterizedTest
    @EnumSource(JwtTokenTamperingUtil.TamperingStrategy.class)
    @DisplayName("Should reject an ID token whose JWS integrity was tampered (TEST-7)")
    void shouldRejectSignatureTampering(JwtTokenTamperingUtil.TamperingStrategy strategy) {
        String nonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));
        String tampered = JwtTokenTamperingUtil.applyTamperingStrategy(holder.getRawToken(), strategy);

        assertThrows(TokenValidationException.class, () -> bridge.validateIdToken(tampered, nonce),
                "signature tampering via " + strategy + " must fail pipeline validation, never reach the nonce check");
    }

    @Test
    @DisplayName("Should reject null construction and validation arguments")
    void shouldRejectNullArguments() {
        String nonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));
        String rawToken = holder.getRawToken();

        assertAll("null-guards",
                () -> assertThrows(NullPointerException.class, () -> new IdTokenValidationBridge(null)),
                () -> assertThrows(NullPointerException.class, () -> bridge.validateIdToken(null, nonce)),
                () -> assertThrows(NullPointerException.class, () -> bridge.validateIdToken(rawToken, null)));
    }

    @ParameterizedTest(name = "{0} binds the access token with {1}")
    @CsvSource({
            "RS256, SHA-256", "PS256, SHA-256", "ES256, SHA-256",
            "RS384, SHA-384", "PS384, SHA-384", "ES384, SHA-384",
            "RS512, SHA-512", "PS512, SHA-512", "ES512, SHA-512"})
    @DisplayName("Should accept the at_hash of the hash the signature algorithm names (OIDC Core §3.1.3.6)")
    void shouldAcceptAtHashOfTheSignatureAlgorithm(InMemoryKeyMaterialHandler.Algorithm algorithm, String hash) {
        reMintUnder(algorithm);
        String nonce = withNonceAndAtHash(FIXED_AT_HASH.get(hash));
        String rawToken = holder.getRawToken();

        IdTokenContent content = bridge.validateIdToken(rawToken, nonce, FIXED_ACCESS_TOKEN);

        assertEquals(Optional.of(algorithm.name()), content.getSignatureAlgorithm(),
                "the hash is chosen from the algorithm the pipeline verified the signature with");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, AccessTokenHash.class);
    }

    @ParameterizedTest(name = "{0} refuses the at_hash over {1}")
    @CsvSource({"RS256, SHA-512", "ES384, SHA-256", "PS512, SHA-384"})
    @DisplayName("Should refuse the at_hash of another hash than the signature algorithm names")
    void shouldRefuseAtHashOfAnotherHash(InMemoryKeyMaterialHandler.Algorithm algorithm, String hash) {
        reMintUnder(algorithm);
        String nonce = withNonceAndAtHash(FIXED_AT_HASH.get(hash));
        String rawToken = holder.getRawToken();

        var thrown = assertThrows(ClientProtocolException.class,
                () -> bridge.validateIdToken(rawToken, nonce, FIXED_ACCESS_TOKEN));

        assertEquals("ID token 'at_hash' does not bind the access token", thrown.getMessage());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, MISMATCH_RECORD);
    }

    @Test
    @DisplayName("Should refuse an at_hash that binds another access token (M4)")
    void shouldRejectMismatchedAtHash() {
        String nonce = withNonceAndAtHash(FIXED_AT_HASH.get(SHA_256));
        String rawToken = holder.getRawToken();
        String otherAccessToken = FIXED_ACCESS_TOKEN + "x";

        var thrown = assertThrows(ClientProtocolException.class,
                () -> bridge.validateIdToken(rawToken, nonce, otherAccessToken));

        assertEquals("ID token 'at_hash' does not bind the access token", thrown.getMessage());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, MISMATCH_RECORD);
    }

    @Test
    @DisplayName("Should accept the SHA-512 at_hash of an ID token signed with Ed25519 (CL-3)")
    void shouldAcceptSha512AtHashUnderEd25519() {
        String nonce = Generators.letterStrings(20, 40).next();
        var edwards = new EdwardsIdToken("Ed25519");
        String rawToken = edwards.sign(nonce, FIXED_AT_HASH.get(SHA_512));

        IdTokenContent content = edwards.bridge().validateIdToken(rawToken, nonce, FIXED_ACCESS_TOKEN);

        assertEquals(Optional.of("Ed25519"), content.getSignatureAlgorithm(),
                "the header says EdDSA; the curve of the verifying key names the algorithm");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, AccessTokenHash.class);
    }

    @Test
    @DisplayName("Should refuse the SHA-256 at_hash of an ID token signed with Ed25519 (CL-3)")
    void shouldRefuseSha256AtHashUnderEd25519() {
        String nonce = Generators.letterStrings(20, 40).next();
        var edwards = new EdwardsIdToken("Ed25519");
        String rawToken = edwards.sign(nonce, FIXED_AT_HASH.get(SHA_256));
        IdTokenValidationBridge edwardsBridge = edwards.bridge();

        assertThrows(ClientProtocolException.class,
                () -> edwardsBridge.validateIdToken(rawToken, nonce, FIXED_ACCESS_TOKEN));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, MISMATCH_RECORD);
    }

    @ParameterizedTest
    @ValueSource(strings = {"SHA-256", "SHA-512", "SHAKE256"})
    @DisplayName("Should refuse every at_hash of an ID token signed with Ed448, by the name of the algorithm")
    void shouldRefuseAtHashUnderEd448ByName(String hash) {
        String nonce = Generators.letterStrings(20, 40).next();
        var edwards = new EdwardsIdToken("Ed448");
        String rawToken = edwards.sign(nonce, FIXED_AT_HASH.get(hash));
        IdTokenValidationBridge edwardsBridge = edwards.bridge();

        var thrown = assertThrows(ClientProtocolException.class,
                () -> edwardsBridge.validateIdToken(rawToken, nonce, FIXED_ACCESS_TOKEN));

        assertEquals("ID token 'at_hash' cannot be checked: no hash is defined here for the signature algorithm Ed448",
                thrown.getMessage());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, UNCHECKABLE_RECORD);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "'Ed448'");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, FIXED_AT_HASH.get(hash));
    }

    @Test
    @DisplayName("Should accept an ID token signed with Ed448 that carries no at_hash")
    void shouldAcceptEd448WithoutAtHash() {
        String nonce = Generators.letterStrings(20, 40).next();
        var edwards = new EdwardsIdToken("Ed448");
        String rawToken = edwards.sign(nonce, null);

        IdTokenContent content = edwards.bridge().validateIdToken(rawToken, nonce, FIXED_ACCESS_TOKEN);

        assertEquals(Optional.of("Ed448"), content.getSignatureAlgorithm(),
                "only a present at_hash is refused: without the claim there is nothing to compute");
    }

    @Test
    @DisplayName("Should take the hash from the signed token inside an encrypted ID token (RS512 in RSA-OAEP, CL-3)")
    void shouldAcceptAtHashOfAnEncryptedIdToken() {
        reMintUnder(InMemoryKeyMaterialHandler.Algorithm.RS512);
        String nonce = withNonceAndAtHash(FIXED_AT_HASH.get(SHA_512));
        KeyPair encryptionKeys = JweTestTokenFactory.generateRsaKeyPair();
        String encrypted = JweTestTokenFactory.encryptAsJwe(holder.getRawToken(), encryptionKeys.getPublic(),
                "RSA-OAEP", "A256GCM", null);
        var decryptingBridge = new IdTokenValidationBridge(TokenValidator.builder()
                .issuerConfig(holder.getIssuerConfig())
                .jweDecryptionConfig(JweDecryptionConfig.builder()
                        .defaultDecryptionKey(encryptionKeys.getPrivate()).build())
                .build());

        IdTokenContent content = decryptingBridge.validateIdToken(encrypted, nonce, FIXED_ACCESS_TOKEN);

        assertEquals(Optional.of("RS512"), content.getSignatureAlgorithm(),
                "the first segment of the encrypted token names RSA-OAEP, which is no signature algorithm");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, AccessTokenHash.class);
    }

    @Test
    @DisplayName("Should refuse the at_hash of a content that names no verified algorithm")
    void shouldRefuseAtHashWithoutAVerifiedAlgorithm() {
        var unverified = new IdTokenContent(
                Map.of(AT_HASH_CLAIM, ClaimValue.forPlainString(FIXED_AT_HASH.get(SHA_256))), "raw");

        Optional<String> refusal = AccessTokenHash.refusal(unverified, FIXED_ACCESS_TOKEN);

        assertEquals(Optional.of(
                        "ID token 'at_hash' cannot be checked: no hash is defined here for the signature algorithm unknown"),
                refusal, "no hash is assumed for a token whose algorithm is not known");
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, UNCHECKABLE_RECORD);
    }

    @Test
    @DisplayName("Should skip the at_hash check when the ID token asserts no at_hash (OIDC Core §3.1.3.6)")
    void shouldSkipAbsentAtHash() {
        String nonce = Generators.letterStrings(20, 40).next();
        String accessToken = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));
        holder.withoutClaim(AT_HASH_CLAIM);
        String rawToken = holder.getRawToken();

        IdTokenContent content = assertDoesNotThrow(() -> bridge.validateIdToken(rawToken, nonce, accessToken));

        assertNotNull(content, "an absent at_hash is not an error — there is simply nothing to bind");
    }

    @Test
    @DisplayName("Should reject a null access token on the at_hash-binding overload (M4)")
    void shouldRejectNullAccessToken() {
        String nonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));
        String rawToken = holder.getRawToken();

        assertThrows(NullPointerException.class, () -> bridge.validateIdToken(rawToken, nonce, null));
    }

    /**
     * Re-mints the fixture under {@code algorithm} and re-binds the bridge to the matching issuer
     * config.
     */
    private void reMintUnder(InMemoryKeyMaterialHandler.Algorithm algorithm) {
        holder = TestTokenGenerators.idTokens().next().withSigningAlgorithm(algorithm);
        bridge = new IdTokenValidationBridge(
                TokenValidator.builder().issuerConfig(holder.getIssuerConfig()).build());
    }

    /** Gives the fixture a generated nonce and the given {@code at_hash} and returns the nonce. */
    private String withNonceAndAtHash(String atHash) {
        String nonce = Generators.letterStrings(20, 40).next();
        holder.withClaim(NONCE_CLAIM, ClaimValue.forPlainString(nonce));
        holder.withClaim(AT_HASH_CLAIM, ClaimValue.forPlainString(atHash));
        return nonce;
    }

    @Test
    @DisplayName("Should validate a refreshed ID token through the pipeline without asserting a nonce (AC-3)")
    void shouldValidateRefreshedIdTokenWithoutNonce() {
        holder.withoutClaim(NONCE_CLAIM);
        String rawToken = holder.getRawToken();
        // Hoisted so the assertThrows body holds exactly the one call under test (java:S5778).
        String tamperedToken = JwtTokenTamperingUtil.applyTamperingStrategy(rawToken,
                JwtTokenTamperingUtil.TamperingStrategy.MODIFY_SIGNATURE_LAST_CHAR);

        IdTokenContent content = bridge.validateRefreshedIdToken(rawToken);

        assertAll("refreshed ID token",
                () -> assertNotNull(content,
                        "a nonce-less refreshed ID token must validate — OIDC Core §12.2 says it SHOULD NOT carry one"),
                () -> assertThrows(TokenValidationException.class,
                        () -> bridge.validateRefreshedIdToken(tamperedToken),
                        "skipping the nonce check must not skip pipeline validation"));
    }

    /**
     * An issuer that signs ID tokens with a fresh Edwards-curve key of one curve, and the bridge that
     * trusts it. The key material of the shared fixtures has one EdDSA key of a curve the signing library
     * chooses; the hash of {@code at_hash} depends on the curve, so the curve is chosen here.
     */
    private static final class EdwardsIdToken {

        private static final String KEY_ID = "edwards-key";

        private final KeyPair keys;

        EdwardsIdToken(String curve) {
            try {
                keys = KeyPairGenerator.getInstance(curve).generateKeyPair();
            } catch (NoSuchAlgorithmException e) {
                throw new AssertionError("the JDK must provide " + curve, e);
            }
        }

        String sign(String nonce, @Nullable String atHash) {
            var builder = Jwts.builder().header().keyId(KEY_ID).and()
                    .issuer(TestTokenHolder.TEST_ISSUER)
                    .subject(Generators.letterStrings(10, 15).next())
                    .audience().add(TestTokenHolder.TEST_AUDIENCE).and()
                    .claim(ClaimName.AUTHORIZED_PARTY.getName(), TestTokenHolder.TEST_CLIENT_ID)
                    .issuedAt(Date.from(Instant.now()))
                    .expiration(Date.from(Instant.now().plusSeconds(300)))
                    .claim(NONCE_CLAIM, nonce);
            if (atHash != null) {
                builder.claim(AT_HASH_CLAIM, atHash);
            }
            return builder.signWith(keys.getPrivate(), Jwts.SIG.EdDSA).compact();
        }

        IdTokenValidationBridge bridge() {
            var publicKey = (EdECPublicKey) keys.getPublic();
            String jwks = "{\"keys\":[{\"kty\":\"OKP\",\"kid\":\"%s\",\"crv\":\"%s\",\"x\":\"%s\",\"alg\":\"EdDSA\"}]}"
                    .formatted(KEY_ID, publicKey.getParams().getName(),
                            InMemoryKeyMaterialHandler.encodeEdECPublicKey(publicKey));
            return new IdTokenValidationBridge(TokenValidator.builder()
                    .issuerConfig(IssuerConfig.builder()
                            .issuerIdentifier(TestTokenHolder.TEST_ISSUER)
                            .jwksContent(jwks)
                            .expectedAudience(TestTokenHolder.TEST_AUDIENCE)
                            .expectedClientId(TestTokenHolder.TEST_CLIENT_ID)
                            .build())
                    .build());
        }
    }
}
