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
package de.cuioss.sheriff.token.validation.pipeline.validator;

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import lombok.RequiredArgsConstructor;

import java.util.List;
import java.util.Set;

/**
 * Validator for JWT audience claims.
 * <p>
 * This class validates the audience (aud) claim according to OAuth 2.0 and OpenID Connect specifications.
 * It handles both string and string array audience claims and provides fallback to the authorized party (azp) claim.
 * <p>
 * Validation rules:
 * <ul>
 *   <li>The audience claim is missing only when it is absent from the token</li>
 *   <li>ID tokens require an audience claim</li>
 *   <li>Access tokens can have optional audience claims</li>
 *   <li>If audience is missing, the azp claim can serve as fallback (unless the fallback is disabled)</li>
 *   <li>At least one token audience must match an expected audience</li>
 *   <li>A present but empty audience array matches no expected audience and is rejected as an
 *       audience mismatch, for ID and access tokens alike; it is never eligible for the azp fallback
 *       and is not covered by {@code accessTokenAudienceOptional}</li>
 * </ul>
 * <p>
 * The azp→audience fallback conflates the authorized-party claim with the audience claim. It can be
 * disabled per-issuer via {@code IssuerConfig#azpAudienceFallbackEnabled(false)}; when disabled a token
 * that omits the audience claim is never accepted on the strength of a matching azp claim.
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @author Oliver Wolff
 */
@RequiredArgsConstructor
class AudienceValidator {

    private static final CuiLogger LOGGER = new CuiLogger(AudienceValidator.class);
    private static final String AUDIENCE_MATCHES_EXPECTED_AUDIENCE_S = "Token audience matches expected audience: %s";


    private final Set<String> expectedAudience;


    private final SecurityEventCounter securityEventCounter;

    private final boolean accessTokenAudienceOptional;

    /**
     * Whether the azp→audience fallback is enabled. When {@code false}, a missing audience claim is
     * never satisfied by a matching authorized-party (azp) claim.
     * <p>
     * Missing means the audience claim is absent from the token. A present but empty audience array
     * is an audience mismatch and is never eligible for the azp fallback, whatever this flag says.
     */
    private final boolean azpAudienceFallbackEnabled;

    /**
     * Validates the audience claim of the token.
     *
     * @param token the token to validate
     * @throws TokenValidationException if audience validation fails
     */
    public void validateAudience(TokenContent token) {
        if (expectedAudience.isEmpty()) {
            LOGGER.debug("no expected audience is provided, skip validation");
            return;
        }

        var audienceClaim = token.getClaimOption(ClaimName.AUDIENCE);

        if (audienceClaim.isEmpty()) {
            handleMissingAudience(token);
            return;
        }

        validateAudienceClaim(audienceClaim.get());
    }

