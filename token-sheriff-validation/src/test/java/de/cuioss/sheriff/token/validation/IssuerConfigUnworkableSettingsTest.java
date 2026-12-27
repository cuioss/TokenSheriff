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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashSet;
import java.util.Set;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Two settings of an {@link IssuerConfig} that can never work are refused when the configuration is built: an
 * expected token type no access token passes, and a {@code null} element in a list.
 * <p>
 * Verifies requirements:
 * <ul>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.6">VALIDATION-8.6: Token Type Header Validation</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.8">VALIDATION-8.8: An Audience per Kind of Token</a></li>
 * </ul>
 */
@EnableGeneratorController
@DisplayName("IssuerConfig: settings that can never work")
class IssuerConfigUnworkableSettingsTest {

    private final String issuer = "https://" + Generators.letterStrings(6, 12).next() + ".example.com";
    private final String audience = "api-" + Generators.letterStrings(6, 12).next();

    private IssuerConfig.IssuerConfigBuilder builder() {
        return IssuerConfig.builder()
                .issuerIdentifier(issuer)
                .expectedAudience(audience)
                .jwksContent(InMemoryJWKSFactory.createDefaultJwks());
    }

    @Nested
    @DisplayName("An expected token type no access token passes")
    class ExpectedTokenType {

        @ParameterizedTest(name = "expectedTokenType \"{0}\"")
        @ValueSource(strings = {"logout+jwt", "LOGOUT+JWT", "application/logout+jwt", "Application/Logout+Jwt",
                "dpop+jwt", "DPoP+JWT", "application/dpop+jwt", "secevent+jwt", "application/secevent+jwt",
                "SecEvent+JWT", "token-introspection+jwt", "application/token-introspection+jwt",
                "Application/Token-Introspection+JWT", " logout+jwt ", "application/ dpop+jwt",
                "logout+jwt;v=1", "application/secevent+jwt ; charset=utf-8"})
        @DisplayName("The type of another kind of token is refused in every spelling the typ check reads as that kind")
        void shouldRefuseTypeOfAnotherKind(String expectedTokenType) {
            IssuerConfig.IssuerConfigBuilder builder = builder().expectedTokenType(expectedTokenType);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "A typ of this type is refused for every access token, so no token would pass");

            assertEquals(("expectedTokenType '%s' of issuer '%s' names the type of another kind of token, which is"
                    + " refused for every access token, so no access token would pass. Name the type of the access"
                    + " tokens of the issuer, such as at+jwt, or leave the setting out.")
                    .formatted(expectedTokenType, issuer), refused.getMessage());
        }

        @ParameterizedTest(name = "expectedTokenType \"{0}\"")
        @ValueSource(strings = {"at+jwt;v=1", "application/at+jwt; charset=utf-8", "JWT;", ";", "at+jwt ;"})
        @DisplayName("A media type parameter is refused: the typ of a token is compared as a whole")
        void shouldRefuseMediaTypeParameter(String expectedTokenType) {
            IssuerConfig.IssuerConfigBuilder builder = builder().expectedTokenType(expectedTokenType);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "An access token typed without the parameter would be refused");

