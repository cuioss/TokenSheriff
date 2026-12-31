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

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Optional;

/**
 * A {@link ClaimMapper} implementation for mapping date-time claims.
 * According to JWT specification (RFC 7519), date-time values are represented as NumericDate,
 * which is the number of seconds from 1970-01-01T00:00:00Z UTC until the specified date/time.
 * The resulting {@link OffsetDateTime} uses the system default zone offset rather than UTC.
 * A fraction of a second is cut off. A number that does not fit a {@code long}, such as
 * {@code 1e64}, is refused as malformed with an {@link IllegalArgumentException}.
 *
 * @since 1.0
 */
public class OffsetDateTimeMapper implements ClaimMapper {

    /** The digits of {@link Long#MAX_VALUE}. */
    private static final int MAX_LONG_DIGITS = 19;

    @Override
    public ClaimValue map(MapRepresentation mapRepresentation, String claimName) {
        Optional<Object> claimValue = mapRepresentation.getValue(claimName);

        // If claim doesn't exist, return null (absent)
        if (claimValue.isEmpty()) {
            return null;
        }

        // Check if the claim value is a number
        Optional<Number> optionalNumber = mapRepresentation.getNumber(claimName);
        if (optionalNumber.isEmpty()) {
            throw new IllegalArgumentException("Claim '" + claimName + "' exists but is not a numeric value");
        }

        Number numberValue = optionalNumber.get();

        // According to JWT specification (RFC 7519), date-time values are represented as NumericDate,
        // which is the number of seconds from 1970-01-01T00:00:00Z UTC.
        // Handle numeric timestamp (seconds since epoch) - this is the standard format
        long epochSeconds = toEpochSeconds(claimName, numberValue);
        String originalValue = String.valueOf(epochSeconds);

        // Design decision: ZoneId.systemDefault() is used intentionally. All temporal comparisons
        // (e.g., exp, nbf, iat) are instant-based, so the zone offset has no functional impact.
        OffsetDateTime offsetDateTime = OffsetDateTime.ofInstant(
                Instant.ofEpochSecond(epochSeconds),
                ZoneId.systemDefault()
        );
        return ClaimValue.forDateTime(originalValue, offsetDateTime);
    }

    /**
     * Reads the whole seconds of a NumericDate. {@link Number#longValue()} alone would wrap or
     * saturate a number outside the range of a {@code long}, and so read {@code 1e64} as another
     * time, possibly one in the past.
     * <p>
     * The magnitude is judged before the number is scaled, for both signs of the exponent: scaling
     * {@code 1e99999999} or {@code 1e-99999999} would expand it to a hundred million digits. The
     * work is therefore bounded by the digits the token carries.
     *
     * @throws IllegalArgumentException if the number does not fit a {@code long}; the message does
     *                                  not carry the value
     */
    private static long toEpochSeconds(String claimName, Number numberValue) {
        if (numberValue instanceof Long || numberValue instanceof Integer) {
            return numberValue.longValue();
        }
        try {
            BigDecimal exact = new BigDecimal(numberValue.toString());
            // The count of digits before the decimal point, in long so that an extreme scale cannot
            // overflow it
            long integerDigits = (long) exact.precision() - exact.scale();
            if (exact.signum() == 0 || integerDigits <= 0) {
                // A magnitude below one: the fraction is cut off, as for every number
                return 0;
            }
            if (integerDigits > MAX_LONG_DIGITS) {
                throw new ArithmeticException("more digits than a long holds");
            }
            // At most 19 digits before the point are left to scale; one of 19 digits can still be
            // outside the range, which longValueExact() refuses
            return exact.setScale(0, RoundingMode.DOWN).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            // NumberFormatException: a double that is infinite or no number has no decimal form
            throw new IllegalArgumentException(
                    "Claim '" + claimName + "' is a number outside the range of a NumericDate", e);
        }
    }
}
