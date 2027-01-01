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
package de.cuioss.sheriff.token.validation.dpop;

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.pipeline.SignatureTemplateManager;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link DpopProofValidator} tests at the edges of the time window of a proof (RFC 9449 section 4.3), with a
 * clock that stands still: the last accepted and the first refused second on both sides.
 */
@EnableTestLogger
@DisplayName("The time window of a DPoP proof")
class DpopProofTimeWindowTest extends DpopProofValidatorSupport {

    private static final String ACCESS_TOKEN = "some.access.token";
    private static final String REQUEST_URI = "https://resource.example.org/protectedresource";
    /** Just before the next second, so that a comparison in milliseconds would show. */
    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00.999Z");

    @ParameterizedTest(name = "max age {0} s, skew {1} s: iat {2} s from now")
    @CsvSource({"300, 60, -300", "300, 60, 60", "300, 60, 0", "60, 120, -60", "60, 120, 120", "60, 0, 0"})
    @DisplayName("Should accept the last second of the window")
    void shouldAcceptEdge(long maxAge, int clockSkew, long offset) {
        assertDoesNotThrow(() -> validate(maxAge, clockSkew, offset));
    }

    @ParameterizedTest(name = "max age {0} s, skew {1} s: iat {2} s from now")
    @CsvSource({"300, 60, -301", "300, 60, 61", "60, 120, -61", "60, 120, 121", "60, 0, 1"})
    @DisplayName("Should refuse the first second outside the window")
    void shouldRefuseBeyondEdge(long maxAge, int clockSkew, long offset) {
        var refusal = assertThrows(TokenValidationException.class, () -> validate(maxAge, clockSkew, offset));

        assertEquals(EventType.DPOP_PROOF_EXPIRED, refusal.getEventType());
    }

    private void validate(long maxAge, int clockSkew, long offset) {
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(TEST_ISSUER)
                .dpopConfig(DpopConfig.builder().proofMaxAgeSeconds(maxAge).build())
                .clockSkewSeconds(clockSkew)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks())
                .audienceValidationDisabled(true)
                .build();
        var atFixedTime = new DpopProofValidator(issuerConfig, new SecurityEventCounter(), replayProtection,
                new SignatureTemplateManager(issuerConfig.getAlgorithmPreferences()), ParserConfig.builder().build(),
                new DslJson<>(new DslJson.Settings<>()), Clock.fixed(NOW, ZoneOffset.UTC));
        var jwkMap = rsaPublicKeyToJwkMap((RSAPublicKey) FIXTURE_KEY_PAIR.getPublic());
        String proof = buildDpopProofInternalWithHtuHtm(FIXTURE_KEY_PAIR, jwkMap, "RS256", "dpop+jwt",
                UUID.randomUUID().toString(), NOW.getEpochSecond() + offset, computeAth(ACCESS_TOKEN), "GET",
                REQUEST_URI);
        var request = new AccessTokenRequest(ACCESS_TOKEN, Map.of("dpop", List.of(proof)), REQUEST_URI, "GET");
        atFixedTime.validate(request, createAccessTokenJwt(JwkThumbprintUtil.computeThumbprint(jwkMap)), ACCESS_TOKEN);
    }
}
