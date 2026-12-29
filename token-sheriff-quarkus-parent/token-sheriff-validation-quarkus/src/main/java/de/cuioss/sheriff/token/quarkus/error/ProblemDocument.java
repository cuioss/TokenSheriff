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

/**
 * Writes a problem document (RFC 9457) as a finished string.
 * <p>
 * The edge of the validation module answers every rejection with such a document (COMMONS-11). It is
 * written here and not by a JSON provider, so an application needs none to send it, and its bytes are
 * the same in every application. {@code type}, {@code title} and {@code status} are constants of the
 * caller; {@code detail} is escaped, because one caller passes a reason that need not be a constant.
 *
 * @since 1.0
 */
public final class ProblemDocument {

    /** The media type of a problem document. */
    public static final String MEDIA_TYPE = "application/problem+json";

    /** Prefix of every {@code type} address; the slug of the problem follows. */
    public static final String TYPE_BASE = "https://cuioss.github.io/TokenSheriff/problems/";

    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private ProblemDocument() {
    }

    /**
     * @param slug   the last part of the {@code type} address; escaped for a JSON string
     * @param title  the title; escaped for a JSON string
     * @param status the HTTP status the document is sent with
     * @param detail the detail; escaped for a JSON string
     * @return the document with the members {@code type}, {@code title}, {@code status} and
     *         {@code detail}, in that order
     */
    public static String json(String slug, String title, int status, String detail) {
        return "{\"type\":\"" + TYPE_BASE + escape(slug) + "\","
                + "\"title\":\"" + escape(title) + "\","
                + "\"status\":" + status + ","
                + "\"detail\":\"" + escape(detail) + "\"}";
    }

    /**
     * Escapes a text for a JSON string (RFC 8259 §7): quote and backslash with a backslash, and every
     * character outside printable ASCII as a four-digit escape, so that the document holds no control
     * character and no character a reader could decode differently. A surrogate without its partner is
     * no character; it is written as U+FFFD, since some parsers refuse its escape.
     */
    static String escape(String text) {
        StringBuilder escaped = new StringBuilder(text.length() + 16);
        int index = 0;
        while (index < text.length()) {
            char character = text.charAt(index);
            index++;
            if (Character.isHighSurrogate(character) && index < text.length()
                    && Character.isLowSurrogate(text.charAt(index))) {
                appendEscape(escaped, character);
                appendEscape(escaped, text.charAt(index));
                index++;
            } else if (Character.isSurrogate(character)) {
                appendEscape(escaped, '\uFFFD');
            } else if (character == '"' || character == '\\') {
                escaped.append('\\').append(character);
            } else if (character < 0x20 || character > 0x7E) {
                appendEscape(escaped, character);
            } else {
                escaped.append(character);
            }
        }
        return escaped.toString();
    }

    private static void appendEscape(StringBuilder escaped, char character) {
        escaped.append("\\u").append(HEX[character >> 12 & 0xF]).append(HEX[character >> 8 & 0xF])
                .append(HEX[character >> 4 & 0xF]).append(HEX[character & 0xF]);
    }
}
