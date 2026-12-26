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
package de.cuioss.sheriff.token.validation;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.validation.TokenKindFixture.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The audience rules of an issuer that expects one audience of access tokens and another of ID tokens, each
 * rule for the kind it applies to, and the claims an issuer requires of an access token.
 * <p>
 * {@link TokenKindAudienceMatrixTest} states which kind passes which entry point. This class states the rules
 * beside the plain match: the list a kind falls back to, a missing {@code aud}, the {@code azp} fallback and
 * {@code audienceValidationDisabled}.
 * <p>
 * Verifies requirements:
 * <ul>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.8">VALIDATION-8.8: An Audience per Kind of Token</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.9">VALIDATION-8.9: Claims Required of an Access Token</a></li>
 * </ul>
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Audience rules per kind of token and claims required of an access token")
class TokenKindAudienceRulesTest {

    private static final String API_AUDIENCE = "https://api.token-kind.example.com";
    private static final String CLIENT_ID = "token-kind-client";
    private static final String GENERAL_AUDIENCE = "token-kind-general";
    private static final String SCOPE = "scope";

    private final List<TokenValidator> validators = new ArrayList<>();
    private final String subject = Generators.letterStrings(8, 16).next();

    @AfterEach
    void closeValidators() {
        validators.forEach(TokenValidator::close);
    }

