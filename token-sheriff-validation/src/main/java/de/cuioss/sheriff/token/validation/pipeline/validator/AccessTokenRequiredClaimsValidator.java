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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import lombok.RequiredArgsConstructor;

import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;

/**
 * Refuses an access token that lacks a claim the issuer requires of its access tokens
 * ({@code IssuerConfig#getAccessTokenRequiredClaims()}).
 * <p>
 * The rule applies to access tokens only: a claim the issuer puts into access tokens and not into ID
 * tokens, such as {@code scope}, then refuses an ID token that is presented as an access token. Only
 * the presence of the claim is checked, among the claims of the token as its claim mappers read them:
 * a payload member a mapper reads no value from is absent. A token of another kind passes unchecked,
 * and so does every token when no claim is required, so the rule does not keep an access token from
 * passing as an ID token.
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually Exclusive Validation Rules for Different Kinds of JWTs</a>
 */
@RequiredArgsConstructor
class AccessTokenRequiredClaimsValidator {

    private static final CuiLogger LOGGER = new CuiLogger(AccessTokenRequiredClaimsValidator.class);

    private final Set<String> requiredClaims;

    private final SecurityEventCounter securityEventCounter;

    /**
     * Validates that an access token carries every required claim.
     *
     * @param token the token to validate
     * @throws TokenValidationException if the token is an access token and lacks a required claim
     */
    void validateRequiredClaims(TokenContent token) {
        if (requiredClaims.isEmpty() || TokenType.ACCESS_TOKEN != token.getTokenType()) {
            return;
        }

        SortedSet<String> missingClaims = new TreeSet<>(requiredClaims);
        missingClaims.removeAll(token.getClaims().keySet());
        if (missingClaims.isEmpty()) {
            return;
        }

        LOGGER.warn(JWTValidationLogMessages.WARN.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING, missingClaims);
        securityEventCounter.increment(SecurityEventCounter.EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING);
        throw new TokenValidationException(
                SecurityEventCounter.EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING,
                "Access token is missing the claim(s) " + missingClaims
                        + " that the issuer configuration requires of an access token (accessTokenRequiredClaims).");
    }
}
