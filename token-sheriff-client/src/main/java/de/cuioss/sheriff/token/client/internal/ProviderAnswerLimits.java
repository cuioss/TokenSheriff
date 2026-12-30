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
import com.dslplatform.json.JsonReader;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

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

    /** The first size of the parser's string buffer; it doubles from here. */
    private static final int PARSER_BUFFER_START = 64;

    /** The parser grows its buffer up to six characters before it is full; eight leaves room. */
    private static final int PARSER_BUFFER_MARGIN = 8;

    /** The largest buffer size that can still double. */
    private static final int LARGEST_BUFFER = 1 << 30;

    private final ParserConfig parserConfig;
    private final int maxStringLength;
    private final int countedStringLimit;
    private final @Nullable String stringOrigin;

    private ProviderAnswerLimits(ParserConfig parserConfig, int maxStringLength, int countedStringLimit,
            @Nullable String stringOrigin) {
        this.parserConfig = parserConfig;
        this.maxStringLength = maxStringLength;
        this.countedStringLimit = countedStringLimit;
        this.stringOrigin = stringOrigin;
    }

    /**
     * @param configuration the client configuration that holds both size limits
     * @return the limits of a token, pushed authorization, userinfo or revocation answer
     */
    public static ProviderAnswerLimits of(ClientConfiguration configuration) {
        int maxStringLength = configuration.getBackChannelStringMaxLength();
        return new ProviderAnswerLimits(ParserConfig.builder()
                .maxPayloadSize(configuration.getBackChannelResponseMaxSize())
                .maxStringLength(parserBufferFor(maxStringLength))
                .build(), maxStringLength, maxStringLength, STRING_ORIGIN);
    }

    /**
     * The parser checks its string limit only when its buffer grows. The buffer doubles from
     * {@value #PARSER_BUFFER_START} characters, and it grows a few characters before it is full. A limit
     * handed to the parser as it is would refuse a string below it, or one of exactly its length, and one
     * below the first size would refuse nothing. So the parser gets the next buffer size that leaves
     * {@value #PARSER_BUFFER_MARGIN} characters above the limit, and
     * {@link #requireWellFormed(byte[])} holds the limit itself.
     */
    private static int parserBufferFor(int maxStringLength) {
        long needed = (long) maxStringLength + PARSER_BUFFER_MARGIN;
        if (needed > LARGEST_BUFFER) {
            return Integer.MAX_VALUE;
        }
        int highest = Integer.highestOneBit((int) needed);
        return Math.max(PARSER_BUFFER_START, highest == needed ? highest : highest << 1);
    }

    /**
     * @return the limits of a discovery document: the string and nesting defaults of {@link ParserConfig}.
     *         The size of the document has a setting of its own, which the caller applies. The string
     *         limit is the parser's alone here and holds for the members the client reads: a document
     *         may hold a long member the client does not read, as the signed metadata of RFC 8414
     */
    public static ProviderAnswerLimits ofDiscovery() {
        ParserConfig parserConfig = ParserConfig.builder().build();
        return new ProviderAnswerLimits(parserConfig, parserConfig.getMaxStringLength(), Integer.MAX_VALUE, null);
    }

    /** @return the largest body that is read, in bytes */
    public int maxBodySize() {
        return parserConfig.getMaxPayloadSize();
    }

    /** @return the JSON reader; the limits are held by {@link #requireWellFormed(byte[])} in front of it */
    public DslJson<Object> dslJson() {
        return parserConfig.getDslJson();
    }

    /**
     * @return the fixed text for an answer the parser refused: it is not valid JSON, or one of its strings
     *         is above the limit. The parser reports both the same way, so the text names both
     */
    public String unreadable() {
        String text = "not valid JSON, or it holds a string above " + maxStringLength + " characters";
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
     * Refuses a text the parser must not read: one that is not well-formed JSON (RFC 8259), one that
     * nests too deep and one that holds a string above the limit of the setting, a member name and the
     * value of a member nobody reads included. This method alone is enough in front of the parser. The parser is
     * lenient, and on a broken text it can descend into brackets that a count of the levels took for the
     * content of a string. Refusing every such text keeps the count of {@link #nestsTooDeep(byte[])}
     * true. The failure is the one the parser reports for a text it cannot read, so a caller handles
     * both in one place; its message is fixed and holds nothing of the text.
     *
     * @param json the JSON text as UTF-8 bytes
     * @throws IOException when the text is not well-formed JSON, nests too deep or holds a string above
     *                     the limit
     */
    public void requireWellFormed(byte[] json) throws IOException {
        JsonShapeScan.Shape shape = shapeOf(json);
        if (shape == JsonShapeScan.Shape.TOO_DEEP) {
            throw new IOException("JSON nested too deep");
        }
        if (shape == JsonShapeScan.Shape.STRING_TOO_LONG) {
            throw new IOException("JSON string above the limit");
        }
        if (shape == JsonShapeScan.Shape.MALFORMED) {
            throw new IOException("not well-formed JSON");
        }
    }

    /**
     * Walks the member names of the top-level JSON object, skipping every value without materializing
     * it, and reports the first name that repeats an earlier one. A repeated member leaves the value that
     * counts to the parser's first-wins or last-wins choice, so a caller refuses such an answer. It is the
     * one such check of the client: the token endpoint, its error answers and the userinfo document use it.
     * <p>
     * A name repeats an earlier one in two ways, and each is refused:
     * <ul>
     *   <li><strong>The same name.</strong> Names are compared as the parser reads them, with their
     *       escapes resolved, so a name written with a Unicode escape repeats the same name written
     *       plainly.</li>
     *   <li><strong>The same hash.</strong> The generated converters do not compare names once a document
     *       leaves the member order they expect: they select the field of a member by the 32-bit FNV-1a
     *       hash of its name alone, and the last member wins. A second name with the hash of {@code sub}
     *       would therefore be read as the subject, although no name occurs twice. The hashes are taken
     *       from the library's own functions, the two the converters call
     *       ({@link JsonReader#fillName()} and {@link JsonReader#getLastHash()}; they differ for a name
     *       that holds a backslash), so the check follows the library and holds no copy of the
     *       algorithm. A member is refused when either of its hashes is one of an earlier member.</li>
     * </ul>
     * Only the top level is inspected: nested objects are skipped as values. A body whose top level is
     * not an object is left to the deserializer, which already rejects it.
     * <p>
     * The caller has already bounded {@code json} by the body limit and passed it through
     * {@link #requireWellFormed(byte[])}, so the walk is a bounded second pass. Input the reader cannot
     * walk — including input the library signals with an unchecked exception — is reported as an
     * {@link IOException}, so it takes the caller's parse-failure path. The name that is returned is
     * text of the provider: a caller sanitises it before it reaches a log or a message.
     *
     * @param json the JSON text as UTF-8 bytes
     * @return the first top-level member name that equals an earlier one or has the hash of an earlier
     *         one, or empty when every name and every hash is unique
     * @throws IOException when the top-level object cannot be walked
     */
    public Optional<String> duplicateTopLevelMember(byte[] json) throws IOException {
        try {
            // Two readers walk the same members in step: one resolves the escapes of a name, the other
            // computes the hashes the converters bind by. One reader cannot give both for one name.
            JsonReader<Object> names = dslJson().newReader(json, json.length);
            if (names.getNextToken() != '{' || names.getNextToken() == '}') {
                return Optional.empty();
            }
            JsonReader<Object> hashes = dslJson().newReader(json, json.length);
            hashes.getNextToken();
            hashes.getNextToken();
            Set<String> seenNames = new HashSet<>();
            Set<Integer> seenHashes = new HashSet<>();
            while (true) {
                String name = names.readKey();
                int boundHash = hashes.fillName();
                int rawHash = hashes.getLastHash();
                boolean repeated = !seenNames.add(name) || seenHashes.contains(boundHash)
                        || seenHashes.contains(rawHash);
                if (repeated) {
                    return Optional.of(name);
                }
                seenHashes.add(boundHash);
                seenHashes.add(rawHash);
                hashes.getNextToken();
                hashes.skip();
                byte next = names.skip();
                if (next == '}') {
                    return Optional.empty();
                }
                if (next != ',') {
                    throw new IOException("Expecting ',' or '}' after a top-level member value");
                }
                names.getNextToken();
                hashes.getNextToken();
            }
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            // Deliberate broad catch, as in OAuthErrorReader.deserialize: the reader signals some
            // unreadable input with unchecked exceptions outside its contract.
            throw new IOException("Unreadable JSON (" + e.getClass().getSimpleName() + ")", e);
        }
    }

    private JsonShapeScan.Shape shapeOf(byte[] json) {
        return JsonShapeScan.of(json, parserConfig.getMaxNestingDepth(), countedStringLimit);
    }
}
