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

import de.cuioss.tools.logging.CuiLogger;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads every {@code Bearer} challenge off one or more {@code WWW-Authenticate} field values, under the
 * RFC 9110 §11.6.1 challenge-list grammar
 * ({@code #challenge}, {@code challenge = auth-scheme [ 1*SP ( token68 / #auth-param ) ]}).
 * <p>
 * A response may carry several challenges, in one field value ({@code Basic realm="x", Bearer error="..."})
 * or across several field lines. Each field value is lexed on its own — a parameter never continues from
 * one line into the next — and every {@code Bearer} challenge is returned as a {@link ParsedBearerChallenge}
 * in field order. A well-formed challenge of another scheme, including a {@code token68} one such as
 * {@code Basic abc==}, is skipped. Read a specific challenge out of the result with
 * {@link StepUpChallengeParser#parseChallenge(ParsedBearerChallenge)} or
 * {@link InsufficientScopeChallengeParser#parseChallenge(ParsedBearerChallenge)}.
 * <p>
 * The parser is strict: it never repairs a value, and any refused field value refuses the whole parse with
 * {@link Optional#empty()}. A field value is refused when it:
 * <ul>
 *   <li>is longer than 8192 characters, checked before any other work;</li>
 *   <li>carries {@code CR}, {@code LF} or {@code NUL}, or any other C0 control character or {@code DEL}
 *       (horizontal tab is tolerated as optional whitespace);</li>
 *   <li>does not open with a scheme, as one that opens with an {@code auth-param} does not;</li>
 *   <li>carries a quote or a backslash outside a complete quoted value;</li>
 *   <li>carries a {@code Bearer} challenge with a defect: a {@code token68}, an element that is no
 *       {@code auth-param} (an empty name included), an {@code auth-param} named twice, or an unquoted value
 *       that is not an RFC 9110 {@code token}.</li>
 * </ul>
 * Such a defect in a challenge of another scheme costs that challenge only, because nothing is read from it:
 * a badly written {@code Basic} challenge does not hide the {@code Bearer} challenge beside it.
 * <p>
 * More than {@value #MAX_FIELD_VALUES} field values, more than {@value #MAX_CHALLENGES} challenges of any
 * scheme in total, or a {@code null} field value also refuse the parse. Well-formed values that carry no
 * {@code Bearer} challenge, and an empty list, yield a present empty list. Nothing read off a header is
 * logged unsanitised.
 * <p>
 * Usage example:
 * {@snippet :
 * WwwAuthenticateParser parser = new WwwAuthenticateParser();
 * Optional<List<ParsedBearerChallenge>> challenges = parser.parse(List.of(
 *     "Basic realm=\"x\"",
 *     "Bearer error=\"insufficient_user_authentication\", acr_values=\"mfa\""));
 * Optional<StepUpChallenge> stepUp = challenges.orElse(List.of()).stream()
 *     .map(new StepUpChallengeParser()::parseChallenge)
 *     .flatMap(Optional::stream)
 *     .findFirst();                                  // acr_values = mfa
 * }
 * <p>
 * The parser performs no I/O, keeps no state between calls and is safe for concurrent use.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc9110#section-11.6.1">RFC 9110 §11.6.1 - WWW-Authenticate</a>
 */
public final class WwwAuthenticateParser {

    /** Largest number of {@code WWW-Authenticate} field values one parse reads. */
    public static final int MAX_FIELD_VALUES = 16;

    /** Largest number of challenges, of any scheme, one parse reads across all field values. */
    public static final int MAX_CHALLENGES = 32;

    private static final CuiLogger LOGGER = new CuiLogger(WwwAuthenticateParser.class);

    /**
     * Reads every {@code Bearer} challenge off the given field values.
     *
     * @param fieldValues the raw {@code WWW-Authenticate} field values, one element per field line
     * @return the {@code Bearer} challenges in field order (an empty list when the values are well formed
     *         but carry none), or {@link Optional#empty()} if any field value is refused as described on
     *         this class
     * @throws NullPointerException if {@code fieldValues} is {@code null}
     */
    public Optional<List<ParsedBearerChallenge>> parse(List<String> fieldValues) {
        Objects.requireNonNull(fieldValues, "fieldValues");
        if (fieldValues.size() > MAX_FIELD_VALUES) {
            LOGGER.debug("Ignoring WWW-Authenticate with more than %s field values", MAX_FIELD_VALUES);
            return Optional.empty();
        }
        List<ParsedBearerChallenge> bearerChallenges = new ArrayList<>();
        int challengeCount = 0;
        for (String fieldValue : fieldValues) {
            if (fieldValue == null) {
                LOGGER.debug("Ignoring WWW-Authenticate with a null field value");
                return Optional.empty();
            }
            Optional<BearerChallengeParams.ChallengeList> lexed =
                    BearerChallengeParams.parseChallenges(fieldValue, MAX_CHALLENGES - challengeCount);
            if (lexed.isEmpty()) {
                return Optional.empty();
            }
            challengeCount += lexed.get().challengeCount();
            bearerChallenges.addAll(lexed.get().bearerChallenges());
        }
        return Optional.of(List.copyOf(bearerChallenges));
    }
}
