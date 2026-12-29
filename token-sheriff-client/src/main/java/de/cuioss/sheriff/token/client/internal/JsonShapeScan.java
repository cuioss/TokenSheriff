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
 * agree: tokens and their order, numbers, the end of a string, escapes, control characters and UTF-8
 * as RFC 3629 defines it, with no overlong form, no surrogate and nothing above U+10FFFF.
 * <p>
 * The scan also counts the characters of every string, a member name and the value of a member nobody
 * reads included. The parser applies its string limit only when its buffer grows, in steps that double
 * from 64 characters, and not at all to a value it skips, so the limit of a setting is held here.
 */
final class JsonShapeScan {

    /** What a JSON text is, seen from the parser's side. */
    enum Shape {
        /** Well-formed, nested no deeper than the limit, and no string above the limit. */
        WELL_FORMED,
        /** Not a JSON text. */
        MALFORMED,
        /** Nested deeper than the limit; whether the rest is well-formed was not read. */
        TOO_DEEP,
        /** Holds a string above the limit; whether the rest is well-formed was not read. */
        STRING_TOO_LONG
    }

    private static final int END = -1;

    private final byte[] json;
    private final boolean[] objectAt;
    private final int maxStringLength;
    private int index;
    private int depth;
    private boolean valueDue = true;
    private boolean tooDeep;
    private boolean stringTooLong;

    private JsonShapeScan(byte[] json, int maxDepth, int maxStringLength) {
        this.json = json;
        this.objectAt = new boolean[maxDepth];
        this.maxStringLength = maxStringLength;
    }

    /**
     * @param json            the text as UTF-8 bytes
     * @param maxDepth        the most levels of objects and arrays that may be open at once
     * @param maxStringLength the most characters one string may hold, counted as a Java string counts
     *                        them: a character outside the Basic Multilingual Plane is two
     * @return the shape of the text
     */
    static Shape of(byte[] json, int maxDepth, int maxStringLength) {
        return new JsonShapeScan(json, maxDepth, maxStringLength).run();
    }

    private Shape run() {
        boolean wellFormed = true;
        while (wellFormed && (valueDue || depth > 0)) {
            wellFormed = valueDue ? startValue() : afterValue();
        }
        if (tooDeep) {
            return Shape.TOO_DEEP;
        }
        if (stringTooLong) {
            return Shape.STRING_TOO_LONG;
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
        int length = 0;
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
                // A character of four bytes is two characters of a Java string.
                length += (current & 0xF8) == 0xF0 ? 1 : 0;
            } else {
                wellFormed = current >= 0x20;
            }
            length++;
            if (length > maxStringLength) {
                stringTooLong = true;
                wellFormed = false;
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
        int count = continuationCount(lead);
        if (count == 0) {
            return false;
        }
        int second = take();
        boolean wellFormed = second >= lowestSecondByte(lead) && second <= highestSecondByte(lead);
        for (int i = 1; i < count && wellFormed; i++) {
            wellFormed = (take() & 0xC0) == 0x80;
        }
        return wellFormed;
    }

    /** @return the bytes that follow a lead byte of UTF-8 (RFC 3629), or 0 for a byte that leads nothing */
    private static int continuationCount(int lead) {
        if (lead >= 0xC2 && lead <= 0xDF) {
            return 1;
        }
        if (lead >= 0xE0 && lead <= 0xEF) {
            return 2;
        }
        return lead >= 0xF0 && lead <= 0xF4 ? 3 : 0;
    }

    /** Above the plain lower end after {@code E0} and {@code F0}, which else lead an overlong form. */
    private static int lowestSecondByte(int lead) {
        if (lead == 0xE0) {
            return 0xA0;
        }
        return lead == 0xF0 ? 0x90 : 0x80;
    }

    /** Below the plain upper end after {@code ED} (a surrogate) and {@code F4} (above U+10FFFF). */
    private static int highestSecondByte(int lead) {
        if (lead == 0xED) {
            return 0x9F;
        }
        return lead == 0xF4 ? 0x8F : 0xBF;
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
        int digit = first == '-' ? take() : first;
        if (!isDigit(digit) || digit == '0' && isDigit(peek())) {
            return false;
        }
        skipDigits();
        return fraction() && exponent();
    }

    private boolean fraction() {
        if (peek() != '.') {
            return true;
        }
        index++;
        return skipDigits();
    }

    private boolean exponent() {
        if (peek() != 'e' && peek() != 'E') {
            return true;
        }
        index++;
        if (peek() == '+' || peek() == '-') {
            index++;
        }
        return skipDigits();
    }

    /** @return whether at least one digit was skipped */
    private boolean skipDigits() {
        int start = index;
        while (isDigit(peek())) {
            index++;
        }
        return index > start;
    }

    private static boolean isDigit(int value) {
        return value >= '0' && value <= '9';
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
