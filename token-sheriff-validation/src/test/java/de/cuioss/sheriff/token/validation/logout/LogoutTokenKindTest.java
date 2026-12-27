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
package de.cuioss.sheriff.token.validation.logout;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.validation.logout.LogoutTokenValidatorSupport.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A logout token is no ID token and no access token, also when its header names no type.
 * <p>
 * OpenID Connect Back-Channel Logout 1.0, section 2.4, requires the member
 * {@code http://schemas.openid.net/event/backchannel-logout} in the {@code events} claim of a logout token and
 * only recommends the type {@code logout+jwt}. {@link TokenValidator#createIdToken} and
 * {@link TokenValidator#createAccessToken} therefore refuse a verified token that carries the member, whatever its
 * {@code typ}. {@link LogoutTokenValidator} verifies the signature only and still accepts the token.
 * <p>
 * Verifies requirement:
 * <a href="../../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.6">VALIDATION-8.6: Token Type Header Validation</a>
 */
@EnableTestLogger
@DisplayName("A logout token against createIdToken, createAccessToken and the logout token validator")
class LogoutTokenKindTest {

    private static final String OTHER_EVENT = "https://schemas.openid.net/secevent/risc/event-type/account-disabled";

    private TokenValidator tokenValidator;

    @BeforeEach
    void setUp() {
        tokenValidator = newTokenValidator();
    }

    @AfterEach
    void tearDown() {
        tokenValidator.close();
    }

    static Stream<Arguments> entriesAndTypes() {
        return Stream.of(Entry.values()).flatMap(entry -> Stream.of(
                Arguments.of(entry, null),
                Arguments.of(entry, "JWT"),
                Arguments.of(entry, "x-provider+jwt")));
    }

    @ParameterizedTest(name = "typ {1} through {0}")
    @MethodSource("entriesAndTypes")
    @DisplayName("An otherwise valid logout token whose typ names no kind is refused (Back-Channel Logout 1.0 section 2.4)")
    void shouldRefuseLogoutTokenWithoutLogoutType(Entry entry, @Nullable String typ) {
        String logoutToken = signed(validClaims(), typ);

        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> entry.call(tokenValidator, logoutToken), "A logout token should be no " + entry.expectedKind);

        String message = "Token type 'logout token (events claim)' does not match expected type '%s'"
                .formatted(entry.expectedKind);
        assertAll("refusal of a logout token",
                () -> assertEquals(EventType.TOKEN_TYPE_MISMATCH, refused.getEventType()),
                () -> assertEquals(message, refused.getMessage()),
                () -> assertEquals(1, tokenValidator.getSecurityEventCounter().getCount(EventType.TOKEN_TYPE_MISMATCH),
                        "The refusal should be counted once"));
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                JWTValidationLogMessages.WARN.TOKEN_TYPE_MISMATCH.resolveIdentifierString() + ": " + message);
    }

    @Test
    @DisplayName("The token both entry points refuse is still accepted as a logout token")
    void shouldStillAcceptTokenAsLogoutToken() {
        String logoutToken = signed(validClaims(), null);
        LogoutTokenValidator logoutValidator = logoutValidator(tokenValidator, 16, CLOCK);
        IdTokenRequest asIdToken = IdTokenRequest.of(logoutToken);
        AccessTokenRequest asAccessToken = AccessTokenRequest.of(logoutToken);

        assertThrows(TokenValidationException.class, () -> tokenValidator.createIdToken(asIdToken));
        assertThrows(TokenValidationException.class, () -> tokenValidator.createAccessToken(asAccessToken));
        LogoutTokenValidationResult result = logoutValidator.validate(logoutToken);

        assertAll("the logout path verifies the signature only and judges the events claim itself",
                () -> assertTrue(result.isAccepted(), result::toString),
                () -> assertEquals(Optional.of("session-1"), result.getSessionId()),
                () -> assertDoesNotThrow(() -> tokenValidator.verifySignature(logoutToken),
                        "the signature-only entry leaves the kind to its caller"));
    }

    @ParameterizedTest(name = "through {0}")
    @MethodSource("entries")
    @DisplayName("Control: without the events claim the same claims pass, so the refusal comes from that claim")
    void shouldAcceptClaimsWithoutEvents(Entry entry) {
        Map<String, Object> claims = validClaims();
        claims.remove("events");
        String token = signed(claims, null);

        TokenContent content = assertDoesNotThrow(() -> entry.call(tokenValidator, token),
                "control: these claims without an events claim name no kind and are accepted as before");

        assertEquals(Optional.of("subject-1"), content.getSubject());
    }

    static Stream<Arguments> eventsWithoutTheLogoutMember() {
        return Stream.of(Entry.values()).flatMap(entry -> Stream.of(
                Arguments.of(entry, Map.of()),
                Arguments.of(entry, Map.of(OTHER_EVENT, Map.of())),
                Arguments.of(entry, Map.of("backchannel-logout", Map.of())),
                Arguments.of(entry, LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT),
                Arguments.of(entry, List.of(LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT))));
    }

    @ParameterizedTest(name = "events {1} through {0}")
    @MethodSource("eventsWithoutTheLogoutMember")
    @DisplayName("An events claim without the logout member is judged as before: it names no logout token")
    void shouldJudgeOtherEventsAsBefore(Entry entry, Object events) {
        Map<String, Object> claims = validClaims();
        claims.put("events", events);
        String token = signed(claims, null);

        TokenContent content = assertDoesNotThrow(() -> entry.call(tokenValidator, token),
                "only the member a logout token must carry names one; a security event token of another event"
                        + " without a typ is not told apart (limit named in row S5 of the threat model)");

        assertEquals(Optional.of("subject-1"), content.getSubject());
        assertEquals(0, tokenValidator.getSecurityEventCounter().getCount(EventType.TOKEN_TYPE_MISMATCH));
    }

    static Stream<Arguments> logoutMemberValues() {
        return Stream.of(Entry.values()).flatMap(entry -> Stream.of(
                Arguments.of(entry, Map.of("reason", "x")),
                Arguments.of(entry, "not-an-object"),
                Arguments.of(entry, 1),
                Arguments.of(entry, List.of()),
                Arguments.of(entry, null)));
    }

    @ParameterizedTest(name = "member value {1} through {0}")
    @MethodSource("logoutMemberValues")
    @DisplayName("The logout member is refused whatever its value, also one the logout token validator refuses")
    void shouldRefuseLogoutMemberOfAnyValue(Entry entry, @Nullable Object memberValue) {
        Map<String, Object> events = new HashMap<>();
        events.put(LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT, memberValue);
        events.put(OTHER_EVENT, Map.of());
        Map<String, Object> claims = validClaims();
        claims.put("events", events);
        String token = signed(claims, null);
        String payload = new String(Base64.getUrlDecoder().decode(token.split("\\.")[1]), StandardCharsets.UTF_8);
        assertTrue(payload.contains('"' + LogoutTokenValidator.BACKCHANNEL_LOGOUT_EVENT + "\":"),
                "the signed payload must carry the member, also with the value null: " + payload);

        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> entry.call(tokenValidator, token), "A token that carries the member should be refused");

        assertEquals(EventType.TOKEN_TYPE_MISMATCH, refused.getEventType());
    }

    static Stream<Entry> entries() {
        return Stream.of(Entry.values());
    }

    /** The entry point a token is handed to. */
    enum Entry {

        CREATE_ID_TOKEN("ID token", (validator, token) -> validator.createIdToken(IdTokenRequest.of(token))),
        CREATE_ACCESS_TOKEN("access token",
                (validator, token) -> validator.createAccessToken(AccessTokenRequest.of(token)));

        final String expectedKind;
        private final BiFunction<TokenValidator, String, TokenContent> entryPoint;

        Entry(String expectedKind, BiFunction<TokenValidator, String, TokenContent> entryPoint) {
            this.expectedKind = expectedKind;
            this.entryPoint = entryPoint;
        }

        TokenContent call(TokenValidator validator, String token) {
            return entryPoint.apply(validator, token);
        }
    }
}
