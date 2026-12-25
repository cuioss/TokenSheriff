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

import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The claims the ID token of a refresh ({@code SESSION-5}) or of a step-up ({@code SESSION-8}) carries for a
 * session's record, and how they are applied to it.
 * <p>
 * The token has been validated before. What is read here is whether its claims have the JSON type the record
 * needs; a claim that has not is refused and never guessed at. No message names a claim's value.
 *
 * @param sid      the {@code sid}, {@code null} when the token omits it
 * @param acr      the {@code acr}, {@code null} when the token omits it
 * @param amr      the {@code amr}, {@code null} when the token omits it
 * @param authTime the {@code auth_time}, {@code null} when the token omits it
 * @param groups   the token's groups, empty when it omits them
 */
record RefreshedClaims(@Nullable String sid, @Nullable String acr, @Nullable List<String> amr,
@Nullable Instant authTime, List<String> groups) {

    /** The most integer digits a NumericDate may have; a {@code long} has 19. */
    private static final int MAX_EPOCH_SECOND_DIGITS = 19;

    private static final String CLAIM_ISS = ClaimName.ISSUER.getName();
    private static final String CLAIM_SUB = ClaimName.SUBJECT.getName();
    private static final String CLAIM_SID = "sid";
    private static final String CLAIM_ACR = "acr";
    private static final String CLAIM_AMR = "amr";
    private static final String CLAIM_AUTH_TIME = "auth_time";

    /** A compact JWS has three parts (RFC 7515, section 3.1). */
    private static final int JWS_PART_COUNT = 3;

    /** A compact JWE has five parts (RFC 7516, section 3.1). */
    private static final int JWE_PART_COUNT = 5;

    /**
     * Rebuilds the record from a refreshed ID token: {@code groups} from the token, {@code sid},
     * {@code acr}, {@code amr} and {@code auth_time} from the token when present, {@code iss} and {@code sub}
     * kept. A token that does not name the session's own {@code iss} and {@code sub} is refused (OIDC Core
     * 1.0, section 12.2): its claims belong to another end-user and are not written into this session.
     *
     * @throws IllegalStateException if the token lacks {@code iss} or {@code sub}, names another issuer or
     *                               subject than the session, or carries a claim that cannot be read — a
     *                               {@code sid} or {@code acr} that is not a JSON string, an {@code amr} that
     *                               is neither a JSON string nor an array of strings, an empty string, an
     *                               unreadable {@code auth_time} — or the body of a signed token cannot be decoded
     *                               to tell; the message carries no claim value. The JSON type of {@code sid},
     *                               {@code acr} and {@code amr} is not checked for an encrypted token
     */
    static SessionRecord rebuild(SessionRecord current, IdTokenContent idToken) {
        return read(current, idToken).onto(current);
    }

    /**
     * Rebuilds the record from the ID token of a completed step-up ({@code SESSION-8}). The token states a new
     * authentication, so {@code acr}, {@code amr} and {@code auth_time} are taken from it as one set: a claim
     * it omits is cleared and not kept from the earlier authentication, which it would misdescribe.
     * {@code groups} come from the token, {@code sid} from the token when present, and {@code iss} and
     * {@code sub} are kept. The claims are read under the rules of {@link #rebuild}, the refusal of another
     * end-user's token included.
     *
     * @throws IllegalStateException as {@link #rebuild} documents; the message speaks of a refreshed ID token
     */
    static SessionRecord rebuildAfterStepUp(SessionRecord current, IdTokenContent idToken) {
        return read(current, idToken).newAuthenticationOnto(current);
    }

    /**
     * Reads the claims of a token of the end-user of {@code current}.
     *
     * @throws IllegalStateException as {@link #rebuild} documents
     */
    static RefreshedClaims read(SessionRecord current, IdTokenContent idToken) {
        Map<String, ClaimValue> claims = idToken.getClaims();
        requireSameEndUser(current, claims);
        Optional<MapRepresentation> body = needsJsonTypes(claims) ? jsonBody(idToken.getRawToken()) : Optional.empty();
        return new RefreshedClaims(
                jsonStringClaim(claims, body, CLAIM_SID).orElse(null),
                jsonStringClaim(claims, body, CLAIM_ACR).orElse(null),
                listClaim(claims, body, CLAIM_AMR).orElse(null),
                instantClaim(claims, CLAIM_AUTH_TIME).orElse(null),
                List.copyOf(idToken.getGroups()));
    }

    /** {@code target} with every claim the token carries and its groups; {@code iss} and {@code sub} kept. */
    SessionRecord onto(SessionRecord target) {
        return SessionRecord.builder()
                .iss(target.iss())
                .sub(target.sub())
                .sid(sid != null ? sid : target.sid())
                .acr(acr != null ? acr : target.acr())
                .amr(amr != null ? amr : target.amr())
                .authTime(authTime != null ? authTime : target.authTime())
                .groups(groups)
                .build();
    }

    /**
     * {@code target} with the token's {@code acr}, {@code amr} and {@code auth_time} as it states them, an
     * omitted one cleared, its {@code sid} when it carries one, and its groups; {@code iss} and {@code sub}
     * kept.
     */
    SessionRecord newAuthenticationOnto(SessionRecord target) {
        return SessionRecord.builder()
                .iss(target.iss())
                .sub(target.sub())
                .sid(sid != null ? sid : target.sid())
                .acr(acr)
                .amr(amr != null ? amr : List.of())
                .authTime(authTime)
                .groups(groups)
                .build();
    }

    /**
     * {@code target} with the token's {@code sid}, when it carries one, and its groups; everything else
     * kept.
     */
    SessionRecord sidAndGroupsOnto(SessionRecord target) {
        return SessionRecord.builder()
                .iss(target.iss())
                .sub(target.sub())
                .sid(sid != null ? sid : target.sid())
                .acr(target.acr())
                .amr(target.amr())
                .authTime(target.authTime())
                .groups(groups)
                .build();
    }

    /**
     * Whether a claim is present whose JSON type the mapped claims do not show: {@code sid} and {@code acr},
     * which no built-in claim mapper maps, so the validation pipeline keeps them as the text of whatever JSON
     * value they hold unless a configured mapper maps them, and an {@code amr} that was not mapped to a list.
     */
    private static boolean needsJsonTypes(Map<String, ClaimValue> claims) {
        ClaimValue amr = claims.get(CLAIM_AMR);
        return claims.containsKey(CLAIM_SID) || claims.containsKey(CLAIM_ACR)
                || (amr != null && amr.getType() != ClaimValueType.STRING_LIST);
    }

    /**
     * Whether an ID token the session has held may come from the provider session {@code sid}. A token whose
     * {@code sid} cannot be told, because the token is encrypted or unreadable or the claim is empty or no JSON
     * string, may. A claim with the JSON value {@code null} is none.
     *
     * @param rawIdToken the already validated ID token of a bundle, absent when the bundle carries none
     * @param sid        the provider session to compare with
     * @return {@code false} without an ID token, for one that names no {@code sid} and for one that names another
     */
    static boolean mayNameSid(@Nullable String rawIdToken, String sid) {
        if (rawIdToken == null) {
            return false;
        }
        try {
            Optional<MapRepresentation> body = jsonBody(rawIdToken);
            return body.isEmpty() || body.get().containsKey(CLAIM_SID)
                    && body.get().getString(CLAIM_SID).filter(named -> !named.isBlank() && !named.equals(sid)).isEmpty();
        } catch (IllegalStateException _) {
            return true;
        }
    }

    /**
     * Reads the body of the already validated ID token, for the JSON type of its claims. Nothing is validated
     * again.
     *
     * @return the body, or empty for an encrypted ID token (a compact JWE, five parts): the module holds no
     *         decryption key, so the claims of such a token are read as the validation pipeline mapped them
     * @throws IllegalStateException if the body of a signed token cannot be read; the failure, whose message may
     *                               quote the body, is not attached
     */
    private static Optional<MapRepresentation> jsonBody(String rawIdToken) {
        String[] parts = rawIdToken.split("\\.", -1);
        if (parts.length == JWE_PART_COUNT) {
            return Optional.empty();
        }
        if (parts.length != JWS_PART_COUNT) {
            throw new IllegalStateException("refreshed ID token is not a signed token");
        }
        try {
            byte[] body = Base64.getUrlDecoder().decode(parts[1]);
            return Optional.of(MapRepresentation.fromJson(limitsFor(body.length).getDslJson(), body));
        } catch (IOException | IllegalArgumentException | ArrayIndexOutOfBoundsException _) {
            throw new IllegalStateException("refreshed ID token body cannot be read");
        }
    }

    /**
     * Limits this body cannot reach. The token was validated under the {@link ParserConfig} the application
     * configured, which this class does not know, so none tighter may be imposed here: no string in the body is
     * longer than the body. The digit limit of a number is not configurable and is the same as the engine's.
     */
    private static ParserConfig limitsFor(int bodySize) {
        return ParserConfig.builder()
                .maxStringLength(Math.max(bodySize, ParserConfig.DEFAULT_MAX_STRING_LENGTH))
                .maxPayloadSize(Math.max(bodySize, ParserConfig.DEFAULT_MAX_PAYLOAD_SIZE))
                .maxNestingDepth(Math.max(bodySize, ParserConfig.DEFAULT_MAX_NESTING_DEPTH))
                .maxArraySize(Math.max(bodySize, ParserConfig.DEFAULT_MAX_ARRAY_SIZE))
                .build();
    }

    /** Whether the body is known and the claim in it is not a JSON string. */
    private static boolean showsNonString(Optional<MapRepresentation> body, String name) {
        return body.filter(json -> json.getString(name).isEmpty()).isPresent();
    }

    /**
     * Reads a claim that must be a JSON string: a claim whose JSON value is an array, an object, a number or
     * a boolean is unreadable. Without a body, as for an encrypted token, the JSON type is not checked.
     *
     * @throws IllegalStateException if the claim is shown by the body not to be a JSON string, or is empty;
     *                               the message carries no claim value
     */
    private static Optional<String> jsonStringClaim(Map<String, ClaimValue> claims,
            Optional<MapRepresentation> body, String name) {
        if (!claims.containsKey(name)) {
            return Optional.empty();
        }
        if (showsNonString(body, name)) {
            throw new IllegalStateException(
                    "refreshed ID token carries a '" + name + "' claim that is not a string");
        }
        return stringClaim(claims, name);
    }

    /**
     * Refuses a refreshed ID token that lacks {@code iss} or {@code sub} or names another issuer or subject
     * than the session; the messages name the claim, never its value.
     */
    private static void requireSameEndUser(SessionRecord current, Map<String, ClaimValue> claims) {
        String iss = stringClaim(claims, CLAIM_ISS).orElseThrow(
                () -> new IllegalStateException(claimMessage("no", CLAIM_ISS)));
        String sub = stringClaim(claims, CLAIM_SUB).orElseThrow(
                () -> new IllegalStateException(claimMessage("no", CLAIM_SUB)));
        if (!current.iss().equals(iss) || !current.sub().equals(sub)) {
            throw new IllegalStateException("refreshed ID token names another issuer or subject than the session");
        }
    }

    /** Names the claim and what is wrong with it, never its value. */
    private static String claimMessage(String problem, String name) {
        return "refreshed ID token carries " + problem + " '" + name + "' claim";
    }

    private static Optional<String> stringClaim(Map<String, ClaimValue> claims, String name) {
        ClaimValue claim = claims.get(name);
        if (claim == null) {
            return Optional.empty();
        }
        String value = claim.getOriginalString();
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(claimMessage("an empty", name));
        }
        return Optional.of(value);
    }

    /**
     * Reads a claim that holds a list of strings: a claim already mapped to a list — a JSON array of strings,
     * or the list a configured claim mapper produced — as it is. A claim not mapped to a list, as a
     * configured mapper that yields a string produces it, is read by the JSON value the body shows: a JSON
     * array whose elements are all strings as that list, and a JSON string as a one-element list. Without a
     * body, as for an encrypted token, a claim not mapped to a list is taken as a one-element list of its
     * text.
     *
     * @throws IllegalStateException if the claim is shown by the body to be neither, for example an array with
     *                               a non-string element, or is an empty string; the message carries no claim
     *                               value
     */
    private static Optional<List<String>> listClaim(Map<String, ClaimValue> claims,
            Optional<MapRepresentation> body, String name) {
        ClaimValue claim = claims.get(name);
        if (claim == null) {
            return Optional.empty();
        }
        if (claim.getType() == ClaimValueType.STRING_LIST) {
            return Optional.of(List.copyOf(claim.getAsList()));
        }
        Optional<List<Object>> array = body.flatMap(json -> json.getList(name));
        if (array.isPresent() && array.get().stream().allMatch(String.class::isInstance)) {
            return Optional.of(array.get().stream().map(String.class::cast).toList());
        }
        if (showsNonString(body, name)) {
            throw new IllegalStateException(
                    "refreshed ID token carries a '" + name
                            + "' claim that is neither a string nor an array of strings");
        }
        return stringClaim(claims, name).map(List::of);
    }

    /**
     * Reads a NumericDate claim (RFC 7519, section 2): a date-time claim value as it is, otherwise its string
     * as a JSON number of seconds since the epoch — an integer, a fraction or an exponent form — with the
     * fraction dropped.
     *
     * @throws IllegalStateException if the claim is empty, not a number, or outside the range of an
     *                               {@link Instant}
     */
    private static Optional<Instant> instantClaim(Map<String, ClaimValue> claims, String name) {
        ClaimValue claim = claims.get(name);
        if (claim == null) {
            return Optional.empty();
        }
        OffsetDateTime dateTime = claim.getDateTime();
        if (dateTime != null) {
            return Optional.of(dateTime.toInstant());
        }
        String raw = stringClaim(claims, name).orElseThrow();
        BigDecimal seconds;
        try {
            seconds = new BigDecimal(raw.strip());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(claimMessage("a non-numeric", name), e);
        }
        // Zero is 0 whatever its exponent: 0E19 has a negative scale that the digit count below would read as
        // twenty integer digits
        if (seconds.signum() == 0) {
            return Optional.of(Instant.EPOCH);
        }
        // Checked before the scale is changed, so no exponent is ever expanded: the number of integer digits
        // is computed as a long, because precision minus scale overflows an int for an exponent such as
        // 1E2147483647. A fraction is dropped towards the earlier second, as the engine's StepUpResultVerifier
        // drops it, so the instant stored is the one a step-up was verified against: a value with no integer
        // digit, such as 1E-100000000, is second 0 when positive and second -1 when negative
        long integerDigits = (long) seconds.precision() - seconds.scale();
        if (integerDigits > MAX_EPOCH_SECOND_DIGITS) {
            throw new IllegalStateException(claimMessage("an out-of-range", name));
        }
        if (integerDigits <= 0) {
            return Optional.of(seconds.signum() < 0 ? Instant.EPOCH.minusSeconds(1) : Instant.EPOCH);
        }
        try {
            return Optional.of(Instant.ofEpochSecond(seconds.setScale(0, RoundingMode.FLOOR).longValueExact()));
        } catch (ArithmeticException | DateTimeException e) {
            throw new IllegalStateException(claimMessage("an out-of-range", name), e);
        }
    }
}
