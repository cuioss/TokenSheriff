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
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.ClaimControlParameter;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Runs the samples of the user documents that need no network: a sample that compiles can still be
 * refused by {@code build()}, as the samples without an audience were.
 */
@EnableTestLogger
@DisplayName("The samples of the user documents run")
class DocumentedSamplesTest {

    private static final String JWKS = InMemoryJWKSFactory.createDefaultJwks();

    private static TestTokenHolder tokenFor(String issuer, String audience) {
        return new TestTokenHolder(TokenType.ACCESS_TOKEN, ClaimControlParameter.defaultForTokenType(TokenType.ACCESS_TOKEN))
                .withClaim("iss", ClaimValue.forPlainString(issuer))
                .withAudience(List.of(audience));
    }

    @Test
    @DisplayName("The basic sample accepts a token of its issuer and audience and refuses another text")
    void shouldRunTheBasicSample() {
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        DocumentedSamples accepted = new DocumentedSamples();
        DocumentedSamples refused = new DocumentedSamples();

        accepted.basic(JWKS, token.getRawToken());
        refused.basic(JWKS, "no token");

        assertEquals(List.of(token.getSubject(), token.asAccessTokenContent().getRoles()), accepted.used());
        assertEquals(1, refused.used().size());
        assertInstanceOf(SecurityEventCounter.EventType.class, refused.used().getFirst());
    }

    @Test
    @DisplayName("The cache sample and the sample of custom mappers validate a token")
    void shouldRunTheValidatingSamples() {
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        DocumentedSamples samples = new DocumentedSamples();
        IssuerConfig issuerConfig = IssuerConfig.builder()
                .issuerIdentifier("https://example.com").expectedAudience("my-api").jwksContent(JWKS).build();

        samples.cache(issuerConfig, token.getRawToken());
        samples.customMappers(JWKS, token.getRawToken(), new CustomRoleMapper(), new CustomRoleMapper());

        assertEquals(4, samples.used().size());
        assertInstanceOf(AccessTokenContent.class, samples.used().getFirst());
    }

    @Test
    @DisplayName("The accessor sample reads a token")
    void shouldReadTheAccessors() {
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        DocumentedSamples samples = new DocumentedSamples();

        samples.tokenAccessors(token.asAccessTokenContent());

        assertEquals(14, samples.used().size());
        assertEquals("https://example.com", samples.used().getFirst());
    }

    @Test
    @DisplayName("Every sample that only builds a configuration is accepted by build()")
    void shouldBuildTheConfigurations() {
        DocumentedSamples samples = new DocumentedSamples();

        assertAll(
                () -> assertEquals("https://issuer.com", samples.claimMapper(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://issuer.com", samples.splitterMappers(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://example.com", samples.lambdaMapper(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://issuer.com", samples.classMapper(JWKS).getIssuerIdentifier()),
                () -> assertEquals("https://accounts.google.com", samples.discovery().getIssuerIdentifier()));
    }

    @Test
    @DisplayName("The samples that build a validator are accepted, with a rule and with parser limits")
    void shouldBuildTheValidators() {
        DocumentedSamples samples = new DocumentedSamples();

        try (TokenValidator withRule = samples.validationRule(samples.claimMapper(JWKS));
             TokenValidator withLimits = samples.parserLimits(samples.lambdaMapper(JWKS))) {
            assertNotNull(withRule);
            assertNotNull(withLimits);
        }
    }

    @Test
    @DisplayName("The reload sample builds a validator from new configurations and closes the previous one later")
    void shouldReloadAndCloseThePreviousValidator() {
        AtomicInteger builds = new AtomicInteger();
        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor();
        TestTokenHolder token = tokenFor("https://example.com", "my-api");
        try (DynamicTokenValidator dynamic = new DynamicTokenValidator(() -> {
                 builds.incrementAndGet();
                 return List.of(IssuerConfig.builder()
                         .issuerIdentifier("https://example.com").expectedAudience("my-api").jwksContent(JWKS).build());
             }, scheduler)) {
            Optional<String> before = dynamic.validate(token.getRawToken()).getSubject();

            dynamic.reloadIssuers();

            assertEquals(2, builds.get(), "each validator gets configurations of its own");
            assertEquals(before, dynamic.validate(token.getRawToken()).getSubject());
            assertEquals(1, scheduler.shutdownNow().size(), "the close of the previous validator is scheduled");
        }
    }
}
