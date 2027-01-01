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
 * not counted, and for each open object or array its depth and, for an array, its element count. A text that
 * is not valid UTF-8 is refused as well: the parser takes the byte after an incomplete sequence for a part
 * of the character, a quote included, and would then see strings end elsewhere than this scan does.
 * <p>
 * This class is stateless and thread-safe.
 *
 * @since 1.0
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JsonStructureBounds {

    /**
     * Names the limit a JSON text exceeds.
     *
     * @param json   the text as UTF-8 bytes
     * @param config the limits, {@link ParserConfig#getMaxNestingDepth()} and
     *               {@link ParserConfig#getMaxArraySize()}
     * @return what is wrong with the text, free of any text of the input, or empty when it is within the limits
     */
    public static Optional<String> violation(byte[] json, ParserConfig config) {
        int maxDepth = config.getMaxNestingDepth();
        int maxArraySize = config.getMaxArraySize();
        boolean[] arrayAt = new boolean[maxDepth + 1];
        int[] separatorsAt = new int[maxDepth + 1];
        int depth = 0;
        boolean ascii = true;
        int index = 0;
        while (index < json.length) {
            byte current = json[index];
            if (current == '"') {
                int end = endOfString(json, index);
                ascii = ascii && isAscii(json, index, end);
                index = end;
            } else if (current == '{' || current == '[') {
                depth++;
                if (depth > maxDepth) {
                    return Optional.of("nesting depth exceeds the configured maximum of " + maxDepth);
                }
                arrayAt[depth] = current == '[';
                separatorsAt[depth] = 0;
            } else if (current == '}' || current == ']') {
                depth = Math.max(0, depth - 1);
            } else if (current == ',' && arrayAt[depth]) {
                separatorsAt[depth]++;
                if (separatorsAt[depth] >= maxArraySize) {
                    return Optional.of("array size exceeds the configured maximum of " + maxArraySize);
                }
            }
            index++;
        }
        return ascii || isUtf8(json) ? Optional.empty() : Optional.of("the text is not valid UTF-8");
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
