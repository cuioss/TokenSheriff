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

import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.validation.TokenKindFixture.*;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry.CREATE_ACCESS_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry.CREATE_ID_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.*;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Setting.EXPECTS_AT_JWT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Setting.NOT_SET;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Verdict.*;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Hands each kind of token to {@link TokenValidator#createAccessToken(AccessTokenRequest)} and to
 * {@link TokenValidator#createIdToken(IdTokenRequest)}, without and with an expected token type, and states the
 * verdict of every cell.
 * <p>
 * A {@code typ} header that names another kind is refused as {@link EventType#TOKEN_TYPE_MISMATCH}, whether or not
 * an expected token type is configured. The expected token type applies to access tokens only. The spellings of
 * a {@code typ} are stated by {@link TokenKindSpellingTest}, and the header that is judged by
 * {@link TokenKindHeaderLayerTest}. A logout token is refused without a {@code typ} as well, by the member of its
 * {@code events} claim that OpenID Connect Back-Channel Logout 1.0, section 2.4, requires of it.
 * <p>
 * The cells marked {@link Verdict#ACCEPTED_KNOWN_LIMIT} accept a token of the other kind: a {@code typ} of
 * {@code JWT} and an absent {@code typ} name no kind, and nothing else is compared. This is the limit of the token
 * substitution control that {@code doc/validation/threat-model.adoc} names in row S5 (finding SA-1 of the security
 * review). A change that tells these tokens apart changes the verdict of those cells.
 * <p>
 * Every issuer of this matrix expects one audience of both kinds. {@link TokenKindAudienceMatrixTest} states the
 * same cells for an issuer that expects an audience per kind, where the cells of the known limit are refused, and
 * for one that requires a claim of an access token, where they are refused at {@code createAccessToken} only: an
 * access token still passes as an ID token there.
 */
@EnableGeneratorController
@DisplayName("Token kinds against createAccessToken and createIdToken")
class TokenKindMatrixTest {

    private static final List<Cell> CELLS = List.of(
            new Cell(ACCESS_TOKEN_AT_JWT, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_AT_JWT, NOT_SET, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(ACCESS_TOKEN_JWT, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, NOT_SET, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, NOT_SET, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(WITHOUT_TYP, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(WITHOUT_TYP, NOT_SET, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(LOGOUT_TOKEN, NOT_SET, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(LOGOUT_TOKEN, NOT_SET, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(DPOP_PROOF, NOT_SET, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(DPOP_PROOF, NOT_SET, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(SECURITY_EVENT_TOKEN, NOT_SET, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(SECURITY_EVENT_TOKEN, NOT_SET, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(INTROSPECTION_RESPONSE, NOT_SET, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(INTROSPECTION_RESPONSE, NOT_SET, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(ACCESS_TOKEN_AT_JWT, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_AT_JWT, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(ACCESS_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_NOT_EXPECTED_TYPE),
            new Cell(ACCESS_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_NOT_EXPECTED_TYPE),
            new Cell(ID_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(WITHOUT_TYP, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_NOT_EXPECTED_TYPE),
            new Cell(WITHOUT_TYP, EXPECTS_AT_JWT, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(LOGOUT_TOKEN, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(LOGOUT_TOKEN, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(DPOP_PROOF, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(DPOP_PROOF, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(SECURITY_EVENT_TOKEN, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(SECURITY_EVENT_TOKEN, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED_OTHER_KIND),
            new Cell(INTROSPECTION_RESPONSE, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED_OTHER_KIND),
            new Cell(INTROSPECTION_RESPONSE, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED_OTHER_KIND));

    private final List<TokenValidator> validators = new ArrayList<>();

    @AfterEach
    void closeValidators() {
        validators.forEach(TokenValidator::close);
    }

    @Test
    @DisplayName("The matrix states a verdict for every kind, setting and entry point, once")
    void shouldStateEveryCellOnce() {
        Set<List<Object>> expected = new HashSet<>();
        for (Kind kind : Kind.values()) {
            for (Setting setting : Setting.values()) {
                for (Entry entry : Entry.values()) {
                    expected.add(List.of(kind, setting, entry));
                }
            }
        }
        List<List<Object>> stated = CELLS.stream()
                .map(cell -> List.<Object>of(cell.kind(), cell.setting(), cell.entry()))
                .toList();

        assertEquals(expected.size(), stated.size(), "No combination should be stated twice");
        assertEquals(expected, Set.copyOf(stated), "Every combination should have one verdict");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("acceptedCells")
    @DisplayName("Accepted cells return the token")
    void shouldAcceptCell(Cell cell) {
        TokenValidator validator = validator(cell.setting().expectedTokenType);
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(cell.kind().claims(subject), cell.kind().typ);

        TokenContent content = assertDoesNotThrow(() -> cell.entry().call(validator, token), cell.verdict().reason);

        assertSubject(subject, content);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedCells")
    @DisplayName("Refused cells count TOKEN_TYPE_MISMATCH")
    void shouldRefuseCell(Cell cell) {
        TokenValidator validator = validator(cell.setting().expectedTokenType);
        String token = signed(cell.kind().claims(Generators.letterStrings(8, 16).next()), cell.kind().typ);

        assertTypeMismatch(validator, () -> cell.entry().call(validator, token));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedCells")
    @DisplayName("Refused cells name the rule that refused: the kind that was expected, or the expected token type")
    void shouldNameRuleThatRefusedCell(Cell cell) {
        TokenValidator validator = validator(cell.setting().expectedTokenType);
        String token = signed(cell.kind().claims(Generators.letterStrings(8, 16).next()), cell.kind().typ);
        String expected = cell.verdict() == REFUSED_OTHER_KIND
                ? cell.entry().expectedKind
                : cell.setting().expectedTokenType;

        TokenValidationException refused = assertTypeMismatch(validator, () -> cell.entry().call(validator, token));

        assertEquals("Token type '%s' does not match expected type '%s'"
                .formatted(cell.kind().typ == null ? "(missing)" : cell.kind().typ, expected),
                refused.getMessage(), "The message should name the rule that refused");
    }

    @ParameterizedTest(name = "claims of {0} without typ through {1}")
    @MethodSource("kindsAndEntries")
    @DisplayName("The claims of every kind but the logout token pass both entry points, so a refusal comes from the typ")
    void shouldAcceptClaimsOfEveryKindWithoutTyp(Kind kind, Entry entry) {
        TokenValidator validator = validator(null);
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(kind.claims(subject), null);

        TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token),
                "control: without typ the claims of this kind are accepted");

        assertSubject(subject, content);
    }

    @ParameterizedTest(name = "claims of a logout token without typ through {0}")
    @EnumSource(Entry.class)
    @DisplayName("The claims of a logout token are refused without a typ too: its events claim names the kind")
    void shouldRefuseClaimsOfLogoutTokenWithoutTyp(Entry entry) {
        TokenValidator validator = validator(null);
        String token = signed(LOGOUT_TOKEN.claims(Generators.letterStrings(8, 16).next()), null);

        TokenValidationException refused = assertTypeMismatch(validator, () -> entry.call(validator, token));

        assertEquals("Token type 'logout token (events claim)' does not match expected type '%s'"
                .formatted(entry.expectedKind), refused.getMessage(), "The message should name the events claim");
    }

    static Stream<Cell> acceptedCells() {
        return CELLS.stream().filter(cell -> !cell.verdict().refused);
    }

    static Stream<Cell> refusedCells() {
        return CELLS.stream().filter(cell -> cell.verdict().refused);
    }

    static Stream<Arguments> kindsAndEntries() {
        return Stream.of(Kind.values()).filter(kind -> kind != LOGOUT_TOKEN).flatMap(kind -> Stream.of(Entry.values())
                .map(entry -> Arguments.of(kind, entry)));
    }

    private TokenValidator validator(@Nullable String expectedTokenType) {
        TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig(expectedTokenType)).build();
        validators.add(validator);
        return validator;
    }

    /**
     * The kinds of token of the matrix, each with the {@code typ} header and the claims it carries. Every kind is
     * signed by the issuer and, but for the logout token, passes the claim checks of both entry points, so the
     * cells differ in the {@code typ} alone.
     */
    enum Kind {

        ACCESS_TOKEN_AT_JWT("at+jwt"),
        ACCESS_TOKEN_JWT("JWT"),
        ID_TOKEN_JWT("JWT"),
        WITHOUT_TYP(null),
        LOGOUT_TOKEN("logout+jwt"),
        /**
         * A token of the issuer that names the type of a DPoP proof. A proof a client made is signed with the
         * client's key and has no issuer, so it is refused before the type is judged.
         */
        DPOP_PROOF("dpop+jwt"),
        /**
         * A security event token (RFC 8417, section 2.3) that is no logout token: its {@code events} claim names
         * another event.
         */
        SECURITY_EVENT_TOKEN("secevent+jwt"),
        /** The response of a token introspection as a JWT (RFC 9701, section 5). */
        INTROSPECTION_RESPONSE("token-introspection+jwt");

        final @Nullable String typ;

        Kind(@Nullable String typ) {
            this.typ = typ;
        }

        Map<String, Object> claims(String subject) {
            Instant now = Instant.now();
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put(ClaimName.ISSUER.getName(), ISSUER);
            claims.put(ClaimName.SUBJECT.getName(), subject);
            claims.put(ClaimName.AUDIENCE.getName(), AUDIENCE);
            claims.put(ClaimName.ISSUED_AT.getName(), now.getEpochSecond());
            claims.put(ClaimName.EXPIRATION.getName(), now.plusSeconds(300).getEpochSecond());
            switch (this) {
                case ACCESS_TOKEN_AT_JWT, ACCESS_TOKEN_JWT -> {
                    claims.put(ClaimName.AUTHORIZED_PARTY.getName(), AUDIENCE);
                    claims.put("scope", "openid profile");
                    claims.put("jti", Generators.letterStrings(8, 16).next());
                }
                case ID_TOKEN_JWT -> {
                    claims.put(ClaimName.AUTHORIZED_PARTY.getName(), AUDIENCE);
                    claims.put("nonce", Generators.letterStrings(8, 16).next());
                    claims.put("auth_time", now.getEpochSecond());
                }
                case LOGOUT_TOKEN -> {
                    claims.put("jti", Generators.letterStrings(8, 16).next());
                    claims.put("sid", Generators.letterStrings(8, 16).next());
                    claims.put("events", Map.of("http://schemas.openid.net/event/backchannel-logout", Map.of()));
                }
                case DPOP_PROOF -> {
                    claims.put("jti", Generators.letterStrings(8, 16).next());
                    claims.put("htm", "GET");
                    claims.put("htu", "https://api.example.com/resource");
                }
                case SECURITY_EVENT_TOKEN -> {
                    claims.put("jti", Generators.letterStrings(8, 16).next());
                    claims.put("events", Map.of("https://schemas.openid.net/secevent/risc/event-type/account-disabled",
                            Map.of("reason", "hijacking")));
                }
                case INTROSPECTION_RESPONSE -> claims.put("token_introspection",
                        Map.of("active", true, "scope", "openid profile"));
                case WITHOUT_TYP -> {
                    // the registered claims alone: nothing tells which kind this token is
                }
            }
            return claims;
        }
    }

    /** The issuer's {@code expectedTokenType}. */
    enum Setting {

        NOT_SET(null),
        EXPECTS_AT_JWT("at+jwt");

        final @Nullable String expectedTokenType;

        Setting(@Nullable String expectedTokenType) {
            this.expectedTokenType = expectedTokenType;
        }
    }

    /** The entry point a token is handed to. */
    enum Entry {

        CREATE_ACCESS_TOKEN("access token",
            (validator, token) -> validator.createAccessToken(AccessTokenRequest.of(token))),
        CREATE_ID_TOKEN("ID token", (validator, token) -> validator.createIdToken(IdTokenRequest.of(token)));

        /** The kind of token the entry point expects, as a refusal of another kind names it. */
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

    /** The verdict of a cell, with the reason it is the contract. */
    enum Verdict {

        ACCEPTED(false, "the token is of the kind the entry point expects, and its typ fits the configuration"),
        ACCEPTED_KNOWN_LIMIT(false, "known limit of the token substitution control (SA-1): a typ of JWT or no"
                + " typ names no kind, so a token of the other kind passes"),
        /** Refused by the rule that holds with or without a setting. */
        REFUSED_OTHER_KIND(true, "the typ names another kind of token than the entry point expects"),
        /** Refused by the issuer's expected token type, which applies to access tokens only. */
        REFUSED_NOT_EXPECTED_TYPE(true, "the typ is not the type the issuer expects of an access token");

        private final boolean refused;
        private final String reason;

        Verdict(boolean refused, String reason) {
            this.refused = refused;
            this.reason = reason;
        }
    }

    /**
     * One cell of the matrix.
     *
     * @param kind    the kind of token
     * @param setting the issuer's expected token type
     * @param entry   the entry point the token is handed to
     * @param verdict the verdict the entry point reaches
     */
    record Cell(Kind kind, Setting setting, Entry entry, Verdict verdict) {

        @Override
        public String toString() {
            return "%s through %s, expected token type %s: %s".formatted(kind, entry, setting, verdict);
        }
    }
}
