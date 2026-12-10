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

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@EnableGeneratorController
@DisplayName("FormEncoder produces application/x-www-form-urlencoded bodies")
class FormEncoderTest {

    private static final String KEY_STATE = "state";
    private static final String VALUE_PREFIX = KEY_STATE + "=";

    @Test
    @DisplayName("Should return an empty string for an empty parameter map")
    void shouldEncodeEmptyMap() {
        assertEquals("", FormEncoder.encode(Map.of()),
                "an empty parameter map encodes to an empty body");
    }

    @Test
    @DisplayName("Should encode a single parameter as key=value")
    void shouldEncodeSingleParameter() {
        String encoded = FormEncoder.encode(Map.of("grant_type", "authorization_code"));

        assertEquals("grant_type=authorization_code", encoded,
                "a token-safe single parameter is emitted verbatim as key=value");
    }

    @Test
    @DisplayName("Should percent-encode reserved characters so a value cannot inject extra parameters")
    void shouldPercentEncodeReservedChars() {
        String value = "a&b=c d";

        String encoded = FormEncoder.encode(Map.of(KEY_STATE, value));

        String valuePart = encoded.substring(VALUE_PREFIX.length());
        assertAll("reserved characters neutralized",
                () -> assertFalse(valuePart.contains("&"),
                        "an embedded & must be percent-encoded, never left raw to inject a second parameter"),
                () -> assertFalse(valuePart.contains("="),
                        "an embedded = must be percent-encoded, never left raw"),
                () -> assertEquals(value, URLDecoder.decode(valuePart, StandardCharsets.UTF_8),
                        "the value round-trips exactly through URL-decoding"));
    }

    @Test
    @DisplayName("Should join multiple parameters with & and round-trip each value")
    void shouldRoundTripMultipleParameters() {
        String code = Generators.letterStrings(3, 12).next();
        String state = Generators.letterStrings(3, 12).next();
        Map<String, String> params = new HashMap<>();
        params.put("code", code);
        params.put(KEY_STATE, state);

        String encoded = FormEncoder.encode(params);

        Map<String, String> decoded = decode(encoded);
        assertAll("each parameter round-trips",
                () -> assertEquals(2, decoded.size(), "both parameters are emitted"),
                () -> assertEquals(code, decoded.get("code"), "the code round-trips"),
                () -> assertEquals(state, decoded.get(KEY_STATE), "the state round-trips"));
    }

    @Nested
    @DisplayName("Repeated parameter")
    class RepeatedParameter {

        private static final String RESOURCE = "resource";
        private static final String API_A = "https://api-a.example/v1";
        private static final String API_B = "https://api-b.example/v2";

        @Test
        @DisplayName("Should equal encode(map) byte for byte with an empty list")
        void shouldEqualSingleValuedEncodingForEmptyList() {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("grant_type", "client_credentials");
            params.put("scope", "read write");

            assertEquals(FormEncoder.encode(params), FormEncoder.encode(params, RESOURCE, List.of()),
                    "an empty repeated list must leave the body exactly as the single-valued encoding");
        }

        @Test
        @DisplayName("Should append one pair for a single value after the map")
        void shouldAppendSingleValue() {
            String encoded = FormEncoder.encode(Map.of("grant_type", "client_credentials"), RESOURCE,
                    List.of(API_A));

            assertEquals("grant_type=client_credentials&resource="
                    + URLEncoder.encode(API_A, StandardCharsets.UTF_8), encoded,
                    "the repeated pair follows the map entries, percent-encoded");
        }

        @Test
        @DisplayName("Should append several values in list order")
        void shouldAppendSeveralValuesInOrder() {
            String encoded = FormEncoder.encode(Map.of(), RESOURCE, List.of(API_B, API_A));

            List<String> pairs = List.of(encoded.split("&"));
            assertAll("one pair per value, in list order",
                    () -> assertEquals(2, pairs.size(), "one pair per entry"),
                    () -> assertEquals(API_B, URLDecoder.decode(pairs.getFirst().substring(RESOURCE.length() + 1),
                            StandardCharsets.UTF_8), "the first entry comes first"),
                    () -> assertEquals(API_A, URLDecoder.decode(pairs.get(1).substring(RESOURCE.length() + 1),
                            StandardCharsets.UTF_8), "the second entry comes second"));
        }

        @Test
        @DisplayName("Should percent-encode reserved characters of a repeated value")
        void shouldPercentEncodeReservedCharsOfRepeatedValue() {
            String value = "https://api.example/p?x=1&y=2#frag";

            String encoded = FormEncoder.encode(Map.of(), RESOURCE, List.of(value));

            String valuePart = encoded.substring(RESOURCE.length() + 1);
            assertAll("reserved characters neutralized",
                    () -> assertTrue(encoded.startsWith(RESOURCE + "="), "the pair is named resource"),
                    () -> assertFalse(valuePart.contains("&"), "an embedded & must be percent-encoded"),
                    () -> assertFalse(valuePart.contains("="), "an embedded = must be percent-encoded"),
                    () -> assertFalse(valuePart.contains("#"), "an embedded # must be percent-encoded"),
                    () -> assertEquals(value, URLDecoder.decode(valuePart, StandardCharsets.UTF_8),
                            "the value round-trips exactly through URL-decoding"));
        }
    }

    private static Map<String, String> decode(String encoded) {
        Map<String, String> out = new HashMap<>();
        for (String pair : encoded.split("&")) {
            int eq = pair.indexOf('=');
            out.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return out;
    }
}
