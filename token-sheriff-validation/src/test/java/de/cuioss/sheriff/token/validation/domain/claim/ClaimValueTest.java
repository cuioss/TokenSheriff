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
package de.cuioss.sheriff.token.validation.domain.claim;

import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldHandleObjectContracts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.OffsetDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@EnableGeneratorController
@DisplayName("Tests ClaimValue functionality")
class ClaimValueTest implements ShouldHandleObjectContracts<ClaimValue> {

    private static final String TEST_STRING = "test-value";
    private static final OffsetDateTime TEST_DATE = OffsetDateTime.now();

    @Test
    @DisplayName("Create ClaimValue for plain string")
    void shouldCreateForPlainString() {
        ClaimValue value = ClaimValue.forPlainString(TEST_STRING);

        assertEquals(TEST_STRING, value.getOriginalString());
        assertEquals(ClaimValueType.STRING, value.getType());
        assertTrue(value.getAsList().isEmpty());
        assertNull(value.getDateTime());
    }

    @Test
    @DisplayName("Create ClaimValue for list")
    void shouldCreateForList() {
        List<String> list = List.of("value1", "value2", "value3");

        ClaimValue value = ClaimValue.forList(TEST_STRING, list);

        assertEquals(TEST_STRING, value.getOriginalString());
        assertEquals(ClaimValueType.STRING_LIST, value.getType());
        assertEquals(list, value.getAsList());
        assertNull(value.getDateTime());
    }

    @Test
    @DisplayName("A list claim keeps a copy: a later change of the caller's list does not show, and the list cannot be changed")
    void shouldCopyTheList() {
        java.util.List<String> callers = new java.util.ArrayList<>(java.util.List.of("reader"));

        ClaimValue value = ClaimValue.forList("[reader]", callers);
        callers.add("admin");

        assertEquals(java.util.List.of("reader"), value.getAsList());
        java.util.List<String> held = value.getAsList();
        assertThrows(UnsupportedOperationException.class, () -> held.add("admin"));
    }

    @Test
    @DisplayName("The text form names the type and prints no value")
    void shouldPrintNoValue() {
        assertEquals("ClaimValue(type=STRING)", ClaimValue.forPlainString("alice@example.org").toString());
        assertEquals("ClaimValue(type=STRING_LIST, size=2)",
                ClaimValue.forList("[admin, auditor]", java.util.List.of("admin", "auditor")).toString());
        assertEquals("ClaimValue(type=DATETIME)", ClaimValue.forDateTime(TEST_STRING, TEST_DATE).toString());
    }

    @Test
    @DisplayName("Create ClaimValue for date time")
    void shouldCreateForDateTime() {
        ClaimValue value = ClaimValue.forDateTime(TEST_STRING, TEST_DATE);

        assertEquals(TEST_STRING, value.getOriginalString());
        assertEquals(ClaimValueType.DATETIME, value.getType());
        assertTrue(value.getAsList().isEmpty());
        assertEquals(TEST_DATE, value.getDateTime());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\t", "\n"})
    @DisplayName("Handle null and empty strings")
    void shouldHandleNullAndEmptyStrings(String input) {
        ClaimValue value = ClaimValue.forPlainString(input);
        assertEquals(input, value.getOriginalString());
    }

    @Override
    public ClaimValue getUnderTest() {
        return ClaimValue.forPlainString("test-value");
    }
}