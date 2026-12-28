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
package de.cuioss.sheriff.token.quarkus.logging;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("A URL glob matches in bounded time")
class PathGlobTest {

    @ParameterizedTest(name = "{0} against {1}: {2}")
    @CsvSource({
            "/**, /, true",
            "/**, /a/b/c, true",
            "'', '', true",
            "'', /, false",
            "/a/**/z, /a/z, false",
            "/a/**/z, /a/b/c/z, true",
            "/a/**z, /a/z, true",
            "/a/*/z, /a/b/z, true",
            "/a/*/z, /a/b/c/z, false",
            "/a/*, /a/, true",
            "/a/?, /a/, false",
            "/a/?, /a/b, true",
            "*.css, style.css, true",
            "*.css, /static/style.css, false",
            "/**/*.css, /static/a/style.css, true",
            "/**a**a**b, /aXaXb, true",
            "/**a**a**b, /aXb, false",
            "/api/[x], /api/[x], true",
            "/api/[x], /api/x, false"})
    @DisplayName("Should decide a pattern as the URL-glob rules say")
    void shouldMatchAsDocumented(String glob, String path, boolean expected) {
        assertEquals(expected, PathGlob.compile(glob).matches(path));
    }

    @Test
    @DisplayName("Should take a line break and a control character for ordinary characters")
    void shouldMatchControlCharacters() {
        assertAll(
                () -> assertTrue(PathGlob.compile("/jwt/**").matches("/jwt/a\nb")),
                () -> assertTrue(PathGlob.compile("/jwt/*").matches("/jwt/a\r\nb")),
                () -> assertTrue(PathGlob.compile("/jwt/?").matches("/jwt/\u0000")),
                () -> assertFalse(PathGlob.compile("/jwt/*").matches("/jwt/a\n/b")));
    }

    @Test
    @DisplayName("Should match a path up to its first 2048 characters")
    void shouldCutTheLongPath() {
        String longPath = "/api/" + "x".repeat(PathGlob.MAX_PATH_LENGTH);

        assertAll(
                () -> assertTrue(PathGlob.compile("/api/**").matches(longPath)),
                () -> assertFalse(PathGlob.compile("/api/**/end").matches(longPath + "/end"),
                        "the end of the path lies beyond the cut"),
                () -> assertTrue(PathGlob.compile("/api/*").matches(longPath + "/beyond-the-cut"),
                        "only the start of the path is compared"));
    }

    @Test
    @DisplayName("Should refuse a long path that matches no pattern of many wildcards within a second")
    void shouldNotBacktrack() {
        PathGlob glob = PathGlob.compile("/**a**a**a**a**a**a**a**a*a*a*a*a?a?/end");
        String path = "/" + "a".repeat(1_000_000);

        assertFalse(assertTimeoutPreemptively(Duration.ofSeconds(1), () -> glob.matches(path)));
    }

    @ParameterizedTest(name = "{0} against a path of one supplementary character: {1}")
    @CsvSource({"/api/?, true", "/api/??, false", "/api/*, true", "/api/?x, false"})
    @DisplayName("Should take a character outside the basic plane as one character")
    void shouldMatchSupplementaryCharacterAsOne(String glob, boolean expected) {
        assertEquals(expected, PathGlob.compile(glob).matches("/api/\uD83D\uDE00"));
    }
}
