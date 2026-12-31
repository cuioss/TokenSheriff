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
package de.cuioss.sheriff.token.validation.pipeline;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.JsonCollectionMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultGroupsMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultRolesMapper;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.samples.CustomRoleMapper;
import de.cuioss.sheriff.token.validation.samples.DocumentedSamples;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.validation.pipeline.IdentifierClaimNullEquivalenceTest.signedToken;
import static de.cuioss.sheriff.token.validation.pipeline.IdentifierClaimNullEquivalenceTest.validClaims;
import static org.junit.jupiter.api.Assertions.*;

/**
 * What a claim value must be to be taken, at the entry point of the validator: the audience a
 * string or an array of strings (RFC 7519, section 4.1.3), a NumericDate a number that fits
 * (section 2), a scope array without its {@code null} entries, and the roles of a Keycloak token
 * read from {@code realm_access} although the token has no {@code roles} claim.
 */
@EnableTestLogger
@DisplayName("Claim values are taken strictly, and a mapper may read another claim")
class ClaimMappingStrictnessTest {

    private static final String NUMERIC_AUDIENCE = "12345";
    private static final String REPLACED = "TokenSheriff-181";

    private static IssuerConfig.IssuerConfigBuilder issuer(String audience) {
        return IssuerConfig.builder()
                .issuerIdentifier(TestTokenHolder.TEST_ISSUER)
                .expectedAudience(audience)
                .expectedClientId(TestTokenHolder.TEST_CLIENT_ID)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks());
    }

    private static AccessTokenContent validate(IssuerConfig config, Map<String, String> claims) {
        try (TokenValidator validator = TokenValidator.builder().issuerConfig(config).build()) {
            return validator.createAccessToken(AccessTokenRequest.of(signedToken(claims)));
        }
    }

    private static Map<String, String> claimsWith(String name, String json) {
        Map<String, String> claims = validClaims();
        claims.put(name, json);
        return claims;
    }

    @ParameterizedTest(name = "aud {0}")
    @ValueSource(strings = {"12345", "[12345]", "[\"12345\", 7]", "[\"12345\", null]", "true", "{\"12345\":1}"})
    @DisplayName("An audience that is no string and no array of strings is refused (RFC 7519, 4.1.3)")
    void shouldRefuseAnAudienceThatIsNoString(String audienceJson) {
        IssuerConfig config = issuer(NUMERIC_AUDIENCE).build();
        Map<String, String> claims = claimsWith("aud", audienceJson);

        TokenValidationException refusal = assertThrows(TokenValidationException.class, () -> validate(config, claims));

        assertEquals(EventType.MISSING_CLAIM, refusal.getEventType());
        assertTrue(refusal.getMessage().startsWith("Malformed claim 'aud'"), refusal.getMessage());
    }

    @ParameterizedTest(name = "aud {0}")
    @ValueSource(strings = {"\"12345\"", "[\"12345\"]", "[\"other\", \"12345\"]"})
    @DisplayName("An audience given as a string or as an array of strings is compared")
    void shouldTakeAnAudienceOfStrings(String audienceJson) {
        AccessTokenContent token = validate(issuer(NUMERIC_AUDIENCE).build(), claimsWith("aud", audienceJson));

        assertTrue(token.getAudience().contains(NUMERIC_AUDIENCE), token.getAudience().toString());
    }

    @Test
    @DisplayName("A null entry of a scope array is dropped, and an entry with spaces is split")
    void shouldReadAScopeArray() {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE).build();

        assertEquals(List.of("read"), validate(config, claimsWith("scope", "[\"read\", null]")).getScopes());
        assertEquals(List.of("admin", "read", "write"),
                validate(config, claimsWith("scope", "[\"read write\", \"admin\", \" \"]")).getScopes());
    }

    @ParameterizedTest(name = "nbf {0}")
    @ValueSource(strings = {"1e64", "-1e64", "1e400", "1e19", "-1e19", "1e99999999", "-123456e99999999"})
    @DisplayName("A NumericDate that does not fit is refused as malformed, not read as another time, and promptly")
    void shouldRefuseANumericDateThatDoesNotFit(String notBeforeJson) {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE).build();
        Map<String, String> claims = claimsWith("nbf", notBeforeJson);

        // Promptly: scaling 1e99999999 would take the time of a hundred million digits
        TokenValidationException refusal = assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertThrows(TokenValidationException.class, () -> validate(config, claims)));

        assertEquals(EventType.MISSING_CLAIM, refusal.getEventType());
        assertTrue(refusal.getMessage().startsWith("Malformed claim 'nbf'"), refusal.getMessage());
    }

    @ParameterizedTest(name = "nbf {0}")
    @ValueSource(strings = {"1e-99999999", "-1e-2147483647", "0.999", "0e99999999"})
    @DisplayName("A NumericDate below one second is the epoch, and read promptly")
    void shouldReadAMagnitudeBelowOneAsTheEpoch(String notBeforeJson) {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE).build();

        AccessTokenContent token = assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> validate(config, claimsWith("nbf", notBeforeJson)));

        assertEquals(0, token.getNotBeforeDateTime().orElseThrow().toEpochSecond());
    }

    @Test
    @DisplayName("A NumericDate with a fraction is read as its whole seconds")
    void shouldReadANumericDateWithAFraction() {
        long before = Instant.now().getEpochSecond() - 30;

        AccessTokenContent token = validate(issuer(TestTokenHolder.TEST_AUDIENCE).build(),
                claimsWith("nbf", before + ".75"));

        assertEquals(before, token.getNotBeforeDateTime().orElseThrow().toEpochSecond());
    }

    @Test
    @DisplayName("The Keycloak roles mapper reads realm_access of a token without a roles claim")
    void shouldReadTheRealmRolesWithoutARolesClaim() {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE)
                .claimMapper("roles", new KeycloakDefaultRolesMapper()).build();

        AccessTokenContent token = validate(config,
                claimsWith("realm_access", "{\"roles\":[\"admin\",\"user\"]}"));

        assertEquals(List.of("admin", "user"), token.getRoles());
        assertTrue(token.providesRoles(List.of("admin")));
    }

    @Test
    @DisplayName("Without realm_access the token has no roles, and a mapper is not asked for a claim that is absent")
    void shouldNotAskAMapperForAnAbsentClaim() {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE)
                .claimMapper("roles", new KeycloakDefaultRolesMapper())
                .claimMapper("tenant", (claims, name) -> {
                    throw new IllegalStateException("asked for an absent claim");
                }).build();

        AccessTokenContent token = validate(config, validClaims());

        assertTrue(token.getRoles().isEmpty());
        assertFalse(token.getClaims().containsKey("tenant"));
    }

    @Test
    @DisplayName("The documented mappers read what their samples say")
    void shouldRunTheDocumentedMappers() {
        DocumentedSamples samples = new DocumentedSamples();
        String jwks = InMemoryJWKSFactory.createDefaultJwks();
        IssuerConfig ofClass = issuer(TestTokenHolder.TEST_AUDIENCE)
                .claimMapper("roles", new CustomRoleMapper()).build();
        IssuerConfig ofLambda = IssuerConfig.builder()
                .issuerIdentifier(TestTokenHolder.TEST_ISSUER)
                .expectedAudience(TestTokenHolder.TEST_AUDIENCE)
                .jwksContent(jwks)
                .claimMapper("roles", samples.lambdaMapper(jwks).getClaimMappers().get("roles")).build();

        assertEquals(List.of("admin", "user"), validate(ofClass,
                claimsWith("resource_access", "{\"my-api\":{\"roles\":[\"admin\",\"user\"]}}")).getRoles());
        assertTrue(validate(ofClass, validClaims()).getRoles().isEmpty());
        assertEquals(List.of("admin", "user"), validate(ofLambda,
                claimsWith("roles", "{\"assigned\":[\"admin\",\"user\"]}")).getRoles());
        assertTrue(validate(ofLambda, claimsWith("roles", "\"admin\"")).getRoles().isEmpty());
    }

    @Test
    @DisplayName("A custom mapper for a claim the checks read is announced once, with claim and issuer")
    void shouldAnnounceAReplacedStandardMapper() {
        issuer(TestTokenHolder.TEST_AUDIENCE)
                .claimMapper("aud", new JsonCollectionMapper())
                .claimMapper("exp\nFORGED", new JsonCollectionMapper())
                .claimMapper("roles", new KeycloakDefaultRolesMapper())
                .claimMapper("tenant", new JsonCollectionMapper())
                .build();

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, REPLACED
                + ": IssuerConfig for issuer '" + TestTokenHolder.TEST_ISSUER + "' replaces the standard mapper of the claim 'aud'");
        assertEquals(1, TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN, REPLACED).size(),
                "roles and groups are the claims an application maps itself, and tenant has no standard mapper");
    }

    @ParameterizedTest(name = "scope {0}")
    @ValueSource(strings = {"[\"read\", {\"a\":\"x admin y\"}]", "[[\"admin\"]]", "[\"read\", [\"x admin\"]]"})
    @DisplayName("An object or an array as an entry of a scope array is refused, not turned into text and split")
    void shouldRefuseAScopeEntryThatIsAnObjectOrAnArray(String scopeJson) {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE).build();
        Map<String, String> claims = claimsWith("scope", scopeJson);

        TokenValidationException refusal = assertThrows(TokenValidationException.class, () -> validate(config, claims));

        assertEquals(EventType.MISSING_CLAIM, refusal.getEventType());
    }

    @Test
    @DisplayName("The Keycloak groups mapper reads groups for whatever claim it is registered")
    void shouldReadGroupsForAnotherClaimName() {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE)
                .claimMapper("memberships", new KeycloakDefaultGroupsMapper())
                .build();

        AccessTokenContent token = validate(config, claimsWith("groups", "[\"/staff\"]"));

        assertEquals(List.of("/staff"), token.getClaims().get("memberships").getAsList());
    }

    @Test
    @DisplayName("A custom mapper for a claim that checks of the client read, as the nonce, is announced too")
    void shouldAnnounceAReplacedMapperOfAClaimOutsideClaimName() {
        issuer(TestTokenHolder.TEST_AUDIENCE).claimMapper("nonce", new JsonCollectionMapper()).build();

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, REPLACED
                + ": IssuerConfig for issuer '" + TestTokenHolder.TEST_ISSUER + "' replaces the standard mapper of the claim 'nonce'");
    }

    @Test
    @DisplayName("The subject is never filled from another claim: its strict type check reads the claim sub itself")
    void shouldNotFillTheSubjectFromAnotherClaim() {
        IssuerConfig config = issuer(TestTokenHolder.TEST_AUDIENCE)
                .claimMapper("sub", new ClaimMapper() {
                    @Override
                    public ClaimValue map(
                            MapRepresentation claims, String claimName) {
                        return ClaimValue
                                .forPlainString(String.valueOf(claims.getValue("user_id").orElse(null)));
                    }

                    @Override
                    public String sourceClaim(String claimName) {
                        return "user_id";
                    }
                }).build();
        Map<String, String> claims = claimsWith("user_id", "12345");
        claims.remove("sub");

        TokenValidationException refusal = assertThrows(TokenValidationException.class, () -> validate(config, claims));

        assertEquals(EventType.MISSING_CLAIM, refusal.getEventType());
    }

    @Test
    @DisplayName("A disabled issuer announces nothing")
    void shouldAnnounceNothingForADisabledIssuer() {
        issuer(TestTokenHolder.TEST_AUDIENCE).enabled(false).claimMapper("aud", new JsonCollectionMapper()).build();

        assertTrue(TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN, REPLACED).isEmpty());
    }
}
