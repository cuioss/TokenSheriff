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

/**
 * Reads a JSON text once, without recursion, and says whether it is well-formed (RFC 8259) and how deep
 * its objects and arrays nest. It is the check in front of the JSON parser ({@code CLIENT-41}).
 * <p>
 * The parser descends once per level, so a text nested deep enough ends in a {@link StackOverflowError}.
 * Counting the levels of a text that is not well-formed cannot be relied on: the parser is lenient, and
 * where it reads a quote, a colon or a byte of a broken UTF-8 sequence differently from the count, it
 * descends into brackets the count took for the content of a string. So a text that is not well-formed is
 * refused as a whole, and the depth is counted only over a grammar on which this scan and the parser
 * agree. The scan is strict where the two could disagree about structure: tokens and their order, the
 * end of a string, escapes, control characters and the shape of a UTF-8 sequence. It does not check the
 * digits of a number, which hold no structure.
 */
final class JsonShapeScan {

    /** What a JSON text is, seen from the parser's side. */
    enum Shape {
        /** Well-formed, and nested no deeper than the limit. */
        WELL_FORMED,
        /** Not a JSON text. */
        MALFORMED,
        /** Nested deeper than the limit; whether the rest is well-formed was not read. */
        TOO_DEEP
    }

    private static final int END = -1;

    private final byte[] json;
    private final boolean[] objectAt;
    private int index;
    private int depth;
    private boolean valueDue = true;
    private boolean tooDeep;

    private JsonShapeScan(byte[] json, int maxDepth) {
        this.json = json;
        this.objectAt = new boolean[maxDepth];
    }

    /**
     * @param json     the text as UTF-8 bytes
     * @param maxDepth the most levels of objects and arrays that may be open at once
     * @return the shape of the text
     */
    static Shape of(byte[] json, int maxDepth) {
        return new JsonShapeScan(json, maxDepth).run();
    }

    private Shape run() {
        boolean wellFormed = true;
        while (wellFormed && (valueDue || depth > 0)) {
            wellFormed = valueDue ? startValue() : afterValue();
        }
        if (tooDeep) {
            return Shape.TOO_DEEP;
        }
        skipWhitespace();
        return wellFormed && index == json.length ? Shape.WELL_FORMED : Shape.MALFORMED;
    }

    private boolean startValue() {
        skipWhitespace();
        int first = take();
        if (first == '{' || first == '[') {
            return open(first == '{');
        }
        valueDue = false;
        return first == '"' ? string() : scalar(first);
    }

    private boolean open(boolean object) {
        if (depth == objectAt.length) {
            tooDeep = true;
            return false;
        }
        objectAt[depth] = object;
        depth++;
        skipWhitespace();
        if (peek() == (object ? '}' : ']')) {
            index++;
            depth--;
            valueDue = false;
            return true;
        }
        return !object || key();
    }

    private boolean afterValue() {
        skipWhitespace();
        int next = take();
        boolean object = objectAt[depth - 1];
        if (next == ',') {
            valueDue = true;
            return !object || key();
        }
        if (next == (object ? '}' : ']')) {
            depth--;
            return true;
        }
        return false;
    }

    private boolean key() {
        skipWhitespace();
        if (take() != '"' || !string()) {
            return false;
        }
        skipWhitespace();
        return take() == ':';
    }

    private boolean string() {
        boolean wellFormed = true;
        while (wellFormed) {
            int current = take();
            if (current == '"') {
                return true;
            }
            if (current == '\\') {
                wellFormed = escape();
            } else if (current >= 0x80) {
                wellFormed = continuationBytes(current);
            } else {
                wellFormed = current >= 0x20;
            }
        }
        return false;
    }

    private boolean escape() {
        int escaped = take();
        if (escaped == 'u') {
            return hexDigit() && hexDigit() && hexDigit() && hexDigit();
        }
        return escaped != END && "\"\\/bfnrt".indexOf(escaped) >= 0;
    }

    private boolean hexDigit() {
        return Character.digit(take(), 16) >= 0;
    }

    private boolean continuationBytes(int lead) {
        int count;
        if ((lead & 0xE0) == 0xC0) {
            count = 1;
        } else if ((lead & 0xF0) == 0xE0) {
            count = 2;
        } else if ((lead & 0xF8) == 0xF0) {
            count = 3;
        } else {
            return false;
        }
        boolean wellFormed = true;
        for (int i = 0; i < count && wellFormed; i++) {
            wellFormed = (take() & 0xC0) == 0x80;
        }
        return wellFormed;
    }

    private boolean scalar(int first) {
        return switch (first) {
            case 't' -> word("rue");
            case 'f' -> word("alse");
            case 'n' -> word("ull");
            default -> number(first);
        };
    }

    private boolean word(String rest) {
        boolean matches = true;
        for (int i = 0; i < rest.length() && matches; i++) {
            matches = take() == rest.charAt(i);
        }
        return matches;
    }

    private boolean number(int first) {
        if (first != '-' && (first < '0' || first > '9')) {
            return false;
        }
        while ("0123456789+-.eE".indexOf(peek()) >= 0) {
            index++;
        }
        return true;
    }

    private void skipWhitespace() {
        int current = peek();
        while (current == ' ' || current == '\t' || current == '\n' || current == '\r') {
            index++;
            current = peek();
        }
    }

    private int peek() {
        return index < json.length ? json[index] & 0xFF : END;
    }

    private int take() {
        int current = peek();
        if (current != END) {
            index++;
        }
        return current;
    }
}
