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
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import io.jsonwebtoken.Jwts;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.function.Executable;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The issuer, the tokens and the assertions the token kind tests share: {@link TokenKindMatrixTest},
 * {@link TokenKindSpellingTest} and {@link TokenKindHeaderLayerTest}.
 */
@UtilityClass
class TokenKindFixture {

    static final String ISSUER = "https://token-kind.example.com";
    static final String AUDIENCE = "token-kind-audience";

    /**
     * @param expectedTokenType the issuer's expected token type, {@code null} for an issuer that sets none
     * @return the configuration of the issuer that signs the tokens of {@link #signed(Map, String)}
     */
    static IssuerConfig issuerConfig(@Nullable String expectedTokenType) {
        var issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .expectedAudience(AUDIENCE)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks());
        if (expectedTokenType != null) {
            issuerConfig.expectedTokenType(expectedTokenType);
        }
        return issuerConfig.build();
    }

    /**
     * @param claims the claims of the token
     * @param typ    the {@code typ} header, {@code null} for a token without one
     * @return the token, signed by the issuer
     */
    static String signed(Map<String, Object> claims, @Nullable String typ) {
        var header = Jwts.builder().header().keyId(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID);
        if (typ != null) {
            header.type(typ);
        }
        return header.and()
                .claims(claims)
                .signWith(InMemoryKeyMaterialHandler.getDefaultPrivateKey(), Jwts.SIG.RS256)
                .compact();
    }

    /**
     * Signs a token whose header is the given JSON text, for a header no token builder writes.
     *
     * @param headerJson the header as it is to stand in the token
     * @param claims     the claims of the token
     * @return the token, signed by the issuer over that header
     */
    static String signedWithHeader(String headerJson, Map<String, Object> claims) {
        return signedWithHeader(headerJson, claims, InMemoryKeyMaterialHandler.getDefaultPrivateKey());
    }

    /**
     * Signs a token whose header is the given JSON text with a key of the caller, as a client signs a DPoP proof.
     *
     * @param headerJson the header as it is to stand in the token
     * @param claims     the claims of the token
     * @param signingKey the RSA key to sign with
     * @return the token, signed with that key over that header
     */
    static String signedWithHeader(String headerJson, Map<String, Object> claims, PrivateKey signingKey) {
        String payload = signed(claims, null).split("\\.")[1];
        String signingInput = base64Url(headerJson.getBytes(StandardCharsets.UTF_8)) + "." + payload;
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(signingKey);
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + base64Url(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign the test token", e);
        }
    }

    /**
     * Asserts that the call is refused as a token type mismatch and counted once.
     *
     * @param validator the validator the call goes to
     * @param call      the call of an entry point
     * @return the refusal, for a test that also reads its message
     */
    static TokenValidationException assertTypeMismatch(TokenValidator validator, Executable call) {
        TokenValidationException refused = assertThrows(TokenValidationException.class, call,
                "A typ that names another kind, or is not the expected type, should be refused");

        assertEquals(EventType.TOKEN_TYPE_MISMATCH, refused.getEventType(), "The refusal should name the token type");
        assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.TOKEN_TYPE_MISMATCH),
                "The refusal should be counted once");
        return refused;
    }

    static void assertSubject(String subject, TokenContent content) {
        assertEquals(Optional.of(subject), content.getSubject(), "The returned token should carry the subject");
    }

    static String base64Url(byte[] data) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }
}
