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
package de.cuioss.sheriff.token.commons.error;

import org.jspecify.annotations.Nullable;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Neutralizes an untrusted, externally-sourced value before it is written into a log line or a
 * caller-visible message, defending against log injection / log forging (CWE-117).
 * <p>
 * The sanitizer escapes (rather than drops) {@code CR}, {@code LF}, tab, the remaining ASCII control
 * characters, DEL, the C1 control characters U+0080 to U+009F (including U+0085 NEL), the Unicode
 * line separators U+2028 (LS) and U+2029 (PS) — which Unicode-aware log viewers and appenders treat as
 * line breaks — and the bidirectional controls U+202A to U+202E and U+2066 to U+2069 — which reorder
 * the displayed text and can disguise what a line says (CVE-2021-42574, "Trojan Source") — as well as
 * every other format character of Unicode general category {@code Cf} (for example U+00AD SOFT HYPHEN,
 * the zero-width characters U+200B to U+200F, U+2060 to U+2064, U+FEFF and the supplementary tag
 * characters U+E0001 and U+E0020 to U+E007F), which are invisible and can hide or smuggle content, and
 * every unpaired surrogate, which is not a valid character at all — preserving the value's investigative
 * content while making it impossible to inject a line break, a reordering or an invisible character.
 * {@code CR}, {@code LF} and tab render as {@code \r}, {@code \n} and {@code \t}; every other escaped
 * character renders as a backslash-{@code u} four-digit hex escape, one per UTF-16 unit, so a
 * supplementary {@code Cf} code point renders as the escapes of both halves of its surrogate pair. A
 * surrogate pair of any other supplementary character (an emoji, say) is kept as it is.
 * <p>
 * The value is also truncated to {@value #MAX_LENGTH} characters before escaping, so an attacker cannot
 * flood the output with an arbitrarily long value. The cut never splits a surrogate pair: when the last
 * retained character would be the high half of a valid pair whose low half lies beyond the cut, one
 * character fewer is kept; an unpaired high surrogate at the cut is kept and escaped. When truncation
 * occurs the marker {@value #TRUNCATION_MARKER} is appended so the elision is visible.
 * <p>
 * A second, parameterised form,
 * {@link #sanitize(String, char, int, String)}, replaces each of the same unsafe characters (each unsafe
 * UTF-16 unit) with a caller-chosen replacement character instead of escaping it, and truncates to a caller-chosen length
 * with a caller-chosen marker. The JWE header and JWK field sanitisers use it with {@code '?'},
 * 64 characters and {@code "..."}.
 * <p>
 * A third form, {@link #escapeNonPrintableAscii(String, int, String)}, is stricter: it escapes every
 * character outside printable ASCII and the backslash itself, with upper-case hex, so the result is
 * printable ASCII only - for a sink that must not carry any non-ASCII character at all.
 * <p>
 * A fourth form, {@link #escapePreservingUnicode(String, int, String)}, escapes exactly the characters
 * {@link #sanitize(String)} treats as unsafe plus the backslash, all as upper-case backslash-{@code u}
 * escapes without short forms, and keeps every other character — umlauts, CJK, emoji — as it is, for a
 * sink that should stay readable in any language yet must stay unambiguous. Built on it,
 * {@link #renderCauseChain(Throwable)} renders an exception and its causes as one bounded line of the
 * form {@code SimpleClassName: message <- SimpleClassName: message}.
 * <p>
 * This is the single implementation of that behaviour. It lives in the {@code commons} base layer so
 * both the base layer itself ({@link InboundErrorNormalizer}, the JWK transport type) and the layers
 * above it (the client engine, the JWE decryptor), which may depend on the base layer but not the
 * other way round (ADR-0001), share it. The utility is stateless.
 *
 * @since 1.0
 * @see <a href="https://owasp.org/www-community/attacks/Log_Injection">OWASP Log Injection</a>
 */
public final class ErrorTextSanitizer {

    /** Maximum number of source characters retained; longer values are truncated to bound flooding. */
    public static final int MAX_LENGTH = 256;

    /** Appended when a value is truncated, so the elision is visible. */
    public static final String TRUNCATION_MARKER = "...[truncated]";

    /**
     * Maximum number of throwables {@link #renderCauseChain(Throwable)} renders before it marks the rest
     * of the chain as elided.
     *
     * @since 1.0
     */
    public static final int MAX_CAUSE_DEPTH = 10;

    /** Joins two rendered elements of a cause chain, the cause on the right. */
    private static final String CAUSE_SEPARATOR = " <- ";

    /** Appended by {@link #renderCauseChain(Throwable)} when causes beyond {@link #MAX_CAUSE_DEPTH} remain. */
    private static final String CAUSE_ELISION = CAUSE_SEPARATOR + "...";

    /** Rendered by {@link #renderCauseChain(Throwable)} for a message whose {@code getMessage} throws. */
    private static final String MESSAGE_UNAVAILABLE = "[message unavailable]";

    /** Rendered by {@link #renderCauseChain(Throwable)} for a cause whose {@code getCause} throws. */
    private static final String CAUSE_UNAVAILABLE = "[cause unavailable]";

    /** U+007F DELETE, the first character of the DEL plus C1 control range. */
    private static final char DELETE = 0x007F;

    /** U+009F APPLICATION PROGRAM COMMAND, the last C1 control character. */
    private static final char LAST_C1_CONTROL = 0x009F;

    /** U+2028 LINE SEPARATOR (LS). */
    private static final char LINE_SEPARATOR = 0x2028;

    /** U+2029 PARAGRAPH SEPARATOR (PS). */
    private static final char PARAGRAPH_SEPARATOR = 0x2029;

    /** U+202A LEFT-TO-RIGHT EMBEDDING, the first of the embedding and override controls. */
    private static final char FIRST_EMBEDDING_CONTROL = 0x202A;

    /** U+202E RIGHT-TO-LEFT OVERRIDE, the last of the embedding and override controls. */
    private static final char LAST_EMBEDDING_CONTROL = 0x202E;

    /** U+2066 LEFT-TO-RIGHT ISOLATE, the first of the isolate controls. */
    private static final char FIRST_ISOLATE_CONTROL = 0x2066;

    /** U+2069 POP DIRECTIONAL ISOLATE, the last of the isolate controls. */
    private static final char LAST_ISOLATE_CONTROL = 0x2069;

    /** U+0020 SPACE, the first printable ASCII character. */
    private static final char FIRST_PRINTABLE_ASCII = 0x0020;

    /** U+007E TILDE, the last printable ASCII character. */
    private static final char LAST_PRINTABLE_ASCII = 0x007E;

    /** U+005C REVERSE SOLIDUS, escaped by the printable-ASCII form so a backslash always starts an escape. */
    private static final char BACKSLASH = 0x005C;

    private ErrorTextSanitizer() {
        // utility class — never instantiated
    }

    /**
     * Escapes {@code CR}, {@code LF}, tab, every other ASCII control character, DEL, the C1 control
     * characters U+0080 to U+009F (including U+0085 NEL), the Unicode line separators U+2028 (LS)
     * and U+2029 (PS), the bidirectional controls U+202A to U+202E and U+2066 to U+2069, every other
     * format character of general category {@code Cf} (BMP or supplementary) and every unpaired surrogate
     * in {@code value} — all but {@code CR}, {@code LF} and tab as a lower-case backslash-{@code u}
     * four-digit hex escape per UTF-16 unit — so it cannot forge, visually reorder or invisibly alter a
     * log or response line, and truncates the value to {@value #MAX_LENGTH} characters (one fewer when
     * the cut would split a surrogate pair) to bound flooding.
     *
     * @param value the untrusted value to sanitize; may be {@code null}
     * @return the sanitized (and, when over-long, truncated and marked) value, or {@code null} when
     *         {@code value} is {@code null}
     */
    public static @Nullable String sanitize(@Nullable String value) {
        if (value == null) {
            return null;
        }
        boolean truncated = value.length() > MAX_LENGTH;
        String bounded = truncated ? cut(value, MAX_LENGTH) : value;
        StringBuilder sanitized = new StringBuilder(bounded.length());
        for (int i = 0; i < bounded.length(); i++) {
            char c = bounded.charAt(i);
            switch (c) {
                case '\r' -> sanitized.append("\\r");
                case '\n' -> sanitized.append("\\n");
                case '\t' -> sanitized.append("\\t");
                default -> {
                    if (isUnsafeAt(bounded, i)) {
                        sanitized.append(String.format("\\u%04x", (int) c));
                    } else {
                        sanitized.append(c);
                    }
                }
            }
        }
        if (truncated) {
            sanitized.append(TRUNCATION_MARKER);
        }
        return sanitized.toString();
    }

    /**
     * Replaces every character {@link #sanitize(String)} would escape — the ASCII control characters
     * (including {@code CR}, {@code LF} and tab), DEL, the C1 control characters U+0080 to U+009F, the
     * Unicode line separators U+2028 (LS) and U+2029 (PS), the bidirectional controls U+202A to U+202E
     * and U+2066 to U+2069, every other format character of general category {@code Cf} and every
     * unpaired surrogate — with {@code replacement}, one replacement per unsafe UTF-16 unit, so a
     * supplementary {@code Cf} code point is replaced by two. A value longer than {@code maxLength}
     * characters keeps its first {@code maxLength} characters followed by {@code truncationMarker}; when
     * that cut would split a surrogate pair, it keeps one character fewer.
     * <p>
     * The result cannot forge a new log or message line only when {@code replacement} and
     * {@code truncationMarker} themselves contain no such character. This method does not validate
     * either argument; the caller must pass safe values, such as constants.
     *
     * @param value            the untrusted value to sanitize, never {@code null}
     * @param replacement      the character written in place of each unsafe character; must itself be
     *                         neither a control character nor a line separator
     * @param maxLength        the maximum number of source characters retained
     * @param truncationMarker appended when the value was truncated; must contain neither a control
     *                         character nor a line separator
     * @return the sanitized, length-bounded value
     */
    public static String sanitize(String value, char replacement, int maxLength, String truncationMarker) {
        boolean truncated = value.length() > maxLength;
        String bounded = truncated ? cut(value, maxLength) : value;
        StringBuilder sanitized = new StringBuilder(bounded.length() + truncationMarker.length());
        for (int i = 0; i < bounded.length(); i++) {
            sanitized.append(isUnsafeAt(bounded, i) ? replacement : bounded.charAt(i));
        }
        if (truncated) {
            sanitized.append(truncationMarker);
        }
        return sanitized.toString();
    }

    /**
     * Escapes every UTF-16 character outside printable ASCII (U+0020 to U+007E), and the backslash itself,
     * as an upper-case backslash-{@code u} four-digit hex escape, so the result consists of printable ASCII
     * only. This covers the control characters, DEL, the C1 controls, the Unicode line separators, the
     * bidirectional controls, zero-width and combining characters, every ordinary non-ASCII letter, and
     * each half of a surrogate pair (escaped separately). Escaping the backslash keeps the rendering
     * unambiguous: a backslash in the result always starts an escape.
     * <p>
     * The cap counts source characters before escaping: a value longer than {@code maxLength} keeps its
     * first {@code maxLength} characters, escapes them, and appends {@code truncationMarker}. The cut may
     * fall between the two halves of a surrogate pair; because every half is escaped, no lone surrogate is
     * ever written raw. The marker is appended only when the value was truncated, and is not escaped, so the
     * caller must pass a printable-ASCII constant.
     *
     * @param value            the untrusted value to escape; may be {@code null}
     * @param maxLength        the maximum number of source characters retained, not negative
     * @param truncationMarker appended when the value was truncated; must itself be printable ASCII
     * @return the escaped, length-bounded value, or {@code null} when {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code maxLength} is negative
     * @since 1.0
     */
    public static @Nullable String escapeNonPrintableAscii(@Nullable String value, int maxLength,
            String truncationMarker) {
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must not be negative, got " + maxLength);
        }
        if (value == null) {
            return null;
        }
        boolean truncated = value.length() > maxLength;
        int end = truncated ? maxLength : value.length();
        StringBuilder escaped = new StringBuilder(end + (truncated ? truncationMarker.length() : 0));
        for (int i = 0; i < end; i++) {
            char c = value.charAt(i);
            if (c < FIRST_PRINTABLE_ASCII || c > LAST_PRINTABLE_ASCII || c == BACKSLASH) {
                escaped.append(String.format("\\u%04X", (int) c));
            } else {
                escaped.append(c);
            }
        }
        if (truncated) {
            escaped.append(truncationMarker);
        }
        return escaped.toString();
    }

    /**
     * Escapes every character {@link #sanitize(String)} treats as unsafe — every ASCII control
     * character ({@code CR}, {@code LF} and tab included), DEL, the C1 control characters U+0080 to
     * U+009F, the Unicode line separators U+2028 (LS) and U+2029 (PS), every format character of general
     * category {@code Cf} (BMP or supplementary, the bidirectional controls included) and every unpaired
     * surrogate — and the backslash U+005C, each as an upper-case backslash-{@code u} four-digit hex
     * escape per UTF-16 unit, with no short forms. Every other character, including printable ASCII,
     * umlauts, CJK and a valid surrogate pair of a non-{@code Cf} character, is written as it is, so the
     * result stays readable while a backslash in it always starts an escape.
     * <p>
     * A value longer than {@code maxLength} characters keeps its first {@code maxLength} characters (one
     * fewer when the cut would split a surrogate pair, so no lone half of a pair is produced) and is
     * followed by {@code truncationMarker}. The marker is appended only when the value was truncated and
     * is not escaped, so the caller must pass a safe constant.
     *
     * @param value            the untrusted value to escape; may be {@code null}
     * @param maxLength        the maximum number of source characters retained, not negative
     * @param truncationMarker appended when the value was truncated; must itself contain no unsafe
     *                         character
     * @return the escaped, length-bounded value, or {@code null} when {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code maxLength} is negative
     * @since 1.0
     */
    public static @Nullable String escapePreservingUnicode(@Nullable String value, int maxLength,
            String truncationMarker) {
        if (maxLength < 0) {
            throw new IllegalArgumentException("maxLength must not be negative, got " + maxLength);
        }
        if (value == null) {
            return null;
        }
        boolean truncated = value.length() > maxLength;
        String bounded = truncated ? cut(value, maxLength) : value;
        StringBuilder escaped = new StringBuilder(bounded.length() + (truncated ? truncationMarker.length() : 0));
        for (int i = 0; i < bounded.length(); i++) {
            char c = bounded.charAt(i);
            if (c == BACKSLASH || isUnsafeAt(bounded, i)) {
                escaped.append(String.format("\\u%04X", (int) c));
            } else {
                escaped.append(c);
            }
        }
        if (truncated) {
            escaped.append(truncationMarker);
        }
        return escaped.toString();
    }

    /**
     * Renders {@code throwable} and its chain of causes as one line, each element as
     * {@code SimpleClassName: message} — the class name alone when the message is {@code null}, and the
     * fully qualified name when the simple name is empty, as for an anonymous class — joined by
     * {@code " <- "}, the cause on the right. Each message passes through
     * {@link #escapePreservingUnicode(String, int, String)} with {@value #MAX_LENGTH} characters and
     * {@value #TRUNCATION_MARKER}, so the line can neither be forged nor flooded by a message.
     * <p>
     * At most {@value #MAX_CAUSE_DEPTH} elements are rendered; when further causes remain,
     * {@code " <- ..."} is appended. A cyclic chain stops, without that marker, at the first throwable
     * already rendered.
     * <p>
     * This method is called where a failure is being reported, so a throwable that throws from its own
     * {@code getMessage} or {@code getCause} does not replace that failure with another one: the element is
     * rendered with {@value #MESSAGE_UNAVAILABLE} for its message, and the chain ends with
     * {@value #CAUSE_UNAVAILABLE} in place of the cause.
     *
     * @param throwable the throwable to render, never {@code null}
     * @return the rendered cause chain
     * @since 1.0
     */
    public static String renderCauseChain(Throwable throwable) {
        Set<Throwable> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        StringBuilder rendered = new StringBuilder();
        Throwable current = throwable;
        int depth = 0;
        while (current != null && visited.add(current)) {
            if (depth == MAX_CAUSE_DEPTH) {
                rendered.append(CAUSE_ELISION);
                break;
            }
            if (depth > 0) {
                rendered.append(CAUSE_SEPARATOR);
            }
            appendCauseElement(rendered, current);
            depth++;
            current = causeOf(current, rendered);
        }
        return rendered.toString();
    }

    /**
     * Reads the cause of a throwable, any subclass of which may override {@code getCause} and throw from it.
     *
     * @param throwable the throwable to ask
     * @param rendered  the line being built, marked when the cause cannot be read
     * @return the cause, or {@code null} when there is none or it cannot be read
     */
    private static @Nullable Throwable causeOf(Throwable throwable, StringBuilder rendered) {
        try {
            return throwable.getCause();
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException ignored) {
            // Deliberately broad: any subclass may override the method, which declares no throws, and what one
            // throws must not hide the failure being reported. An Error still propagates.
            rendered.append(CAUSE_SEPARATOR).append(CAUSE_UNAVAILABLE);
            return null;
        }
    }

    /**
     * Reads the message of a throwable, any subclass of which may override {@code getMessage} and throw from it.
     *
     * @param throwable the throwable to ask
     * @return the escaped message, {@value #MESSAGE_UNAVAILABLE} when it cannot be read, or {@code null}
     */
    private static @Nullable String messageOf(Throwable throwable) {
        try {
            return escapePreservingUnicode(throwable.getMessage(), MAX_LENGTH, TRUNCATION_MARKER);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException ignored) {
            // Deliberately broad: any subclass may override the method, which declares no throws, and what one
            // throws must not hide the failure being reported. An Error still propagates.
            return MESSAGE_UNAVAILABLE;
        }
    }

    /**
     * Appends one element of a cause chain: the class name and, when present, the escaped message.
     *
     * @param rendered  the line being built
     * @param throwable the throwable to render
     */
    private static void appendCauseElement(StringBuilder rendered, Throwable throwable) {
        String simpleName = throwable.getClass().getSimpleName();
        // A class name is normally a Java identifier, but a generated class (a proxy, a bytecode-built
        // type) can carry any character; escape it like the message so the line cannot be forged.
        rendered.append(escapePreservingUnicode(
                simpleName.isEmpty() ? throwable.getClass().getName() : simpleName, MAX_LENGTH, TRUNCATION_MARKER));
        String message = messageOf(throwable);
        if (message != null) {
            rendered.append(": ").append(message);
        }
    }

    /**
     * Keeps the first {@code maxLength} characters of {@code value}, or one fewer when the last kept
     * character would be the high half of a valid surrogate pair whose low half lies beyond the cut, so
     * the cut never separates the two halves of a pair. An unpaired high surrogate at the cut boundary
     * (one not followed by a low surrogate) is kept, so the escape loop renders it as unsafe rather than
     * dropping it silently.
     *
     * @param value     the value to cut, longer than {@code maxLength}
     * @param maxLength the maximum number of characters kept
     * @return the leading part of {@code value}
     */
    private static String cut(String value, int maxLength) {
        int end = maxLength;
        if (end > 0 && end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))
                && Character.isLowSurrogate(value.charAt(end))) {
            end--;
        }
        return value.substring(0, end);
    }

    /**
     * Decides, code-point aware, whether the UTF-16 unit at {@code index} is escaped by
     * {@link #sanitize(String)} and replaced by {@link #sanitize(String, char, int, String)}:
     * <ul>
     * <li>a half of a valid surrogate pair is unsafe exactly when the pair's code point is a format
     * character ({@code Cf}, such as the tag characters U+E0001 and U+E0020 to U+E007F), so both halves
     * of such a pair are unsafe and both halves of any other pair are kept;</li>
     * <li>an unpaired surrogate (a high surrogate not followed by a low one, or a low surrogate not
     * preceded by a high one) is unsafe;</li>
     * <li>any other character is unsafe when {@link #isUnsafe(char)} says so.</li>
     * </ul>
     *
     * @param value the value being sanitized
     * @param index the index of the UTF-16 unit to test, within {@code value}
     * @return whether the unit at {@code index} is unsafe
     */
    private static boolean isUnsafeAt(String value, int index) {
        char c = value.charAt(index);
        if (Character.isHighSurrogate(c)) {
            int next = index + 1;
            return next >= value.length() || !Character.isLowSurrogate(value.charAt(next))
                    || isFormatCodePoint(Character.toCodePoint(c, value.charAt(next)));
        }
        if (Character.isLowSurrogate(c)) {
            int previous = index - 1;
            return previous < 0 || !Character.isHighSurrogate(value.charAt(previous))
                    || isFormatCodePoint(Character.toCodePoint(value.charAt(previous), c));
        }
        return isUnsafe(c);
    }

    /**
     * @param c the BMP character to test, not a surrogate
     * @return whether {@code c} is an ASCII or C1 control character, DEL, a Unicode line separator, a
     *         bidirectional control or any other format character of general category {@code Cf}
     *         (U+00AD, U+0600 to U+0605, U+061C, U+06DD, U+070F, U+180E, U+200B to U+200F, U+2060 to
     *         U+2064, U+2066 to U+206F, U+FEFF, U+FFF9 to U+FFFB and the like)
     */
    private static boolean isUnsafe(char c) {
        return isControlCharacter(c) || isUnicodeLineSeparator(c) || isBidiControl(c) || isFormatCodePoint(c);
    }

    /**
     * @param codePoint the code point to test
     * @return whether {@code codePoint} has the Unicode general category {@code Cf} (format character)
     */
    private static boolean isFormatCodePoint(int codePoint) {
        return Character.getType(codePoint) == Character.FORMAT;
    }

    /**
     * @param c the character to test
     * @return whether {@code c} is a bidirectional embedding, override or isolate control (U+202A to
     *         U+202E, U+2066 to U+2069), which reorders how the surrounding text is displayed
     */
    private static boolean isBidiControl(char c) {
        return (c >= FIRST_EMBEDDING_CONTROL && c <= LAST_EMBEDDING_CONTROL)
                || (c >= FIRST_ISOLATE_CONTROL && c <= LAST_ISOLATE_CONTROL);
    }

    /**
     * @param c the character to test
     * @return whether {@code c} is an ASCII control character (below U+0020), DEL (U+007F) or a C1
     *         control character (U+0080 to U+009F, including U+0085 NEL)
     */
    static boolean isControlCharacter(char c) {
        return c < 0x20 || (c >= DELETE && c <= LAST_C1_CONTROL);
    }

    /**
     * @param c the character to test
     * @return whether {@code c} is one of the Unicode line separators U+2028 (LS) or U+2029 (PS), which
     *         Unicode-aware log viewers and appenders render as a line break
     */
    private static boolean isUnicodeLineSeparator(char c) {
        return c == LINE_SEPARATOR || c == PARAGRAPH_SEPARATOR;
    }
}
