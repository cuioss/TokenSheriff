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
package de.cuioss.sheriff.token.validation.domain.context;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The three request records keep their headers in one way: a deep copy that no later change of the
 * caller's map or lists reaches, read without regard to the case of a header name (RFC 9110, section
 * 5.1), with the values of names that differ only in case merged into one list.
 */
@DisplayName("Headers of the request records")
class RequestHeaderCopyTest {

    private static final String TOKEN = "token";

    static Stream<Arguments> requests() {
        return Stream.of(
                Arguments.of("AccessTokenRequest",
                        (Function<Map<String, List<String>>, TokenValidationRequest>) headers -> AccessTokenRequest.of(TOKEN, headers)),
                Arguments.of("IdTokenRequest",
                        (Function<Map<String, List<String>>, TokenValidationRequest>) headers -> new IdTokenRequest(TOKEN, headers)),
                Arguments.of("RefreshTokenRequest",
                        (Function<Map<String, List<String>>, TokenValidationRequest>) headers -> new RefreshTokenRequest(TOKEN, headers)));
    }

    @Test
    @DisplayName("The cases of this class cover every permitted request record")
    void shouldCoverEveryPermittedRequest() {
        Set<String> permitted = Arrays.stream(TokenValidationRequest.class.getPermittedSubclasses())
                .map(Class::getSimpleName)
                .collect(Collectors.toSet());

        assertEquals(permitted,
                requests().map(arguments -> (String) arguments.get()[0]).collect(Collectors.toSet()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    @DisplayName("A later change of the caller's value list does not show in the request")
    void shouldCopyTheValueLists(String name, Function<Map<String, List<String>>, TokenValidationRequest> factory) {
        List<String> values = new ArrayList<>(List.of("Bearer first"));
        Map<String, List<String>> headers = new HashMap<>(Map.of("Authorization", values));

        TokenValidationRequest request = factory.apply(headers);
        values.set(0, "Bearer swapped");
        values.add("Bearer added");
        headers.put("DPoP", List.of("proof"));

        assertEquals(Map.of("authorization", List.of("Bearer first")), Map.copyOf(request.httpHeaders()));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    @DisplayName("Neither the map nor a value list of the request can be changed")
    void shouldGiveUnmodifiableHeaders(String name, Function<Map<String, List<String>>, TokenValidationRequest> factory) {
        TokenValidationRequest request = factory.apply(Map.of("Authorization", new ArrayList<>(List.of("Bearer a"))));
        Map<String, List<String>> headers = request.httpHeaders();
        List<String> values = headers.get("Authorization");

        List<String> other = List.of("y");

        assertThrows(UnsupportedOperationException.class, () -> headers.put("X", other));
        assertThrows(UnsupportedOperationException.class, () -> values.add("Bearer b"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    @DisplayName("A header is found whatever the case of its name")
    void shouldReadAHeaderWithoutRegardToCase(String name,
            Function<Map<String, List<String>>, TokenValidationRequest> factory) {
        TokenValidationRequest request = factory.apply(Map.of("authorization", List.of("Bearer a")));

        assertEquals(List.of("Bearer a"), request.httpHeaders().get("Authorization"));
        assertEquals(List.of("Bearer a"), request.httpHeaders().get("AUTHORIZATION"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    @DisplayName("Two spellings of one header name leave one entry with the values of both, in the order of the names")
    void shouldMergeTheValuesOfNamesThatDifferInCase(String name,
            Function<Map<String, List<String>>, TokenValidationRequest> factory) {
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("dpop", List.of("proof-lower"));
        headers.put("DPoP", List.of("proof-canonical-1", "proof-canonical-2"));
        headers.put("DPOP", List.of("proof-upper"));

        TokenValidationRequest request = factory.apply(headers);

        assertEquals(1, request.httpHeaders().size());
        // The names in their natural order: "DPOP", "DPoP", "dpop"
        assertEquals(List.of("proof-upper", "proof-canonical-1", "proof-canonical-2", "proof-lower"),
                request.httpHeaders().get("DPoP"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    @DisplayName("Requests that differ only in the case of a header name are equal and have one hash code")
    void shouldBeEqualWhateverTheCaseOfAName(String name,
            Function<Map<String, List<String>>, TokenValidationRequest> factory) {
        TokenValidationRequest canonical = factory.apply(Map.of("X-Test", List.of("v")));
        TokenValidationRequest lower = factory.apply(Map.of("x-test", List.of("v")));

        assertEquals(canonical, lower);
        assertEquals(canonical.hashCode(), lower.hashCode());

        // The map equates more than lower-casing does: the long s (U+017F) is an s to it
        TokenValidationRequest longS = factory.apply(Map.of("x-te\u017Ft", List.of("v")));

        assertEquals(lower, longS);
        assertEquals(lower.hashCode(), longS.hashCode());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("requests")
    @DisplayName("A null value list and a null value are refused")
    void shouldRefuseNullValues(String name, Function<Map<String, List<String>>, TokenValidationRequest> factory) {
        Map<String, List<String>> withNullList = new HashMap<>();
        withNullList.put("Authorization", null);
        Map<String, List<String>> withNullValue = new HashMap<>();
        List<String> values = new ArrayList<>();
        values.add(null);
        withNullValue.put("Authorization", values);

        assertThrows(NullPointerException.class, () -> factory.apply(withNullList));
        assertThrows(NullPointerException.class, () -> factory.apply(withNullValue));
    }
}
