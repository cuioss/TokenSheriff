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
package de.cuioss.sheriff.token.commons.transport;

import com.dslplatform.json.JsonReader;
import com.dslplatform.json.NumberConverter;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads values whose JSON type is not the expected one, or whose content is of no interest, without failing
 * the document they stand in.
 * <p>
 * Every method starts at the first character of a value and stops at its last one, as a DSL-JSON reader has
 * to; {@code JsonReader.skip()} would also consume the token behind the value. Nothing here is recursive, and
 * the text that is read over is not buffered. What is no JSON, a string longer than the parser takes where
 * the text is kept, and a number with more digits than it takes still fail the document.
 *
 * @since 1.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
final class JsonValueReader {

    /**
     * Reads over one value of any type, length and depth.
     *
     * @param reader the reader, at the first character of the value
     * @throws IOException if the text ends inside the value, or a literal is malformed
     */
    static void readOver(JsonReader<?> reader) throws IOException {
        byte first = reader.last();
        if (first == '"') {
            readOverString(reader);
        } else if (isOpening(first)) {
            readOverNested(reader);
        } else if (!isLiteral(reader, first)) {
            // As a double and not as a decimal, which refuses an exponent beyond the range of an int
            NumberConverter.deserializeDouble(reader);
        }
    }

    /**
     * Reads the strings of an array; an element of another type is left out.
     *
     * @param reader the reader, at the first character of the value
     * @return the strings, empty when the value is no array
     * @throws IOException if the value is malformed
     */
    static List<String> readStrings(JsonReader<?> reader) throws IOException {
        List<String> strings = new ArrayList<>();
        if (reader.last() != '[') {
            readOver(reader);
            return strings;
        }
        byte next = reader.getNextToken();
        while (next != ']') {
            if (next == '"') {
                strings.add(reader.readString());
            } else {
                readOver(reader);
            }
            next = reader.getNextToken();
            if (next == ',') {
                next = reader.getNextToken();
            } else if (next != ']') {
                throw reader.newParseError("Expecting ',' or ']' in an array");
            }
        }
        return strings;
    }

    private static void readOverNested(JsonReader<?> reader) throws IOException {
        int depth = 1;
        while (depth > 0) {
            byte current = reader.read();
            if (current == '"') {
                readOverString(reader);
            } else if (isOpening(current)) {
                depth++;
            } else if (current == '}' || current == ']') {
                depth--;
            }
        }
    }

    private static void readOverString(JsonReader<?> reader) throws IOException {
        byte current = reader.read();
        while (current != '"') {
            if (current == '\\') {
                reader.read();
            }
            current = reader.read();
        }
    }

    private static boolean isLiteral(JsonReader<?> reader, byte first) throws IOException {
        return switch (first) {
            case 'n' -> reader.wasNull();
            case 't' -> reader.wasTrue();
            case 'f' -> reader.wasFalse();
            default -> false;
        };
    }

    private static boolean isOpening(byte character) {
        return character == '{' || character == '[';
    }
}
