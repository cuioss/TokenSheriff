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
package de.cuioss.sheriff.token.validation.domain.claim.mapper;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("StrictStringListMapper takes a string or an array of strings (RFC 7519, 4.1.3)")
class StrictStringListMapperTest {

    private static final String CLAIM = "aud";

    private final StrictStringListMapper underTest = new StrictStringListMapper();

    private static MapRepresentation payload(String json) throws IOException {
        return MapRepresentation.fromJson(ParserConfig.builder().build().getDslJson(), json);
    }

    @Test
    @DisplayName("A string is a list of one value")
    void shouldMapAString() throws IOException {
        ClaimValue value = underTest.map(payload("{\"aud\":\"api\"}"), CLAIM);

        assertNotNull(value);
        assertEquals(ClaimValueType.STRING_LIST, value.getType());
        assertEquals(List.of("api"), value.getAsList());
        assertEquals("api", value.getOriginalString());
    }

    @Test
    @DisplayName("An array of strings keeps its values and their order, an empty array is an empty list")
    void shouldMapAnArrayOfStrings() throws IOException {
        ClaimValue value = underTest.map(payload("{\"aud\":[\"b\",\"a\",\"12345\"]}"), CLAIM);
        ClaimValue empty = underTest.map(payload("{\"aud\":[]}"), CLAIM);

        assertNotNull(value);
        assertEquals(List.of("b", "a", "12345"), value.getAsList());
        assertNotNull(empty);
        assertTrue(empty.getAsList().isEmpty());
    }

    @Test
    @DisplayName("An absent claim is null, and so is one of another name")
    void shouldReturnNullForAnAbsentClaim() throws IOException {
        assertNull(underTest.map(payload("{\"other\":\"api\"}"), CLAIM));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', value = {
            "12345 | Long",
            "1.5 | BigDecimal",
            "true | Boolean",
            "{\"a\":\"b\"} | LinkedHashMap",
            "[12345] | an array with another element",
            "[\"a\", null] | an array with another element",
            "[\"a\", [\"b\"]] | an array with another element"
    })
    @DisplayName("Another value is refused as malformed, with its type and without its content")
    void shouldRefuseAnotherValue(String json, String named) throws IOException {
        MapRepresentation payload = payload("{\"aud\":" + json + "}");

        TokenValidationException refusal = assertThrows(TokenValidationException.class,
                () -> underTest.map(payload, CLAIM));

        assertEquals(EventType.MISSING_CLAIM, refusal.getEventType());
        assertEquals("Malformed claim 'aud': expected a JSON string or an array of strings but got " + named,
                refusal.getMessage());
    }

    @Test
    @DisplayName("It is the mapper of aud")
    void shouldBeTheMapperOfTheAudience() {
        assertInstanceOf(StrictStringListMapper.class, ClaimName.AUDIENCE.getClaimMapper());
    }
}
