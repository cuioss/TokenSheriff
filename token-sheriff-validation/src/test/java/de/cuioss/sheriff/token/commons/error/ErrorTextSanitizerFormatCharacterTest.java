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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.jwks.http.HttpJwksLoader;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Method;
import java.util.List;
import java.util.logging.LogRecord;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the widened unsafe set of {@link ErrorTextSanitizer}: every format character of general category
 * {@code Cf} (BMP and supplementary) and every unpaired surrogate is escaped by
 * {@link ErrorTextSanitizer#sanitize(String)}, replaced by
 * {@link ErrorTextSanitizer#sanitize(String, char, int, String)} and therefore neutralised by
 * {@link InboundErrorNormalizer#normalize(String, String)}, one escape or replacement per UTF-16 unit,
 * while a valid surrogate pair of any other character stays verbatim. An old-output regression set proves
 * that inputs without a newly unsafe character render byte-identically to before the widening.
 * <p>
 * Every expected escape is built from {@link #BACKSLASH} and a code-point constant, never from a source
 * escape, because the compiler translates a backslash-{@code u} sequence in a literal before parsing.
 */
@EnableTestLogger
@DisplayName("ErrorTextSanitizer neutralises format characters and unpaired surrogates")
class ErrorTextSanitizerFormatCharacterTest {

    /** A single backslash, used to build expected escape sequences without source escapes. */
    private static final String BACKSLASH = String.valueOf((char) 92);

    private static final char HIGH_SURROGATE = (char) 0xD800;
    private static final char LOW_SURROGATE = (char) 0xDC00;
    private static final char ZERO_WIDTH_SPACE = (char) 0x200B;
    private static final char BYTE_ORDER_MARK = (char) 0xFEFF;

    private static final int REPLACING_MAX_LENGTH = 64;
    private static final String REPLACING_MARKER = "...";

    /**
     * @return representatives of the BMP format characters ({@code Cf}) that are not bidi controls
     */
    static Stream<Character> bmpFormatCharacters() {
        return Stream.of((char) 0x00AD, (char) 0x200B, (char) 0x200F, (char) 0x2060, (char) 0x2064,
                (char) 0x206A, (char) 0x206F, (char) 0xFEFF, (char) 0xFFF9, (char) 0xFFFB);
    }

    @ParameterizedTest
    @MethodSource("bmpFormatCharacters")
    @DisplayName("Should neutralise a BMP format character in every entry point")
    void shouldNeutraliseBmpFormatCharacter(char formatCharacter) {
        String value = "left" + formatCharacter + "right";
        String message = normalizeWithInBothFields(String.valueOf(formatCharacter));

        assertAll("Cf U+" + Integer.toHexString(formatCharacter),
                () -> assertEquals(Character.FORMAT, Character.getType(formatCharacter),
                        "precondition: the representative is a format character"),
                () -> assertEquals("left" + escape(formatCharacter) + "right", ErrorTextSanitizer.sanitize(value),
                        "the default form escapes it with lower-case hex"),
                () -> assertEquals("left?right", replace(value), "the replacing variant replaces it"),
                () -> assertNormalizedEscaped(message, escape(formatCharacter), formatCharacter));
    }

    @ParameterizedTest
    @ValueSource(ints = {0xE0001, 0xE0041})
    @DisplayName("Should neutralise both halves of a supplementary format character in every entry point")
    void shouldNeutraliseSupplementaryFormatCharacter(int codePoint) {
        char[] pair = Character.toChars(codePoint);
        String pairText = new String(pair);
        String value = "left" + pairText + "right";
        String escapedPair = escape(pair[0]) + escape(pair[1]);
        String message = normalizeWithInBothFields(pairText);

        assertAll("supplementary Cf U+" + Integer.toHexString(codePoint),
                () -> assertEquals(Character.FORMAT, Character.getType(codePoint),
                        "precondition: the code point is a format character"),
                () -> assertEquals("left" + escapedPair + "right", ErrorTextSanitizer.sanitize(value),
                        "the default form escapes each UTF-16 unit"),
                () -> assertEquals("left??right", replace(value),
                        "the replacing variant replaces each UTF-16 unit"),
                () -> assertNormalizedEscaped(message, escapedPair, pair[0], pair[1]));
    }

    /**
     * @return unpaired surrogates: input, default-form rendering, replacing-variant rendering
     */
    static Stream<Arguments> unpairedSurrogates() {
        return Stream.of(
                Arguments.of("lone high followed by a letter", HIGH_SURROGATE + "a",
                        escape(HIGH_SURROGATE) + "a", "?a"),
                Arguments.of("lone high at the end of the input", "a" + HIGH_SURROGATE,
                        "a" + escape(HIGH_SURROGATE), "a?"),
                Arguments.of("lone low at the start of the input", LOW_SURROGATE + "a",
                        escape(LOW_SURROGATE) + "a", "?a"),
                Arguments.of("lone low after a letter", "a" + LOW_SURROGATE,
                        "a" + escape(LOW_SURROGATE), "a?"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unpairedSurrogates")
    @DisplayName("Should neutralise an unpaired surrogate in every entry point")
    void shouldNeutraliseUnpairedSurrogate(String description, String value, String expectedEscaped,
            String expectedReplaced) {
        String message = normalizeWithInBothFields(value);

        assertAll(description,
                () -> assertEquals(expectedEscaped, ErrorTextSanitizer.sanitize(value),
                        "the default form escapes the unpaired surrogate"),
                () -> assertEquals(expectedReplaced, replace(value),
                        "the replacing variant replaces the unpaired surrogate"),
                () -> assertTrue(message.contains("access_denied" + expectedEscaped + "code"),
                        "the error code carries the escape: " + message),
                () -> assertTrue(message.contains("denied" + expectedEscaped + "description"),
                        "the error_description carries the escape: " + message),
                () -> assertTrue(message.chars().noneMatch(c -> Character.isSurrogate((char) c)),
                        "no surrogate survives in the normalized message"));
    }

    @Test
    @DisplayName("Should keep a valid surrogate pair of a non-format character in every entry point")
    void shouldKeepValidNonFormatPair() {
        String emoji = new String(Character.toChars(0x1F600));
        String value = "left" + emoji + "right";
        String message = normalizeWithInBothFields(emoji);

        assertAll("positive control U+1F600",
                () -> assertEquals(value, ErrorTextSanitizer.sanitize(value), "the default form keeps the pair"),
                () -> assertEquals(value, replace(value), "the replacing variant keeps the pair"),
                () -> assertTrue(message.contains("access_denied" + emoji + "code"),
                        "the error code keeps the pair: " + message),
                () -> assertTrue(message.contains("denied" + emoji + "description"),
                        "the error_description keeps the pair: " + message));
    }

    /**
     * Drives a value carrying U+200B, U+FEFF and a lone U+D800 through the issuer-mismatch WARN of
     * {@link HttpJwksLoader}, which renders the advertised issuer through
     * {@link ErrorTextSanitizer#sanitize(String)}. The issuer gate is package-private, so it is reached
     * reflectively; it takes the advertised issuer as a {@code String}, so the lone surrogate reaches the
     * sanitiser unchanged rather than being replaced by a UTF-8 round trip.
     */
    @Test
    @DisplayName("Should log format characters and a lone surrogate as escape texts at a production log site")
    void shouldLogEscapeTextsAtProductionLogSite() throws ReflectiveOperationException {
        String advertised = "https://idp.example" + ZERO_WIDTH_SPACE + BYTE_ORDER_MARK + HIGH_SURROGATE + "/realm";
        Method resolveIssuer = HttpJwksLoader.class.getDeclaredMethod("resolveIssuer", String.class, String.class,
                SecurityEventCounter.class);
        resolveIssuer.setAccessible(true);
        TestLoggerFactory.getTestHandler().clearRecords();

        resolveIssuer.invoke(null, advertised, "https://configured.example", new SecurityEventCounter());

        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                "https://idp.example" + escape(ZERO_WIDTH_SPACE) + escape(BYTE_ORDER_MARK) + escape(HIGH_SURROGATE)
                        + "/realm");
        List<LogRecord> records = TestLoggerFactory.getTestHandler().getRecords();
        assertFalse(records.isEmpty(), "the issuer mismatch is logged");
        for (LogRecord logRecord : records) {
            String logged = String.valueOf(logRecord.getMessage());
            assertAll("raw characters absent from: " + logged,
                    () -> assertEquals(-1, logged.indexOf(ZERO_WIDTH_SPACE), "no raw U+200B"),
                    () -> assertEquals(-1, logged.indexOf(BYTE_ORDER_MARK), "no raw U+FEFF"),
                    () -> assertEquals(-1, logged.indexOf(HIGH_SURROGATE), "no raw U+D800"));
        }
    }

    /**
     * Inputs containing none of the newly unsafe characters, with the literal output both forms produced
     * before the widening: input, default-form rendering, replacing-variant rendering.
     */
    static Stream<Arguments> unchangedOutputs() {
        String umlauts = new String(new char[]{0x00E4, 0x00F6, 0x00FC, 0x00DF});
        String cjk = new String(new char[]{0x6F22, 0x5B57});
        String emoji = new String(Character.toChars(0x1F600));
        String overLong = "x".repeat(300);
        String pairAtCut = "a".repeat(63) + emoji + "z";
        return Stream.of(
                Arguments.of("printable ASCII", "Hello, World! ~", "Hello, World! ~", "Hello, World! ~"),
                Arguments.of("umlauts", umlauts, umlauts, umlauts),
                Arguments.of("CJK", cjk, cjk, cjk),
                Arguments.of("valid emoji pair", "a" + emoji + "b", "a" + emoji + "b", "a" + emoji + "b"),
                Arguments.of("CR, LF and tab", "a\r\n\tb", "a" + BACKSLASH + "r" + BACKSLASH + "n" + BACKSLASH + "tb",
                        "a???b"),
                Arguments.of("C1 NEL", "a" + (char) 0x0085 + "b", "a" + BACKSLASH + "u0085b", "a?b"),
                Arguments.of("LS and PS", "a" + (char) 0x2028 + (char) 0x2029 + "b",
                        "a" + BACKSLASH + "u2028" + BACKSLASH + "u2029b", "a??b"),
                Arguments.of("bidi override", "a" + (char) 0x202E + "b", "a" + BACKSLASH + "u202eb", "a?b"),
                Arguments.of("over-long value", overLong,
                        "x".repeat(ErrorTextSanitizer.MAX_LENGTH) + ErrorTextSanitizer.TRUNCATION_MARKER,
                        "x".repeat(REPLACING_MAX_LENGTH) + REPLACING_MARKER),
                Arguments.of("surrogate-safe cut", pairAtCut, pairAtCut, "a".repeat(63) + REPLACING_MARKER));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unchangedOutputs")
    @DisplayName("Should render inputs without a newly unsafe character byte-identically to before")
    void shouldRenderUnchangedOutputs(String description, String input, String expectedDefault,
            String expectedReplacing) {
        assertAll(description,
                () -> assertEquals(expectedDefault, ErrorTextSanitizer.sanitize(input), "default form"),
                () -> assertEquals(expectedReplacing, replace(input), "replacing variant"));
    }

    /**
     * @param unit the UTF-16 unit
     * @return the lower-case backslash-u escape the default form renders for it
     */
    private static String escape(char unit) {
        return BACKSLASH + String.format("u%04x", (int) unit);
    }

    /**
     * @param value the value to sanitize
     * @return the value through the replacing variant with {@code '?'}, 64 characters and {@code "..."}
     */
    private static String replace(String value) {
        return ErrorTextSanitizer.sanitize(value, '?', REPLACING_MAX_LENGTH, REPLACING_MARKER);
    }

    /**
     * @param embedded the text to embed
     * @return the normalized message for an error code and an error_description that both carry the text
     */
    private static String normalizeWithInBothFields(String embedded) {
        return InboundErrorNormalizer.normalize("access_denied" + embedded + "code",
                "denied" + embedded + "description").getMessage();
    }

    private static void assertNormalizedEscaped(String message, String expectedEscape, char... rawUnits) {
        assertTrue(message.contains("access_denied" + expectedEscape + "code"),
                "the error code carries the escape: " + message);
        assertTrue(message.contains("denied" + expectedEscape + "description"),
                "the error_description carries the escape: " + message);
        for (char raw : rawUnits) {
            assertEquals(-1, message.indexOf(raw), "no raw U+" + Integer.toHexString(raw) + " survives");
        }
    }
}
