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
package de.cuioss.sheriff.token.session;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the operator's claim allowlist of the session-info view ({@code SESSION-10}): the default view must
 * be a subset of the allowlist and is refused at construction otherwise; an empty allowlist allows nothing;
 * and {@code filter} discloses the selected, allowed claims a source holds, in selection order.
 */
@DisplayName("SessionInfoClaimFilter")
class SessionInfoClaimFilterTest {

    @Test
    @DisplayName("Should refuse a default view that names a claim outside the allowlist, naming the claim")
    void shouldRefuseDefaultViewOutsideAllowlist() {
        List<String> allowed = List.of("sub", "name");
        List<String> defaultView = List.of("sub", "email");

        IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                () -> new SessionInfoClaimFilter(allowed, defaultView));

        assertTrue(refusal.getMessage().contains("'email'"), refusal.getMessage());
    }

    @Test
    @DisplayName("Should refuse any default view under an empty allowlist")
    void shouldRefuseDefaultViewUnderEmptyAllowlist() {
        List<String> none = List.of();
        List<String> defaultView = List.of("sub");

        assertThrows(IllegalArgumentException.class, () -> new SessionInfoClaimFilter(none, defaultView));
    }

    @ParameterizedTest(name = "[{index}] \"{0}\"")
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName("Should refuse a blank claim name in either list")
    void shouldRefuseBlankClaimName(String blank) {
        List<String> withBlank = List.of("sub", blank);
        List<String> valid = List.of("sub");
        List<String> onlyBlank = List.of(blank);

        assertAll("blank names",
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new SessionInfoClaimFilter(withBlank, valid)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new SessionInfoClaimFilter(withBlank, withBlank)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> new SessionInfoClaimFilter(valid, onlyBlank),
                        "a blank name in the default view alone"));
    }

    @Test
    @DisplayName("Should refuse absent lists and absent claim names")
    void shouldRefuseAbsentArguments() {
        List<String> valid = List.of("sub");
        List<String> withNull = new ArrayList<>(Arrays.asList("sub", null));

        assertAll("null guards",
                () -> assertThrows(NullPointerException.class, () -> new SessionInfoClaimFilter(null, valid)),
                () -> assertThrows(NullPointerException.class, () -> new SessionInfoClaimFilter(valid, null)),
                () -> assertThrows(NullPointerException.class, () -> new SessionInfoClaimFilter(withNull, valid)),
                () -> assertThrows(NullPointerException.class, () -> new SessionInfoClaimFilter(valid, withNull)));
    }

    @Test
    @DisplayName("Should allow nothing under an empty allowlist")
    void shouldAllowNothingWhenEmpty() {
        SessionInfoClaimFilter filter = new SessionInfoClaimFilter(List.of(), List.of());

        assertAll("empty allowlist",
                () -> assertFalse(filter.isAllowed("sub")),
                () -> assertEquals(Set.of(), filter.allowedClaims()),
                () -> assertEquals(List.of(), filter.defaultView()),
                () -> assertEquals(Map.of(), filter.filter(Map.of("sub", "alice"), List.of("sub"))));
    }

    @Test
    @DisplayName("Should disclose the selected, allowed claims a source holds, in selection order")
    void shouldFilterBySelectionAndAllowlist() {
        SessionInfoClaimFilter filter = new SessionInfoClaimFilter(List.of("sub", "name", "groups"),
                List.of("name", "sub", "name"));
        Map<String, Object> source = Map.of("sub", "alice", "name", "Alice", "secret", "s", "groups",
                List.of("admin"));

        Map<String, Object> disclosed = filter.filter(source, List.of("groups", "secret", "sub", "absent"));
        Set<String> allowed = filter.allowedClaims();

        assertAll("filter",
                () -> assertEquals(List.of("groups", "sub"), List.copyOf(disclosed.keySet())),
                () -> assertEquals(List.of("admin"), disclosed.get("groups"), "the value is handed on as it is"),
                () -> assertEquals(List.of("name", "sub"), filter.defaultView(), "a duplicate is kept once"),
                () -> assertTrue(filter.isAllowed("name")),
                () -> assertFalse(filter.isAllowed("secret")),
                () -> assertFalse(filter.isAllowed("Name"), "claim names are compared exactly"),
                () -> assertThrows(UnsupportedOperationException.class, () -> disclosed.put("x", "y")),
                () -> assertThrows(UnsupportedOperationException.class, () -> allowed.add("x")),
                () -> assertEquals("SessionInfoClaimFilter[allowedClaims=3, defaultView=2]", filter.toString()));
    }
}
