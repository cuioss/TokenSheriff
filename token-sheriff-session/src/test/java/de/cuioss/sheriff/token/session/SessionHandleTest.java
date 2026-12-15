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

import de.cuioss.test.valueobjects.junit5.contracts.ShouldImplementEqualsAndHashCode;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldImplementToString;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.Serial;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link SessionHandle} contract ({@code SESSION-1}): 256 bits drawn from the caller's
 * {@link SecureRandom}, encoded base64url without padding; parsing that accepts only the canonical
 * encoding and answers anything else with an empty result; equality over the raw bytes (compared with
 * {@code MessageDigest.isEqual}, so comparison time reveals no prefix); and a masked
 * {@link SessionHandle#toString()}.
 */
@DisplayName("SessionHandle")
class SessionHandleTest implements ShouldImplementEqualsAndHashCode<SessionHandle>,
        ShouldImplementToString<SessionHandle> {

    private static final Pattern BASE64URL_WITHOUT_PADDING = Pattern.compile("[A-Za-z0-9_-]{43}");

    /** The canonical encoding of 32 zero bytes: 42 'A' carrying 252 zero bits, and one more for the last 4. */
    private static final String ALL_ZERO_VALUE = "A".repeat(43);

    private final SecureRandom random = new SecureRandom();

    @Override
    public SessionHandle getUnderTest() {
        return SessionHandle.generate(random);
    }

    /** A generator that hands out the given bytes, so the encoding of known input can be asserted. */
    private static SecureRandom fixedBytes(byte[] bytes) {
        return new SecureRandom() {

            @Serial
            private static final long serialVersionUID = 1L;

            @Override
            public void nextBytes(byte[] target) {
                System.arraycopy(bytes, 0, target, 0, target.length);
            }
        };
    }

    private static SessionHandle handleOf(byte[] bytes) {
        return SessionHandle.generate(fixedBytes(bytes));
    }

    @Nested
    @DisplayName("Generation")
    class Generation {

        @Test
        @DisplayName("Should draw 256 bits")
        void shouldDrawTwoHundredFiftySixBits() {
            SessionHandle handle = SessionHandle.generate(random);

            byte[] decoded = Base64.getUrlDecoder().decode(handle.value());

            assertEquals(32, SessionHandle.HANDLE_BYTES, "a handle carries 256 bits");
            assertEquals(SessionHandle.HANDLE_BYTES, decoded.length);
        }

        @Test
        @DisplayName("Should encode base64url without padding in 43 characters")
        void shouldEncodeBase64UrlWithoutPadding() {
            SessionHandle handle = SessionHandle.generate(random);

            String value = handle.value();

            assertTrue(BASE64URL_WITHOUT_PADDING.matcher(value).matches(),
                    () -> "the value must be 43 base64url characters without padding: " + value);
        }

        @Test
        @DisplayName("Should take its bytes from the generator it is given")
        void shouldTakeBytesFromTheGivenGenerator() {
            byte[] bytes = new byte[SessionHandle.HANDLE_BYTES];
            Arrays.fill(bytes, (byte) 0xFF);

            SessionHandle handle = handleOf(bytes);

            assertEquals(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes), handle.value());
            assertEquals(ALL_ZERO_VALUE, handleOf(new byte[SessionHandle.HANDLE_BYTES]).value());
        }

        @Test
        @DisplayName("Should draw a distinct handle on every call")
        void shouldDrawDistinctHandles() {
            Set<String> values = new HashSet<>();

            for (int draw = 0; draw < 1_000; draw++) {
                values.add(SessionHandle.generate(random).value());
            }

            assertEquals(1_000, values.size(), "256 random bits never collide in a thousand draws");
        }

        @Test
        @DisplayName("Should reject a missing generator")
        void shouldRejectMissingGenerator() {
            assertThrows(NullPointerException.class, () -> SessionHandle.generate(null));
        }
    }

    @Nested
    @DisplayName("Parsing")
    class Parsing {

        @Test
        @DisplayName("Should read back the value it hands to the browser")
        void shouldRoundTripTheValue() {
            SessionHandle handle = SessionHandle.generate(random);

            SessionHandle parsed = SessionHandle.parse(handle.value()).orElseThrow();

            assertEquals(handle, parsed);
            assertEquals(handle.value(), parsed.value());
        }

        @ParameterizedTest(name = "\"{0}\"")
        @NullAndEmptySource
        @DisplayName("Should answer an absent value with an empty result")
        void shouldRejectAbsentValue(String presented) {
            assertTrue(SessionHandle.parse(presented).isEmpty());
        }

        @Test
        @DisplayName("Should answer a value one character too short or too long with an empty result")
        void shouldRejectWrongLength() {
            String value = SessionHandle.generate(random).value();

            assertAll("wrong lengths",
                    () -> assertTrue(SessionHandle.parse(value.substring(1)).isEmpty(), "42 characters"),
                    () -> assertTrue(SessionHandle.parse(value + "A").isEmpty(), "44 characters"),
                    () -> assertTrue(SessionHandle.parse(value + "=").isEmpty(), "the padded form"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"+", "/", "!", " ", "="})
        @DisplayName("Should answer a character outside the base64url alphabet with an empty result")
        void shouldRejectCharacterOutsideTheAlphabet(String foreign) {
            String presented = foreign + ALL_ZERO_VALUE.substring(1);

            assertTrue(SessionHandle.parse(presented).isEmpty(),
                    () -> "'" + foreign + "' is not a base64url character");
        }

        @Test
        @DisplayName("Should answer a non-canonical spelling of a handle with an empty result")
        void shouldRejectNonCanonicalSpelling() {
            // The last character carries two unused bits; 'B' sets one of them over the same 32 zero bytes.
            String nonCanonical = ALL_ZERO_VALUE.substring(0, 42) + "B";

            assertAll("one handle, one spelling",
                    () -> assertTrue(SessionHandle.parse(ALL_ZERO_VALUE).isPresent(), "the canonical form is read"),
                    () -> assertTrue(SessionHandle.parse(nonCanonical).isEmpty(),
                            "a second spelling of the same bytes is refused"));
        }
    }

    @Nested
    @DisplayName("Equality")
    class Equality {

        @Test
        @DisplayName("Should equal a handle with the same bytes")
        void shouldEqualHandleWithSameBytes() {
            SessionHandle handle = SessionHandle.generate(random);
            SessionHandle sameBytes = SessionHandle.parse(handle.value()).orElseThrow();

            assertNotSame(handle, sameBytes);
            assertEquals(handle, sameBytes);
            assertEquals(handle.hashCode(), sameBytes.hashCode());
        }

        @Test
        @DisplayName("Should differ from a handle that differs in the first or in the last byte")
        void shouldDifferInEveryPosition() {
            byte[] bytes = new byte[SessionHandle.HANDLE_BYTES];
            byte[] firstDiffers = bytes.clone();
            firstDiffers[0] = 1;
            byte[] lastDiffers = bytes.clone();
            lastDiffers[SessionHandle.HANDLE_BYTES - 1] = 1;
            SessionHandle handle = handleOf(bytes);

            assertAll("byte-wise comparison",
                    () -> assertNotEquals(handle, handleOf(firstDiffers)),
                    () -> assertNotEquals(handle, handleOf(lastDiffers)));
        }

        @Test
        @DisplayName("Should differ from its own value as a string")
        void shouldDifferFromItsValue() {
            SessionHandle handle = SessionHandle.generate(random);

            assertNotEquals(handle, (Object) handle.value());
        }
    }

    @Test
    @DisplayName("Should mask the value in toString")
    void shouldMaskTheValue() {
        SessionHandle handle = SessionHandle.generate(random);

        String rendered = handle.toString();

        assertAll("masked representation",
                () -> assertFalse(rendered.contains(handle.value()), "the value must not be rendered"),
                () -> assertFalse(rendered.contains(handle.value().substring(0, 8)), "no prefix of it either"),
                () -> assertEquals(SessionHandle.generate(random).toString(), rendered,
                        "every handle renders alike, so the representation carries nothing of the value"));
    }
}
