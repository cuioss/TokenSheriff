/*
 * Copyright © 2025 CUI-OpenSource-Software (info@cuioss.de)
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

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import org.jspecify.annotations.Nullable;

/**
 * The limits one JSON answer of the provider is read under, and the fixed texts of their refusals
 * ({@code CLIENT-41}).
 * <p>
 * Three limits apply before or while an answer is parsed: the size of the body in bytes, the length of
 * one JSON string in characters, and the depth to which objects and arrays nest. The depth is checked by
 * {@link #nestsTooDeep(byte[])} before the parser runs, because the parser descends recursively and a
 * deeply nested body would end in a {@link StackOverflowError} instead of a refusal.
 * <p>
 * No text of this class holds a part of the answer. The JSON library's own message quotes up to twenty
 * characters before and after the place of an error, which can be a part of a token, so a caller reports
 * {@link #unreadable()} and attaches no parser exception.
 */
public final class ProviderAnswerLimits {

    /**
     * Where the body limit of the token, pushed authorization, userinfo and revocation answers comes
     * from, for the message of a refusal.
     */
    public static final String BODY_ORIGIN =
            "ClientConfiguration.backChannelResponseMaxSize; settable via ClientConfiguration.builder()";

    private static final String STRING_ORIGIN =
            "ClientConfiguration.backChannelStringMaxLength; settable via ClientConfiguration.builder()";

    private final ParserConfig parserConfig;
    private final @Nullable String stringOrigin;

    private ProviderAnswerLimits(ParserConfig parserConfig, @Nullable String stringOrigin) {
        this.parserConfig = parserConfig;
        this.stringOrigin = stringOrigin;
    }

    /**
     * @param configuration the client configuration that holds both size limits
     * @return the limits of a token, pushed authorization, userinfo or revocation answer
     */
    public static ProviderAnswerLimits of(ClientConfiguration configuration) {
        return new ProviderAnswerLimits(ParserConfig.builder()
                .maxPayloadSize(configuration.getBackChannelResponseMaxSize())
                .maxStringLength(configuration.getBackChannelStringMaxLength())
                .build(), STRING_ORIGIN);
    }

    /**
     * @return the limits of a discovery document: the string and nesting defaults of {@link ParserConfig}.
     *         The size of the document has a setting of its own, which the caller applies
     */
    public static ProviderAnswerLimits ofDiscovery() {
        return new ProviderAnswerLimits(ParserConfig.builder().build(), null);
    }

    /** @return the largest body that is read, in bytes */
    public int maxBodySize() {
        return parserConfig.getMaxPayloadSize();
    }

    /** @return the JSON reader that enforces the string limit */
    public DslJson<Object> dslJson() {
        return parserConfig.getDslJson();
    }

    /**
     * @return the fixed text for an answer the parser refused: it is not valid JSON, or one of its strings
     *         is above the limit. The parser reports both the same way, so the text names both
     */
    public String unreadable() {
        String text = "not valid JSON, or it holds a string above " + parserConfig.getMaxStringLength()
                + " characters";
        return stringOrigin == null ? text : text + " (" + stringOrigin + ")";
    }

    /** @return the fixed text for an answer {@link #nestsTooDeep(byte[])} refused */
    public String tooDeep() {
        return "nests objects and arrays deeper than " + parserConfig.getMaxNestingDepth()
                + " levels, or holds a quote where no string can start";
    }

    /**
     * Whether a JSON text is unsafe to hand to the parser: its objects and arrays nest deeper than the
     * limit, or it holds a quote where no string can start. The parser descends once per level, so a text
     * nested deep enough ends in a {@link StackOverflowError} instead of a refusal.
     * <p>
     * The scan reads every byte once, keeps no state but the depth, and skips the content of strings, so
     * a bracket inside a string does not count. A string starts only where JSON allows one: after
     * <code>{</code>, <code>[</code>, {@code ,} or {@code :} and the whitespace of RFC 8259 section 2.
     * A quote anywhere else is refused. The parser does not read it as the start of a string, so a scan
     * that did would stop counting the brackets the parser still descends into. The scan validates nothing
     * else: that is left to the parser.
     *
     * @param json the JSON text as UTF-8 bytes
     * @return {@code true} when the text must not reach the parser
     */
    public boolean nestsTooDeep(byte[] json) {
        int limit = parserConfig.getMaxNestingDepth();
        int depth = 0;
        // What a text starts with is a value, as after a colon.
        byte previous = ':';
        int index = 0;
        while (index < json.length) {
            byte current = json[index];
            if (current == '"') {
                if (!opensString(previous)) {
                    return true;
                }
                index = endOfString(json, index + 1);
            } else if (current == '{' || current == '[') {
                depth++;
                if (depth > limit) {
                    return true;
                }
            } else if ((current == '}' || current == ']') && depth > 0) {
                depth--;
            }
            if (!isWhitespace(current)) {
                previous = current;
            }
            index++;
        }
        return false;
    }

    private static boolean opensString(byte previous) {
        return previous == '{' || previous == '[' || previous == ',' || previous == ':';
    }

    private static boolean isWhitespace(byte value) {
        return value == ' ' || value == '\t' || value == '\n' || value == '\r';
    }

    /** @return the index of the quote that ends the string whose content starts at {@code from}, or the length */
    private static int endOfString(byte[] json, int from) {
        int index = from;
        while (index < json.length && json[index] != '"') {
            index += json[index] == '\\' ? 2 : 1;
        }
        return Math.min(index, json.length);
    }
}
