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

import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.tools.string.Splitter;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;

/**
 * A {@link ClaimMapper} implementation for mapping scope claims.
 * This class is responsible for converting a scope claim from a JSON object
 * into a {@link ClaimValue} containing a list of strings.
 * It handles both space-separated string scopes and JSON arrays of scopes. Of an array, a
 * {@code null} entry is dropped and an entry that holds spaces is split like the string form, so
 * {@code ["read write", null]} gives the scopes {@code read} and {@code write}.
 * <em>Note:</em> Although technically the result is a list, it is treated as a SortedSet
 *
 * @since 1.0
 */
public class ScopeMapper implements ClaimMapper {
    @Override
    public ClaimValue map(MapRepresentation mapRepresentation, String claimName) {
        Optional<Object> optionalValue = mapRepresentation.getValue(claimName);
        if (optionalValue.isEmpty()) {
            return null;
        }
        Object value = optionalValue.get();

        String originalValue;
        List<String> scopes;

        // According to OAuth 2.0 specification (RFC 6749), the scope parameter is a space-delimited string.
        // However, some implementations use arrays for scopes, so we handle both formats.
        switch (value) {
            case String stringValue -> {
                // Handle space-separated string of scopes (standard format per RFC 6749)
                originalValue = stringValue;
                scopes = Splitter.on(' ').trimResults().omitEmptyStrings().splitToList(originalValue);
            }
            case List<?> listValue -> {
                // Handle List of scopes (non-standard but common)
                // Convert to space-delimited format per OAuth 2.0 RFC 6749
                // A null entry names no scope and is dropped; an entry with spaces holds several
                scopes = listValue.stream()
                        .filter(Objects::nonNull)
                        .map(ScopeMapper::scopeText)
                        .flatMap(entry -> Splitter.on(' ').trimResults().omitEmptyStrings().splitToList(entry).stream())
                        .toList();
                originalValue = String.join(" ", scopes);
            }
            default -> // Reject other types as non-compliant with OAuth 2.0 specification
                throw new IllegalArgumentException("Unsupported value type for scope: " +
                        value.getClass().getSimpleName() + ". According to OAuth 2.0 specification, scope should be a space-delimited string.");
        }

        return ClaimValue.forList(originalValue, new TreeSet<>(scopes).stream().toList());
    }

    /**
     * An entry of a scope array is a string; a number or a boolean is taken as its text. The text
     * of an object or of an array would be split at its spaces into scopes nobody wrote, so such
     * an entry is refused.
     */
    private static String scopeText(Object entry) {
        if (entry instanceof Map<?, ?> || entry instanceof Collection<?>) {
            throw new IllegalArgumentException("Unsupported value type for an entry of scope: "
                    + (entry instanceof Map<?, ?> ? "object" : "array"));
        }
        return entry.toString();
    }
}
