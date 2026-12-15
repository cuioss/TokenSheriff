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

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The one granted-scope split rule: RFC 6749 §3.3 delimits with a single space, and the library reads a
 * granted value leniently by splitting on runs of ASCII whitespace after trimming.
 */
@DisplayName("ScopeTokens granted-scope split rule")
class ScopeTokensTest {

    @Test
    @DisplayName("Should split on single spaces in first-seen order without duplicates")
    void shouldSplitOnSpaces() {
        Set<String> tokens = ScopeTokens.split("openid profile email profile");

        assertAll("space-delimited",
                () -> assertEquals(List.of("openid", "profile", "email"), List.copyOf(tokens),
                        "first-seen order, a repeated token once"),
                () -> assertThrows(UnsupportedOperationException.class, () -> tokens.add("extra"),
                        "the set must be unmodifiable"));
    }

    @Test
    @DisplayName("Should treat runs of ASCII whitespace, leading and trailing included, as one delimiter")
    void shouldSplitOnRunsOfAsciiWhitespace() {
        assertEquals(Set.of("openid", "profile"), ScopeTokens.split(" \topenid \t\r\n profile  "),
                "the library's leniency beyond the single space of RFC 6749 §3.3");
    }

    @Test
    @DisplayName("Should yield an empty set for an empty or ASCII-blank value")
    void shouldYieldEmptySetForBlank() {
        assertAll("blank",
                () -> assertEquals(Set.of(), ScopeTokens.split(""), "empty value"),
                () -> assertEquals(Set.of(), ScopeTokens.split(" \t "), "ASCII-blank value"));
    }

    @Test
    @DisplayName("Should keep non-ASCII whitespace inside the token rather than split on it")
    void shouldNotSplitOnNonAsciiWhitespace() {
        assertEquals(Set.of("openid\u2003profile"), ScopeTokens.split("openid\u2003profile"),
                "U+2003 is not a delimiter");
    }
}
