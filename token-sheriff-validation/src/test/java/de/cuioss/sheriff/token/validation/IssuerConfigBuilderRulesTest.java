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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.JwksLoaderFactory;
import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The rules {@link IssuerConfig.IssuerConfigBuilder#build()} applies to one builder: one issuer and
 * one key source per builder, copied and checked lists, the start-up rules for audience, identifier,
 * clock skew and token age, and the size a key set given as a string may have.
 */
@EnableTestLogger
@DisplayName("IssuerConfig builder: one issuer, one key source, checked inputs")
class IssuerConfigBuilderRulesTest {

    private static final String ISSUER = "https://issuer.example.com";
    private static final String AUDIENCE = "api";
    private static final String CLOCK_SKEW_LARGE = JWTValidationLogMessages.WARN.CLOCK_SKEW_LARGE
            .resolveIdentifierString();

    private static IssuerConfig.IssuerConfigBuilder builder() {
        return IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .expectedAudience(AUDIENCE)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks());
    }

    @Test
    @DisplayName("A second build() on one builder is refused, so no second issuer gets the first key source")
    void shouldRefuseASecondBuild() {
        var builder = builder();
        IssuerConfig first = builder.build();
        builder.issuerIdentifier("https://second.example.com").jwksContent("{\"keys\":[]}");

        var refused = assertThrows(IllegalStateException.class, builder::build);

        assertTrue(refused.getMessage().contains("has built an IssuerConfig already"), refused::getMessage);
        assertEquals(ISSUER, first.getIssuerIdentifier());
    }

    @Test
    @DisplayName("A build() that failed does not count: the corrected builder builds")
    void shouldBuildAfterAFailedBuild() {
        var builder = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks());
        assertThrows(IllegalArgumentException.class, builder::build, "no audience");

        IssuerConfig config = builder.expectedAudience(AUDIENCE).build();

        assertEquals(Set.of(AUDIENCE), config.getExpectedAudience());
    }

    @Test
    @DisplayName("More than one key source on one builder is refused by name")
    void shouldRefuseMoreThanOneKeySource() {
        var builder = builder().jwksFilePath("/etc/keys/jwks.json");

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertEquals("More than one key source is configured for one issuer: [jwksFilePath, jwksContent]. "
                + "Configure exactly one of httpJwksLoaderConfig, jwksFilePath, jwksContent and jwksLoader.",
                refused.getMessage());
    }

    @Test
    @DisplayName("A custom loader beside another key source is refused, not preferred in silence")
    void shouldRefuseACustomLoaderBesideAnotherKeySource() {
        JwksLoader loader = InMemoryJWKSFactory.createDefaultJwksLoader(new SecurityEventCounter());
        var builder = builder().jwksLoader(loader);

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertTrue(refused.getMessage().contains("[jwksLoader, jwksContent]"), refused::getMessage);
    }

    @Test
    @DisplayName("The caller's sets are copied: a later single value does not grow them, and Set.of is accepted")
    void shouldCopyTheSetsOfTheCaller() {
        Set<String> audiences = new HashSet<>(Set.of(AUDIENCE));
        Set<String> clients = new HashSet<>(Set.of("client"));

        IssuerConfig config = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                .expectedAudience(audiences).expectedAudience("second-api")
                .expectedClientId(clients).expectedClientId("second-client")
                .build();
        IssuerConfig ofImmutable = builder().expectedAudience(Set.of("a")).expectedAudience("b")
                .expectedClientId(Set.of("c")).expectedClientId("d").build();

        assertAll(
                () -> assertEquals(Set.of(AUDIENCE), audiences, "the caller's audience set is untouched"),
                () -> assertEquals(Set.of("client"), clients, "the caller's client id set is untouched"),
                () -> assertEquals(Set.of(AUDIENCE, "second-api"), config.getExpectedAudience()),
                () -> assertEquals(Set.of("client", "second-client"), config.getExpectedClientId()),
                () -> assertEquals(Set.of("a", "b"), ofImmutable.getExpectedAudience()),
                () -> assertEquals(Set.of("c", "d"), ofImmutable.getExpectedClientId()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName("A blank expectedAudience is refused, also as the only audience")
    void shouldRefuseABlankAudience(String blank) {
        var builder = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                .expectedAudience(blank);

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertEquals("expectedAudience of issuer '%s' holds a blank value. Name each audience a token may carry, or leave the list out."
                .formatted(ISSUER), refused.getMessage());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName("A blank expectedClientId is refused")
    void shouldRefuseABlankClientId(String blank) {
        var builder = builder().expectedClientId(blank);

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertEquals("expectedClientId of issuer '%s' holds a blank value. Name each client id a token may carry in azp, or leave the list out."
                .formatted(ISSUER), refused.getMessage());
    }

    @Test
    @DisplayName("A null claim mapper is refused with a message that names the claim")
    void shouldRefuseANullClaimMapper() {
        var builder = builder().claimMapper("roles", null);

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertEquals("claimMapper of issuer '%s' holds a null entry: claim name 'roles', mapper null. Name the claim and give it a mapper, or leave the entry out."
                .formatted(ISSUER), refused.getMessage());
    }

    @Test
    @DisplayName("A clock skew above 300 seconds is logged once, with issuer and value")
    void shouldWarnOfALargeClockSkew() {
        IssuerConfig config = builder().clockSkewSeconds(60_000).build();

        assertEquals(60_000, config.getClockSkewSeconds());
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, CLOCK_SKEW_LARGE
                + ": IssuerConfig for issuer '" + ISSUER + "' has a clock skew of 60000 seconds, above 300: "
                + "an expired token stays accepted for that long, and a token is accepted that long before its nbf");
    }

    @Test
    @DisplayName("A clock skew of 300 seconds and the default are not logged")
    void shouldNotWarnOfAClockSkewAtTheThreshold() {
        builder().clockSkewSeconds(300).build();
        builder().build();

        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, CLOCK_SKEW_LARGE);
    }

    @Test
    @DisplayName("Start-up rule: an enabled issuer without an audience and without the opt-out is refused")
    void shouldRefuseAnIssuerWithoutAudience() {
        var builder = IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks());

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertTrue(refused.getMessage().contains("expectedAudience"), refused::getMessage);
        assertDoesNotThrow(() -> IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks())
                .audienceValidationDisabled(true)
                .build(), "the opt-out builds");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "\t"})
    @DisplayName("Start-up rule: a blank issuer identifier is refused")
    void shouldRefuseABlankIssuerIdentifier(String blank) {
        var builder = builder().issuerIdentifier(blank);

        var refused = assertThrows(IllegalArgumentException.class, builder::build);

        assertTrue(refused.getMessage().startsWith("issuerIdentifier is required (non-blank)"), refused::getMessage);
    }

    @Test
    @DisplayName("Start-up rule: a negative clock skew is refused")
    void shouldRefuseANegativeClockSkew() {
        var builder = builder();

        var refused = assertThrows(IllegalArgumentException.class, () -> builder.clockSkewSeconds(-1));

        assertEquals("clockSkewSeconds must not be negative, but was -1", refused.getMessage());
        assertEquals(0, builder().clockSkewSeconds(0).build().getClockSkewSeconds(), "zero is allowed");
    }

    @Test
    @DisplayName("Start-up rule: a negative token age is refused")
    void shouldRefuseANegativeTokenAge() {
        var builder = builder();

        var refused = assertThrows(IllegalArgumentException.class, () -> builder.maxTokenAgeSeconds(-1));

        assertEquals("maxTokenAgeSeconds must not be negative, but was -1", refused.getMessage());
        assertEquals(0, builder().maxTokenAgeSeconds(0).build().getMaxTokenAgeSeconds(), "zero is allowed");
    }

    @Test
    @DisplayName("A key set of more than 10 KB given as a string loads")
    void shouldLoadAKeySetAboveTheTokenPartLimit() {
        String padded = InMemoryJWKSFactory.createDefaultJwks().replaceFirst("\\{",
                "{\"x-note-1\":\"%s\",\"x-note-2\":\"%s\",\"x-note-3\":\"%s\",\"x-note-4\":\"%s\","
                        .formatted("a".repeat(3000), "b".repeat(3000), "c".repeat(3000), "d".repeat(3000)));
        assertTrue(padded.length() > 10 * 1024, "positive control: the key set is above 10 KB");
        JwksLoader loader = JwksLoaderFactory.createInMemoryLoader(padded);

        LoaderStatus status = loader.initJWKSLoader(new SecurityEventCounter()).join();

        assertEquals(LoaderStatus.OK, status);
        assertFalse(loader.getKeyIds().isEmpty(), "the keys of the large key set are usable");
    }
}
