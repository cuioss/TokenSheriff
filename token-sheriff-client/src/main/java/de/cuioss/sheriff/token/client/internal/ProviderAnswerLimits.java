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

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import org.jspecify.annotations.Nullable;

import java.io.IOException;

/**
 * The limits one JSON answer of the provider is read under, and the fixed texts of their refusals
 * ({@code CLIENT-41}).
 * <p>
 * Three limits apply before or while an answer is parsed: the size of the body in bytes, the length of
 * one JSON string in characters, and the depth to which objects and arrays nest. The depth is checked by
 * {@link #nestsTooDeep(byte[])} before the parser runs, because the parser descends recursively and a
 * deeply nested body would end in a {@link StackOverflowError} instead of a refusal. A text that is not
 * well-formed JSON is refused by {@link #requireWellFormed(byte[])}, also before the parser runs.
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
        return "nests objects and arrays deeper than " + parserConfig.getMaxNestingDepth() + " levels";
    }

    /**
     * Whether the objects and arrays of a JSON text nest deeper than the limit. It is asked before the
     * parser runs: the parser descends once per level, so a text nested deep enough ends in a
     * {@link StackOverflowError} instead of a refusal. The text is read once and without recursion.
     * <p>
     * The answer holds for a well-formed text only, so {@link #requireWellFormed(byte[])} belongs to
     * every use of this method.
     *
     * @param json the JSON text as UTF-8 bytes
     * @return {@code true} when the text opens more objects and arrays inside each other than the limit
     */
    public boolean nestsTooDeep(byte[] json) {
        return shapeOf(json) == JsonShapeScan.Shape.TOO_DEEP;
    }

    /**
     * Refuses a text the parser must not read: one that is not well-formed JSON (RFC 8259), and one that
     * nests too deep, so this method alone is enough in front of the parser. The parser is
     * lenient, and on a broken text it can descend into brackets that a count of the levels took for the
     * content of a string. Refusing every such text keeps the count of {@link #nestsTooDeep(byte[])}
     * true. The failure is the one the parser reports for a text it cannot read, so a caller handles
     * both in one place; its message is fixed and holds nothing of the text.
     *
     * @param json the JSON text as UTF-8 bytes
     * @throws IOException when the text is not well-formed JSON or nests too deep
     */
    public void requireWellFormed(byte[] json) throws IOException {
        JsonShapeScan.Shape shape = shapeOf(json);
        if (shape == JsonShapeScan.Shape.TOO_DEEP) {
            throw new IOException("JSON nested too deep");
        }
        if (shape == JsonShapeScan.Shape.MALFORMED) {
            throw new IOException("not well-formed JSON");
        }
    }

    private JsonShapeScan.Shape shapeOf(byte[] json) {
        return JsonShapeScan.of(json, parserConfig.getMaxNestingDepth());
    }
}
