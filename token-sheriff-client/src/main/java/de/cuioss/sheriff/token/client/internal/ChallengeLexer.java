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
package de.cuioss.sheriff.token.client.internal;

import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The one {@code WWW-Authenticate} challenge lexer of the client: it reads the RFC 9110 {@code auth-param}
 * list of a single challenge off a field value ({@link #parse(String, Set)}) and one field value as a whole
 * RFC 9110 §11.6.1 challenge list ({@link #parseChallenges(String, int)}), through the same list splitter,
 * {@code auth-param} reader, value reader and header guard.
 * <p>
 * <strong>The schemes that are read.</strong> {@value #BEARER} (RFC 6750) and {@value #DPOP} (RFC 9449
 * §7.1, which gives a {@code DPoP} challenge the parameters of a {@code Bearer} challenge), matched without
 * regard to case. Both are read with the same rules, and neither is preferred: a challenge list keeps the
 * order of the field. A challenge of any other scheme is never read.
 * <p>
 * The header guard refuses the whole value — it never repairs it — when the value:
 * <ul>
 *   <li>is longer than {@value #MAX_HEADER_LENGTH} characters, checked before any other work;</li>
 *   <li>carries {@code CR}, {@code LF} or {@code NUL} ({@link HeaderValues#containsLineBreakOrNul}),
 *       checked before anything is trimmed;</li>
 *   <li>carries any other C0 control character or {@code DEL}; horizontal tab is tolerated as RFC 9110
 *       optional whitespace and as {@code qdtext}.</li>
 * </ul>
 * On the single-challenge path the value is also refused when it:
 * <ul>
 *   <li>does not start with one of the two schemes followed by a space, or holds a horizontal tab between
 *       the scheme and its first {@code auth-param} (see <em>Whitespace</em> below);</li>
 *   <li>shows a following challenge as a segment: a non-empty segment without {@code =} (for example
 *       {@code Basic} or {@code realm}), or a segment whose name is not an RFC 9110 {@code token} (for
 *       example {@code basic realm});</li>
 *   <li>names an {@code auth-param} twice (RFC 9110 §11.2), or carries one with an empty name;</li>
 *   <li>carries a quoted value that is not one whole {@code quoted-string} (unterminated, a trailing
 *       backslash, or text after the closing quote such as a following scheme);</li>
 *   <li>carries an unquoted value that is not an RFC 9110 {@code token}: an empty one, one followed by
 *       another scheme ({@code acr_values=gold Basic realm=x}), or one that holds a character outside
 *       {@code tchar}, such as {@code =}, {@code :}, {@code /}, a quote or a backslash;</li>
 *   <li>carries an unquoted value for an {@code auth-param} the caller names as quoted-only.</li>
 * </ul>
 * An empty segment from {@code ,,} is dropped, as RFC 9110 list syntax allows. The list is split on
 * commas outside a quoted-string; a quoted value is unescaped per RFC 9110 §5.6.4. Nothing read off a
 * header is logged unsanitised.
 * <p>
 * <strong>Whitespace.</strong> Both paths trim RFC 9110 optional whitespace, the space and the horizontal
 * tab, and nothing else, around the field value, a list element, a name and a value. Any other Unicode
 * whitespace stays in place: before the scheme it makes the value one of no read scheme, and beside a
 * name or an unquoted value it makes that no {@code token}.
 * <p>
 * One place takes spaces only, on both paths: between a scheme and what the same list element holds after
 * it, a {@code token68} or the first {@code auth-param}. This is the {@code 1*SP} of the challenge grammar
 * of RFC 9110 §11.6.1, {@code challenge = auth-scheme [ 1*SP ( token68 / #auth-param ) ]}, and the list
 * rule of §5.6.1 allows optional whitespace around a comma only, not before the first element. So
 * {@code Bearer<SP><SP>error=x} is read, and {@code Bearer<TAB>error=x} and
 * {@code Bearer<SP><TAB>error=x} are a defect: on the single-challenge path it refuses the value, on the
 * list path it is a defect of that challenge. A horizontal tab after the spaces is read where the list
 * rule allows it, before the comma of an empty first element ({@code Bearer<SP><TAB>, error=x}).
 * <p>
 * The class is stateless and safe for concurrent use. It is an implementation detail of the client engine
 * and no public API: the published parsers are those of the {@code flow} package.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public final class ChallengeLexer {

    /** Longest {@code WWW-Authenticate} value that is read at all, in characters (8 KiB). */
    public static final int MAX_HEADER_LENGTH = 8192;

    /** The scheme of RFC 6750, in its registered spelling. */
    public static final String BEARER = "Bearer";

    /** The scheme of RFC 9449, in its registered spelling. */
    public static final String DPOP = "DPoP";

    /** Largest number of {@code WWW-Authenticate} field values of one answer a caller reads. */
    public static final int MAX_FIELD_VALUES = 16;

    /** Largest number of challenges, of any scheme, a caller reads across all field values of one answer. */
    public static final int MAX_CHALLENGES = 32;

    private static final CuiLogger LOGGER = new CuiLogger(ChallengeLexer.class);
    private static final List<String> READ_SCHEMES = List.of(BEARER, DPOP);
    private static final char HORIZONTAL_TAB = '\t';
    private static final char DELETE = 0x7F;
    private static final String TOKEN_SPECIALS = "!#$%&'*+-.^_`|~";

    private ChallengeLexer() {
        // utility class — never instantiated
    }

    /**
     * Reads the {@code auth-param}s of a single {@value #BEARER} or {@value #DPOP} challenge.
     *
     * @param wwwAuthenticate the raw header value, or {@code null}
     * @param quotedOnly      the lower-case names of the {@code auth-param}s whose value must be a
     *                        {@code quoted-string}; an unquoted value for one of them refuses the whole value
     * @return the parameters keyed by lower-case name, or {@link Optional#empty()} if the value is absent,
     *         blank or refused as described on this class
     */
    public static Optional<Map<String, String>> parse(@Nullable String wwwAuthenticate, Set<String> quotedOnly) {
        if (wwwAuthenticate == null || wwwAuthenticate.isBlank()) {
            return Optional.empty();
        }
        if (!passesHeaderGuard(wwwAuthenticate)) {
            return Optional.empty();
        }
        String trimmed = trimOws(wwwAuthenticate);
        int schemeEnd = tokenEnd(trimmed);
        int paramsStart = afterSchemeSeparator(trimmed, schemeEnd);
        if (readScheme(trimmed.substring(0, schemeEnd)) == null || paramsStart < 0) {
            return Optional.empty();
        }
        return parseParams(trimmed.substring(paramsStart), quotedOnly);
    }

    /**
     * Applies the {@code 1*SP} of the challenge grammar (RFC 9110 §11.6.1) on both paths: a scheme is
     * separated from what follows it by spaces alone. A horizontal tab after the spaces is optional
     * whitespace of the list, which RFC 9110 §5.6.1 allows around a comma only, so it is read only before
     * the comma of an empty first list element.
     *
     * @param value     a field value or a list element that ends in no optional whitespace
     * @param schemeEnd the index after the scheme token
     * @return the index after the spaces that follow the scheme, or {@code -1} if no space follows it or
     *         a horizontal tab stands between the spaces and anything but a list comma
     */
    private static int afterSchemeSeparator(String value, int schemeEnd) {
        int rest = schemeEnd;
        while (rest < value.length() && value.charAt(rest) == ' ') {
            rest++;
        }
        if (rest == schemeEnd) {
            return -1;
        }
        int next = rest;
        while (next < value.length() && isOptionalWhitespace(value.charAt(next))) {
            next++;
        }
        return next == rest || value.startsWith(",", next) ? rest : -1;
    }

    /**
     * @param scheme a scheme token as it stands in a field value
     * @return the registered spelling of the scheme if it is one of the two that are read, matched without
     *         regard to case, otherwise {@code null}
     */
    private static @Nullable String readScheme(String scheme) {
        for (String read : READ_SCHEMES) {
            if (read.equalsIgnoreCase(scheme)) {
                return read;
            }
        }
        return null;
    }

    /**
     * Lexes ONE {@code WWW-Authenticate} field value as an RFC 9110 §11.6.1 challenge list
     * ({@code #challenge}, {@code challenge = auth-scheme [ 1*SP ( token68 / #auth-param ) ]}).
     * <p>
     * The list is split on commas outside a quoted-string. A list element whose leading {@code token} is
     * followed, after optional whitespace, by {@code =} is an {@code auth-param} of the current challenge;
     * any other element opens a new challenge whose scheme is its leading {@code token}. Every challenge is
     * checked, but only the challenges of the two schemes this class reads are returned, in field order; a
     * well-formed challenge of another scheme (including a {@code token68} one such as {@code Basic abc==})
     * is consumed and skipped.
     * <p>
     * Besides the header guard described on this class, the whole field value is refused when it does not
     * open with a scheme, when it opens more than {@code maxChallenges} challenges, and when a
     * challenge of a read scheme has a defect. A defect in a challenge of another scheme costs that challenge
     * only: its remaining {@code auth-param}s are skipped up to the next challenge. The exception is a quote or
     * a backslash outside a complete quoted value, which refuses the whole value whatever the scheme,
     * because the list may then not be split where its elements end. A challenge has a defect when a list
     * element is neither a challenge nor an
     * {@code auth-param} (an empty name included), when a challenge of a read scheme carries a
     * {@code token68}, when an {@code auth-param} follows a {@code token68}, when a challenge names an
     * {@code auth-param} twice, when a quoted value is unterminated or carries a stray backslash, when an
     * unquoted value is not an RFC 9110 {@code token}, when an {@code auth-param} follows a bare scheme that is not
     * separated from the list comma by at least one space, and when a scheme is followed by a
     * {@code token68} or an {@code auth-param} without a space directly after it (the {@code 1*SP} of the
     * challenge grammar: a horizontal tab never separates the scheme).
     * Space and horizontal tab (RFC 9110 optional whitespace) are trimmed around a list element, a name
     * and a value, but only a space separates the scheme: any other Unicode whitespace stays in place,
     * so it makes the element malformed instead of being silently dropped.
     *
     * @param fieldValue    one raw field value, never {@code null}
     * @param maxChallenges the largest number of challenges (of any scheme) this value may open
     * @return the challenges read, or {@link Optional#empty()} if the value is refused; a blank value
     *         yields an empty challenge list
     */
    public static Optional<ChallengeList> parseChallenges(String fieldValue, int maxChallenges) {
        Objects.requireNonNull(fieldValue, "fieldValue");
        if (!passesHeaderGuard(fieldValue)) {
            return Optional.empty();
        }
        ChallengeListReader reader = new ChallengeListReader(maxChallenges);
        for (String element : splitTopLevel(fieldValue)) {
            if (!reader.accept(element)) {
                return Optional.empty();
            }
        }
        return Optional.of(reader.finish());
    }

    /**
     * The outcome of lexing one field value as a challenge list.
     *
     * @param challenges     the challenges of the read schemes in field order, unmodifiable
     * @param challengeCount the number of challenges of any scheme the value opened
     */
    public record ChallengeList(List<Challenge> challenges, int challengeCount) {
    }

    /**
     * One challenge of a read scheme.
     *
     * @param scheme      the scheme in its registered spelling: {@link #BEARER} or {@link #DPOP}
     * @param params      the {@code auth-param}s keyed by lower-case name, in field order, each quoted value
     *                    unescaped; unmodifiable
     * @param quotedNames the lower-case names of the {@code auth-param}s whose value was a
     *                    {@code quoted-string}; unmodifiable
     */
    public record Challenge(String scheme, Map<String, String> params, Set<String> quotedNames) {
    }

    /**
     * Applies the header guard described on this class: length first, then {@code CR}, {@code LF},
     * {@code NUL} before any strip, then every other C0 control character and {@code DEL}.
     *
     * @return {@code true} if the value may be read at all
     */
    private static boolean passesHeaderGuard(String value) {
        if (value.length() > MAX_HEADER_LENGTH) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge longer than %s characters", MAX_HEADER_LENGTH);
            return false;
        }
        if (HeaderValues.containsLineBreakOrNul(value)) {
            // Checked before anything is trimmed or split: a value read around the separator would turn
            // a split or folded header into an actionable challenge (fail closed).
            LOGGER.debug("Ignoring WWW-Authenticate challenge carrying CR, LF or NUL");
            return false;
        }
        if (containsOtherControlCharacter(value)) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge carrying a control character");
            return false;
        }
        return true;
    }

    /**
     * @return the index of the first character of {@code value} that is not a {@code tchar}
     */
    private static int tokenEnd(String value) {
        int i = 0;
        while (i < value.length() && isTchar(value.charAt(i))) {
            i++;
        }
        return i;
    }

    private static boolean isOptionalWhitespace(char c) {
        return c == ' ' || c == HORIZONTAL_TAB;
    }

    /**
     * Trims RFC 9110 optional whitespace — space and horizontal tab only — from both ends of
     * {@code value}. Unlike {@link String#strip()} it leaves every other Unicode whitespace in place.
     */
    private static String trimOws(String value) {
        int start = 0;
        int end = value.length();
        while (start < end && isOptionalWhitespace(value.charAt(start))) {
            start++;
        }
        while (end > start && isOptionalWhitespace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(start, end);
    }

    /**
     * Reads the list elements of one field value, tracking the challenge they currently extend.
     */
    private static final class ChallengeListReader {

        private final int maxChallenges;
        private final List<Challenge> challenges = new ArrayList<>();
        private int challengeCount;
        private @Nullable PendingChallenge current;

        ChallengeListReader(int maxChallenges) {
            this.maxChallenges = maxChallenges;
        }

        /**
         * @param element one raw list element, as split on the top-level commas
         * @return {@code false} if the element refuses the whole value
         */
        boolean accept(String element) {
            String item = trimOws(element);
            if (item.isEmpty()) {
                return true;
            }
            return !isAuthParam(item) && opensChallenge(item) ? acceptChallenge(element, item) : acceptParam(item);
        }

        /**
         * @return whether the list element, which is no {@code auth-param}, starts with a scheme: a token at the
         *         end of the element or before a space or a tab, or a read scheme before anything.
         *         Any other element is a broken part of the challenge before it. Taken for a scheme, a
         *         parameter of a read challenge with a defect in its name would be skipped, and the
         *         challenge would be read without it
         */
        private static boolean opensChallenge(String item) {
            int end = tokenEnd(item);
            return end > 0 && (end == item.length() || isOptionalWhitespace(item.charAt(end))
                    || readScheme(item.substring(0, end)) != null);
        }

        ChallengeList finish() {
            collectCurrent();
            return new ChallengeList(List.copyOf(challenges), challengeCount);
        }

        private boolean acceptParam(String item) {
            if (current == null) {
                LOGGER.debug("Ignoring WWW-Authenticate field value that does not open with a scheme");
                return false;
            }
            return current.addParam(item) || isSkippable(current.scheme, item);
        }

        /**
         * Whether a list element with a defect costs only the challenge it belongs to. Nothing is read from a
         * challenge of another scheme, so its defect is no reason to lose a read challenge beside it. A
         * misplaced quote or backslash is different: the element may then not end where the list was split,
         * and text from inside a quoted-string could be taken for a challenge.
         */
        private static boolean isSkippable(@Nullable String readScheme, String item) {
            return readScheme == null && quotesOnlyWholeValues(item);
        }

        private boolean acceptChallenge(String element, String item) {
            challengeCount++;
            if (challengeCount > maxChallenges) {
                LOGGER.debug("Ignoring WWW-Authenticate field value with too many challenges");
                return false;
            }
            collectCurrent();
            String scheme = readScheme(item.substring(0, tokenEnd(item)));
            PendingChallenge opened = PendingChallenge.open(scheme, item, spaceFollowsScheme(element));
            if (opened == null) {
                if (!isSkippable(scheme, item)) {
                    return false;
                }
                opened = PendingChallenge.skipped();
            }
            current = opened;
            return true;
        }

        /**
         * @return whether every quote and backslash of the list element is part of a complete
         *         {@code quoted-string} that directly follows a {@code =}
         */
        private static boolean quotesOnlyWholeValues(String item) {
            char previous = ' ';
            int i = 0;
            while (i < item.length()) {
                char c = item.charAt(i);
                if (c == '\\' || c == '"' && previous != '=') {
                    return false;
                }
                if (c == '"') {
                    i = closingQuote(item, i);
                    if (i < 0 || i + 1 < item.length() && !isOptionalWhitespace(item.charAt(i + 1))) {
                        return false;
                    }
                }
                if (!isOptionalWhitespace(c)) {
                    previous = c;
                }
                i++;
            }
            return true;
        }

        /**
         * @return the index of the quote that closes the one at {@code start}, or {@code -1}
         */
        private static int closingQuote(String item, int start) {
            int i = start + 1;
            while (i < item.length() && item.charAt(i) != '"') {
                i += item.charAt(i) == '\\' ? 2 : 1;
            }
            return i < item.length() ? i : -1;
        }

        /**
         * @return whether the stripped list element is an {@code auth-param}: a non-empty leading
         *         {@code token} followed, after optional whitespace, by {@code =}
         */
        private static boolean isAuthParam(String item) {
            int end = tokenEnd(item);
            if (end == 0) {
                return false;
            }
            while (end < item.length() && isOptionalWhitespace(item.charAt(end))) {
                end++;
            }
            return end < item.length() && item.charAt(end) == '=';
        }

        /**
         * @param element one raw list element, as split on the top-level commas
         * @return whether the character directly after the scheme token is a space — the {@code 1*SP} of
         *         the challenge grammar that separates a bare scheme from the list comma. A horizontal tab
         *         there is optional whitespace but not that separator
         */
        private static boolean spaceFollowsScheme(String element) {
            int start = 0;
            while (start < element.length() && isOptionalWhitespace(element.charAt(start))) {
                start++;
            }
            int schemeEnd = start + tokenEnd(element.substring(start));
            return schemeEnd < element.length() && element.charAt(schemeEnd) == ' ';
        }

        private void collectCurrent() {
            if (current != null) {
                current.collectInto(challenges);
            }
        }
    }

    /**
     * One challenge of a challenge list while its {@code auth-param}s are being read.
     */
    private static final class PendingChallenge {

        private static final String TOKEN68_SPECIALS = "-._~+/";

        /** The registered spelling of a read scheme, or {@code null} for a challenge of another scheme. */
        private final @Nullable String scheme;
        private final boolean token68;
        /**
         * Whether the scheme is followed by the {@code 1*SP} that lets auth-params follow it in later list
         * elements.
         */
        private final boolean separated;
        private final Map<String, String> params = new LinkedHashMap<>();
        private final Set<String> quotedNames = new HashSet<>();

        private PendingChallenge(@Nullable String scheme, boolean token68, boolean separated) {
            this.scheme = scheme;
            this.token68 = token68;
            this.separated = separated;
        }

        /**
         * Opens a challenge from a list element that is not an {@code auth-param}: a scheme, optionally
         * followed by at least one space and a {@code token68} or the first {@code auth-param}.
         *
         * @param scheme       the registered spelling of a read scheme, or {@code null} for another scheme
         * @param item         the list element with its optional whitespace trimmed; starts with a token
         * @param spaceFollows whether a space directly follows the scheme in the raw list element; for a
         *                     bare scheme it is what separates the scheme from the list comma. A
         *                     horizontal tab there does not count
         * @return the challenge, or {@code null} if the element has a defect
         */
        static @Nullable PendingChallenge open(@Nullable String scheme, String item, boolean spaceFollows) {
            int schemeEnd = tokenEnd(item);
            if (schemeEnd == item.length()) {
                return new PendingChallenge(scheme, false, spaceFollows);
            }
            // The scheme is separated by 1*SP: a horizontal tab is optional whitespace elsewhere, but not here.
            int restStart = afterSchemeSeparator(item, schemeEnd);
            if (restStart < 0) {
                LOGGER.debug("Ignoring WWW-Authenticate field value with a scheme not separated by a space");
                return null;
            }
            String rest = item.substring(restStart);
            if (isToken68(rest)) {
                if (scheme != null) {
                    LOGGER.debug("Ignoring WWW-Authenticate field value with a token68 %s challenge", scheme);
                    return null;
                }
                return new PendingChallenge(null, true, true);
            }
            PendingChallenge challenge = new PendingChallenge(scheme, false, true);
            return challenge.addParam(rest) ? challenge : null;
        }

        /**
         * @return a challenge of another scheme whose first element has a defect: it takes no
         *         {@code auth-param} and is never collected
         */
        static PendingChallenge skipped() {
            return new PendingChallenge(null, true, false);
        }

        /**
         * @return {@code false} if the {@code auth-param} has a defect
         */
        boolean addParam(String item) {
            if (token68) {
                LOGGER.debug("Ignoring WWW-Authenticate field value with an auth-param after a token68");
                return false;
            }
            if (!separated) {
                LOGGER.debug(
                        "Ignoring WWW-Authenticate field value with an auth-param after a bare scheme and a comma");
                return false;
            }
            return readSegment(item, Set.of(), params, quotedNames);
        }

        void collectInto(List<Challenge> challenges) {
            if (scheme != null) {
                challenges.add(new Challenge(scheme, Collections.unmodifiableMap(new LinkedHashMap<>(params)),
                        Set.copyOf(quotedNames)));
            }
        }

        /**
         * @return whether {@code value} is an RFC 9110 §11.2 {@code token68}:
         *         {@code 1*( ALPHA / DIGIT / "-" / "." / "_" / "~" / "+" / "/" ) *"="}
         */
        private static boolean isToken68(String value) {
            int i = 0;
            while (i < value.length() && isToken68Char(value.charAt(i))) {
                i++;
            }
            if (i == 0) {
                return false;
            }
            while (i < value.length() && value.charAt(i) == '=') {
                i++;
            }
            return i == value.length();
        }

        private static boolean isToken68Char(char c) {
            return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || TOKEN68_SPECIALS.indexOf(c) >= 0;
        }
    }

    private static Optional<Map<String, String>> parseParams(String paramList, Set<String> quotedOnly) {
        Map<String, String> params = new HashMap<>();
        for (String segment : splitTopLevel(paramList)) {
            if (!readSegment(segment, quotedOnly, params, null)) {
                return Optional.empty();
            }
        }
        return Optional.of(params);
    }

    /**
     * Reads one comma-separated segment of the {@code auth-param} list into {@code params}.
     * An empty segment is skipped. On both paths only RFC 9110 optional whitespace is trimmed, and an
     * unquoted value must be an RFC 9110 {@code token}.
     *
     * @param quotedNames {@code null} on the single-challenge path; on the challenge-list path the set that
     *                    receives the lower-case name of every {@code auth-param} whose value was a
     *                    {@code quoted-string}
     * @return {@code false} if the segment refuses the whole value, {@code true} otherwise
     */
    private static boolean readSegment(String segment, Set<String> quotedOnly, Map<String, String> params,
            @Nullable Set<String> quotedNames) {
        String pair = trimOws(segment);
        if (pair.isEmpty()) {
            return true;
        }
        int eq = pair.indexOf('=');
        if (eq < 0) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge with a valueless segment or a second scheme");
            return false;
        }
        String name = trimOws(pair.substring(0, eq));
        if (!isToken(name)) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge with auth-param name '%s', not a token",
                    LogSanitizer.sanitize(name));
            return false;
        }
        String key = name.toLowerCase(Locale.ROOT);
        String rawValue = trimOws(pair.substring(eq + 1));
        boolean quoted = rawValue.startsWith("\"");
        if (!quoted && (quotedOnly.contains(key) || !isToken(rawValue))) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge with an unquoted value for '%s'",
                    LogSanitizer.sanitize(key));
            return false;
        }
        // An unquoted value is a token here, so it is read as it stands.
        Optional<String> value = quoted ? unquoteStrict(rawValue) : Optional.of(rawValue);
        if (value.isEmpty()) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge with a malformed value for '%s'",
                    LogSanitizer.sanitize(key));
            return false;
        }
        if (params.putIfAbsent(key, value.get()) != null) {
            LOGGER.debug("Ignoring WWW-Authenticate challenge with duplicate auth-param '%s'",
                    LogSanitizer.sanitize(key));
            return false;
        }
        if (quotedNames != null && quoted) {
            quotedNames.add(key);
        }
        return true;
    }

    /**
     * Splits {@code input} on top-level commas — commas that are not inside a double-quoted string.
     * Backslash escapes are honoured inside quotes so {@code \"} does not prematurely close the
     * quoted-string and a comma inside the quotes stays with its value.
     */
    private static List<String> splitTopLevel(String input) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        boolean escaped = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (escaped) {
                current.append(c);
                escaped = false;
            } else if (c == '\\' && inQuotes) {
                current.append(c);
                escaped = true;
            } else if (c == '"') {
                inQuotes = !inQuotes;
                current.append(c);
            } else if (c == ',' && !inQuotes) {
                parts.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        parts.add(current.toString());
        return parts;
    }

    /**
     * Reads a {@code quoted-string} that must be the whole value, unescaping backslash escapes
     * ({@code \"} → {@code "}, {@code \\} → {@code \}) per RFC 9110 §5.6.4: the closing quote is the last
     * character and is not escaped. An unterminated quote, a trailing backslash or text after the closing
     * quote yields empty.
     */
    private static Optional<String> unquoteStrict(String value) {
        StringBuilder sb = new StringBuilder(value.length());
        boolean escaped = false;
        for (int i = 1; i < value.length(); i++) {
            char c = value.charAt(i);
            if (escaped) {
                sb.append(c);
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '"') {
                return i == value.length() - 1 ? Optional.of(sb.toString()) : Optional.empty();
            } else {
                sb.append(c);
            }
        }
        return Optional.empty();
    }

    private static boolean containsOtherControlCharacter(String value) {
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if ((c < 0x20 && c != HORIZONTAL_TAB) || c == DELETE) {
                return true;
            }
        }
        return false;
    }

    /**
     * @return whether {@code name} is an RFC 9110 {@code token}: one or more {@code tchar}
     */
    private static boolean isToken(String name) {
        if (name.isEmpty()) {
            return false;
        }
        return tokenEnd(name) == name.length();
    }

    private static boolean isTchar(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                || TOKEN_SPECIALS.indexOf(c) >= 0;
    }
}
