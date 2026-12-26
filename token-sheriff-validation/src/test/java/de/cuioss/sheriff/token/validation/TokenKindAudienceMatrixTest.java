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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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

import static de.cuioss.sheriff.token.validation.TokenKindAudienceMatrixTest.Entry.CREATE_ACCESS_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindAudienceMatrixTest.Entry.CREATE_ID_TOKEN;
import static de.cuioss.sheriff.token.validation.TokenKindAudienceMatrixTest.Kind.*;
import static de.cuioss.sheriff.token.validation.TokenKindAudienceMatrixTest.Setting.*;
import static de.cuioss.sheriff.token.validation.TokenKindAudienceMatrixTest.Verdict.*;
import static de.cuioss.sheriff.token.validation.TokenKindFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Hands an access token and an ID token whose {@code typ} names no kind to
 * {@link TokenValidator#createAccessToken(AccessTokenRequest)} and to
 * {@link TokenValidator#createIdToken(IdTokenRequest)}, under the three ways an issuer states its audience, and
 * states the verdict of every cell.
 * <p>
 * These are the tokens {@link TokenKindMatrixTest} marks as the known limit of the {@code typ} header: a
 * {@code typ} of {@code JWT} and an absent {@code typ} name no kind. With one audience list for every kind
 * ({@link Setting#AUDIENCE_ALONE}) a token of one kind still passes as the other. An audience per kind
 * ({@link Setting#AUDIENCE_PER_KIND}) refuses it at both entry points, as RFC 8725 section 3.12 asks of an
 * issuer that issues more than one kind of JWT. A claim required of an access token
 * ({@link Setting#REQUIRED_CLAIM}) refuses an ID token as an access token; it applies to access tokens only, so
 * an access token still passes as an ID token.
 *
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually
 *      Exclusive Validation Rules for Different Kinds of JWTs</a>
 */
@EnableGeneratorController
@DisplayName("Access and ID tokens without a telling typ, by the audience the issuer expects of each kind")
class TokenKindAudienceMatrixTest {

    static final String API_AUDIENCE = "https://api.token-kind.example.com";
    static final String CLIENT_ID = "token-kind-client";
    private static final String SCOPE = "scope";

    private static final List<Cell> CELLS = List.of(
            new Cell(ACCESS_TOKEN_JWT, AUDIENCE_ALONE, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, AUDIENCE_ALONE, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, AUDIENCE_ALONE, CREATE_ACCESS_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, AUDIENCE_ALONE, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_WITHOUT_TYP, AUDIENCE_ALONE, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_WITHOUT_TYP, AUDIENCE_ALONE, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_WITHOUT_TYP, AUDIENCE_ALONE, CREATE_ACCESS_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_WITHOUT_TYP, AUDIENCE_ALONE, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, AUDIENCE_PER_KIND, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, AUDIENCE_PER_KIND, CREATE_ID_TOKEN, REFUSED_AUDIENCE),
            new Cell(ID_TOKEN_JWT, AUDIENCE_PER_KIND, CREATE_ACCESS_TOKEN, REFUSED_AUDIENCE),
            new Cell(ID_TOKEN_JWT, AUDIENCE_PER_KIND, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_WITHOUT_TYP, AUDIENCE_PER_KIND, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_WITHOUT_TYP, AUDIENCE_PER_KIND, CREATE_ID_TOKEN, REFUSED_AUDIENCE),
            new Cell(ID_TOKEN_WITHOUT_TYP, AUDIENCE_PER_KIND, CREATE_ACCESS_TOKEN, REFUSED_AUDIENCE),
            new Cell(ID_TOKEN_WITHOUT_TYP, AUDIENCE_PER_KIND, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, REQUIRED_CLAIM, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_JWT, REQUIRED_CLAIM, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_JWT, REQUIRED_CLAIM, CREATE_ACCESS_TOKEN, REFUSED_REQUIRED_CLAIM),
            new Cell(ID_TOKEN_JWT, REQUIRED_CLAIM, CREATE_ID_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_WITHOUT_TYP, REQUIRED_CLAIM, CREATE_ACCESS_TOKEN, ACCEPTED),
            new Cell(ACCESS_TOKEN_WITHOUT_TYP, REQUIRED_CLAIM, CREATE_ID_TOKEN, ACCEPTED_KNOWN_LIMIT),
            new Cell(ID_TOKEN_WITHOUT_TYP, REQUIRED_CLAIM, CREATE_ACCESS_TOKEN, REFUSED_REQUIRED_CLAIM),
            new Cell(ID_TOKEN_WITHOUT_TYP, REQUIRED_CLAIM, CREATE_ID_TOKEN, ACCEPTED));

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
        TokenValidator validator = validator(cell.setting());
        String subject = Generators.letterStrings(8, 16).next();
        String token = signed(cell.kind().claims(subject, cell.setting()), cell.kind().typ);

        TokenContent content = assertDoesNotThrow(() -> cell.entry().call(validator, token), cell.verdict().reason);

        assertSubject(subject, content);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("refusedCells")
    @DisplayName("Refused cells count the event of the rule that refused, once")
    void shouldRefuseCell(Cell cell) {
        TokenValidator validator = validator(cell.setting());
        String token = signed(cell.kind().claims(Generators.letterStrings(8, 16).next(), cell.setting()),
                cell.kind().typ);
        EventType expectedEvent = cell.verdict().event;
        Entry entry = cell.entry();

        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> entry.call(validator, token), cell.verdict().reason);

        assertEquals(expectedEvent, refused.getEventType(), "The refusal should name the rule that refused");
        assertEquals(1, validator.getSecurityEventCounter().getCount(expectedEvent),
                "The refusal should be counted once");
    }

    static Stream<Cell> acceptedCells() {
        return CELLS.stream().filter(cell -> cell.verdict().event == null);
    }

    static Stream<Cell> refusedCells() {
        return CELLS.stream().filter(cell -> cell.verdict().event != null);
    }

    private TokenValidator validator(Setting setting) {
        var issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks());
        switch (setting) {
            case AUDIENCE_ALONE -> issuerConfig.expectedAudience(AUDIENCE);
            case AUDIENCE_PER_KIND -> issuerConfig.expectedAccessTokenAudience(API_AUDIENCE)
                    .expectedIdTokenAudience(CLIENT_ID);
            case REQUIRED_CLAIM -> issuerConfig.expectedAudience(AUDIENCE).accessTokenRequiredClaim(SCOPE);
        }
        TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig.build()).build();
        validators.add(validator);
        return validator;
    }

    /**
     * The kinds of token of the matrix. None of them carries a {@code typ} that names its kind, so the
     * {@code typ} header refuses none of them at either entry point.
     */
    enum Kind {

        ACCESS_TOKEN_JWT("JWT", true),
        ID_TOKEN_JWT("JWT", false),
        ACCESS_TOKEN_WITHOUT_TYP(null, true),
        ID_TOKEN_WITHOUT_TYP(null, false);

        final @Nullable String typ;
        final boolean accessToken;

        Kind(@Nullable String typ, boolean accessToken) {
            this.typ = typ;
            this.accessToken = accessToken;
        }

        /**
         * @param subject the subject of the token
         * @param setting the way the issuer states its audience, which decides the audience the provider issues
         * @return the claims of a token of this kind: an access token carries a {@code scope}, an ID token a
         *         {@code nonce} and no {@code scope}, as Keycloak issues them
         */
        Map<String, Object> claims(String subject, Setting setting) {
            Instant now = Instant.now();
            Map<String, Object> claims = new LinkedHashMap<>();
            claims.put(ClaimName.ISSUER.getName(), ISSUER);
            claims.put(ClaimName.SUBJECT.getName(), subject);
            claims.put(ClaimName.AUDIENCE.getName(), setting.audienceOf(this));
            claims.put(ClaimName.AUTHORIZED_PARTY.getName(), CLIENT_ID);
            claims.put(ClaimName.ISSUED_AT.getName(), now.getEpochSecond());
            claims.put(ClaimName.EXPIRATION.getName(), now.plusSeconds(300).getEpochSecond());
            if (accessToken) {
                claims.put(SCOPE, "openid profile");
                claims.put("jti", Generators.letterStrings(8, 16).next());
            } else {
                claims.put("nonce", Generators.letterStrings(8, 16).next());
                claims.put("auth_time", now.getEpochSecond());
            }
            return claims;
        }
    }

    /** The way the issuer states the audience it expects, and what it requires of an access token. */
    enum Setting {

        /** {@code expectedAudience} alone: one list for every kind, and every token carries that audience. */
        AUDIENCE_ALONE,
        /**
         * {@code expectedAccessTokenAudience} and {@code expectedIdTokenAudience}: an access token carries the
         * audience of the API and an ID token the client id.
         */
        AUDIENCE_PER_KIND,
        /** {@code expectedAudience} alone, and {@code accessTokenRequiredClaims} names {@code scope}. */
        REQUIRED_CLAIM;

        String audienceOf(Kind kind) {
            if (this != AUDIENCE_PER_KIND) {
                return AUDIENCE;
            }
            return kind.accessToken ? API_AUDIENCE : CLIENT_ID;
        }
    }

    /** The entry point a token is handed to. */
    enum Entry {

        CREATE_ACCESS_TOKEN((validator, token) -> validator.createAccessToken(AccessTokenRequest.of(token))),
        CREATE_ID_TOKEN((validator, token) -> validator.createIdToken(IdTokenRequest.of(token)));

        private final BiFunction<TokenValidator, String, TokenContent> entryPoint;

        Entry(BiFunction<TokenValidator, String, TokenContent> entryPoint) {
            this.entryPoint = entryPoint;
        }

        TokenContent call(TokenValidator validator, String token) {
            return entryPoint.apply(validator, token);
        }
    }

    /** The verdict of a cell, with the reason it is the contract and the event a refusal counts. */
    enum Verdict {

        ACCEPTED(null, "the token is of the kind the entry point expects"),
        ACCEPTED_KNOWN_LIMIT(null, "known limit of the token substitution control (SA-1): the typ names no kind"
                + " and nothing the issuer configured tells the kinds apart at this entry point"),
        REFUSED_AUDIENCE(EventType.AUDIENCE_MISMATCH,
                "the audience of the token is the one the issuer expects of the other kind"),
        REFUSED_REQUIRED_CLAIM(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING,
                "the token lacks the claim the issuer requires of an access token");

        private final @Nullable EventType event;
        private final String reason;

        Verdict(@Nullable EventType event, String reason) {
            this.event = event;
            this.reason = reason;
        }
    }

    /**
     * One cell of the matrix.
     *
     * @param kind    the kind of token
     * @param setting the way the issuer states its audience
     * @param entry   the entry point the token is handed to
     * @param verdict the verdict the entry point reaches
     */
    record Cell(Kind kind, Setting setting, Entry entry, Verdict verdict) {

        @Override
        public String toString() {
            return "%s through %s, %s: %s".formatted(kind, entry, setting, verdict);
        }
    }
}
