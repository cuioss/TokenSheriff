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
package de.cuioss.sheriff.token.client.logout;

import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenCheck;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.Signature;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests {@link BackChannelLogoutHandler}, {@link BackChannelLogoutResult} and {@link LogoutSessionSelector}
 * ({@code CLIENT-35}) over logout tokens signed with the validation test-jar's default RS256 key and
 * validated by a real {@link LogoutTokenValidator}.
 */
@DisplayName("BackChannelLogoutHandler maps validated logout tokens to session selectors")
class BackChannelLogoutHandlerTest {

    private static final String ISSUER = "https://backchannel-issuer.example.com";
    private static final String OTHER_ISSUER = "https://other-backchannel-issuer.example.com";
    private static final String AUDIENCE = "backchannel-client";
    private static final String SUBJECT = "subject-7f3a9c";
    private static final String SESSION_ID = "session-4b2e81";
    private static final Duration WINDOW = Duration.ofMinutes(5);
    private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private TokenValidator tokenValidator;
    private BackChannelLogoutHandler handler;

    @BeforeEach
    void setUp() {
        tokenValidator = TokenValidator.builder()
                .issuerConfig(issuerConfig(ISSUER))
                .issuerConfig(issuerConfig(OTHER_ISSUER))
                .build();
        handler = new BackChannelLogoutHandler(logoutValidator(tokenValidator));
    }

    @AfterEach
    void tearDown() {
        tokenValidator.close();
    }

    @Nested
    @DisplayName("Accepted logout tokens")
    class Accepted {

        @Test
        @DisplayName("sid and sub present select the one session by issuer and sid, and carry the sub")
        void shouldSelectSessionWhenSidAndSubPresent() {
            BackChannelLogoutResult result = handler.handle(signed(claims("jti-sid-sub")));

            assertTrue(result.isAccepted(), () -> "expected acceptance but was " + result);
            assertEquals(Optional.empty(), result.getFailedCheck());
            assertEquals(Optional.of(new LogoutSessionSelector.BySession(ISSUER, SESSION_ID, SUBJECT)),
                    result.getSelector());
        }

        @Test
        @DisplayName("sid present without sub selects the one session by issuer and sid")
        void shouldSelectSessionWhenOnlySidPresent() {
            Map<String, String> members = claims("jti-sid-only");
            members.remove("sub");

            BackChannelLogoutResult result = handler.handle(signed(members));

            assertTrue(result.isAccepted(), () -> "expected acceptance but was " + result);
            assertEquals(Optional.of(new LogoutSessionSelector.BySession(ISSUER, SESSION_ID)), result.getSelector());
        }

        @Test
        @DisplayName("sub present without sid selects every session of issuer and sub")
        void shouldSelectAllSessionsOfSubjectWhenSidAbsent() {
            Map<String, String> members = claims("jti-sub-only");
            members.remove("sid");

            BackChannelLogoutResult result = handler.handle(signed(members));

            assertTrue(result.isAccepted(), () -> "expected acceptance but was " + result);
            assertEquals(Optional.empty(), result.getFailedCheck());
            assertEquals(Optional.of(new LogoutSessionSelector.BySubject(ISSUER, SUBJECT)), result.getSelector());
        }
    }

    @Nested
    @DisplayName("Refused logout tokens pass the validator's check through")
    class Refused {

        @Test
        @DisplayName("a tampered signature is refused as SIGNATURE")
        void shouldPassThroughSignatureRefusal() {
            String token = signed(claims("jti-tampered"));
            String tampered = token.substring(0, token.length() - 4)
                    + (token.endsWith("AAAA") ? "BBBB" : "AAAA");

            assertRefused(LogoutTokenCheck.SIGNATURE, handler.handle(tampered));
        }

        @Test
        @DisplayName("a token of another trusted issuer is refused as ISSUER")
        void shouldPassThroughIssuerRefusal() {
            Map<String, String> members = claims("jti-other-issuer");
            members.put("iss", quoted(OTHER_ISSUER));

            assertRefused(LogoutTokenCheck.ISSUER, handler.handle(signed(members)));
        }

        @Test
        @DisplayName("a token for another audience is refused as AUDIENCE")
        void shouldPassThroughAudienceRefusal() {
            Map<String, String> members = claims("jti-other-audience");
            members.put("aud", quoted("another-client"));

            assertRefused(LogoutTokenCheck.AUDIENCE, handler.handle(signed(members)));
        }

        @Test
        @DisplayName("a second delivery of the same jti is refused as REPLAYED by the validator's own guard")
        void shouldPassThroughReplayRefusal() {
            String token = signed(claims("jti-replayed"));

            BackChannelLogoutResult first = handler.handle(token);
            BackChannelLogoutResult second = handler.handle(token);

            assertTrue(first.isAccepted(), () -> "the first delivery must be accepted but was " + first);
            assertRefused(LogoutTokenCheck.REPLAYED, second);
        }

        @Test
        @DisplayName("a null token is refused as SIGNATURE")
        void shouldRefuseNullTokenAsSignature() {
            assertRefused(LogoutTokenCheck.SIGNATURE, handler.handle(null));
        }

