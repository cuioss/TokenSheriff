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
package de.cuioss.sheriff.token.quarkus.deployment;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.mapper.DiscoverableClaimMapper;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult;
import de.cuioss.sheriff.token.quarkus.validation.DiscoverableTokenValidationRule;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.pipeline.validator.TokenValidationRule;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins that what an application adds to the validation reaches the validator of the booted application:
 * a rule and a claim mapper found as CDI beans, and the expected token type of an issuer.
 * <p>
 * The rule refuses only the subject {@value #REFUSED_SUBJECT}, so an accepted token shows that it refuses
 * nothing else. A second rule that would refuse every token is disabled, so every accepted token also
 * shows that a disabled rule is not registered. The mapper rewrites the claim {@value #MAPPED_CLAIM}; the
 * endpoint answers with the mapped value. Without the wiring of the producer the refused subject is
 * accepted and the claim arrives unmapped.
 */
@Tag("quarkus-boot")
@DisplayName("A rule, a claim mapper and the expected token type reach the validator of the application")
class CustomRuleAndMapperWiringBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String ISSUER = "https://test-auth.example.com";
    private static final String TYPED_ISSUER = "https://typed.example.com";
    private static final String SIGNING_KEY = "test.signing-key";
    static final String REFUSED_SUBJECT = "refused-by-rule";
    static final String MAPPED_CLAIM = "department";
    static final String MAPPED_PREFIX = "mapped:";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = application();

    @TestHTTPResource("/")
    URL base;

    /** The started application loads this class again, so the key of the first load is handed over as configuration. */
    @ConfigProperty(name = SIGNING_KEY)
    String signingKey;

    private static QuarkusExtensionTest application() {
        KeyPair keys = BootTestTokens.generateKeys();
        String jwks = BootTestTokens.jwks(keys);
        return new QuarkusExtensionTest()
                .withApplicationRoot(jar -> jar.addClasses(BootTestTokens.class, ClaimResource.class,
                        SubjectRefusingRule.class, DisabledRefuseAllRule.class, DepartmentMapper.class))
                .withConfigurationResource("application-integration.properties")
                .overrideConfigKey("quarkus.http.test-port", "0")
                .overrideConfigKey("sheriff.token.issuers.default.jwks.content", jwks)
                .overrideConfigKey("sheriff.token.issuers.typed.issuer-identifier", TYPED_ISSUER)
                .overrideConfigKey("sheriff.token.issuers.typed.enabled", "true")
                .overrideConfigKey("sheriff.token.issuers.typed.audience-validation-disabled", "true")
                .overrideConfigKey("sheriff.token.issuers.typed.expected-token-type", "at+jwt")
                .overrideConfigKey("sheriff.token.issuers.typed.jwks.content", jwks)
                .overrideConfigKey(SIGNING_KEY, BootTestTokens.signingKey(keys));
    }

    @Test
    @DisplayName("Should accept a token the rule does not name and answer with the mapped claim")
    void shouldApplyMapperAndLeaveOtherSubjectsAlone() throws Exception {
        HttpResponse<String> response = call(token(ISSUER, "at+jwt", "alice"));

        assertEquals("200 alice " + MAPPED_PREFIX + "research", response.statusCode() + " " + response.body());
    }

    @Test
    @DisplayName("Should refuse the one subject the rule names")
    void shouldApplyRule() throws Exception {
        HttpResponse<String> response = call(token(ISSUER, "at+jwt", REFUSED_SUBJECT));

        assertEquals("401 PARSING_ERROR CUSTOM_RULE_REJECTED", response.statusCode() + " " + response.body());
    }

    @Test
    @DisplayName("RFC 9068 section 2.1: should refuse an access token typed JWT where at+jwt is expected")
    void shouldRefuseOtherTokenTypeWhereOneIsExpected() throws Exception {
        HttpResponse<String> typedAsExpected = call(token(TYPED_ISSUER, "at+jwt", "alice"));
        HttpResponse<String> typedJwt = call(token(TYPED_ISSUER, "JWT", "alice"));
        // An issuer without the setting demands no type: the refusal above comes from the setting
        HttpResponse<String> typedJwtWithoutSetting = call(token(ISSUER, "JWT", "alice"));

        assertEquals("200 alice " + MAPPED_PREFIX + "research",
                typedAsExpected.statusCode() + " " + typedAsExpected.body());
        assertEquals("401 PARSING_ERROR TOKEN_TYPE_MISMATCH", typedJwt.statusCode() + " " + typedJwt.body());
        assertEquals("200 alice " + MAPPED_PREFIX + "research",
                typedJwtWithoutSetting.statusCode() + " " + typedJwtWithoutSetting.body());
    }

    private HttpResponse<String> call(String token) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve("claims")).timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private String token(String issuer, String type, String subject) throws GeneralSecurityException {
        long now = Instant.now().getEpochSecond();
        return BootTestTokens.sign(signingKey, """
                {"alg":"RS256","typ":"%s","kid":"%s"}""".formatted(type, BootTestTokens.KEY_ID), """
                {"iss":"%s","sub":"%s","aud":"boot-test","azp":"boot-test","iat":%d,"exp":%d,"jti":"%s","scope":"read","%s":"research"}"""
                .formatted(issuer, subject, now, now + 600, UUID.randomUUID(), MAPPED_CLAIM));
    }

    /** Answers with the subject and the mapped claim, or with the status and the event of the refusal. */
    @Path("/claims")
    public static class ClaimResource {

        @Inject
        @BearerToken
        Provider<BearerTokenResult> bearerToken;

        @GET
        public Response get() {
            BearerTokenResult result = bearerToken.get();
            if (result.isNotSuccessfullyAuthorized()) {
                String event = result.getErrorEventType().map(Enum::name).orElse("no event");
                return Response.status(Response.Status.UNAUTHORIZED)
                        .entity(result.getStatus().name() + " " + event).build();
            }
            AccessTokenContent token = result.getAccessTokenContent().orElseThrow();
            ClaimValue mapped = token.getClaims().get(MAPPED_CLAIM);
            return Response.ok(token.getSubject().orElseThrow() + " "
                    + (mapped == null ? "no claim" : mapped.getOriginalString())).build();
        }
    }

    /** Refuses the subject {@value CustomRuleAndMapperWiringBootTest#REFUSED_SUBJECT} and no other token. */
    @ApplicationScoped
    public static class SubjectRefusingRule implements DiscoverableTokenValidationRule {

        @Override
        public TokenValidationRule getRule() {
            return (token, context) -> {
                if (token.getSubject().filter(REFUSED_SUBJECT::equals).isPresent()) {
                    throw new TokenValidationException(SecurityEventCounter.EventType.CUSTOM_RULE_REJECTED,
                            "The subject is refused by the rule of the test");
                }
            };
        }
    }

    /** Would refuse every token, and is disabled. */
    @ApplicationScoped
    public static class DisabledRefuseAllRule implements DiscoverableTokenValidationRule {

        @Override
        public TokenValidationRule getRule() {
            return (token, context) -> {
                throw new TokenValidationException(SecurityEventCounter.EventType.CUSTOM_RULE_REJECTED,
                        "A disabled rule must not be asked");
            };
        }

        @Override
        public boolean isEnabled() {
            return false;
        }
    }

    /** Writes {@value CustomRuleAndMapperWiringBootTest#MAPPED_PREFIX} in front of the claim value. */
    @ApplicationScoped
    public static class DepartmentMapper implements DiscoverableClaimMapper {

        @Override
        public String getClaimName() {
            return MAPPED_CLAIM;
        }

        @Override
        public ClaimMapper getMapper() {
            return (claims, claimName) -> claims.getString(claimName)
                    .map(value -> ClaimValue.forPlainString(MAPPED_PREFIX + value))
                    .orElse(null);
        }
    }
}
