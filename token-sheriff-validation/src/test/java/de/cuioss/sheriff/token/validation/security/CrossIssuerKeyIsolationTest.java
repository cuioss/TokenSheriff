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
package de.cuioss.sheriff.token.validation.security;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidationResult;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.TypedGenerator;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.jsonwebtoken.Jwts;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Cross-issuer key isolation on the wired {@link TokenValidator}: two issuers, two keys and two key
 * ids. Each issuer accepts a token signed with its own key and refuses one that names it as
 * {@code iss} and is signed with the key of the other issuer, on every entry point that verifies a
 * signature: access token, ID token, logout token and the signature-only entry.
 * <p>
 * The forged token carries a genuine signature and the key id of the other issuer, so it is refused
 * only if the key lookup stays within the keys of the issuer the token names. A lookup that also
 * searches the keys of another issuer accepts it.
 */
@EnableTestLogger
@DisplayName("Cross-issuer key isolation: each issuer accepts its own key only")
class CrossIssuerKeyIsolationTest {

    private static final String ISSUER_A = "https://issuer-a.example.com";
    private static final String ISSUER_B = "https://issuer-b.example.com";
    private static final String KEY_A = "key-of-issuer-a";
    private static final String KEY_B = "key-of-issuer-b";

    private TokenValidator validator;

    @BeforeEach
    void setUp() {
        validator = TokenValidator.builder()
                .issuerConfig(holder(TestTokenGenerators.accessTokens(), ISSUER_A, KEY_A).getIssuerConfig())
                .issuerConfig(holder(TestTokenGenerators.accessTokens(), ISSUER_B, KEY_B).getIssuerConfig())
                .build();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    private static TestTokenHolder holder(TypedGenerator<TestTokenHolder> tokens, String issuer, String keyId) {
        return tokens.next()
                .withClaim("iss", ClaimValue.forPlainString(issuer))
                .withKeyId(keyId);
    }

    @Test
    @DisplayName("Access token: own key accepted, the key of the other issuer refused")
    void shouldIsolateAccessTokens() {
        String ofA = holder(TestTokenGenerators.accessTokens(), ISSUER_A, KEY_A).getRawToken();
        String ofB = holder(TestTokenGenerators.accessTokens(), ISSUER_B, KEY_B).getRawToken();
        AccessTokenRequest namingBSignedByA = AccessTokenRequest.of(
                holder(TestTokenGenerators.accessTokens(), ISSUER_B, KEY_A).getRawToken());
        AccessTokenRequest namingASignedByB = AccessTokenRequest.of(
                holder(TestTokenGenerators.accessTokens(), ISSUER_A, KEY_B).getRawToken());

        assertEquals(ISSUER_A, validator.createAccessToken(AccessTokenRequest.of(ofA)).getIssuer());
        assertEquals(ISSUER_B, validator.createAccessToken(AccessTokenRequest.of(ofB)).getIssuer());
        assertEquals(EventType.KEY_NOT_FOUND, assertThrows(TokenValidationException.class,
                () -> validator.createAccessToken(namingBSignedByA)).getEventType());
        assertEquals(EventType.KEY_NOT_FOUND, assertThrows(TokenValidationException.class,
                () -> validator.createAccessToken(namingASignedByB)).getEventType());
    }

    @Test
    @DisplayName("ID token: own key accepted, the key of the other issuer refused")
    void shouldIsolateIdTokens() {
        String ofA = holder(TestTokenGenerators.idTokens(), ISSUER_A, KEY_A).getRawToken();
        String ofB = holder(TestTokenGenerators.idTokens(), ISSUER_B, KEY_B).getRawToken();
        IdTokenRequest namingBSignedByA = IdTokenRequest.of(
                holder(TestTokenGenerators.idTokens(), ISSUER_B, KEY_A).getRawToken());
        IdTokenRequest namingASignedByB = IdTokenRequest.of(
                holder(TestTokenGenerators.idTokens(), ISSUER_A, KEY_B).getRawToken());

        assertEquals(ISSUER_A, validator.createIdToken(IdTokenRequest.of(ofA)).getIssuer());
        assertEquals(ISSUER_B, validator.createIdToken(IdTokenRequest.of(ofB)).getIssuer());
        assertEquals(EventType.KEY_NOT_FOUND, assertThrows(TokenValidationException.class,
                () -> validator.createIdToken(namingBSignedByA)).getEventType());
        assertEquals(EventType.KEY_NOT_FOUND, assertThrows(TokenValidationException.class,
                () -> validator.createIdToken(namingASignedByB)).getEventType());
    }

    @Test
    @DisplayName("Signature-only entry: own key accepted, the key of the other issuer refused")
    void shouldIsolateTheSignatureOnlyEntry() {
        String ofB = logoutToken(ISSUER_B, KEY_B);
        String namingBSignedByA = logoutToken(ISSUER_B, KEY_A);
        String namingASignedByB = logoutToken(ISSUER_A, KEY_B);

        assertDoesNotThrow(() -> validator.verifySignature(ofB));
        assertEquals(EventType.KEY_NOT_FOUND, assertThrows(TokenValidationException.class,
                () -> validator.verifySignature(namingBSignedByA)).getEventType());
        assertEquals(EventType.KEY_NOT_FOUND, assertThrows(TokenValidationException.class,
                () -> validator.verifySignature(namingASignedByB)).getEventType());
    }

    @Test
    @DisplayName("Logout token: own key accepted, the key of the other issuer refused")
    void shouldIsolateLogoutTokens() {
        LogoutTokenValidator logoutOfB = LogoutTokenValidator.builder()
                .tokenValidator(validator)
                .expectedIssuer(ISSUER_B)
                .expectedAudience(TestTokenHolder.TEST_AUDIENCE)
                .freshnessWindow(Duration.ofMinutes(5))
                .replayGuardCapacity(16)
                .clock(Clock.systemUTC())
                .build();

        LogoutTokenValidationResult own = logoutOfB.validate(logoutToken(ISSUER_B, KEY_B));
        LogoutTokenValidationResult foreign = logoutOfB.validate(logoutToken(ISSUER_B, KEY_A));

        assertTrue(own.isAccepted(), own::toString);
        assertFalse(foreign.isAccepted(), foreign::toString);
    }

    private static String logoutToken(String issuer, String keyId) {
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put("iss", issuer);
        claims.put("sub", "subject-1");
        claims.put("sid", "session-1");
        claims.put("aud", TestTokenHolder.TEST_AUDIENCE);
        claims.put("iat", now.getEpochSecond());
        claims.put("exp", now.plusSeconds(120).getEpochSecond());
        claims.put("jti", "jti-" + issuer + "-" + keyId);
        claims.put("events", Map.of(LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT, Map.of()));
        return Jwts.builder().header().keyId(keyId).type("logout+jwt").and()
                .claims(claims)
                .signWith(InMemoryKeyMaterialHandler.getPrivateKey(InMemoryKeyMaterialHandler.Algorithm.RS256, keyId),
                        Jwts.SIG.RS256)
                .compact();
    }
}
