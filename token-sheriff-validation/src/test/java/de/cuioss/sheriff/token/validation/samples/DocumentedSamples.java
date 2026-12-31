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
package de.cuioss.sheriff.token.validation.samples;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.cache.AccessTokenCacheConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.JsonCollectionMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultRolesMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.StringSplitterMapper;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.pipeline.validator.TokenValidationRule;

import java.time.OffsetDateTime;
import java.util.*;

/**
 * The Java samples of the user documents of this module, as code that is compiled. A region
 * between {@code tag::name[]} and {@code end::name[]} is the text of the listing that a document
 * marks with {@code // Compiled sample: name}; {@code DocumentedSampleTest} compares the two, and
 * {@code DocumentedSamplesTest} runs the samples that need no network.
 * <p>
 * What a sample does with its result stands outside the region, in the methods at the end.
 */
public class DocumentedSamples {

    private final List<Object> used = new ArrayList<>();

    /** {@code README.adoc} and {@code doc/usage-guide.adoc}: the basic sample. */
    public void basic(String jwksJson, String jwtString) {
        // tag::basic[]
        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://example.com")
                        .expectedAudience("my-api")
                        .jwksContent(jwksJson)
                        .build())
                .build();

        // Validate and create the token (throws TokenValidationException if it is refused)
        try {
            AccessTokenContent token = tokenValidator.createAccessToken(AccessTokenRequest.of(jwtString));
            Optional<String> subject = token.getSubject();
            List<String> roles = token.getRoles();
            grantAccess(subject, roles);
        } catch (TokenValidationException e) {
            // e.getEventType() names the reason
            denyAccess(e);
        }
        // end::basic[]
        tokenValidator.close();
    }

    /** {@code doc/usage-guide.adoc}: the access token cache. */
    public void cache(IssuerConfig issuerConfig, String jwtString) {
        // tag::cache[]
        AccessTokenCacheConfig cacheConfig = AccessTokenCacheConfig.builder()
                .maxSize(1000)
                .evictionIntervalSeconds(300L)
                .build();

        TokenValidator tokenValidator = TokenValidator.builder()
                .cacheConfig(cacheConfig)
                .issuerConfig(issuerConfig)
                .build();

        // Subsequent validations of the same token are served from cache
        AccessTokenContent token1 = tokenValidator.createAccessToken(AccessTokenRequest.of(jwtString));
        AccessTokenContent token2 = tokenValidator.createAccessToken(AccessTokenRequest.of(jwtString)); // From cache
        // end::cache[]
        use(token1, token2);
        tokenValidator.close();
    }

    /** {@code doc/usage-guide.adoc} and {@code doc/configuration/multi-issuer-setup.adoc}: two issuers. */
    public TokenValidator multiIssuer() {
        // tag::multi-issuer[]
        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://keycloak.example.com/auth/realms/main")
                        .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                                .jwksUrl("https://keycloak.example.com/auth/realms/main/protocol/openid-connect/certs")
                                .issuerIdentifier("https://keycloak.example.com/auth/realms/main")
                                .build())
                        .expectedAudience("my-app")
                        .build())
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://auth0.example.com/")
                        .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                                .jwksUrl("https://auth0.example.com/.well-known/jwks.json")
                                .issuerIdentifier("https://auth0.example.com/")
                                .build())
                        .expectedAudience("my-app-auth0")
                        .build())
                .build();
        // end::multi-issuer[]
        use(tokenValidator);
        return tokenValidator;
    }

    /** {@code doc/usage-guide.adoc}: discovery. */
    public IssuerConfig discovery() {
        // tag::discovery[]
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://accounts.google.com") // compared with the issuer advertised by discovery
                .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                        .wellKnownUrl("https://accounts.google.com/.well-known/openid-configuration")
                        .build())
                .expectedAudience("your-google-client-id")
                .build();
        // end::discovery[]
        use(issuerConfig);
        return issuerConfig;
    }

    /** {@code doc/usage-guide.adoc}: parser limits. */
    public TokenValidator parserLimits(IssuerConfig issuerConfig) {
        // tag::parser-limits[]
        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(issuerConfig)
                .parserConfig(ParserConfig.builder()
                        .maxTokenSize(16384)
                        .maxPayloadSize(8192)
                        .build())
                .build();
        // end::parser-limits[]
        use(tokenValidator);
        return tokenValidator;
    }

    /** {@code doc/usage-guide.adoc}: custom mappers and the types of roles and groups. */
    public void customMappers(String jwksJsonString, String jwtString, ClaimMapper customRolesMapper,
            ClaimMapper customGroupsMapper) {
        // tag::custom-mappers[]
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://example.com")
                .expectedAudience("my-api")
                .jwksContent(jwksJsonString)
                .claimMapper("roles", customRolesMapper)   // Custom mapper for roles
                .claimMapper("groups", customGroupsMapper) // Custom mapper for groups
                .build();

        TokenValidator validator = TokenValidator.builder()
                .issuerConfig(issuerConfig)
                .build();

        AccessTokenContent token = validator.createAccessToken(AccessTokenRequest.of(jwtString));
        List<String> roles = token.getRoles();  // From custom roles mapper
        Set<String> groups = token.getGroups(); // From custom groups mapper
        // end::custom-mappers[]
        use(roles, groups);
        validator.close();
    }

    /** {@code doc/developing.adoc}: a mapper for one claim. */
    public IssuerConfig claimMapper(String jwksContent) {
        // tag::claim-mapper[]
        ClaimMapper roleMapper = new JsonCollectionMapper();
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://issuer.com")
                .expectedAudience("my-api")
                .jwksContent(jwksContent)
                .claimMapper("role", roleMapper)
                .build();
        // end::claim-mapper[]
        use(issuerConfig);
        return issuerConfig;
    }

    /** {@code doc/developing.adoc}: a custom validation rule. */
    public TokenValidator validationRule(IssuerConfig issuerConfig) {
        // tag::validation-rule[]
        TokenValidationRule tenantRule = (token, context) -> {
            if (token.getClaims().get("tenant_id") == null) {
                throw new TokenValidationException(
                        SecurityEventCounter.EventType.CUSTOM_RULE_REJECTED,
                        "Missing required tenant_id claim"
                );
            }
        };

        TokenValidator validator = TokenValidator.builder()
                .issuerConfig(issuerConfig)
                .tokenValidationRule(tenantRule)
                .build();
        // end::validation-rule[]
        use(validator);
        return validator;
    }

    /** {@code doc/configuration/multi-issuer-setup.adoc}: key sets of different kinds. */
    public TokenValidator mixedKeySources(String internalJwksJsonString, String partnerJwksJsonString) {
        // tag::mixed-key-sources[]
        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://internal.example.com")
                        .expectedAudience("internal-api")
                        .jwksContent(internalJwksJsonString)
                        .build())
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://external.example.com")
                        .expectedAudience("external-api")
                        .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                                .jwksUrl("https://external.example.com/.well-known/jwks.json")
                                .issuerIdentifier("https://external.example.com")
                                .build())
                        .build())
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://partner.example.com")
                        .expectedAudience("partner-api")
                        .jwksContent(partnerJwksJsonString)
                        .build())
                .build();
        // end::mixed-key-sources[]
        use(tokenValidator);
        return tokenValidator;
    }

    /** {@code doc/configuration/multi-issuer-setup.adoc}: mappers per issuer. */
    public TokenValidator mappersPerIssuer() {
        // tag::mappers-per-issuer[]
        // Keycloak puts the realm roles into "realm_access": {"roles": [...]}; this mapper reads them
        // also from a token that has no "roles" claim
        ClaimMapper keycloakRolesMapper = new KeycloakDefaultRolesMapper();

        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://keycloak.example.com/auth/realms/main")
                        .expectedAudience("my-app")
                        .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                                .wellKnownUrl("https://keycloak.example.com/auth/realms/main/.well-known/openid-configuration")
                                .build())
                        .claimMapper("roles", keycloakRolesMapper)
                        .build())
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://auth0.example.com/")
                        .expectedAudience("my-app-auth0")
                        .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                                .wellKnownUrl("https://auth0.example.com/.well-known/openid-configuration")
                                .build())
                        .build())
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier("https://login.microsoftonline.com/tenant-id/v2.0")
                        .expectedAudience("api://my-app")
                        .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
                                .wellKnownUrl("https://login.microsoftonline.com/tenant-id/v2.0/.well-known/openid-configuration")
                                .build())
                        .claimMapper("wids", new JsonCollectionMapper()) // "wids" is a JSON array of strings
                        .build())
                .build();
        // end::mappers-per-issuer[]
        use(tokenValidator);
        return tokenValidator;
    }

    /** {@code doc/configuration/roles-groups-mapping.adoc}: reading roles and groups. */
    public void rolesAndGroups(AccessTokenContent accessToken, Collection<String> requiredRoles) {
        // tag::roles-and-groups[]
        List<String> roles = accessToken.getRoles();
        Set<String> groups = accessToken.getGroups();
        boolean hasRoles = accessToken.providesRoles(List.of("admin", "user"));
        boolean hasGroups = accessToken.providesGroups(List.of("group1", "group2"));
        Set<String> missingRoles = accessToken.determineMissingRoles(requiredRoles);
        // end::roles-and-groups[]
        use(roles, groups, hasRoles, hasGroups, missingRoles);
    }

    /** {@code doc/api-reference.adoc}: the accessors of an access token and their types. */
    public void tokenAccessors(AccessTokenContent token) {
        // tag::token-accessors[]
        String issuer = token.getIssuer();
        Optional<String> subject = token.getSubject();
        Set<String> audience = token.getAudience();
        OffsetDateTime expiresAt = token.getExpirationDateTime();
        OffsetDateTime issuedAt = token.getIssuedAtDateTime();
        Optional<OffsetDateTime> notBefore = token.getNotBeforeDateTime();

        List<String> scopes = token.getScopes();
        List<String> roles = token.getRoles();
        Set<String> groups = token.getGroups();
        Optional<String> email = token.getEmail();
        Optional<String> preferredUsername = token.getPreferredUsername();

        boolean mayRead = token.providesScopes(List.of("read"));
        Set<String> missingScopes = token.determineMissingScopes(List.of("read", "write"));
        Set<String> missingGroups = token.determineMissingGroups(List.of("group1"));
        // end::token-accessors[]
        use(issuer, subject, audience, expiresAt, issuedAt, notBefore, scopes, roles, groups, email,
                preferredUsername, mayRead, missingScopes, missingGroups);
    }

    /** {@code doc/configuration/roles-groups-mapping.adoc}: roles and groups in one string. */
    public IssuerConfig splitterMappers(String jwksContent) {
        // tag::splitter-mappers[]
        StringSplitterMapper commaMapper = new StringSplitterMapper(',');
        StringSplitterMapper colonMapper = new StringSplitterMapper(':');

        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://issuer.com")
                .expectedAudience("my-api")
                .jwksContent(jwksContent)
                .claimMapper("roles", commaMapper)
                .claimMapper("groups", colonMapper)
                .build();
        // end::splitter-mappers[]
        use(issuerConfig);
        return issuerConfig;
    }

    /** {@code doc/configuration/roles-groups-mapping.adoc}: a mapper as a lambda, for a claim the token carries. */
    public IssuerConfig lambdaMapper(String jwksJsonString) {
        // tag::lambda-mapper[]
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://example.com")
                .expectedAudience("my-api")
                .jwksContent(jwksJsonString)
                // The token carries its roles as the array "assigned" of the object "roles"
                .claimMapper("roles", (mapRepresentation, claimName) -> mapRepresentation.getNestedMap(claimName)
                        .flatMap(nested -> nested.getStringList("assigned"))
                        .map(roles -> ClaimValue.forList(roles.toString(), roles))
                        .orElse(null))
                .build();
        // end::lambda-mapper[]
        use(issuerConfig);
        return issuerConfig;
    }

    /** {@code doc/configuration/roles-groups-mapping.adoc}: a mapper as a class. */
    public IssuerConfig classMapper(String jwksJsonString) {
        // tag::class-mapper[]
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://issuer.com")
                .expectedAudience("my-api")
                .jwksContent(jwksJsonString)
                .claimMapper("roles", new CustomRoleMapper())
                .build();
        // end::class-mapper[]
        use(issuerConfig);
        return issuerConfig;
    }

    /** @return what the samples handed on, in order */
    public List<Object> used() {
        return List.copyOf(used);
    }

    private void grantAccess(Optional<String> subject, List<String> roles) {
        use(subject, roles);
    }

    private void denyAccess(TokenValidationException refusal) {
        use(refusal.getEventType());
    }

    private void use(Object... values) {
        used.addAll(List.of(values));
    }
}
