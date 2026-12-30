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

import de.cuioss.sheriff.token.validation.test.InMemoryJWKSFactory;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The settings of an {@link IssuerConfig} that tell the kinds of token apart: an audience per kind, the
 * refusal of an audience value both kinds accept, and the claims required of an access token.
 * <p>
 * Verifies requirements:
 * <ul>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.8">VALIDATION-8.8: An Audience per Kind of Token</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.9">VALIDATION-8.9: Claims Required of an Access Token</a></li>
 * </ul>
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("IssuerConfig: an audience per kind of token and the claims required of an access token")
class IssuerConfigTokenKindTest {

    private static final String SHARED_AUDIENCE_SWITCH_RECORD = "TokenSheriff-174";
    private static final String KIND_NOT_CHECKED_RECORD = "TokenSheriff-176";

    private final String issuer = "https://" + Generators.letterStrings(6, 12).next() + ".example.com";
    private final String apiAudience = "https://api." + Generators.letterStrings(6, 12).next() + ".example.com";
    private final String clientId = "client-" + Generators.letterStrings(6, 12).next();
    private final String generalAudience = "general-" + Generators.letterStrings(6, 12).next();

    private IssuerConfig.IssuerConfigBuilder builder() {
        return IssuerConfig.builder()
                .issuerIdentifier(issuer)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks());
    }

    @Nested
    @DisplayName("The audience a kind of token is checked against")
    class EffectiveAudience {

        @ParameterizedTest
        @EnumSource(TokenType.class)
        @DisplayName("Without a list per kind, every kind is checked against expectedAudience")
        void shouldFallBackToExpectedAudience(TokenType tokenType) {
            IssuerConfig config = builder().expectedAudience(generalAudience).build();

            assertAll(
                    () -> assertEquals(Set.of(generalAudience), config.getEffectiveAudience(tokenType),
                            "The general list should apply"),
                    () -> assertEquals(Set.of(), config.getExpectedAccessTokenAudience(),
                            "No list of access tokens should be set by default"),
                    () -> assertEquals(Set.of(), config.getExpectedIdTokenAudience(),
                            "No list of ID tokens should be set by default"),
                    () -> assertFalse(config.isSharedTokenAudienceAllowed(),
                            "A shared audience value should not be allowed by default"),
                    () -> assertEquals(Set.of(), config.getAccessTokenRequiredClaims(),
                            "No claim should be required of an access token by default"));
        }

        @Test
        @DisplayName("A kind with a list of its own is checked against that list only")
        void shouldUseListOfKind() {
            IssuerConfig config = builder()
                    .expectedAudience(generalAudience)
                    .expectedAccessTokenAudience(apiAudience)
                    .expectedIdTokenAudience(clientId)
                    .build();

            assertAll(
                    () -> assertEquals(Set.of(apiAudience), config.getEffectiveAudience(TokenType.ACCESS_TOKEN),
                            "An access token should be checked against its own list"),
                    () -> assertEquals(Set.of(clientId), config.getEffectiveAudience(TokenType.ID_TOKEN),
                            "An ID token should be checked against its own list"),
                    () -> assertEquals(Set.of(generalAudience), config.getEffectiveAudience(TokenType.REFRESH_TOKEN),
                            "A refresh token has no list of its own"));
        }

        @Test
        @DisplayName("A kind without a list of its own falls back while the other kind uses its list")
        void shouldFallBackForOneKindOnly() {
            IssuerConfig onlyAccessList = builder().expectedAudience(generalAudience)
                    .expectedAccessTokenAudience(apiAudience).build();
            IssuerConfig onlyIdList = builder().expectedAudience(generalAudience)
                    .expectedIdTokenAudience(clientId).build();

            assertAll(
                    () -> assertEquals(Set.of(apiAudience), onlyAccessList.getEffectiveAudience(TokenType.ACCESS_TOKEN)),
                    () -> assertEquals(Set.of(generalAudience), onlyAccessList.getEffectiveAudience(TokenType.ID_TOKEN)),
                    () -> assertEquals(Set.of(generalAudience), onlyIdList.getEffectiveAudience(TokenType.ACCESS_TOKEN)),
                    () -> assertEquals(Set.of(clientId), onlyIdList.getEffectiveAudience(TokenType.ID_TOKEN)));
        }

        @Test
        @DisplayName("The builder adds single values and replaces the list by a set")
        void shouldAddAndReplaceValues() {
            String secondApi = apiAudience + "/v2";
            String secondClient = clientId + "-2";

            IssuerConfig added = builder()
                    .expectedAccessTokenAudience(apiAudience).expectedAccessTokenAudience(secondApi)
                    .expectedIdTokenAudience(clientId).expectedIdTokenAudience(secondClient)
                    .build();
            IssuerConfig replaced = builder()
                    .expectedAccessTokenAudience(apiAudience).expectedAccessTokenAudience(Set.of(secondApi))
                    .expectedIdTokenAudience(clientId).expectedIdTokenAudience(Set.of(secondClient))
                    .build();

            assertAll(
                    () -> assertEquals(Set.of(apiAudience, secondApi), added.getExpectedAccessTokenAudience()),
                    () -> assertEquals(Set.of(clientId, secondClient), added.getExpectedIdTokenAudience()),
                    () -> assertEquals(Set.of(secondApi), replaced.getExpectedAccessTokenAudience()),
                    () -> assertEquals(Set.of(secondClient), replaced.getExpectedIdTokenAudience()));
        }
    }

    @Nested
    @DisplayName("A list that was set as a whole takes further values")
    class SetThenAdd {

        @Test
        @DisplayName("An immutable set given to the builder is copied, so a single value can follow")
        void shouldAddToListSetAsImmutableSet() {
            String secondApi = apiAudience + "/v2";
            String secondClient = clientId + "-2";

            IssuerConfig config = builder()
                    .expectedAudience(Set.of(generalAudience)).expectedAudience(generalAudience + "-2")
                    .expectedAccessTokenAudience(Set.of(apiAudience)).expectedAccessTokenAudience(secondApi)
                    .expectedIdTokenAudience(Set.of(clientId)).expectedIdTokenAudience(secondClient)
                    .accessTokenRequiredClaims(Set.of("scope")).accessTokenRequiredClaim("client_id")
                    .expectedClientId(Set.of(clientId)).expectedClientId(secondClient)
                    .build();

            assertAll(
                    () -> assertEquals(Set.of(generalAudience, generalAudience + "-2"), config.getExpectedAudience()),
                    () -> assertEquals(Set.of(apiAudience, secondApi), config.getExpectedAccessTokenAudience()),
                    () -> assertEquals(Set.of(clientId, secondClient), config.getExpectedIdTokenAudience()),
                    () -> assertEquals(Set.of("scope", "client_id"), config.getAccessTokenRequiredClaims()),
                    () -> assertEquals(Set.of(clientId, secondClient), config.getExpectedClientId()));
        }
    }

    @Nested
    @DisplayName("A set given to the builder is copied")
    class SetIsCopied {

        @Test
        @DisplayName("A value added through the builder does not reach the caller's set")
        void shouldLeaveCallersSetUnchanged() {
            Set<String> callersSet = new HashSet<>(Set.of(apiAudience));

            builder().expectedAccessTokenAudience(callersSet).expectedAccessTokenAudience(apiAudience + "/v2")
                    .expectedIdTokenAudience(clientId).build();

            assertEquals(Set.of(apiAudience), callersSet);
        }

        @Test
        @DisplayName("A value added to the caller's set after the call does not reach the configuration")
        void shouldIgnoreLaterChangeOfCallersSet() {
            Set<String> callersSet = new HashSet<>(Set.of("scope"));
            IssuerConfig.IssuerConfigBuilder configured = builder().expectedAudience(generalAudience)
                    .accessTokenRequiredClaims(callersSet);

            callersSet.add("client_id");

            assertEquals(Set.of("scope"), configured.build().getAccessTokenRequiredClaims());
        }
    }

    @Nested
    @DisplayName("Every kind needs an expected audience")
    class AudienceOfEveryKind {

        @Test
        @DisplayName("A list of access tokens alone leaves ID tokens without an audience and is refused")
        void shouldRefuseIdTokensWithoutAudience() {
            var incomplete = builder().expectedAccessTokenAudience(apiAudience);

            var refused = assertThrows(IllegalArgumentException.class, incomplete::build);

            assertEquals("No audience is expected of the ID tokens of issuer '%s': expectedAccessTokenAudience is set, so set expectedIdTokenAudience as well. An issuer that validates one kind of token only names its audience in expectedAudience alone."
                    .formatted(issuer), refused.getMessage());
        }

        @Test
        @DisplayName("A list of ID tokens alone leaves access tokens without an audience and is refused")
        void shouldRefuseAccessTokensWithoutAudience() {
            var incomplete = builder().expectedIdTokenAudience(clientId);

            var refused = assertThrows(IllegalArgumentException.class, incomplete::build);

            assertEquals("No audience is expected of the access tokens of issuer '%s': expectedIdTokenAudience is set, so set expectedAccessTokenAudience as well. An issuer that validates one kind of token only names its audience in expectedAudience alone."
                    .formatted(issuer), refused.getMessage());
        }

        @Test
        @DisplayName("Both lists need no expectedAudience")
        void shouldBuildWithBothListsAlone() {
            IssuerConfig config = builder().expectedAccessTokenAudience(apiAudience)
                    .expectedIdTokenAudience(clientId).build();

            assertEquals(Set.of(), config.getExpectedAudience(), "The general list should stay empty");
        }

        @Test
        @DisplayName("With audience validation disabled, ID tokens without an audience are accepted and the log names them")
        void shouldBuildAccessListWhenAudienceValidationDisabled() {
            IssuerConfig config = builder().expectedAccessTokenAudience(apiAudience)
                    .audienceValidationDisabled(true).build();

            assertAll(
                    () -> assertEquals(Set.of(apiAudience), config.getEffectiveAudience(TokenType.ACCESS_TOKEN)),
                    () -> assertEquals(Set.of(), config.getEffectiveAudience(TokenType.ID_TOKEN),
                            "ID tokens should have no expected audience"));
            LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                    KIND_NOT_CHECKED_RECORD + ": IssuerConfig for issuer '%s' has audienceValidationDisabled=true and expects no audience of ID tokens: their audience is not checked, although expectedAccessTokenAudience is set for the other kind"
                            .formatted(issuer));
        }

        @Test
        @DisplayName("With audience validation disabled, access tokens without an audience are accepted and the log names them")
        void shouldBuildIdListWhenAudienceValidationDisabled() {
            IssuerConfig config = builder().expectedIdTokenAudience(clientId)
                    .audienceValidationDisabled(true).build();

            assertAll(
                    () -> assertEquals(Set.of(), config.getEffectiveAudience(TokenType.ACCESS_TOKEN),
                            "Access tokens should have no expected audience"),
                    () -> assertEquals(Set.of(clientId), config.getEffectiveAudience(TokenType.ID_TOKEN)));
            LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                    KIND_NOT_CHECKED_RECORD + ": IssuerConfig for issuer '%s' has audienceValidationDisabled=true and expects no audience of access tokens: their audience is not checked, although expectedIdTokenAudience is set for the other kind"
                            .formatted(issuer));
        }

        @Test
        @DisplayName("With audience validation disabled, an issuer whose kinds are treated alike logs no such record")
        void shouldNotLogWhenBothKindsAreTreatedAlike() {
            builder().audienceValidationDisabled(true).build();
            builder().expectedAudience(generalAudience).expectedAccessTokenAudience(apiAudience)
                    .audienceValidationDisabled(true).build();
            builder().expectedAccessTokenAudience(apiAudience).expectedIdTokenAudience(clientId)
                    .audienceValidationDisabled(true).build();

            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, KIND_NOT_CHECKED_RECORD);
        }

        @ParameterizedTest
        @ValueSource(strings = {"", " ", "\t"})
        @DisplayName("A blank value in the list of access tokens is refused")
        void shouldRefuseBlankAccessTokenAudience(String blank) {
            var withBlank = builder().expectedAccessTokenAudience(apiAudience).expectedAccessTokenAudience(blank)
                    .expectedIdTokenAudience(clientId);

            var refused = assertThrows(IllegalArgumentException.class, withBlank::build);

            assertEquals("expectedAccessTokenAudience of issuer '%s' holds a blank value. Name each audience a token may carry, or leave the list out."
                    .formatted(issuer), refused.getMessage());
        }

        @Test
        @DisplayName("A blank value in expectedAudience is refused, with a list per kind and without one")
        void shouldRefuseBlankGeneralAudienceBesideListPerKind() {
            var withBlank = builder().expectedAudience(" ").expectedAccessTokenAudience(apiAudience);

            var refused = assertThrows(IllegalArgumentException.class, withBlank::build);

            assertEquals("expectedAudience of issuer '%s' holds a blank value. Name each audience a token may carry, or leave the list out."
                    .formatted(issuer), refused.getMessage());
            var alone = builder().expectedAudience(" ");
            assertThrows(IllegalArgumentException.class, alone::build,
                    "a blank expectedAudience alone matches no token either");
        }

        @ParameterizedTest
        @ValueSource(strings = {"", " ", "\t"})
        @DisplayName("A blank value in the list of ID tokens is refused, also with audience validation disabled")
        void shouldRefuseBlankIdTokenAudience(String blank) {
            var withBlank = builder().expectedIdTokenAudience(blank).audienceValidationDisabled(true);

            var refused = assertThrows(IllegalArgumentException.class, withBlank::build);

            assertEquals("expectedIdTokenAudience of issuer '%s' holds a blank value. Name each audience a token may carry, or leave the list out."
                    .formatted(issuer), refused.getMessage());
        }

        @Test
        @DisplayName("A disabled issuer is not checked")
        void shouldNotCheckDisabledIssuer() {
            IssuerConfig config = IssuerConfig.builder().enabled(false)
                    .expectedAccessTokenAudience(apiAudience).expectedIdTokenAudience(apiAudience)
                    .accessTokenRequiredClaim(" ").build();

            assertFalse(config.isEnabled(), "The disabled configuration should build");
        }
    }

    @Nested
    @DisplayName("One audience value is not expected of both kinds")
    class SharedAudience {

        @Test
        @DisplayName("A value in both lists is refused, with the value and both settings named")
        void shouldRefuseValueInBothLists() {
            var shared = builder()
                    .expectedAccessTokenAudience(apiAudience).expectedAccessTokenAudience(clientId)
                    .expectedIdTokenAudience(clientId);

            var refused = assertThrows(IllegalArgumentException.class, shared::build);

            assertEquals("The audience [%s] of issuer '%s' is expected of access tokens (expectedAccessTokenAudience) and of ID tokens (expectedIdTokenAudience) alike, so a token of one kind passes the audience check of the other. Give each kind an audience of its own, or set sharedTokenAudienceAllowed(true) if the audience of the API is the client id."
                    .formatted(clientId, issuer), refused.getMessage());
        }

        @Test
        @DisplayName("A list of access tokens that shares a value with expectedAudience, which ID tokens fall back to, is refused")
        void shouldRefuseAccessListSharingWithFallbackOfIdTokens() {
            var shared = builder().expectedAudience(clientId).expectedAccessTokenAudience(clientId);

            var refused = assertThrows(IllegalArgumentException.class, shared::build);

            assertTrue(refused.getMessage().startsWith(
                    "The audience [%s] of issuer '%s' is expected of access tokens (expectedAccessTokenAudience) and of ID tokens (expectedAudience) alike"
                            .formatted(clientId, issuer)), refused.getMessage());
        }

        @Test
        @DisplayName("A list of ID tokens that shares a value with expectedAudience, which access tokens fall back to, is refused")
        void shouldRefuseIdListSharingWithFallbackOfAccessTokens() {
            var shared = builder().expectedAudience(clientId).expectedIdTokenAudience(clientId);

            var refused = assertThrows(IllegalArgumentException.class, shared::build);

            assertTrue(refused.getMessage().startsWith(
                    "The audience [%s] of issuer '%s' is expected of access tokens (expectedAudience) and of ID tokens (expectedIdTokenAudience) alike"
                            .formatted(clientId, issuer)), refused.getMessage());
        }

        @Test
        @DisplayName("Disabled audience validation does not accept a shared value: only the switch does")
        void shouldRefuseSharedValueWhenAudienceValidationDisabled() {
            var shared = builder().expectedAccessTokenAudience(clientId).expectedIdTokenAudience(clientId)
                    .audienceValidationDisabled(true);

            var refused = assertThrows(IllegalArgumentException.class, shared::build);

            assertTrue(refused.getMessage().startsWith(
                    "The audience [%s] of issuer '%s' is expected of access tokens (expectedAccessTokenAudience) and of ID tokens (expectedIdTokenAudience) alike"
                            .formatted(clientId, issuer)), refused.getMessage());
        }

        @Test
        @DisplayName("The switch accepts the shared value and is logged at WARN with the value")
        void shouldAcceptSharedValueWithSwitch() {
            IssuerConfig config = builder()
                    .expectedAccessTokenAudience(clientId).expectedIdTokenAudience(clientId)
                    .sharedTokenAudienceAllowed(true)
                    .build();

            assertTrue(config.isSharedTokenAudienceAllowed(), "The switch should be kept");
            assertEquals(config.getEffectiveAudience(TokenType.ACCESS_TOKEN),
                    config.getEffectiveAudience(TokenType.ID_TOKEN), "Both kinds should accept the shared value");
            LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                    SHARED_AUDIENCE_SWITCH_RECORD + ": IssuerConfig for issuer '%s' has sharedTokenAudienceAllowed=true: an audience value expected of access tokens and of ID tokens alike is accepted, so the audience does not tell the two kinds apart. Shared values: [%s]"
                            .formatted(issuer, clientId));
        }

        @Test
        @DisplayName("The switch is logged also when no value is shared")
        void shouldLogSwitchWithoutSharedValue() {
            builder().expectedAccessTokenAudience(apiAudience).expectedIdTokenAudience(clientId)
                    .sharedTokenAudienceAllowed(true)
                    .build();

            LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN,
                    SHARED_AUDIENCE_SWITCH_RECORD + ": IssuerConfig for issuer '%s' has sharedTokenAudienceAllowed=true: an audience value expected of access tokens and of ID tokens alike is accepted, so the audience does not tell the two kinds apart. Shared values: []"
                            .formatted(issuer));
        }

        @Test
        @DisplayName("expectedAudience alone applies to both kinds, is not refused and logs nothing")
        void shouldNotRefuseExpectedAudienceAlone() {
            IssuerConfig config = builder().expectedAudience(clientId).build();

            assertEquals(config.getEffectiveAudience(TokenType.ACCESS_TOKEN),
                    config.getEffectiveAudience(TokenType.ID_TOKEN), "One list should apply to both kinds");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, SHARED_AUDIENCE_SWITCH_RECORD);
        }

        @Test
        @DisplayName("Lists without a common value build without the switch and log nothing")
        void shouldBuildDisjointListsWithoutWarning() {
            IssuerConfig config = builder().expectedAudience(generalAudience)
                    .expectedAccessTokenAudience(apiAudience).expectedIdTokenAudience(clientId).build();

            assertNotEquals(config.getEffectiveAudience(TokenType.ACCESS_TOKEN),
                    config.getEffectiveAudience(TokenType.ID_TOKEN), "Each kind should have an audience of its own");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, SHARED_AUDIENCE_SWITCH_RECORD);
        }
    }

    @Nested
    @DisplayName("The claims required of an access token")
    class RequiredClaims {

        @Test
        @DisplayName("The builder adds single names and replaces the list by a set")
        void shouldAddAndReplaceNames() {
            IssuerConfig added = builder().expectedAudience(generalAudience)
                    .accessTokenRequiredClaim("scope").accessTokenRequiredClaim("client_id").build();
            IssuerConfig replaced = builder().expectedAudience(generalAudience)
                    .accessTokenRequiredClaim("scope").accessTokenRequiredClaims(Set.of("client_id")).build();

            assertAll(
                    () -> assertEquals(Set.of("scope", "client_id"), added.getAccessTokenRequiredClaims()),
                    () -> assertEquals(Set.of("client_id"), replaced.getAccessTokenRequiredClaims()));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", " ", "\t"})
        @DisplayName("A blank claim name is refused")
        void shouldRefuseBlankClaimName(String blank) {
            var withBlank = builder().expectedAudience(generalAudience).accessTokenRequiredClaim(blank);

            var refused = assertThrows(IllegalArgumentException.class, withBlank::build);

            assertEquals("accessTokenRequiredClaims of issuer '%s' holds a blank claim name. Name each claim an access token must carry, such as scope or client_id."
                    .formatted(issuer), refused.getMessage());
        }
    }
}
