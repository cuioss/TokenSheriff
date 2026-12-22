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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the native JSON claim types of the session-info view ({@code SESSION-10}) over the shipped
 * projection, {@link SessionInfoClaimSource#validated}: a signed ID token is validated by a real
 * {@link TokenValidator} and read through its native-claims view, so an array stays an array, a number a
 * number, a boolean a boolean and an object an object — and a token that does not validate discloses
 * nothing.
 */
@EnableTestLogger
@DisplayName("SessionInfoView native claim types")
class SessionInfoNativeTypesTest {

    private static final String KEY_ID = "session-info-key";
    private static final String AUDIENCE = "session-info-client";
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    private static KeyPair keyPair;
    private static TokenValidator tokenValidator;

    private final CookieSeamFixture fixture = new CookieSeamFixture();

    @BeforeAll
    static void createValidator() throws GeneralSecurityException {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        keyPair = generator.generateKeyPair();
        RSAPublicKey publicKey = (RSAPublicKey) keyPair.getPublic();
        String jwks = "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"sig\",\"alg\":\"RS256\",\"kid\":\"" + KEY_ID
                + "\",\"n\":\"" + BASE64_URL.encodeToString(unsigned(publicKey.getModulus().toByteArray()))
                + "\",\"e\":\"" + BASE64_URL.encodeToString(unsigned(publicKey.getPublicExponent().toByteArray()))
                + "\"}]}";
        tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder().issuerIdentifier(ISS).jwksContent(jwks)
                        .expectedAudience(AUDIENCE).build())
                .build();
    }

    @AfterAll
    static void closeValidator() {
        tokenValidator.close();
    }

    /** The magnitude of a positive {@link java.math.BigInteger} without its sign byte. */
    private static byte[] unsigned(byte[] twosComplement) {
        if (twosComplement.length > 1 && twosComplement[0] == 0) {
            byte[] magnitude = new byte[twosComplement.length - 1];
            System.arraycopy(twosComplement, 1, magnitude, 0, magnitude.length);
            return magnitude;
        }
        return twosComplement;
    }

    /** A signed ID token of the session's subject that expires at {@code expiry}, with {@code members} added. */
    private static String signedIdToken(Instant expiry, String members) throws GeneralSecurityException {
        String header = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"" + KEY_ID + "\"}";
        String body = "{\"iss\":\"" + ISS + "\",\"sub\":\"" + CookieSeamFixture.SUB + "\",\"aud\":\"" + AUDIENCE
                + "\",\"iat\":" + expiry.minusSeconds(300).getEpochSecond() + ",\"exp\":" + expiry.getEpochSecond()
                + (members.isEmpty() ? "" : "," + members) + "}";
        String signingInput = BASE64_URL.encodeToString(header.getBytes(StandardCharsets.UTF_8)) + "."
                + BASE64_URL.encodeToString(body.getBytes(StandardCharsets.UTF_8));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(keyPair.getPrivate());
        signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
        return signingInput + "." + BASE64_URL.encodeToString(signature.sign());
    }

    private SessionInfoView view(List<String> allowed) {
        return new SessionInfoView(fixture.cookieBinding, new SessionInfoClaimFilter(allowed, List.of()),
                SessionInfoClaimSource.validated(tokenValidator, new IdTokenValidationBridge(tokenValidator)));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> claims(SessionInfoOutcome outcome) {
        return (Map<String, Object>) outcome.body().get(SessionInfoView.CLAIMS_MEMBER);
    }

    @Test
    @DisplayName("Should keep an array an array, a number a number, a boolean a boolean and an object an object")
    void shouldKeepNativeJsonTypes() throws Exception {
        String idToken = signedIdToken(Instant.now().plusSeconds(300), "\"groups\":[\"admin\",\"user\"],"
                + "\"auth_time\":1784800000,\"level\":2.5,\"email_verified\":true,\"name\":\"Alice\","
                + "\"address\":{\"locality\":\"Bonn\",\"codes\":[1,2]},\"single\":[\"only\"]");
        String cookie = fixture.login(loginRecord(), tokens("at-1", idToken));

        Map<String, Object> claims = claims(view(List.of("groups", "auth_time", "level", "email_verified",
                "name", "address", "single")).view(cookie, "*"));

        assertAll("native JSON types",
                () -> assertEquals(List.of("admin", "user"), claims.get("groups"), "an array stays an array"),
                () -> assertEquals(List.of("only"), claims.get("single"), "also an array of one element"),
                () -> assertInstanceOf(Number.class, claims.get("auth_time"), "a number stays a number"),
                () -> assertEquals(1_784_800_000L, ((Number) claims.get("auth_time")).longValue()),
                () -> assertEquals(2.5d, ((Number) claims.get("level")).doubleValue()),
                () -> assertEquals(Boolean.TRUE, claims.get("email_verified"), "a boolean stays a boolean"),
                () -> assertEquals("Alice", claims.get("name")),
                () -> assertInstanceOf(Map.class, claims.get("address"), "an object stays an object"),
                () -> assertEquals("Bonn", ((Map<?, ?>) claims.get("address")).get("locality")),
                () -> assertInstanceOf(List.class, ((Map<?, ?>) claims.get("address")).get("codes")));
    }

    @Test
    @DisplayName("Should disclose only the allowed claims of the validated token")
    void shouldCapValidatedClaimsByTheAllowlist() throws Exception {
        String idToken = signedIdToken(Instant.now().plusSeconds(300), "\"groups\":[\"admin\"],\"name\":\"Alice\"");
        String cookie = fixture.login(loginRecord(), tokens("at-1", idToken));

        Map<String, Object> claims = claims(view(List.of("groups")).view(cookie, "*"));

        assertEquals(Map.of("groups", List.of("admin")), claims, "iss, sub, aud, exp, iat and name stay inside");
    }

    @Test
    @DisplayName("Should disclose no claim of a token whose signature or lifetime does not validate")
    void shouldDiscloseNothingOfAnInvalidToken() throws Exception {
        String expired = signedIdToken(Instant.now().minusSeconds(3600), "\"name\":\"Alice\"");
        String valid = signedIdToken(Instant.now().plusSeconds(300), "\"name\":\"Alice\"");
        String tampered = valid.substring(0, valid.lastIndexOf('.') + 1)
                + BASE64_URL.encodeToString(new byte[256]);
        String expiredCookie = fixture.login(loginRecord(), tokens("at-1", expired));
        String tamperedCookie = fixture.login(loginRecord("sub-bob"), tokens("at-2", tampered));
        SessionInfoClaimSource source = SessionInfoClaimSource.validated(tokenValidator,
                new IdTokenValidationBridge(tokenValidator));

        assertAll("an invalid token discloses nothing",
                () -> assertThrows(TokenValidationException.class, () -> source.claims(expired)),
                () -> assertThrows(TokenValidationException.class, () -> source.claims(tampered)),
                () -> assertEquals("Alice", source.claims(valid).get("name"), "the same token, untampered, reads"),
                () -> assertEquals(Map.of(), claims(view(List.of("name")).view(expiredCookie, "*"))),
                () -> assertEquals(Map.of(), claims(view(List.of("name")).view(tamperedCookie, "*"))),
                () -> assertEquals(200, view(List.of("name")).view(expiredCookie, "*").status(),
                        "the session is live; the view still answers its metadata"));
    }

    @Test
    @DisplayName("Should validate an expired ID token once, however often the view is polled")
    void shouldValidateExpiredTokenOnce() throws Exception {
        String expired = signedIdToken(Instant.now().minusSeconds(3600), "\"name\":\"Alice\"");
        String cookie = fixture.login(loginRecord(), tokens("at-1", expired));
        SessionInfoView polled = view(List.of("name"));
        long reportedBefore = tokenValidator.getSecurityEventCounter().getCount(EventType.TOKEN_EXPIRED);

        List<SessionInfoOutcome> polls = List.of(polled.view(cookie, "*"), polled.view(cookie, "*"),
                polled.view(cookie, "*"), polled.view(cookie, "*"));

        assertAll("one validation, the same answer each time",
                () -> assertEquals(1, tokenValidator.getSecurityEventCounter().getCount(EventType.TOKEN_EXPIRED)
                        - reportedBefore, "the validator reported the expired token once"),
                () -> assertEquals(List.of(200, 200, 200, 200), polls.stream().map(SessionInfoOutcome::status).toList()),
                () -> assertEquals(List.of(Map.of(), Map.of(), Map.of(), Map.of()),
                        polls.stream().map(SessionInfoNativeTypesTest::claims).toList()));
    }

    @Test
    @DisplayName("Should validate a token refused for another reason than expiry again each time")
    void shouldValidateTamperedTokenEachTime() throws Exception {
        String valid = signedIdToken(Instant.now().plusSeconds(300), "\"name\":\"Alice\"");
        String tampered = valid.substring(0, valid.lastIndexOf('.') + 1)
                + BASE64_URL.encodeToString(new byte[256]);
        SessionInfoClaimSource source = SessionInfoClaimSource.validated(tokenValidator,
                new IdTokenValidationBridge(tokenValidator));

        TokenValidationException first = assertThrows(TokenValidationException.class, () -> source.claims(tampered));
        TokenValidationException second = assertThrows(TokenValidationException.class, () -> source.claims(tampered));

        assertAll("not remembered: only expiry is final",
                () -> assertNotEquals(EventType.TOKEN_EXPIRED, first.getEventType()),
                () -> assertEquals(first.getEventType(), second.getEventType(),
                        "the validator's own refusal again, not the remembered expiry"),
                () -> assertEquals("Alice", source.claims(valid).get("name")));
    }

    @Test
    @DisplayName("Should hand out claims no caller can modify")
    void shouldAnswerUnmodifiableClaims() throws Exception {
        String idToken = signedIdToken(Instant.now().plusSeconds(300), "\"groups\":[\"admin\"]");
        String cookie = fixture.login(loginRecord(), tokens("at-1", idToken));

        Map<String, Object> claims = claims(view(List.of("groups")).view(cookie, "*"));
        List<?> groups = (List<?>) claims.get("groups");

        assertAll("unmodifiable",
                () -> assertThrows(UnsupportedOperationException.class, () -> claims.put("x", "y")),
                () -> assertThrows(UnsupportedOperationException.class, groups::clear));
    }

    @Test
    @DisplayName("Should refuse an absent validator or bridge")
    void shouldRefuseAbsentCollaborators() {
        IdTokenValidationBridge bridge = new IdTokenValidationBridge(tokenValidator);

        assertAll("null guards",
                () -> assertThrows(NullPointerException.class, () -> SessionInfoClaimSource.validated(null, bridge)),
                () -> assertThrows(NullPointerException.class,
                        () -> SessionInfoClaimSource.validated(tokenValidator, null)));
    }
}
