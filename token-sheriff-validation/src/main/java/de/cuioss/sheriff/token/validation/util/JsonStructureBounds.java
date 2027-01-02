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
package de.cuioss.sheriff.token.validation.util;

import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/**
 * Holds a JSON text against the structural limits of {@link ParserConfig} before a parser reads it.
 * <p>
 * The JSON parser descends once per level, so a text nested deep enough ends in a
 * {@link StackOverflowError}. Every part of a token and of a DPoP proof passes this one check first
 * (CVE-2025-53864).
 * <p>
 * The scan is a single linear pass without recursion. It tracks strings, so a bracket inside a string is
 * not counted, and for each open object or array its depth and, for an array, its element count. A text
 * with a string that is not valid UTF-8 is refused as well: the parser takes the byte after an incomplete sequence for a part
 * of the character, a quote included, and would then see strings end elsewhere than this scan does.
 * <p>
 * For the same reason a text is refused that has a quote, a colon or an opening bracket where JSON allows
 * none: the parser would read it as part of the literal before it.
 * <p>
 * This class is stateless and thread-safe.
 *
 * @since 1.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JsonStructureBounds {

    private static final Violation MISPLACED =
            new Violation("a quote, a colon or an opening bracket stands where JSON allows none", true);
    private static final Violation NOT_UTF_8 = new Violation("the text is not valid UTF-8", true);

    /**
     * What is wrong with a text.
     *
     * @param reason    the reason, free of any text of the input
     * @param malformed {@code true} when the text is no JSON at all, {@code false} when it exceeds a limit
     * @since 1.0
     */
    public record Violation(String reason, boolean malformed) {
    }

    /**
     * Names the limit a JSON text exceeds, or why this scan and the parser could read it differently.
     *
     * @param json   the text as UTF-8 bytes
     * @param config the limits, {@link ParserConfig#getMaxNestingDepth()} and
     *               {@link ParserConfig#getMaxArraySize()}
     * @return what is wrong with the text, or empty when it is within the limits
     */
    public static Optional<Violation> violation(byte[] json, ParserConfig config) {
        var levels = new OpenLevels(config.getMaxNestingDepth(), config.getMaxArraySize());
        boolean ascii = true;
        int index = 0;
        while (index < json.length) {
            Optional<Violation> violation = levels.accept(json[index]);
            if (violation.isPresent()) {
                return violation;
            }
            if (json[index] == '"') {
                int end = endOfString(json, index);
                ascii = ascii && isAscii(json, index, end);
                index = end;
            }
            index++;
        }
        return ascii || isUtf8(json) ? Optional.empty() : Optional.of(NOT_UTF_8);
    }

    /** The objects and arrays that are open at one place of the text. */
    private static final class OpenLevels {

        private final int maxDepth;
        private final int maxArraySize;
        private final boolean[] arrayAt;
        private final int[] separatorsAt;
        private int depth;
        /** The last character outside a string that is no white space; the start counts as a separator. */
        private byte previous = ',';

        private OpenLevels(int maxDepth, int maxArraySize) {
            this.maxDepth = maxDepth;
            this.maxArraySize = maxArraySize;
            this.arrayAt = new boolean[maxDepth + 1];
            this.separatorsAt = new int[maxDepth + 1];
        }

        private Optional<Violation> accept(byte current) {
            if (current == ' ' || current == '\t' || current == '\n' || current == '\r') {
                return Optional.empty();
            }
            boolean misplaced = isMisplaced(current);
            previous = current;
            if (misplaced) {
                return Optional.of(MISPLACED);
            }
            return switch (current) {
                case '{', '[' -> open(current == '[');
                case '}', ']' -> {
                    depth = Math.max(0, depth - 1);
                    yield Optional.empty();
                }
                case ',' -> separate();
                default -> Optional.empty();
            };
        }

        /**
         * The parser reads a literal or a number it has no use for up to the next {@code ,}, {@code }} or
         * {@code ]}, whatever stands between. A quote in there would open a string for this scan and not for
         * the parser, and every bracket behind it would be hidden. In JSON no string, object, array or colon
         * follows such a value, so a text that has one there is refused.
         */
        private boolean isMisplaced(byte current) {
            return switch (current) {
                case '"', '{', '[' -> previous != ',' && previous != ':' && previous != '{' && previous != '[';
                case ':' -> previous != '"';
                default -> false;
            };
        }

        private Optional<Violation> open(boolean array) {
            depth++;
            if (depth > maxDepth) {
                return Optional.of(new Violation("nesting depth exceeds the configured maximum of " + maxDepth, false));
            }
            arrayAt[depth] = array;
            separatorsAt[depth] = 0;
            return Optional.empty();
        }

        private Optional<Violation> separate() {
            if (arrayAt[depth]) {
                separatorsAt[depth]++;
                if (separatorsAt[depth] >= maxArraySize) {
                    return Optional.of(new Violation("array size exceeds the configured maximum of " + maxArraySize, false));
                }
            }
            return Optional.empty();
        }
    }

    /**
     * @param json  the text
     * @param start the index of the quote that opens a string
     * @return the index of the quote that closes it, or the length of the text when none does
     */
    private static int endOfString(byte[] json, int start) {
        int index = start + 1;
        while (index < json.length && json[index] != '"') {
            index += json[index] == '\\' ? 2 : 1;
        }
        return Math.min(index, json.length);
    }

    private static boolean isAscii(byte[] json, int from, int to) {
        for (int i = from; i < to; i++) {
            if (json[i] < 0) {
                return false;
            }
        }
        return true;
    }

    private static boolean isUtf8(byte[] json) {
        try {
            StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(json));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }
}
