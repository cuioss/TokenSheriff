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
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import io.jsonwebtoken.Jwts;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry.CREATE_ACCESS_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Entry.CREATE_ID_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.ACCESS_TOKEN_AT_JWT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.ACCESS_TOKEN_JWT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.DPOP_PROOF;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.ID_TOKEN_JWT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.LOGOUT_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Kind.WITHOUT_TYP;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Setting.EXPECTS_AT_JWT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Setting.NOT_SET;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Verdict.ACCEPTED;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Verdict.ACCEPTED_KNOWN_LIMIT;
import static de.cuioss.sheriff.token.validation.TokenKindMatrixTest.Verdict.REFUSED;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Hands each kind of token to {@link TokenValidator#createAccessToken(AccessTokenRequest)} and to
 * {@link TokenValidator#createIdToken(IdTokenRequest)}, without and with an expected token type, and states the
 * verdict of every cell.
 * <p>
 * A {@code typ} header that names another kind is refused as {@link EventType#TOKEN_TYPE_MISMATCH}, whether or not
 * an expected token type is configured. The expected token type applies to access tokens only.
 * <p>
 * The cells marked {@link Verdict#ACCEPTED_KNOWN_LIMIT} accept a token of the other kind: a {@code typ} of
 * {@code JWT} and an absent {@code typ} name no kind, and nothing else is compared. This is the limit of the token
 * substitution control that {@code doc/validation/threat-model.adoc} names in row S5 (finding SA-1 of the security
 * review). A change that tells these tokens apart changes the verdict of those cells.
 */
@EnableGeneratorController
@DisplayName("Token kinds against createAccessToken and createIdToken")
class TokenKindMatrixTest {

    private static final String ISSUER = "https://token-kind.example.com";
    private static final String AUDIENCE = "token-kind-audience";

    private static final List<Cell> CELLS = List.of(
            new Cell(ACCESS_TOKEN_AT_JWT, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_AT_JWT, NOT_SET, CREATE_ID_TOKEN, REFUSED),
            new Cell(ACCESS_TOKEN_JWT, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, NOT_SET, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, NOT_SET, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(WITHOUT_TYP, NOT_SET, CREATE_ACCESS_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(WITHOUT_TYP, NOT_SET, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(LOGOUT_TOKEN, NOT_SET, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(LOGOUT_TOKEN, NOT_SET, CREATE_ID_TOKEN, REFUSED),
            new Cell(DPOP_PROOF, NOT_SET, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(DPOP_PROOF, NOT_SET, CREATE_ID_TOKEN, REFUSED),
            new Cell(ACCESS_TOKEN_AT_JWT, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_AT_JWT, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED),
            new Cell(ACCESS_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(ACCESS_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(ID_TOKEN_JWT, EXPECTS_AT_JWT, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(WITHOUT_TYP, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(WITHOUT_TYP, EXPECTS_AT_JWT, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(LOGOUT_TOKEN, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(LOGOUT_TOKEN, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED),
            new Cell(DPOP_PROOF, EXPECTS_AT_JWT, CREATE_ACCESS_TOKEN, REFUSED),
            new Cell(DPOP_PROOF, EXPECTS_AT_JWT, CREATE_ID_TOKEN, REFUSED));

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

        assertEquals(24, stated.size(), "6 kinds, 2 settings and 2 entry points make 24 cells");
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

        assertEquals(Optional.of(subject), content.getSubject(), "The returned token should carry the subject");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedCells")
    @DisplayName("Refused cells count TOKEN_TYPE_MISMATCH")
    void shouldRefuseCell(Cell cell) {
        TokenValidator validator = validator(cell.setting().expectedTokenType);
        String token = signed(cell.kind().claims(Generators.letterStrings(8, 16).next()), cell.kind().typ);

        assertTypeMismatch(validator, cell.entry(), token);
    }

    @ParameterizedTest(name = "claims of {0} without typ through {1}")
    @MethodSource("kindsAndEntries")
    @DisplayName("The claims of every kind pass both entry points, so a refusal comes from the typ")
    void shouldAcceptClaimsOfEveryKindWithoutTyp(Kind kind, Entry entry) {
        TokenValidator validator = validator(null);
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(kind.claims(subject), null);

        TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token),
                "control: without typ the claims of this kind are accepted");

        assertEquals(Optional.of(subject), content.getSubject(), "The returned token should carry the subject");
    }

    @Nested
    @DisplayName("Spelling of the typ header")
    class Spelling {

        @ParameterizedTest(name = "typ \"{1}\" through {0}")
        @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = false, textBlock = """
                CREATE_ACCESS_TOKEN|application/logout+jwt
                CREATE_ACCESS_TOKEN|Logout+JWT
                CREATE_ACCESS_TOKEN|Application/Logout+Jwt
                CREATE_ACCESS_TOKEN|application/dpop+jwt
                CREATE_ACCESS_TOKEN|DPoP+JWT
                CREATE_ACCESS_TOKEN|Application/DPoP+Jwt
                CREATE_ACCESS_TOKEN| logout+jwt\s
                CREATE_ACCESS_TOKEN|dpop+jwt;v=1
                CREATE_ACCESS_TOKEN|application/logout+jwt ; v=1
                CREATE_ID_TOKEN|application/logout+jwt
                CREATE_ID_TOKEN|Logout+JWT
                CREATE_ID_TOKEN|Application/Logout+Jwt
                CREATE_ID_TOKEN|application/dpop+jwt
                CREATE_ID_TOKEN|DPoP+JWT
                CREATE_ID_TOKEN|Application/DPoP+Jwt
                CREATE_ID_TOKEN|application/at+jwt
                CREATE_ID_TOKEN|AT+JWT
                CREATE_ID_TOKEN|Application/At+Jwt
                CREATE_ID_TOKEN| at+jwt\s
                CREATE_ID_TOKEN|logout+jwt;v=1
                CREATE_ID_TOKEN|application/at+jwt ; v=1
                """)
        @DisplayName("The long form, another case, blanks and a parameter name the same foreign kind (RFC 7515 section 4.1.9)")
        void shouldRefuseForeignKindInEverySpelling(Entry entry, String typ) {
            TokenValidator validator = validator(null);
            String token = signed(ACCESS_TOKEN_JWT.claims(Generators.letterStrings(8, 16).next()), typ);

            assertTypeMismatch(validator, entry, token);
        }

        @ParameterizedTest(name = "typ \"{1}\" through {0}")
        @CsvSource(delimiter = '|', textBlock = """
                CREATE_ACCESS_TOKEN|jwt
                CREATE_ACCESS_TOKEN|application/jwt
                CREATE_ACCESS_TOKEN|application/at+jwt
                CREATE_ACCESS_TOKEN|text/logout+jwt
                CREATE_ACCESS_TOKEN|logout
                CREATE_ACCESS_TOKEN|logout+jwt+x
                CREATE_ACCESS_TOKEN|application/application/dpop+jwt
                CREATE_ID_TOKEN|jwt
                CREATE_ID_TOKEN|application/jwt
                CREATE_ID_TOKEN|text/at+jwt
                CREATE_ID_TOKEN|at
                CREATE_ID_TOKEN|xat+jwt
                CREATE_ID_TOKEN|application/application/logout+jwt
                """)
        @DisplayName("A typ that names none of the foreign kinds is accepted")
        void shouldAcceptOtherTyp(Entry entry, String typ) {
            TokenValidator validator = validator(null);
            String subject = Generators.letterStrings(8, 16).next();
            String token = signed(ACCESS_TOKEN_JWT.claims(subject), typ);

            TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token),
                    "only a typ that names another kind is refused; any other value passes");

            assertEquals(Optional.of(subject), content.getSubject(), "The returned token should carry the subject");
        }

        @ParameterizedTest(name = "a provider's own typ through {0}")
        @EnumSource(Entry.class)
        @DisplayName("A provider's own typ is accepted")
        void shouldAcceptProviderTyp(Entry entry) {
            TokenValidator validator = validator(null);
            String subject = Generators.letterStrings(8, 16).next();
            String token = signed(ACCESS_TOKEN_JWT.claims(subject), "x-" + Generators.letterStrings(4, 12).next());

            TokenContent content = assertDoesNotThrow(() -> entry.call(validator, token),
                    "a provider's own typ names none of the foreign kinds");

            assertEquals(Optional.of(subject), content.getSubject(), "The returned token should carry the subject");
        }

        @ParameterizedTest(name = "expected \"{0}\" accepts typ \"{1}\"")
        @CsvSource(delimiter = '|', textBlock = """
                at+jwt|application/at+jwt
                at+jwt|Application/AT+JWT
                application/at+jwt|at+jwt
                application/at+jwt|application/at+jwt
                AT+JWT|at+jwt
                Application/At+Jwt|AT+JWT
                """)
        @DisplayName("An access token matches the expected type in the short and the long form (RFC 9068 section 4)")
        void shouldAcceptExpectedTypeInEitherForm(String expectedTokenType, String typ) {
            TokenValidator validator = validator(expectedTokenType);
            String subject = Generators.letterStrings(8, 16).next();
            String token = signed(ACCESS_TOKEN_AT_JWT.claims(subject), typ);

            TokenContent content = assertDoesNotThrow(() -> CREATE_ACCESS_TOKEN.call(validator, token),
                    "at+jwt and application/at+jwt are the same media type");

            assertEquals(Optional.of(subject), content.getSubject(), "The returned token should carry the subject");
        }

        @ParameterizedTest(name = "expected \"{0}\" refuses typ \"{1}\"")
        @CsvSource(delimiter = '|', textBlock = """
                application/at+jwt|JWT
                application/at+jwt|application/jwt
                at+jwt|text/at+jwt
                at+jwt|application/application/at+jwt
                """)
        @DisplayName("An access token of another type is refused, also when the expected type is given in the long form")
        void shouldRefuseOtherTypeThanExpected(String expectedTokenType, String typ) {
            TokenValidator validator = validator(expectedTokenType);
            String token = signed(ACCESS_TOKEN_AT_JWT.claims(Generators.letterStrings(8, 16).next()), typ);

            assertTypeMismatch(validator, CREATE_ACCESS_TOKEN, token);
        }
    }

    static Stream<Cell> acceptedCells() {
        return CELLS.stream().filter(cell -> cell.verdict() != REFUSED);
    }

    static Stream<Cell> refusedCells() {
        return CELLS.stream().filter(cell -> cell.verdict() == REFUSED);
    }

    static Stream<Arguments> kindsAndEntries() {
        return Stream.of(Kind.values()).flatMap(kind -> Stream.of(Entry.values())
                .map(entry -> Arguments.of(kind, entry)));
    }

    private static void assertTypeMismatch(TokenValidator validator, Entry entry, String token) {
        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> entry.call(validator, token), "A typ that names another kind should be refused");

        assertEquals(EventType.TOKEN_TYPE_MISMATCH, refused.getEventType(), "The refusal should name the token type");
        assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.TOKEN_TYPE_MISMATCH),
                "The refusal should be counted once");
    }

    private TokenValidator validator(@Nullable String expectedTokenType) {
        var issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .expectedAudience(AUDIENCE)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks());
        if (expectedTokenType != null) {
            issuerConfig.expectedTokenType(expectedTokenType);
        }
        TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig.build()).build();
        validators.add(validator);
        return validator;
    }

    private static String signed(Map<String, Object> claims, @Nullable String typ) {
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
     * The kinds of token of the matrix, each with the {@code typ} header and the claims it carries. Every kind is
     * signed by the issuer and passes the claim checks of both entry points, so the cells differ in the {@code typ}
     * alone.
     */
    enum Kind {

        ACCESS_TOKEN_AT_JWT("at+jwt"),
        ACCESS_TOKEN_JWT("JWT"),
        ID_TOKEN_JWT("JWT"),
        WITHOUT_TYP(null),
        LOGOUT_TOKEN("logout+jwt"),
        /**
         * A token of the issuer that names the type of a DPoP proof. A proof a client made is signed with the
         * client's key and has no issuer, so it is refused before the type is read.
         */
        DPOP_PROOF("dpop+jwt");

        private final @Nullable String typ;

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

        private final @Nullable String expectedTokenType;

        Setting(@Nullable String expectedTokenType) {
            this.expectedTokenType = expectedTokenType;
        }
    }

    /** The entry point a token is handed to. */
    enum Entry {

        CREATE_ACCESS_TOKEN {
            @Override
            TokenContent call(TokenValidator validator, String token) {
                return validator.createAccessToken(AccessTokenRequest.of(token));
            }
        },
        CREATE_ID_TOKEN {
            @Override
            TokenContent call(TokenValidator validator, String token) {
                return validator.createIdToken(IdTokenRequest.of(token));
            }
        };

        abstract TokenContent call(TokenValidator validator, String token);
    }

    /** The verdict of a cell, with the reason an acceptance is the contract. */
    enum Verdict {

        ACCEPTED("the token is of the kind the entry point expects, and its typ fits the configuration"),
        ACCEPTED_KNOWN_LIMIT("known limit of the token substitution control (SA-1): a typ of JWT or no typ"
                + " names no kind, so a token of the other kind passes"),
        REFUSED("the typ names another kind, or it is not the type expected of an access token");

        private final String reason;

        Verdict(String reason) {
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