    private void handleMissingAudience(TokenContent token) {
        if (azpAudienceFallbackEnabled && isAzpClaimMatchingExpectedAudience(token)) {
            return;
        }

        if (TokenType.ID_TOKEN.equals(token.getTokenType())) {
            LOGGER.warn(JWTValidationLogMessages.WARN.MISSING_CLAIM, ClaimName.AUDIENCE.getName());
            securityEventCounter.increment(SecurityEventCounter.EventType.MISSING_CLAIM);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.MISSING_CLAIM,
                    "Missing required audience claim in ID token. Expected audience: " + expectedAudience + ", Available claims: "
                            + sanitized(token.getClaims().keySet())
            );
        } else if (accessTokenAudienceOptional) {
            LOGGER.warn(JWTValidationLogMessages.WARN.ACCESS_TOKEN_AUDIENCE_OPTIONAL_SKIPPED, expectedAudience);
        } else {
            LOGGER.warn(JWTValidationLogMessages.WARN.ACCESS_TOKEN_AUDIENCE_MISSING, expectedAudience);
            securityEventCounter.increment(SecurityEventCounter.EventType.ACCESS_TOKEN_AUDIENCE_MISSING);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.ACCESS_TOKEN_AUDIENCE_MISSING,
                    "Access token is missing required audience claim. Expected audience: " + expectedAudience
                            + ". Set accessTokenAudienceOptional(true) if your IdP omits the aud claim.");
        }
    }

    private boolean isAzpClaimMatchingExpectedAudience(TokenContent token) {
        var azpClaim = token.getClaimOption(ClaimName.AUTHORIZED_PARTY);
        if (azpClaim.isPresent()) {
            String azp = azpClaim.get().getOriginalString();
            if (expectedAudience.contains(azp)) {
                LOGGER.warn(JWTValidationLogMessages.WARN.AUDIENCE_AZP_FALLBACK, azp);
                return true;
            }
        }
        return false;
    }

    private void validateAudienceClaim(ClaimValue claim) {
        if (claim.getType() == ClaimValueType.STRING_LIST) {
            validateStringListAudience(claim.getAsList());
        } else if (claim.getType() == ClaimValueType.STRING) {
            validateStringAudience(claim.getOriginalString());
        } else {
            LOGGER.warn(JWTValidationLogMessages.WARN.AUDIENCE_MISMATCH, sanitized(claim.getOriginalString()), expectedAudience);
            securityEventCounter.increment(SecurityEventCounter.EventType.AUDIENCE_MISMATCH);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.AUDIENCE_MISMATCH,
                    "Unexpected audience claim type: " + claim.getType() + ". Expected STRING or STRING_LIST. Audience value: "
                            + sanitized(claim.getOriginalString()) + ", Expected audience: " + expectedAudience
            );
        }
    }

    private void validateStringListAudience(List<String> audienceList) {
        // Use streaming operations to avoid temporary collections and improve performance
        boolean hasMatch = audienceList.stream()
                .anyMatch(audience -> {
                    if (expectedAudience.contains(audience)) {
                        LOGGER.debug(AUDIENCE_MATCHES_EXPECTED_AUDIENCE_S, audience);
                        return true;
                    }
                    return false;
                });

        if (hasMatch) {
            return;
        }

        LOGGER.warn(JWTValidationLogMessages.WARN.AUDIENCE_MISMATCH, sanitized(audienceList), expectedAudience);
        securityEventCounter.increment(SecurityEventCounter.EventType.AUDIENCE_MISMATCH);
        throw new TokenValidationException(
                SecurityEventCounter.EventType.AUDIENCE_MISMATCH,
                "Audience mismatch: token audience " + sanitized(audienceList) + " does not match any expected audience " + expectedAudience
        );
    }

    /**
     * Renders a value of the token for a log record or an exception message: escaped and bounded by
     * {@link ErrorTextSanitizer#sanitize(String)}, since the token is not verified as a whole when
     * the audience is checked (CWE-117, ADR-0022).
     *
     * @param tokenValue a claim value, a list of them or the set of claim names
     * @return the escaped text
     */
    private static String sanitized(Object tokenValue) {
        return ErrorTextSanitizer.sanitize(String.valueOf(tokenValue));
    }

    private void validateStringAudience(String singleAudience) {
        if (expectedAudience.contains(singleAudience)) {
            LOGGER.debug(AUDIENCE_MATCHES_EXPECTED_AUDIENCE_S, singleAudience);
            return;
        }

        LOGGER.warn(JWTValidationLogMessages.WARN.AUDIENCE_MISMATCH, sanitized(singleAudience), expectedAudience);
        securityEventCounter.increment(SecurityEventCounter.EventType.AUDIENCE_MISMATCH);
        throw new TokenValidationException(
                SecurityEventCounter.EventType.AUDIENCE_MISMATCH,
                "Audience mismatch: token audience '" + sanitized(singleAudience) + "' does not match any expected audience "
                        + expectedAudience + ". Please verify the client_id or audience configuration."
        );
    }
}