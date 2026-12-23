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

import de.cuioss.sheriff.token.client.logout.BackChannelLogoutHandler;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator;

import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;

/**
 * Signed back-channel logout tokens for the session a {@link BffFixture} login opens, and a handler that
 * trusts their key.
 */
final class LogoutTokens {

    private static final KeyPair SIGNING_KEY = rsaKeyPair();
    private static final String KEY_ID = "bff-test-key";

    private LogoutTokens() {
    }

    /** The form body of a back-channel logout request that carries {@code token}. */
    static String form(String token) {
        return "logout_token=" + URLEncoder.encode(token, StandardCharsets.UTF_8);
    }

    /** A handler that trusts {@link #SIGNING_KEY} for the fixture's issuer and client. */
    static BackChannelLogoutHandler handler() {
        RSAPublicKey publicKey = (RSAPublicKey) SIGNING_KEY.getPublic();
        String jwks = "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"sig\",\"alg\":\"RS256\",\"kid\":\"" + KEY_ID + "\",\"n\":\""
                + unsigned(publicKey.getModulus()) + "\",\"e\":\"" + unsigned(publicKey.getPublicExponent()) + "\"}]}";
        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder().issuerIdentifier(BffFixture.ISSUER)
                        .expectedAudience(BffFixture.CLIENT_ID).jwksContent(jwks).build())
                .build();
        return new BackChannelLogoutHandler(LogoutTokenValidator.builder()
                .tokenValidator(tokenValidator)
                .expectedIssuer(BffFixture.ISSUER)
                .expectedAudience(BffFixture.CLIENT_ID)
                .freshnessWindow(Duration.ofMinutes(2))
                .replayGuardCapacity(16)
                .clock(Clock.systemUTC())
                .build());
    }

    /** A signed logout token for the session the fixture's login opens ({@code sid-1}). */
    static String logoutToken(String jwtId) {
        long now = Instant.now().getEpochSecond();
        String header = "{\"alg\":\"RS256\",\"kid\":\"" + KEY_ID + "\",\"typ\":\"logout+jwt\"}";
        String payload = "{\"iss\":\"" + BffFixture.ISSUER + "\",\"sub\":\"" + BffFixture.SUBJECT
                + "\",\"sid\":\"sid-1\",\"aud\":\"" + BffFixture.CLIENT_ID + "\",\"iat\":" + now + ",\"exp\":" + (now + 120)
                + ",\"jti\":\"" + jwtId + "\",\"events\":{\"" + LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT + "\":{}}}";
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        String signingInput = encoder.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
                + encoder.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(SIGNING_KEY.getPrivate());
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + encoder.encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new AssertionError("the test logout token cannot be signed", e);
        }
    }

    private static String unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        int offset = bytes.length > 1 && bytes[0] == 0 ? 1 : 0;
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Arrays.copyOfRange(bytes, offset, bytes.length));
    }

    private static KeyPair rsaKeyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new AssertionError("RSA key generation is not available", e);
        }
    }
}
