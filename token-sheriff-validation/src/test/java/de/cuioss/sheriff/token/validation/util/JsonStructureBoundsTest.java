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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** {@link JsonStructureBounds}: the limits at their edges, and the texts that could mislead the scan. */
@DisplayName("The structural limits of a JSON text")
class JsonStructureBoundsTest {

    private final ParserConfig config = ParserConfig.builder().maxNestingDepth(3).maxArraySize(3).build();

    @ParameterizedTest
    @ValueSource(strings = {"[[[]]]", "{\"a\":{\"b\":[1,2,3]}}", "[[1,2,3],[4,5,6]]", "\"[[[[[[\"", "[\"\\\"[[[[[\"]",
            "{\"a\":1,\"b\":2,\"c\":3,\"d\":4,\"e\":5}", "[\"1,2,3,4,5\"]", "", "]]]]", "\"unclosed [[[[", "{\"a\":\"\u00e4\u20ac\"}"})
    @DisplayName("Should accept a text within the limits")
    void shouldAccept(String json) {
        assertEquals(Optional.empty(), violationOf(json.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[[[[]]]]", "{\"a\":{\"b\":{\"c\":{}}}}", "[[[[", "{\"a\":\"]]]\",\"b\":[[[1]]]}"})
    @DisplayName("Should name the nesting depth")
    void shouldNameDepth(String json) {
        assertEquals(Optional.of("nesting depth exceeds the configured maximum of 3"),
                violationOf(json.getBytes(StandardCharsets.UTF_8)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"[1,2,3,4]", "{\"a\":[[1],[2],[3],[4]]}", "[,,,"})
    @DisplayName("Should name the array size")
    void shouldNameArraySize(String json) {
        assertEquals(Optional.of("array size exceeds the configured maximum of 3"),
                violationOf(json.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("Should refuse an incomplete UTF-8 sequence, behind which a parser can read a quote as text")
    void shouldRefuseInvalidUtf8() {
        byte[] json = "{\"a\":\"?\",\"b\":\"[[[[[[\"}".getBytes(StandardCharsets.US_ASCII);
        json[6] = (byte) 0xE2;

        assertEquals(Optional.of("malformed: the text is not valid UTF-8"), violationOf(json));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{'a':1','b':[[[[[[", "{'a':1 ','b':[[[[[[", "{'a':1:','b':[[[[", "{'a':1{','b':[[[[",
            "{'a':1[','b':[[[[", "{'a':tru','b':[[[[", "{'a':'x'','b':[[[[", "{'a':[]','b':[[[[",
            "{'a'::','b':[[[[", "{'a':1\u00a0','b':[[[["})
    @DisplayName("Should refuse a quote, a colon or a bracket the parser would read as part of a literal")
    void shouldRefuseHiddenQuote(String json) {
        assertEquals(Optional.of("malformed: a quote, a colon or an opening bracket stands where JSON allows none"),
                violationOf(json.replace('\'', '"').getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    @DisplayName("Should accept white space between the tokens of a text")
    void shouldAcceptWhitespace() {
        String json = " {\r\n\t\"a\" : [ 1 , \"b\" , { \"c\" : null } ] , \"d\" : -1.5e3 } ";

        assertEquals(Optional.empty(), violationOf(json.getBytes(StandardCharsets.UTF_8)));
    }

    private Optional<String> violationOf(byte[] json) {
        return JsonStructureBounds.violation(json, config)
                .map(violation -> (violation.malformed() ? "malformed: " : "") + violation.reason());
    }
}
