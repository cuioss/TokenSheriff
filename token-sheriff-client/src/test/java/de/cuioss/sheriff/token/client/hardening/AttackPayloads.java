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
package de.cuioss.sheriff.token.client.hardening;

/**
 * Places an attack payload inside an answer that is valid apart from it, so that the payload reaches the
 * reader of the value and is not refused before it because the answer as a whole is malformed.
 *
 * @since 1.0
 */
public final class AttackPayloads {

    private AttackPayloads() {
        // utility class
    }

    /**
     * @param payload the payload to embed
     * @return {@code payload} as a JSON string with its quotes, each character outside printable ASCII
     *         written as a Unicode escape; a JSON reader yields {@code payload} again
     */
    public static String asJsonString(String payload) {
        StringBuilder json = new StringBuilder("\"");
        for (char c : payload.toCharArray()) {
            if (c == '"' || c == '\\') {
                json.append('\\').append(c);
            } else if (c < ' ' || c > '~') {
                json.append(String.format("\\u%04x", (int) c));
            } else {
                json.append(c);
            }
        }
        return json.append('"').toString();
    }

    /**
     * @param payload the payload to embed
     * @return {@code payload} as an RFC 9110 {@code quoted-string} with its quotes; a reader of the
     *         challenge yields {@code payload} again
     */
    public static String asQuotedString(String payload) {
        return '"' + payload.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
    }

    /**
     * @param value the payload or a stored value
     * @return whether {@code value} holds a control character that no {@code WWW-Authenticate} value may
     *         carry: every C0 control character except the horizontal tab, and {@code DEL}
     */
    public static boolean holdsRefusedControlCharacter(String value) {
        return value.chars().anyMatch(c -> (c < ' ' && c != '\t') || c == 0x7F);
    }
}