            assertEquals(("expectedTokenType '%s' of issuer '%s' holds a media type parameter. The typ header of an"
                    + " access token is compared with the whole value, so a token typed without that parameter"
                    + " would be refused. Name the type alone, such as at+jwt.")
                    .formatted(expectedTokenType, issuer), refused.getMessage());
        }

        @ParameterizedTest(name = "expectedTokenType \"{0}\"")
        @ValueSource(strings = {"application/ at+jwt", "at +jwt", "application /at+jwt", " application/ at+jwt ",
                "at+jwt\tx", "x-provider +jwt", "at+jwt\u00A0", "\u00A0at+jwt", "application/\u00A0at+jwt",
                "at\u200B+jwt", "\u00A0", "at+jwt\u0085", "\uFEFFat+jwt", "at\u202F+jwt"})
        @DisplayName("Whitespace or a character that is not printed within the type is refused: the typ is compared as a whole")
        void shouldRefuseWhitespaceWithinType(String expectedTokenType) {
            IssuerConfig.IssuerConfigBuilder builder = builder().expectedTokenType(expectedTokenType);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "An access token typed without the whitespace would be refused");

            assertEquals(("expectedTokenType '%s' of issuer '%s' holds whitespace or a character that is not printed. The"
                    + " typ header of an access token is compared with the whole value, so a token typed without"
                    + " that character would be refused. Name the type without it, such as at+jwt.")
                    .formatted(expectedTokenType, issuer), refused.getMessage());
        }

        @ParameterizedTest(name = "expectedTokenType \"{0}\"")
        @ValueSource(strings = {"at+jwt", "application/at+jwt", "JWT", "AT+JWT", " at+jwt ", "x-provider+jwt",
                "text/logout+jwt", "logout", ""})
        @DisplayName("A type an access token can carry builds as before")
        void shouldBuildWorkableType(String expectedTokenType) {
            IssuerConfig config = assertDoesNotThrow(() -> builder().expectedTokenType(expectedTokenType).build(),
                    "the setting names no type the typ check refuses for an access token");

            assertEquals(expectedTokenType, config.getExpectedTokenType(), "The value should be kept as it was set");
        }

        @Test
        @DisplayName("An unset type builds as before")
        void shouldBuildWithoutType() {
            IssuerConfig config = builder().build();

            assertNull(config.getExpectedTokenType(), "No type should be expected by default");
        }

        @ParameterizedTest(name = "expectedTokenType \"{0}\"")
        @ValueSource(strings = {"logout+jwt", "at+jwt;v=1", "application/ at+jwt", "   "})
        @DisplayName("A disabled issuer is not checked")
        void shouldNotCheckDisabledIssuer(String expectedTokenType) {
            IssuerConfig config = IssuerConfig.builder().enabled(false).expectedTokenType(expectedTokenType).build();

            assertFalse(config.isEnabled(), "The disabled configuration should build");
        }
    }

    @Nested
    @DisplayName("A null element in a list")
    class NullElement {

        @ParameterizedTest(name = "{0} set as a set that holds null")
        @EnumSource(ListSetting.class)
        @DisplayName("is refused with the issuer and the setting, where a NullPointerException was thrown")
        void shouldRefuseNullInSet(ListSetting setting) {
            Set<String> withNull = new HashSet<>();
            withNull.add("value-" + Generators.letterStrings(4, 8).next());
            withNull.add(null);
            IssuerConfig.IssuerConfigBuilder builder = builder();
            setting.setAll.accept(builder, withNull);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "A null element should be refused with a message");

            assertEquals(nullMessage(setting), refused.getMessage());
        }

        @ParameterizedTest(name = "{0} with null added as a single value")
        @EnumSource(ListSetting.class)
        @DisplayName("is refused when it was added as a single value too")
        void shouldRefuseNullAddedAlone(ListSetting setting) {
            IssuerConfig.IssuerConfigBuilder builder = builder();
            setting.add.accept(builder, null);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "A null element should be refused with a message");

            assertEquals(nullMessage(setting), refused.getMessage());
        }

        @ParameterizedTest(name = "{0} without null")
        @EnumSource(ListSetting.class)
        @DisplayName("Control: the same list without the null element builds")
        void shouldBuildWithoutNull(ListSetting setting) {
            IssuerConfig.IssuerConfigBuilder builder = builder().sharedTokenAudienceAllowed(true);
            setting.setAll.accept(builder, Set.of(audience));

            assertDoesNotThrow(builder::build, "control: the list alone is no reason for the refusal");
        }

        @ParameterizedTest(name = "{0} of a disabled issuer")
        @EnumSource(ListSetting.class)
        @DisplayName("is refused for a disabled issuer with the same message, where a NullPointerException was thrown")
        void shouldRefuseNullOfDisabledIssuer(ListSetting setting) {
            Set<String> withNull = new HashSet<>();
            withNull.add(null);
            IssuerConfig.IssuerConfigBuilder builder = IssuerConfig.builder().enabled(false).issuerIdentifier(issuer);
            setting.setAll.accept(builder, withNull);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "A null element should be refused with a message");

            assertEquals(nullMessage(setting), refused.getMessage());
        }

        @Test
        @DisplayName("is refused for a disabled issuer without an identifier, which the message calls unknown")
        void shouldRefuseNullOfDisabledIssuerWithoutIdentifier() {
            IssuerConfig.IssuerConfigBuilder builder = IssuerConfig.builder().enabled(false).expectedAudience((String) null);

            IllegalArgumentException refused = assertThrows(IllegalArgumentException.class, builder::build,
                    "A null element should be refused with a message");

            assertEquals("expectedAudience of issuer 'unknown' holds a null element. Leave the element out, or"
                    + " name a value.", refused.getMessage());
        }

        @Test
        @DisplayName("Control: a disabled issuer with otherwise incomplete settings builds as before")
        void shouldBuildIncompleteDisabledIssuer() {
            IssuerConfig config = IssuerConfig.builder().enabled(false)
                    .expectedAccessTokenAudience(audience)
                    .accessTokenRequiredClaims(Set.of(" "))
                    .expectedTokenType("logout+jwt")
                    .build();

            assertAll(
                    () -> assertFalse(config.isEnabled(), "No identifier, no key source and a blank claim name"),
                    () -> assertThrows(IllegalStateException.class, config::getIssuerIdentifier,
                            "the configuration was built without an identifier"),
                    () -> assertEquals(Set.of(audience), config.getExpectedAccessTokenAudience()));
        }

        private String nullMessage(ListSetting setting) {
            return "%s of issuer '%s' holds a null element. Leave the element out, or name a value."
                    .formatted(setting.settingName, issuer);
        }
    }

    /** The lists of an issuer configuration, each with the two ways a value reaches it. */
    enum ListSetting {

        EXPECTED_AUDIENCE("expectedAudience", IssuerConfig.IssuerConfigBuilder::expectedAudience,
            IssuerConfig.IssuerConfigBuilder::expectedAudience),
        EXPECTED_ACCESS_TOKEN_AUDIENCE("expectedAccessTokenAudience",
                IssuerConfig.IssuerConfigBuilder::expectedAccessTokenAudience,
                IssuerConfig.IssuerConfigBuilder::expectedAccessTokenAudience),
        EXPECTED_ID_TOKEN_AUDIENCE("expectedIdTokenAudience",
                IssuerConfig.IssuerConfigBuilder::expectedIdTokenAudience,
                IssuerConfig.IssuerConfigBuilder::expectedIdTokenAudience),
        EXPECTED_CLIENT_ID("expectedClientId", IssuerConfig.IssuerConfigBuilder::expectedClientId,
                IssuerConfig.IssuerConfigBuilder::expectedClientId),
        ACCESS_TOKEN_REQUIRED_CLAIMS("accessTokenRequiredClaims",
                IssuerConfig.IssuerConfigBuilder::accessTokenRequiredClaims,
                IssuerConfig.IssuerConfigBuilder::accessTokenRequiredClaim);

        private final String settingName;
        private final BiConsumer<IssuerConfig.IssuerConfigBuilder, Set<String>> setAll;
        private final BiConsumer<IssuerConfig.IssuerConfigBuilder, String> add;

        ListSetting(String settingName, BiConsumer<IssuerConfig.IssuerConfigBuilder, Set<String>> setAll,
                BiConsumer<IssuerConfig.IssuerConfigBuilder, String> add) {
            this.settingName = settingName;
            this.setAll = setAll;
            this.add = add;
        }
    }
}
