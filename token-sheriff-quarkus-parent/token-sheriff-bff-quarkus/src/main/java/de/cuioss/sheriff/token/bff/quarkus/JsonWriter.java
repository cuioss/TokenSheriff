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
package de.cuioss.sheriff.token.bff.quarkus;

import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

import java.util.Map;

/**
 * Writes the JSON bodies of the extension: the session-info view, whose claims keep their native JSON types
 * ({@code BFF-9}), and the logout answer.
 * <p>
 * A {@link Map} becomes an object in its iteration order, an {@link Iterable} an array, a {@link Number} and
 * a {@link Boolean} their literal, {@code null} the literal {@code null}; every other value is written as
 * the string of its {@link String#valueOf(Object) text}. A number that JSON cannot express — not finite — is
 * written as {@code null}. Nothing is filtered or projected here.
 *
 * @since 1.0
 */
@UtilityClass
class JsonWriter {

    private static final char FIRST_PRINTABLE = 0x20;
    private static final String HEX = "0123456789abcdef";

    /**
     * @param members the members of the object, in the order they are written
     * @return the JSON text of the object
     */
    static String write(Map<String, ?> members) {
        StringBuilder json = new StringBuilder();
        appendObject(json, members);
        return json.toString();
    }

    private static void appendObject(StringBuilder json, Map<?, ?> members) {
        json.append('{');
        boolean first = true;
        for (Map.Entry<?, ?> member : members.entrySet()) {
            if (!first) {
                json.append(',');
            }
            first = false;
            appendString(json, String.valueOf(member.getKey()));
            json.append(':');
            appendValue(json, member.getValue());
        }
        json.append('}');
    }

    private static void appendArray(StringBuilder json, Iterable<?> elements) {
        json.append('[');
        boolean first = true;
        for (Object element : elements) {
            if (!first) {
                json.append(',');
            }
            first = false;
            appendValue(json, element);
        }
        json.append(']');
    }

    private static void appendValue(StringBuilder json, @Nullable Object value) {
        switch (value) {
            case null -> json.append("null");
            case Map<?, ?> object -> appendObject(json, object);
            case Iterable<?> array -> appendArray(json, array);
            case Boolean flag -> json.append(flag.booleanValue());
            case Double number -> json.append(Double.isFinite(number) ? number.toString() : "null");
            case Float number -> json.append(Float.isFinite(number) ? number.toString() : "null");
            case Number number -> json.append(number);
            default -> appendString(json, String.valueOf(value));
        }
    }

    private static void appendString(StringBuilder json, String text) {
        json.append('"');
        for (int index = 0; index < text.length(); index++) {
            char character = text.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> appendCharacter(json, character);
            }
        }
        json.append('"');
    }

    /** Control characters, and the two that end a script element in HTML, are written as escapes. */
    private static void appendCharacter(StringBuilder json, char character) {
        if (character < FIRST_PRINTABLE || character == '<' || character == '>') {
            json.append("\\u00").append(HEX.charAt(character >> 4)).append(HEX.charAt(character & 0xF));
        } else {
            json.append(character);
        }
    }
}
