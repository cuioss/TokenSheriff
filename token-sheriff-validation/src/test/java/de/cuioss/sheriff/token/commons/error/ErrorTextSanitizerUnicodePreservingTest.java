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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.InputStream;
import java.io.Serial;
import java.lang.invoke.MethodHandles;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the Unicode-preserving escape form {@link ErrorTextSanitizer#escapePreservingUnicode(String, int, String)}
 * and the cause-chain renderer {@link ErrorTextSanitizer#renderCauseChain(Throwable)}: every character the
 * default form treats as unsafe, and the backslash, renders as an upper-case backslash-{@code u} escape
 * without short forms, while umlauts, CJK and a valid emoji pair stay verbatim.
 * <p>
 * Every expected escape is built from {@link #BACKSLASH} and a code-point constant, and every raw input
 * character from a code-point constant, never from a source escape, because the compiler translates a
 * backslash-{@code u} sequence in a literal before parsing.
 */
@DisplayName("ErrorTextSanitizer Unicode-preserving escape form and cause-chain renderer")
class ErrorTextSanitizerUnicodePreservingTest {

    /** A single backslash, used to build expected escape sequences without source escapes. */
    private static final String BACKSLASH = String.valueOf((char) 92);

    private static final char CARRIAGE_RETURN = (char) 0x000D;
    private static final char LINE_FEED = (char) 0x000A;
    private static final char TAB = (char) 0x0009;
    private static final char RIGHT_TO_LEFT_OVERRIDE = (char) 0x202E;
    private static final char HIGH_SURROGATE = (char) 0xD800;
    private static final char LOW_SURROGATE = (char) 0xDC00;
    private static final int GRINNING_FACE = 0x1F600;
    private static final int LANGUAGE_TAG = 0xE0001;

    private static final int MAX_LENGTH = 64;
    private static final String MARKER = "...";

    @Nested
    @DisplayName("escapePreservingUnicode")
    class EscapePreservingUnicode {

        /**
         * @return each escaped class: description, input, expected rendering
         */
        static Stream<Arguments> escapedClasses() {
            char[] tagPair = Character.toChars(LANGUAGE_TAG);
            return Stream.of(
                    Arguments.of("CR", String.valueOf(CARRIAGE_RETURN), BACKSLASH + "u000D"),
                    Arguments.of("LF", String.valueOf(LINE_FEED), BACKSLASH + "u000A"),
                    Arguments.of("tab", String.valueOf(TAB), BACKSLASH + "u0009"),
                    Arguments.of("C0 NUL", String.valueOf((char) 0x0000), BACKSLASH + "u0000"),
                    Arguments.of("C0 ESC", String.valueOf((char) 0x001B), BACKSLASH + "u001B"),
                    Arguments.of("DEL", String.valueOf((char) 0x007F), BACKSLASH + "u007F"),
                    Arguments.of("C1 NEL", String.valueOf((char) 0x0085), BACKSLASH + "u0085"),
                    Arguments.of("C1 APC", String.valueOf((char) 0x009F), BACKSLASH + "u009F"),
                    Arguments.of("LS", String.valueOf((char) 0x2028), BACKSLASH + "u2028"),
                    Arguments.of("PS", String.valueOf((char) 0x2029), BACKSLASH + "u2029"),
                    Arguments.of("bidi override", String.valueOf(RIGHT_TO_LEFT_OVERRIDE), BACKSLASH + "u202E"),
                    Arguments.of("bidi isolate", String.valueOf((char) 0x2066), BACKSLASH + "u2066"),
                    Arguments.of("Cf BMP soft hyphen", String.valueOf((char) 0x00AD), BACKSLASH + "u00AD"),
                    Arguments.of("Cf BMP zero-width space", String.valueOf((char) 0x200B), BACKSLASH + "u200B"),
                    Arguments.of("Cf BMP byte order mark", String.valueOf((char) 0xFEFF), BACKSLASH + "uFEFF"),
                    Arguments.of("Cf supplementary pair", new String(tagPair), escape(tagPair[0]) + escape(tagPair[1])),
                    Arguments.of("lone high surrogate", String.valueOf(HIGH_SURROGATE), BACKSLASH + "uD800"),
                    Arguments.of("lone low surrogate", String.valueOf(LOW_SURROGATE), BACKSLASH + "uDC00"),
                    Arguments.of("backslash", BACKSLASH, BACKSLASH + "u005C"));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("escapedClasses")
        @DisplayName("Should escape each unsafe class and the backslash as upper-case backslash-u")
        void shouldEscapeUnsafeClass(String description, String unsafe, String expectedEscape) {
            String rendered = ErrorTextSanitizer.escapePreservingUnicode("left" + unsafe + "right", MAX_LENGTH,
                    MARKER);

            assertEquals("left" + expectedEscape + "right", rendered, description);
        }

        @Test
        @DisplayName("Should render CR, LF and tab without short forms")
        void shouldNotUseShortForms() {
            String value = "a" + CARRIAGE_RETURN + LINE_FEED + TAB + "b";

            String rendered = ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER);

            assertAll(
                    () -> assertEquals("a" + BACKSLASH + "u000D" + BACKSLASH + "u000A" + BACKSLASH + "u0009b",
                            rendered),
                    () -> assertFalse(rendered.contains(BACKSLASH + "r"), "no short form for CR"),
                    () -> assertFalse(rendered.contains(BACKSLASH + "n"), "no short form for LF"),
                    () -> assertFalse(rendered.contains(BACKSLASH + "t"), "no short form for tab"));
        }

        /**
         * @return inputs kept verbatim: description, input
         */
        static Stream<Arguments> verbatimInputs() {
            return Stream.of(
                    Arguments.of("printable ASCII", "Hello, World! ~"),
                    Arguments.of("umlauts and sharp s", new String(new char[]{0x00E4, 0x00F6, 0x00FC, 0x00C4, 0x00DF})),
                    Arguments.of("CJK", new String(new char[]{0x6F22, 0x5B57})),
                    Arguments.of("valid emoji pair", "a" + new String(Character.toChars(GRINNING_FACE)) + "b"));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("verbatimInputs")
        @DisplayName("Should keep printable ASCII, umlauts, CJK and a valid emoji pair verbatim")
        void shouldKeepVerbatim(String description, String value) {
            assertEquals(value, ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER), description);
        }

        @Test
        @DisplayName("Should return null for a null value")
        void shouldReturnNullForNull() {
            assertNull(ErrorTextSanitizer.escapePreservingUnicode(null, MAX_LENGTH, MARKER));
        }

        @Test
        @DisplayName("Should reject a negative maxLength")
        void shouldRejectNegativeMaxLength() {
            assertThrows(IllegalArgumentException.class,
                    () -> ErrorTextSanitizer.escapePreservingUnicode("value", -1, MARKER));
        }

        @Test
        @DisplayName("Should keep a value of exactly maxLength characters whole")
        void shouldKeepValueAtExactlyMaxLength() {
            String value = "x".repeat(MAX_LENGTH);

            assertEquals(value, ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER));
        }

        @Test
        @DisplayName("Should cut a value one character over maxLength and append the marker")
        void shouldCutValueOverMaxLength() {
            String value = "x".repeat(MAX_LENGTH + 1);

            assertEquals("x".repeat(MAX_LENGTH) + MARKER,
                    ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER));
        }

        @Test
        @DisplayName("Should count source characters, not escape output, against maxLength")
        void shouldCountSourceCharacters() {
            String value = String.valueOf(LINE_FEED).repeat(MAX_LENGTH);

            assertEquals((BACKSLASH + "u000A").repeat(MAX_LENGTH),
                    ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER));
        }

        @Test
        @DisplayName("Should not split a surrogate pair straddling the cut into a raw lone half")
        void shouldNotSplitPairAtCut() {
            String emoji = new String(Character.toChars(GRINNING_FACE));
            String value = "a".repeat(MAX_LENGTH - 1) + emoji + "z";

            String rendered = ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER);

            assertAll(
                    () -> assertEquals("a".repeat(MAX_LENGTH - 1) + MARKER, rendered),
                    () -> assertTrue(rendered.chars().noneMatch(c -> Character.isSurrogate((char) c)),
                            "no lone surrogate half is produced: " + rendered));
        }

        @Test
        @DisplayName("Should keep and escape an unpaired high surrogate at the cut instead of dropping it")
        void shouldKeepUnpairedHighSurrogateAtCut() {
            String value = "a".repeat(MAX_LENGTH - 1) + HIGH_SURROGATE + "b";

            String rendered = ErrorTextSanitizer.escapePreservingUnicode(value, MAX_LENGTH, MARKER);

            assertAll(
                    () -> assertEquals("a".repeat(MAX_LENGTH - 1) + BACKSLASH + "uD800" + MARKER, rendered),
                    () -> assertTrue(rendered.chars().noneMatch(c -> Character.isSurrogate((char) c)),
                            "no raw surrogate is produced: " + rendered));
        }
    }

    @Nested
    @DisplayName("renderCauseChain")
    class RenderCauseChain {

        @Test
        @DisplayName("Should render a single throwable as class name and message")
        void shouldRenderSingleThrowable() {
            assertEquals("IllegalStateException: boom",
                    ErrorTextSanitizer.renderCauseChain(new IllegalStateException("boom")));
        }

        @Test
        @DisplayName("Should render the class name alone when the message is null")
        void shouldRenderClassNameForNullMessage() {
            assertEquals("IllegalStateException", ErrorTextSanitizer.renderCauseChain(new IllegalStateException()));
        }

        @Test
        @DisplayName("Should render the cause on the right of its wrapper")
        void shouldRenderCauseOnTheRight() {
            Throwable chain = new IllegalStateException("outer", new IllegalArgumentException("inner"));

            assertEquals("IllegalStateException: outer <- IllegalArgumentException: inner",
                    ErrorTextSanitizer.renderCauseChain(chain));
        }

        @Test
        @DisplayName("Should escape CR, LF and a bidi override in a message")
        void shouldEscapeUnsafeMessage() {
            String message = "a" + CARRIAGE_RETURN + LINE_FEED + "b" + RIGHT_TO_LEFT_OVERRIDE + "c";

            String rendered = ErrorTextSanitizer.renderCauseChain(new IllegalArgumentException(message));

            assertAll(
                    () -> assertEquals("IllegalArgumentException: a" + BACKSLASH + "u000D" + BACKSLASH + "u000Ab"
                            + BACKSLASH + "u202Ec", rendered),
                    () -> assertEquals(-1, rendered.indexOf(CARRIAGE_RETURN), "no raw CR"),
                    () -> assertEquals(-1, rendered.indexOf(LINE_FEED), "no raw LF"),
                    () -> assertEquals(-1, rendered.indexOf(RIGHT_TO_LEFT_OVERRIDE), "no raw U+202E"));
        }

        @Test
        @DisplayName("Should truncate an over-long message with the default length and marker")
        void shouldTruncateOverLongMessage() {
            String message = "x".repeat(ErrorTextSanitizer.MAX_LENGTH + 10);

            assertEquals("IllegalStateException: " + "x".repeat(ErrorTextSanitizer.MAX_LENGTH)
                    + ErrorTextSanitizer.TRUNCATION_MARKER,
                    ErrorTextSanitizer.renderCauseChain(new IllegalStateException(message)));
        }

        @Test
        @DisplayName("Should keep and escape an unpaired high surrogate at the message cut")
        void shouldKeepUnpairedHighSurrogateAtMessageCut() {
            String message = "x".repeat(ErrorTextSanitizer.MAX_LENGTH - 1) + HIGH_SURROGATE + "y";

            assertEquals("IllegalStateException: " + "x".repeat(ErrorTextSanitizer.MAX_LENGTH - 1) + BACKSLASH
                    + "uD800" + ErrorTextSanitizer.TRUNCATION_MARKER,
                    ErrorTextSanitizer.renderCauseChain(new IllegalStateException(message)));
        }

        @Test
        @DisplayName("Should render the fully qualified name of an anonymous class")
        void shouldRenderAnonymousClassName() {
            Throwable anonymous = new IllegalStateException("anon") {
                private static final long serialVersionUID = 1L;
            };

            assertEquals(anonymous.getClass().getName() + ": anon", ErrorTextSanitizer.renderCauseChain(anonymous));
        }

        @Test
        @DisplayName("Should escape a class name that carries characters no source file can")
        void shouldEscapeAHostileClassName() throws Exception {
            // The JVM admits any character but . ; [ / in a class name
            Throwable hostile = throwableOfClassNamed("Evil\nFORGED\u202Eabc");

            assertEquals("Evil" + BACKSLASH + "u000AFORGED" + BACKSLASH + "u202Eabc: boom",
                    ErrorTextSanitizer.renderCauseChain(hostile));
        }

        /** Defines a copy of {@link TemplateException} under another name of the same length in bytes. */
        private static Throwable throwableOfClassNamed(String name) throws ReflectiveOperationException, IOException {
            String template = TemplateException.class.getSimpleName();
            byte[] compiled;
            try (InputStream in = TemplateException.class.getResourceAsStream(template + ".class")) {
                compiled = in.readAllBytes();
            }
            byte[] encoded = name.getBytes(StandardCharsets.UTF_8);
            assertEquals(template.length(), encoded.length, "precondition: the constant pool keeps its layout");
            String renamed = new String(compiled, StandardCharsets.ISO_8859_1)
                    .replace(template, new String(encoded, StandardCharsets.ISO_8859_1));
            return (Throwable) MethodHandles.lookup()
                    .defineClass(renamed.getBytes(StandardCharsets.ISO_8859_1))
                    .getDeclaredConstructor(String.class).newInstance("boom");
        }

        @Test
        @DisplayName("Should render what it can of a throwable whose getMessage or getCause throws")
        void shouldSurviveAThrowableThatThrows() {
            Throwable chain = new IllegalStateException("outer", new BrokenMessageException());
            Throwable brokenCause = new BrokenCauseException();

            assertAll("the original failure is still reported",
                    () -> assertEquals("IllegalStateException: outer <- BrokenMessageException: [message unavailable]"
                            + " <- IllegalArgumentException: root", ErrorTextSanitizer.renderCauseChain(chain)),
                    () -> assertEquals("BrokenCauseException: broken <- [cause unavailable]",
                            ErrorTextSanitizer.renderCauseChain(brokenCause)));
        }

        @Test
        @DisplayName("Should stop a cyclic chain at the first repeat")
        void shouldStopCycleAtFirstRepeat() {
            Throwable first = new IllegalStateException("A");
            Throwable second = new IllegalArgumentException("B");
            first.initCause(second);
            second.initCause(first);

            assertEquals("IllegalStateException: A <- IllegalArgumentException: B",
                    ErrorTextSanitizer.renderCauseChain(first));
        }

        @Test
        @DisplayName("Should render exactly MAX_CAUSE_DEPTH elements and the elision marker for a deeper chain")
        void shouldElideBeyondMaxDepth() {
            Throwable chain = nestedChain(ErrorTextSanitizer.MAX_CAUSE_DEPTH + 3);

            assertEquals(expectedChain(ErrorTextSanitizer.MAX_CAUSE_DEPTH) + " <- ...",
                    ErrorTextSanitizer.renderCauseChain(chain));
        }

        @Test
        @DisplayName("Should render exactly MAX_CAUSE_DEPTH elements without the elision marker")
        void shouldNotElideAtExactlyMaxDepth() {
            Throwable chain = nestedChain(ErrorTextSanitizer.MAX_CAUSE_DEPTH);

            String rendered = ErrorTextSanitizer.renderCauseChain(chain);

            assertAll(
                    () -> assertEquals(expectedChain(ErrorTextSanitizer.MAX_CAUSE_DEPTH), rendered),
                    () -> assertFalse(rendered.endsWith("..."), "no elision marker: " + rendered));
        }

        /**
         * @param depth the number of throwables in the chain, at least one
         * @return a chain whose element {@code i} (from the outermost, zero-based) carries the message
         *         {@code level-i}
         */
        private Throwable nestedChain(int depth) {
            Throwable current = new IllegalStateException("level-" + (depth - 1));
            for (int level = depth - 2; level >= 0; level--) {
                current = new IllegalStateException("level-" + level, current);
            }
            return current;
        }

        /**
         * @param elements the number of rendered elements
         * @return the expected rendering of the first {@code elements} levels of {@link #nestedChain(int)}
         */
        private String expectedChain(int elements) {
            List<String> rendered = new ArrayList<>();
            for (int level = 0; level < elements; level++) {
                rendered.add("IllegalStateException: level-" + level);
            }
            return String.join(" <- ", rendered);
        }
    }

    /**
     * @param unit the UTF-16 unit
     * @return the upper-case backslash-u escape the Unicode-preserving form renders for it
     */
    private static String escape(char unit) {
        return BACKSLASH + String.format("u%04X", (int) unit);
    }

    /** A throwable whose message is built on demand and fails to be. */
    private static final class BrokenMessageException extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        BrokenMessageException() {
            super(new IllegalArgumentException("root"));
        }

        @Override
        public String getMessage() {
            throw new IllegalStateException("lazy message");
        }
    }

    /** A throwable that cannot tell its cause. */
    private static final class BrokenCauseException extends RuntimeException {

        @Serial
        private static final long serialVersionUID = 1L;

        BrokenCauseException() {
            super("broken");
        }

        @Override
        public synchronized Throwable getCause() {
            throw new IllegalStateException("lazy cause");
        }
    }
}
