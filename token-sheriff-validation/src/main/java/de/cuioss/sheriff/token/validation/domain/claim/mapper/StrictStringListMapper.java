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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Optional;

/**
 * A {@link ClaimMapper} that accepts a claim only when its JSON value is a string or an array of
 * strings, as RFC 7519, section 4.1.3, defines the {@code aud} claim.
 * <p>
 * Unlike {@link JsonCollectionMapper}, which turns any JSON value into text, this mapper refuses a
 * number, a boolean, an object and an array that holds anything but strings. It is the mapper of
 * {@code aud}, whose values are compared with the configured audiences: the number {@code 12345}
 * must not pass for the audience {@code "12345"}.
 * <ul>
 *   <li>JSON string: a list of that one value</li>
 *   <li>JSON array of strings: the values in their order; an empty array gives an empty list</li>
 *   <li>Claim absent: {@code null}</li>
 *   <li>Anything else, an array with a {@code null} element included:
 *       {@link TokenValidationException} with
 *       {@link SecurityEventCounter.EventType#MISSING_CLAIM}</li>
 * </ul>
 * The mapper holds no state and is safe for use by several threads.
 *
 * @since 1.0
 */
public class StrictStringListMapper implements ClaimMapper {

    @Override
    @Nullable
    public ClaimValue map(MapRepresentation mapRepresentation, String claimName) {
        Optional<Object> optionalValue = mapRepresentation.getValue(claimName);
        if (optionalValue.isEmpty()) {
            return null;
        }
        Object value = optionalValue.get();
        if (value instanceof String single) {
            return ClaimValue.forList(single, List.of(single));
        }
        if (value instanceof List<?> elements && elements.stream().allMatch(String.class::isInstance)) {
            List<String> values = elements.stream().map(String.class::cast).toList();
            return ClaimValue.forList(values.toString(), values);
        }
        // The type is named, never the value: the payload is token content (ADR-0022)
        throw new TokenValidationException(
                SecurityEventCounter.EventType.MISSING_CLAIM,
                "Malformed claim '" + claimName + "': expected a JSON string or an array of strings but got "
                        + (value instanceof List<?> ? "an array with another element" : value.getClass().getSimpleName())
        );
    }
}
