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
package de.cuioss.sheriff.token.validation.pipeline;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A signed token has one accepted spelling (RFC 7515 section 2, "with all trailing '=' characters omitted"),
 * and an {@code exp} at the edge of the calendar is judged like every other.
 */
@EnableTestLogger
@DisplayName("Spelling and extreme values of a signed token")
class TokenSpellingTest {

    private static final String ISSUER = "https://spelling-test.example.com";

    private final TokenValidator validator = TokenValidator.builder()
            .issuerConfig(IssuerConfig.builder()
                    .issuerIdentifier(ISSUER)
                    .audienceValidationDisabled(true)
                    .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks())
                    .build())
            .build();

    @AfterEach
    void tearDown() {
        validator.close();
    }

    @Test
    @DisplayName("Should accept the token without padding")
    void shouldAcceptUnpaddedToken() {
        var request = AccessTokenRequest.of(token(Instant.now().plusSeconds(300).getEpochSecond(), false, false));

        assertDoesNotThrow(() -> validator.createAccessToken(request));
    }

    @ParameterizedTest(name = "padded header {0}, payload {1}, signature {2}")
    @CsvSource({
            "true, false, false, FAILED_TO_DECODE_JWT",
            "false, true, false, FAILED_TO_DECODE_JWT",
            "false, false, true, SIGNATURE_VALIDATION_FAILED"
    })
    @DisplayName("Should refuse padding in every part, also when the signature covers it")
    void shouldRefusePaddedPart(boolean header, boolean payload, boolean signature, EventType expected) {
        String token = token(Instant.now().plusSeconds(300).getEpochSecond(), header, payload)
                + (signature ? "==" : "");
        var request = AccessTokenRequest.of(token);

        var refusal = assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));

        assertAll(
                () -> assertEquals(expected, refusal.getEventType()),
                () -> assertEquals(1, validator.getSecurityEventCounter().getCount(expected)));
    }

    @Test
    @DisplayName("Should judge an exp at the largest date as not expired, on the first call and from the cache")
    void shouldAcceptLargestExpiration() {
        long largest = largestEpochSecond();
        var request = AccessTokenRequest.of(token(largest, false, false));

        assertAll(
                () -> assertEquals(largest, validator.createAccessToken(request).getExpirationDateTime().toEpochSecond()),
                () -> assertDoesNotThrow(() -> validator.createAccessToken(request)),
                () -> assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_CACHE_HIT)));
    }

    @ParameterizedTest
    @ValueSource(longs = {1L, 31622400L, 9223340480089942007L})
    @DisplayName("Should refuse an exp beyond the largest date with a typed error")
    void shouldRefuseExpirationBeyondTheCalendar(long beyond) {
        var request = AccessTokenRequest.of(token(largestEpochSecond() + beyond, false, false));

        assertThrows(TokenValidationException.class, () -> validator.createAccessToken(request));
    }

    private static long largestEpochSecond() {
        return OffsetDateTime.of(LocalDateTime.MAX, ZoneId.systemDefault().getRules().getOffset(LocalDateTime.MAX))
                .toEpochSecond();
    }

    /** Signs the token itself, because no token library writes padding. */
    private static String token(long expiration, boolean padHeader, boolean padPayload) {
        String header = encode("{\"alg\":\"RS256\",\"kid\":\"%s\"%s}", InMemoryKeyMaterialHandler.DEFAULT_KEY_ID,
                padHeader);
        String payload = encode("{\"iss\":\"" + ISSUER + "\",\"sub\":\"subject\",\"iat\":"
                + Instant.now().getEpochSecond() + ",\"exp\":%s%s}", String.valueOf(expiration), padPayload);
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(InMemoryKeyMaterialHandler.getDefaultPrivateKey());
            signer.update((header + "." + payload).getBytes(StandardCharsets.US_ASCII));
            return header + "." + payload + "."
                    + Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Fills the JSON with blanks to a length that gives two characters of padding. */
    private static String encode(String json, String value, boolean padded) {
        int missing = (4 - json.formatted(value, "").length() % 3) % 3;
        byte[] octets = json.formatted(value, " ".repeat(missing)).getBytes(StandardCharsets.UTF_8);
        String encoded = Base64.getUrlEncoder().encodeToString(octets);
        assertTrue(encoded.endsWith("=="), encoded);
        return padded ? encoded : encoded.substring(0, encoded.length() - 2);
    }
}