        @Test
        @DisplayName("a blank token is refused as SIGNATURE")
        void shouldRefuseBlankTokenAsSignature() {
            assertRefused(LogoutTokenCheck.SIGNATURE, handler.handle("  "));
        }
    }

    @Nested
    @DisplayName("Construction and value contracts")
    class Contracts {

        @Test
        @DisplayName("the constructor rejects a null validator")
        void shouldRejectNullValidator() {
            assertThrows(NullPointerException.class, () -> new BackChannelLogoutHandler(null));
        }

        @Test
        @DisplayName("selector components are null-rejected")
        void shouldRejectNullSelectorComponents() {
            assertAll(
                    () -> assertThrows(NullPointerException.class,
                            () -> new LogoutSessionSelector.BySession(null, SESSION_ID)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new LogoutSessionSelector.BySession(ISSUER, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new LogoutSessionSelector.BySubject(null, SUBJECT)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new LogoutSessionSelector.BySubject(ISSUER, null)));
        }

        @Test
        @DisplayName("toString of results and selectors names the outcome only, never a claim value")
        void shouldNotLeakClaimValuesInToString() {
            Map<String, String> subjectOnly = claims("jti-to-string-sub");
            subjectOnly.remove("sid");
            BackChannelLogoutResult bySession = handler.handle(signed(claims("jti-to-string-sid")));
            BackChannelLogoutResult bySubject = handler.handle(signed(subjectOnly));
            BackChannelLogoutResult refused = handler.handle(null);

            List<String> rendered = List.of(bySession.toString(), bySubject.toString(), refused.toString(),
                    bySession.getSelector().orElseThrow().toString(),
                    bySubject.getSelector().orElseThrow().toString());

            for (String text : rendered) {
                assertAll(text,
                        () -> assertFalse(text.contains(ISSUER), "issuer leaked"),
                        () -> assertFalse(text.contains(SUBJECT), "subject leaked"),
                        () -> assertFalse(text.contains(SESSION_ID), "session id leaked"),
                        () -> assertFalse(text.contains("jti-to-string"), "jti leaked"));
            }
            assertEquals("BackChannelLogoutResult(accepted)", bySession.toString());
            assertEquals("BackChannelLogoutResult(refused=SIGNATURE)", refused.toString());
            assertEquals("LogoutSessionSelector(bySession)", bySession.getSelector().orElseThrow().toString());
            assertEquals("LogoutSessionSelector(bySubject)", bySubject.getSelector().orElseThrow().toString());
        }
    }

    private static void assertRefused(LogoutTokenCheck expected, BackChannelLogoutResult result) {
        assertFalse(result.isAccepted(), () -> "expected refusal as " + expected + " but was " + result);
        assertEquals(Optional.of(expected), result.getFailedCheck());
        assertEquals(Optional.empty(), result.getSelector(), "a refused token must carry no selector");
    }

    private static LogoutTokenValidator logoutValidator(TokenValidator tokenValidator) {
        return LogoutTokenValidator.builder()
                .tokenValidator(tokenValidator)
                .expectedIssuer(ISSUER)
                .expectedAudience(AUDIENCE)
                .freshnessWindow(WINDOW)
                .replayGuardCapacity(16)
                .clock(CLOCK)
                .build();
    }

    private static IssuerConfig issuerConfig(String issuer) {
        return IssuerConfig.builder()
                .issuerIdentifier(issuer)
                .expectedAudience(AUDIENCE)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks())
                .build();
    }

    /**
     * @return mutable members of a logout token that passes every check, each value as literal JSON text
     */
    private static Map<String, String> claims(String jwtId) {
        Map<String, String> members = new LinkedHashMap<>();
        members.put("iss", quoted(ISSUER));
        members.put("sub", quoted(SUBJECT));
        members.put("sid", quoted(SESSION_ID));
        members.put("aud", quoted(AUDIENCE));
        members.put("iat", String.valueOf(NOW.getEpochSecond()));
        members.put("exp", String.valueOf(NOW.plusSeconds(120).getEpochSecond()));
        members.put("jti", quoted(jwtId));
        members.put("events", "{" + quoted(LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT) + ":{}}");
        return members;
    }

    /**
     * Signs a payload written as literal JSON with the default RS256 test key and {@code typ: logout+jwt}.
     */
    private static String signed(Map<String, String> members) {
        String header = "{\"alg\":\"RS256\",\"kid\":" + quoted(InMemoryKeyMaterialHandler.DEFAULT_KEY_ID)
                + ",\"typ\":\"logout+jwt\"}";
        String payload = members.entrySet().stream()
                .map(member -> quoted(member.getKey()) + ":" + member.getValue())
                .collect(Collectors.joining(",", "{", "}"));
        String signingInput = base64Url(header) + "." + base64Url(payload);
        try {
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(InMemoryKeyMaterialHandler.getDefaultPrivateKey());
            signer.update(signingInput.getBytes(StandardCharsets.US_ASCII));
            return signingInput + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(signer.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign the test logout token", e);
        }
    }

    private static String quoted(String text) {
        return "\"" + text + "\"";
    }

    private static String base64Url(String json) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }
}
