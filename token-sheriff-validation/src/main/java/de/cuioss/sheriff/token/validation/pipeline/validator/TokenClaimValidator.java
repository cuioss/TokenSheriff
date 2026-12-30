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
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.context.ValidationContext;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.collect.MoreCollections;
import de.cuioss.tools.logging.CuiLogger;
import lombok.Getter;

import java.util.Set;

/**
 * Validator for JWT claims as defined in RFC 7519.
 * <p>
 * This class validates the following mandatory claims:
 * <ul>
 *   <li>Subject (sub)</li>
 *   <li>Expiration Time (exp)</li>
 *   <li>Issued At (iat)</li>
 *   <li>Not Before (nbf) - if present</li>
 *   <li>Audience (aud) - against the audience expected of the kind of token, if one is provided</li>
 *   <li>Authorized Party (azp) - if expected client ID is provided</li>
 *   <li>The claims the issuer requires of an access token - if any is configured</li>
 * </ul>
 * <p>
 * The kind of a token is read from {@link TokenContent#getTokenType()}: an access token is checked
 * against {@code IssuerConfig#getEffectiveAudience(TokenType)} of an access token and an ID token
 * against that of an ID token, so an issuer that separates the two refuses a token of one kind where
 * the other is expected.
 * <p>
 * The validator logs appropriate warning messages for validation failures.
 * <p>
 * The azp claim validation is an important security measure to prevent client confusion attacks
 * where tokens issued for one client are used with a different client.
 * <p>
 * For more details on the security aspects, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/security-reference.adoc">Security Specification</a>
 * <p>
 * Note: Issuer (iss) validation is handled by {@link TokenHeaderValidator}.
 * <p>
 * This class uses composition to delegate specific validation responsibilities to specialized validators:
 * <ul>
 *   <li>{@link AudienceValidator} - for audience claim validation, one instance per kind of token</li>
 *   <li>{@link AccessTokenRequiredClaimsValidator} - for the claims required of an access token</li>
 *   <li>{@link ExpirationValidator} - for expiration and not-before validation</li>
 *   <li>{@link MandatoryClaimsValidator} - for mandatory claims validation</li>
 *   <li>{@link AuthorizedPartyValidator} - for authorized party validation</li>
 * </ul>
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @author Oliver Wolff
 */
public class TokenClaimValidator {

    private static final CuiLogger LOGGER = new CuiLogger(TokenClaimValidator.class);

    /** The audience expected of every kind of token that has no list of its own. */
    @Getter
    private final Set<String> expectedAudience;

    @Getter
    private final Set<String> expectedClientId;

    private final AudienceValidator accessTokenAudienceValidator;
    private final AudienceValidator idTokenAudienceValidator;
    private final AccessTokenRequiredClaimsValidator accessTokenRequiredClaimsValidator;
    private final ExpirationValidator expirationValidator;
    private final MandatoryClaimsValidator mandatoryClaimsValidator;
    private final AuthorizedPartyValidator authorizedPartyValidator;

    /**
     * Constructs a TokenClaimValidator with the specified IssuerConfig.
     *
     * @param issuerConfig the issuer configuration containing expected audience and client ID
     * @param securityEventCounter the counter for security events
     */
    public TokenClaimValidator(IssuerConfig issuerConfig, SecurityEventCounter securityEventCounter) {
        this.expectedAudience = issuerConfig.getExpectedAudience();
        this.expectedClientId = issuerConfig.getExpectedClientId();

        Set<String> accessTokenAudience = issuerConfig.getEffectiveAudience(TokenType.ACCESS_TOKEN);
        Set<String> idTokenAudience = issuerConfig.getEffectiveAudience(TokenType.ID_TOKEN);
        this.accessTokenAudienceValidator = new AudienceValidator(accessTokenAudience, securityEventCounter,
                issuerConfig.isAccessTokenAudienceOptional(), issuerConfig.isAzpAudienceFallbackEnabled());
        // An ID token must carry aud: neither relaxation of the access-token rule applies to it
        this.idTokenAudienceValidator = new AudienceValidator(idTokenAudience, securityEventCounter, false, false);
        this.accessTokenRequiredClaimsValidator = new AccessTokenRequiredClaimsValidator(
                issuerConfig.getAccessTokenRequiredClaims(), securityEventCounter);
        this.expirationValidator = new ExpirationValidator(securityEventCounter);
        this.mandatoryClaimsValidator = new MandatoryClaimsValidator(issuerConfig, securityEventCounter);
        this.authorizedPartyValidator = new AuthorizedPartyValidator(expectedClientId, securityEventCounter,
                issuerConfig.isClientIdFallbackEnabled());

        if ((accessTokenAudience.isEmpty() || idTokenAudience.isEmpty()) && !issuerConfig.isAudienceValidationDisabled()) {
            LOGGER.warn(JWTValidationLogMessages.WARN.MISSING_RECOMMENDED_ELEMENT, "expectedAudience");
            securityEventCounter.increment(SecurityEventCounter.EventType.MISSING_RECOMMENDED_ELEMENT);
        }

        if (MoreCollections.isEmpty(expectedClientId)) {
            LOGGER.debug("No expectedClientId configured — azp claim validation disabled (optional per OIDC spec)");
        }

        if (issuerConfig.getExpectedTokenType() == null) {
            LOGGER.debug("No expectedTokenType configured — no particular typ header is demanded of an access token (optional, set expected-token-type for RFC 9068 IdPs); a typ that names another kind of token is refused all the same");
        }
    }


    /**
     * Validates a token against expected values for issuer, audience, and client ID using the provided validation context.
     * <p>
     * This method eliminates synchronous OffsetDateTime.now() calls by using the cached
     * current time from the ValidationContext, significantly improving performance under
     * concurrent load.
     *
     * @param token the token to validate
     * @param context the validation context containing cached current time
     * @return The validated token content
     * @throws TokenValidationException if validation fails
     */
    public TokenContent validate(TokenContent token, ValidationContext context) {
        // The type only: the claims are token content and are logged at no level (ADR-0022)
        LOGGER.trace("Validating a token of type %s", token.getTokenType());
        // Before the mandatory claims, so that a claim the issuer requires of an access token is reported as
        // such, also when it is one of the claims every token must carry
        accessTokenRequiredClaimsValidator.validateRequiredClaims(token);
        mandatoryClaimsValidator.validateMandatoryClaims(token);
        expirationValidator.validateMandatoryClaimsNonBlank(token);
        audienceValidatorFor(token).validateAudience(token);
        authorizedPartyValidator.validateAuthorizedParty(token);
        expirationValidator.validateNotBefore(token, context);
        expirationValidator.validateNotExpired(token, context);
        expirationValidator.validateIssuedAtNotInFuture(token, context);
        expirationValidator.validateTokenAge(token, context);
        LOGGER.debug("Token is valid");
        return token;
    }

    private AudienceValidator audienceValidatorFor(TokenContent token) {
        return TokenType.ID_TOKEN == token.getTokenType() ? idTokenAudienceValidator : accessTokenAudienceValidator;
    }

}
