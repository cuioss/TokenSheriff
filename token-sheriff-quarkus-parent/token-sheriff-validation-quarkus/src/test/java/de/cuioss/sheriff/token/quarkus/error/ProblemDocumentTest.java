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
package de.cuioss.sheriff.token.quarkus.error;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The problem document is written as a string, so every text member is escaped here (RFC 8259 §7).
 */
@DisplayName("ProblemDocument writes one JSON document whatever its texts hold")
class ProblemDocumentTest {

    @Test
    @DisplayName("constant texts are written as they are, in the order type, title, status, detail")
    void shouldWriteMembersInOrder() {
        assertEquals("{\"type\":\"https://cuioss.github.io/TokenSheriff/problems/token-invalid\","
                + "\"title\":\"Token validation failed\",\"status\":401,\"detail\":\"Refused.\"}",
                ProblemDocument.json("token-invalid", "Token validation failed", 401, "Refused."));
    }

    @Test
    @DisplayName("slug, title and detail are escaped alike")
    void shouldEscapeEveryTextMember() {
        assertEquals("{\"type\":\"https://cuioss.github.io/TokenSheriff/problems/a\\\"b\","
                + "\"title\":\"c\\\"d\\\\\",\"status\":400,\"detail\":\"e\\u000Af\"}",
                ProblemDocument.json("a\"b", "c\"d\\", 400, "e\nf"));
    }

    @Test
    @DisplayName("a surrogate pair is written as its two escapes, a surrogate without its partner as U+FFFD")
    void shouldReplaceLoneSurrogate() {
        assertEquals("\\uD83D\\uDE00 \\uFFFD \\uFFFD\\uFFFD",
                ProblemDocument.escape("\uD83D\uDE00 \uD800 \uDE00\uD83D"));
    }

    @Test
    @DisplayName("DEL and the line separators of JavaScript are escaped, printable ASCII is not")
    void shouldEscapeOutsidePrintableAscii() {
        assertEquals("~ \\u007F\\u2028\\u2029\\u0000", ProblemDocument.escape("~ \u007f\u2028\u2029\u0000"));
    }
}