    private static IssuerConfig.IssuerConfigBuilder issuer() {
        return IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryKeyMaterialHandler.createDefaultJwks());
    }

    private static IssuerConfig.IssuerConfigBuilder issuerWithAudiencePerKind() {
        return issuer().expectedAccessTokenAudience(API_AUDIENCE).expectedIdTokenAudience(CLIENT_ID);
    }

    private TokenValidator validator(IssuerConfig.IssuerConfigBuilder issuerConfig) {
        TokenValidator validator = TokenValidator.builder().issuerConfig(issuerConfig.build()).build();
        validators.add(validator);
        return validator;
    }

    /** The registered claims of a token of the issuer, without an audience. */
    private Map<String, Object> claims() {
        Instant now = Instant.now();
        Map<String, Object> claims = new LinkedHashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ISSUER);
        claims.put(ClaimName.SUBJECT.getName(), subject);
        claims.put(ClaimName.ISSUED_AT.getName(), now.getEpochSecond());
        claims.put(ClaimName.EXPIRATION.getName(), now.plusSeconds(300).getEpochSecond());
        return claims;
    }

    private Map<String, Object> claimsWithAudience(Object audience) {
        Map<String, Object> claims = claims();
        claims.put(ClaimName.AUDIENCE.getName(), audience);
        return claims;
    }

    private static TokenContent asAccessToken(TokenValidator validator, Map<String, Object> claims) {
        return validator.createAccessToken(AccessTokenRequest.of(signed(claims, "JWT")));
    }

    private static TokenContent asIdToken(TokenValidator validator, Map<String, Object> claims) {
        return validator.createIdToken(IdTokenRequest.of(signed(claims, "JWT")));
    }

    private static void assertRefused(EventType expected, TokenValidator validator, Executable call) {
        TokenValidationException refused = assertThrows(TokenValidationException.class, call);

        assertEquals(expected, refused.getEventType(), "The refusal should name the rule");
        assertEquals(1, validator.getSecurityEventCounter().getCount(expected), "The refusal should be counted once");
    }

    @Nested
    @DisplayName("An access token")
    class AccessTokens {

        @Test
        @DisplayName("is checked against its own list and no longer against expectedAudience")
        void shouldUseOwnListOnly() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .expectedAccessTokenAudience(API_AUDIENCE));

            assertSubject(subject, asAccessToken(validator, claimsWithAudience(API_AUDIENCE)));
            assertRefused(EventType.AUDIENCE_MISMATCH, validator,
                    () -> asAccessToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
        }

        @Test
        @DisplayName("falls back to expectedAudience when only ID tokens have a list")
        void shouldFallBackToExpectedAudience() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .expectedIdTokenAudience(CLIENT_ID));

            assertSubject(subject, asAccessToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
            assertRefused(EventType.AUDIENCE_MISMATCH, validator,
                    () -> asAccessToken(validator, claimsWithAudience(CLIENT_ID)));
        }

        @Test
        @DisplayName("passes when one of several audiences is in its list")
        void shouldAcceptOneOfSeveralAudiences() {
            TokenValidator validator = validator(issuerWithAudiencePerKind());

            TokenContent content = asAccessToken(validator, claimsWithAudience(List.of("account", API_AUDIENCE)));

            assertSubject(subject, content);
        }

        @Test
        @DisplayName("without aud is refused as ACCESS_TOKEN_AUDIENCE_MISSING")
        void shouldRefuseMissingAudience() {
            TokenValidator validator = validator(issuerWithAudiencePerKind());

            assertRefused(EventType.ACCESS_TOKEN_AUDIENCE_MISSING, validator, () -> asAccessToken(validator, claims()));
        }

        @Test
        @DisplayName("without aud passes when accessTokenAudienceOptional is set")
        void shouldAcceptMissingAudienceWhenOptional() {
            TokenValidator validator = validator(issuerWithAudiencePerKind().accessTokenAudienceOptional(true));

            assertSubject(subject, asAccessToken(validator, claims()));
        }

        @Test
        @DisplayName("without aud passes the azp fallback only when azp is in the list of access tokens")
        void shouldMatchAzpFallbackAgainstOwnList() {
            TokenValidator validator = validator(issuerWithAudiencePerKind().azpAudienceFallbackEnabled(true));
            Map<String, Object> azpOfApi = claims();
            azpOfApi.put(ClaimName.AUTHORIZED_PARTY.getName(), API_AUDIENCE);
            Map<String, Object> azpOfClient = claims();
            azpOfClient.put(ClaimName.AUTHORIZED_PARTY.getName(), CLIENT_ID);

            assertSubject(subject, asAccessToken(validator, azpOfApi));
            assertRefused(EventType.ACCESS_TOKEN_AUDIENCE_MISSING, validator,
                    () -> asAccessToken(validator, azpOfClient));
        }
    }

    @Nested
    @DisplayName("An ID token")
    class IdTokens {

        @Test
        @DisplayName("is checked against its own list and no longer against expectedAudience")
        void shouldUseOwnListOnly() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .expectedIdTokenAudience(CLIENT_ID));

            assertSubject(subject, asIdToken(validator, claimsWithAudience(CLIENT_ID)));
            assertRefused(EventType.AUDIENCE_MISMATCH, validator,
                    () -> asIdToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
        }

        @Test
        @DisplayName("falls back to expectedAudience when only access tokens have a list")
        void shouldFallBackToExpectedAudience() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .expectedAccessTokenAudience(API_AUDIENCE));

            assertSubject(subject, asIdToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
            assertRefused(EventType.AUDIENCE_MISMATCH, validator,
                    () -> asIdToken(validator, claimsWithAudience(API_AUDIENCE)));
        }

        @Test
        @DisplayName("without aud is refused as MISSING_CLAIM, whatever is set for access tokens or for azp")
        void shouldRequireAudience() {
            TokenValidator validator = validator(issuerWithAudiencePerKind()
                    .accessTokenAudienceOptional(true).azpAudienceFallbackEnabled(true));
            Map<String, Object> withoutAudience = claims();
            withoutAudience.put(ClaimName.AUTHORIZED_PARTY.getName(), CLIENT_ID);

            assertRefused(EventType.MISSING_CLAIM, validator, () -> asIdToken(validator, withoutAudience));
        }
    }

    @Nested
    @DisplayName("With audienceValidationDisabled")
    class AudienceValidationDisabled {

        @Test
        @DisplayName("a kind without a list is not checked, a kind with a list is")
        void shouldCheckOnlyKindWithList() {
            TokenValidator validator = validator(issuer().expectedAccessTokenAudience(API_AUDIENCE)
                    .audienceValidationDisabled(true));

            assertSubject(subject, asIdToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
            assertSubject(subject, asAccessToken(validator, claimsWithAudience(API_AUDIENCE)));
            assertRefused(EventType.AUDIENCE_MISMATCH, validator,
                    () -> asAccessToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
        }

        @Test
        @DisplayName("expectedAudience that is set is applied all the same")
        void shouldApplyExpectedAudienceThatIsSet() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .audienceValidationDisabled(true));

            assertSubject(subject, asAccessToken(validator, claimsWithAudience(GENERAL_AUDIENCE)));
            assertRefused(EventType.AUDIENCE_MISMATCH, validator,
                    () -> asAccessToken(validator, claimsWithAudience(API_AUDIENCE)));
        }
    }

    @Nested
    @DisplayName("A claim required of an access token")
    class RequiredClaims {

        @Test
        @DisplayName("refuses an access token without it, counts the event and logs the claim")
        void shouldRefuseAccessTokenWithoutClaim() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .accessTokenRequiredClaim(SCOPE));
            Map<String, Object> withoutScope = claimsWithAudience(GENERAL_AUDIENCE);

            TokenValidationException refused = assertThrows(TokenValidationException.class,
                    () -> asAccessToken(validator, withoutScope));

            assertEquals(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING, refused.getEventType());
            assertEquals("Access token is missing the claim(s) [scope] that the issuer configuration requires of an access token (accessTokenRequiredClaims).",
                    refused.getMessage());
            assertEquals(1, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING));
            LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                    "TokenSheriff-175: Access token is missing the claim(s) [scope] required by accessTokenRequiredClaims");
        }

        @Test
        @DisplayName("is reported as such also when it is a claim every token must carry")
        void shouldReportRequiredClaimBeforeMandatoryClaim() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .accessTokenRequiredClaim(ClaimName.SUBJECT.getName()));
            Map<String, Object> withoutSubject = claimsWithAudience(GENERAL_AUDIENCE);
            withoutSubject.remove(ClaimName.SUBJECT.getName());

            assertRefused(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING, validator,
                    () -> asAccessToken(validator, withoutSubject));
        }

        @Test
        @DisplayName("names every missing claim, in order")
        void shouldNameEveryMissingClaim() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .accessTokenRequiredClaim(SCOPE).accessTokenRequiredClaim("client_id").accessTokenRequiredClaim("tenant"));
            Map<String, Object> withTenant = claimsWithAudience(GENERAL_AUDIENCE);
            withTenant.put("tenant", Generators.letterStrings(4, 8).next());

            TokenValidationException refused = assertThrows(TokenValidationException.class,
                    () -> asAccessToken(validator, withTenant));

            assertEquals("Access token is missing the claim(s) [client_id, scope] that the issuer configuration requires of an access token (accessTokenRequiredClaims).",
                    refused.getMessage());
        }

        @Test
        @DisplayName("accepts an access token that carries it, a registered claim or one of the application")
        void shouldAcceptAccessTokenWithClaims() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .accessTokenRequiredClaim(SCOPE).accessTokenRequiredClaim("tenant"));
            Map<String, Object> withClaims = claimsWithAudience(GENERAL_AUDIENCE);
            withClaims.put(SCOPE, "openid profile");
            withClaims.put("tenant", Generators.letterStrings(4, 8).next());

            TokenContent content = asAccessToken(validator, withClaims);

            assertSubject(subject, content);
            assertEquals(0, validator.getSecurityEventCounter().getCount(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING));
        }

        @Test
        @DisplayName("does not apply to an ID token")
        void shouldNotApplyToIdToken() {
            TokenValidator validator = validator(issuer().expectedAudience(GENERAL_AUDIENCE)
                    .accessTokenRequiredClaim(SCOPE));

            TokenContent content = asIdToken(validator, claimsWithAudience(GENERAL_AUDIENCE));

            assertSubject(subject, content);
        }
    }
}
