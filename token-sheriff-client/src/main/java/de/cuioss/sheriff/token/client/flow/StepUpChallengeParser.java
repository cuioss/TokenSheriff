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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.internal.ChallengeLexer;
import de.cuioss.sheriff.token.client.internal.LogSanitizer;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Parses an RFC 9470 step-up authentication challenge from a resource server's
 * {@code WWW-Authenticate} response header.
 * <p>
 * When a resource server rejects a request because the authentication is insufficient it responds
 * with {@code WWW-Authenticate: Bearer error="insufficient_user_authentication"} and — per RFC 9470
 * — the {@code acr_values} and/or {@code max_age} it requires. This parser extracts that challenge
 * so {@link StepUpHandler} can drive a fresh, stronger authorization request. RFC 9470 §3 defines the
 * error for the {@code Bearer} scheme and for the other OAuth schemes, that of RFC 9449 among them: a
 * resource server that requires DPoP-bound tokens answers with
 * {@code WWW-Authenticate: DPoP error="insufficient_user_authentication"}, and that challenge is read with
 * the rules of the {@code Bearer} one. Any header that is not an {@code insufficient_user_authentication}
 * challenge of one of the two schemes yields {@link Optional#empty()}.
 * <p>
 * The {@code auth-param} list is read strictly, by the lexer and header guard shared with
 * {@link InsufficientScopeChallengeParser}: a value with a defect is refused as a whole and never read
 * around the defect. The whole value is refused when it:
 * <ul>
 *   <li>carries {@code CR}, {@code LF} or {@code NUL}, any other control character or {@code DEL}
 *       (horizontal tab is tolerated), or is longer than 8192 characters;</li>
 *   <li>is followed by another scheme, after a comma ({@code , Basic, acr_values="x"}) or after a quoted
 *       value without one ({@code acr_values="gold" Basic realm="x"}), or carries a valueless segment
 *       ({@code , realm}), so a parameter of a following challenge can never be read as a parameter of
 *       this one;</li>
 *   <li>names an {@code auth-param} twice, or carries one with an empty name ({@code =orphan});</li>
 *   <li>carries a quoted value that is not closed or ends in a backslash;</li>
 *   <li>carries an unquoted value that is not an RFC 9110 {@code token}: one followed by another scheme
 *       without a comma ({@code acr_values=gold Basic realm=x}), one holding {@code =}, {@code :},
 *       {@code /}, a quote or a backslash ({@code acr_values=a=b}, {@code acr_values=http://x/y}), or one
 *       beside whitespace other than the space and the horizontal tab. An unquoted {@code acr_values=gold}
 *       and {@code max_age=5} are read; several {@code acr_values} or a URI are written quoted.</li>
 * </ul>
 * <p>
 * A constraint is never dropped: a challenge whose {@code acr_values} is blank, or whose {@code max_age}
 * is blank, not written in ASCII digits alone (with an optional leading minus sign) or outside the range
 * of an {@code int}, yields {@link Optional#empty()} as a whole, also when the other constraint is
 * readable. A plus sign, whitespace and the digits of another script make a {@code max_age} unreadable.
 * Read without the constraint it cannot read, the challenge would ask for less than the
 * resource server did, and an old or weak authentication would satisfy it. A negative {@code max_age} is
 * readable; {@link StepUpResultVerifier} refuses it.
 * <p>
 * {@link #parse(String)} reads a single field value holding one {@code Bearer} or one {@code DPoP}
 * challenge. A response carrying several challenges (in one value or across several field lines) is read
 * with {@link WwwAuthenticateParser} first; {@link #parseChallenge(ParsedBearerChallenge)} then applies the
 * same rules to each challenge it returns. That list holds the challenges of both schemes in field order and
 * prefers neither, so a caller that takes the first step-up challenge takes the one the resource server
 * wrote first.
 * <p>
 * The parser performs no I/O, keeps no state between calls and is safe for concurrent use.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9470">RFC 9470 - OAuth 2.0 Step Up Authentication Challenge</a>
 */
public class StepUpChallengeParser {

    /** The RFC 9470 error code that signals a step-up is required. */
    public static final String INSUFFICIENT_USER_AUTHENTICATION = "insufficient_user_authentication";

    private static final CuiLogger LOGGER = new CuiLogger(StepUpChallengeParser.class);

    /**
     * Parses the {@code WWW-Authenticate} header value into a step-up challenge.
     *
     * @param wwwAuthenticate the raw header value, or {@code null}
     * @return the parsed challenge, or {@link Optional#empty()} if the header is absent, carries a
     *         {@code CR}, {@code LF} or {@code NUL} anywhere (a split, folded or truncated field value
     *         is refused, never repaired), carries any other control character or {@code DEL} (horizontal
     *         tab excepted), is longer than 8192 characters, is followed by another scheme or carries a
     *         valueless segment, names an {@code auth-param} twice or leaves its name empty, carries a
     *         quoted value that is not one whole {@code quoted-string} or an unquoted value that is not an
     *         RFC 9110 {@code token}, is not an {@code insufficient_user_authentication} challenge of the
     *         {@code Bearer} or the {@code DPoP} scheme, or carries a constraint that cannot be read
     */
    public Optional<StepUpChallenge> parse(@Nullable String wwwAuthenticate) {
        Optional<Map<String, String>> parsed = ChallengeLexer.parse(wwwAuthenticate, Set.of());
        if (parsed.isEmpty()) {
            return Optional.empty();
        }
        return fromParams(parsed.get());
    }

    /**
     * Reads a step-up challenge out of one {@code Bearer} or {@code DPoP} challenge that
     * {@link WwwAuthenticateParser} read off a (possibly multi-challenge) {@code WWW-Authenticate} header.
     * The scheme of the challenge makes no difference.
     * <p>
     * The rules are those of {@link #parse(String)}: the {@code error} must be exactly
     * {@value #INSUFFICIENT_USER_AUTHENTICATION}, and a challenge that constrains neither value, or
     * carries a constraint that cannot be read, yields {@link Optional#empty()}.
     *
     * @param challenge a challenge read by {@link WwwAuthenticateParser}
     * @return the parsed challenge, or {@link Optional#empty()} if {@code challenge} is not an
     *         {@code insufficient_user_authentication} challenge carrying {@code acr_values} or
     *         {@code max_age}, or one of them cannot be read
     * @throws NullPointerException if {@code challenge} is {@code null}
     * @since 1.0
     */
    public Optional<StepUpChallenge> parseChallenge(ParsedBearerChallenge challenge) {
        Objects.requireNonNull(challenge, "challenge");
        return fromParams(challenge.params());
    }

    private static Optional<StepUpChallenge> fromParams(Map<String, String> params) {
        if (!INSUFFICIENT_USER_AUTHENTICATION.equals(params.get("error"))) {
            return Optional.empty();
        }
        String acrValues = params.get("acr_values");
        String rawMaxAge = params.get("max_age");
        if (acrValues == null && rawMaxAge == null) {
            LOGGER.debug("Ignoring step-up challenge without acr_values or max_age");
            return Optional.empty();
        }
        // Fail closed (CLIENT-12 / H1): a constraint that is present and cannot be read is never dropped.
        // Without it the challenge would ask for less than the resource server did, and an authentication
        // that is too old or too weak would satisfy it.
        if (acrValues != null && acrValues.isBlank()) {
            LOGGER.debug("Ignoring step-up challenge with a blank acr_values");
            return Optional.empty();
        }
        if (rawMaxAge == null) {
            return Optional.of(new StepUpChallenge(acrValues, null));
        }
        Optional<Integer> maxAge = readMaxAge(rawMaxAge);
        if (maxAge.isEmpty()) {
            LOGGER.debug("Ignoring step-up challenge with an unreadable max_age '%s'",
                    LogSanitizer.sanitize(rawMaxAge));
            return Optional.empty();
        }
        return Optional.of(new StepUpChallenge(acrValues, maxAge.get()));
    }

    /**
     * @return the {@code max_age} when {@code raw} is ASCII digits alone, with an optional leading minus
     *         sign, and within the range of an {@code int}; otherwise empty. {@link Integer#valueOf(String)}
     *         alone would also read a plus sign and the digits of every other script
     */
    private static Optional<Integer> readMaxAge(String raw) {
        int digitsFrom = raw.startsWith("-") ? 1 : 0;
        if (digitsFrom == raw.length()) {
            return Optional.empty();
        }
        for (int i = digitsFrom; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') {
                return Optional.empty();
            }
        }
        try {
            return Optional.of(Integer.valueOf(raw));
        } catch (NumberFormatException _) {
            return Optional.empty();
        }
    }

    /**
     * A parsed RFC 9470 step-up challenge: the required {@code acr_values} and/or {@code max_age}.
     * <p>
     * The parser never yields a challenge without a constraint. The record itself accepts one, because
     * {@link StepUpResultVerifier} builds it for the {@code acr_values} of a challenge that named
     * {@code max_age=0} alone; handed in by a caller, it is refused by every entry point of the verifier,
     * since it would be satisfied by any authentication.
     *
     * @param acrValues the requested authentication context class values, or {@code null}
     * @param maxAge    the maximum authentication age in seconds, or {@code null}
     */
    public record StepUpChallenge(@Nullable
    String acrValues, @Nullable
    Integer maxAge) {

        /**
         * @return the requested {@code acr_values}, if the challenge constrained them
         */
        public Optional<String> getAcrValues() {
            return Optional.ofNullable(acrValues);
        }

        /**
         * @return the maximum authentication age in seconds, if the challenge constrained it
         */
        public Optional<Integer> getMaxAge() {
            return Optional.ofNullable(maxAge);
        }
    }
}
