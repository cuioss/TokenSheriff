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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import lombok.experimental.UtilityClass;

import java.util.*;

/**
 * What the three request records share in the handling of their HTTP headers.
 * <p>
 * Stateless and thread-safe.
 *
 * @since 1.0
 */
@UtilityClass
class RequestHeaders {

    private static final int MAX_PRINTED_NAMES = 16;

    /**
     * Copies the headers of a request so that nothing the caller holds reaches the copy: the map and
     * every value list are copied and cannot be changed.
     * <p>
     * The copy is read without regard to the case of a header name (RFC 9110, section 5.1), and it
     * keeps every name in lower case, so that two requests that differ only in the spelling of a name
     * are equal and have one hash code. Names
     * that differ only in case are one header: their values are merged into one list, the names taken
     * in their natural order ({@code "DPOP"} before {@code "DPoP"} before {@code "dpop"}) and the
     * values of each name in their own order, so the result does not depend on the iteration order of
     * the caller's map. No value is dropped: a request with {@code DPoP} and {@code dpop} carries two
     * proofs and is refused as such.
     *
     * @param httpHeaders the headers the caller passes
     * @return the unmodifiable copy
     * @throws NullPointerException if the map, a header name, a value list or a value is {@code null}
     */
    static Map<String, List<String>> normalise(Map<String, List<String>> httpHeaders) {
        Objects.requireNonNull(httpHeaders, "httpHeaders must not be null");
        Map<String, List<String>> merged = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        // TreeMap in natural order: the order of the names is that of the names, not of the caller's map
        for (Map.Entry<String, List<String>> header : new TreeMap<>(httpHeaders).entrySet()) {
            List<String> values = Objects.requireNonNull(header.getValue(), "header values must not be null");
            merged.computeIfAbsent(foldCase(header.getKey()), name -> new ArrayList<>())
                    .addAll(List.copyOf(values));
        }
        merged.replaceAll((name, values) -> List.copyOf(values));
        return Collections.unmodifiableMap(merged);
    }

    /**
     * Gives the lower-case form of a name as {@link String#CASE_INSENSITIVE_ORDER} reads it: each
     * code point to upper case and then to lower case. Two names the map takes for one header become
     * the same key, which {@link String#toLowerCase(Locale)} alone does not achieve for every
     * character.
     */
    private static String foldCase(String name) {
        return name.codePoints()
                .map(point -> Character.toLowerCase(Character.toUpperCase(point)))
                .collect(StringBuilder::new, StringBuilder::appendCodePoint, StringBuilder::append)
                .toString();
    }

    private static String printableNames(Map<String, List<String>> httpHeaders) {
        List<String> names = new TreeSet<>(httpHeaders.keySet()).stream()
                .limit(MAX_PRINTED_NAMES)
                .map(ErrorTextSanitizer::sanitize)
                .toList();
        int others = httpHeaders.size() - names.size();
        return others > 0 ? names + " and " + others + " more" : names.toString();
    }

    /**
     * Gives the text form of a request: the length of the token and the names of the headers. The
     * token and the header values are credentials ({@code Authorization}, {@code DPoP}) and are not
     * printed. A header name is text of the caller: it is printed sanitised, and of more than
     * {@value #MAX_PRINTED_NAMES} names only the number of the others.
     *
     * @param recordName  the simple name of the record
     * @param tokenString the token of the request
     * @param httpHeaders the headers of the request
     * @return the opening of the text form, without the closing bracket, so that a record can add
     *         members of its own
     */
    static StringBuilder textForm(String recordName, String tokenString, Map<String, List<String>> httpHeaders) {
        return new StringBuilder(recordName)
                .append("[tokenLength=").append(tokenString.length())
                .append(", headerNames=").append(printableNames(httpHeaders));
    }
}
