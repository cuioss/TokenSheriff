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
package de.cuioss.sheriff.token.bff.quarkus.config;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.quarkus.config.IssuerConfigResolver;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The ID-token audience the extension gives the issuer entry of the login ({@code BFF-12}): the client id, where
 * the integrator names an audience for access tokens and none for ID tokens.
 */
@DisplayName("The ID-token audience of the login's issuer entry")
class LoginIssuerAudienceDefaultTest {

    private static final String ISSUER = "https://idp.example.com/realms/main";
    private static final String CLIENT_ID = "my-application";
    private static final String API = "https://api.example.com";
    private static final String ENTRY = "main";

    private static final String ISSUER_IDENTIFIER = JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(ENTRY);
    private static final String EXPECTED_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ENTRY);
    private static final String ACCESS_TOKEN_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE
            .formatted(ENTRY);
    private static final String ID_TOKEN_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE
            .formatted(ENTRY);

    /** A switched-on extension whose login issuer has the entry {@code main}, plus {@code more}; an empty value removes a key. */
    private static SmallRyeConfigBuilder builder(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, ISSUER);
        properties.put(ClientRuntimeConfig.CLIENT_ID, CLIENT_ID);
        properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted(ENTRY), "true");
        properties.put(ISSUER_IDENTIFIER, ISSUER);
        properties.putAll(more);
        properties.values().removeIf(String::isEmpty);
        // As an application has it: the interceptor is found through its service file.
        return new SmallRyeConfigBuilder().addDefaultInterceptors().addDiscoveredInterceptors()
                .withDefaultValues(properties);
    }

    private static Config config(Map<String, String> more) {
        return builder(more).build();
    }

    private static Optional<String> idTokenAudience(Config config) {
        return config.getOptionalValue(ID_TOKEN_AUDIENCE, String.class);
    }

    @Nested
    @DisplayName("is the client id")
    class Applies {

        @ParameterizedTest
        @ValueSource(strings = {"sheriff.token.issuers.main.expected-audience",
                "sheriff.token.issuers.main.expected-access-token-audience"})
        @DisplayName("when the entry names an audience for access tokens and none for ID tokens")
        void shouldGiveClientId(String audienceKey) {
            assertEquals(Optional.of(CLIENT_ID), idTokenAudience(config(Map.of(audienceKey, API))));
        }

        @Test
        @DisplayName("when the issuer identifier of the entry is an expression that resolves to the client's issuer")
        void shouldCompareResolvedValues() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API,
                    ISSUER_IDENTIFIER, "${" + ClientRuntimeConfig.ISSUER + "}"));

            assertEquals(Optional.of(CLIENT_ID), idTokenAudience(config));
        }

        @Test
        @DisplayName("when environment variables alone give the entry")
        void shouldGiveClientIdToEntryFromEnvironment() {
            Config config = builder(Map.of(ISSUER_IDENTIFIER, ""))
                    .withSources(new EnvConfigSource(Map.of(
                            "SHERIFF_TOKEN_ISSUERS_MAIN_ISSUER_IDENTIFIER", ISSUER,
                            "SHERIFF_TOKEN_ISSUERS_MAIN_EXPECTED_AUDIENCE", API), 300))
                    .build();

            assertEquals(Optional.of(CLIENT_ID), idTokenAudience(config));
        }

        @Test
        @DisplayName("when expected-audience does not name the client beside a list of access tokens")
        void shouldGiveClientIdWhereGeneralListLacksIt() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API, ACCESS_TOKEN_AUDIENCE, API));

            assertEquals(Optional.of(CLIENT_ID), idTokenAudience(config));
        }

        @Test
        @DisplayName("and the validation extension builds the issuer with one audience per kind of token")
        void shouldReachIssuerConfig() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API,
                    JwtPropertyKeys.ISSUERS.JWKS_CONTENT.formatted(ENTRY), "{\"keys\":[]}"));

            List<IssuerConfig> issuers = new IssuerConfigResolver(config, RetryConfig.defaults(), null, null)
                    .resolveIssuerConfigs();

            assertEquals(1, issuers.size());
            IssuerConfig issuer = issuers.getFirst();
            assertAll(
                    () -> assertEquals(Set.of(CLIENT_ID), issuer.getEffectiveAudience(TokenType.ID_TOKEN)),
                    () -> assertEquals(Set.of(API), issuer.getEffectiveAudience(TokenType.ACCESS_TOKEN)));
        }
    }

    @Nested
    @DisplayName("is left as the integrator has it")
    class DoesNotApply {

        @Test
        @DisplayName("when the entry names an audience for ID tokens itself")
        void shouldKeepExplicitValue() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API, ID_TOKEN_AUDIENCE, "another-client"));

            assertEquals(Optional.of("another-client"), idTokenAudience(config));
        }

        @Test
        @DisplayName("when expected-audience names the client beside a list of access tokens, and so is the list of ID tokens")
        void shouldKeepGeneralListOfIdTokens() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID + ",mobile-client", ACCESS_TOKEN_AUDIENCE, API,
                    JwtPropertyKeys.ISSUERS.JWKS_CONTENT.formatted(ENTRY), "{\"keys\":[]}"));

            IssuerConfig issuer = new IssuerConfigResolver(config, RetryConfig.defaults(), null, null)
                    .resolveIssuerConfigs().getFirst();

            assertAll(
                    () -> assertEquals(Optional.empty(), idTokenAudience(config)),
                    () -> assertEquals(Set.of(CLIENT_ID, "mobile-client"),
                            issuer.getEffectiveAudience(TokenType.ID_TOKEN)),
                    () -> assertEquals(Set.of(API), issuer.getEffectiveAudience(TokenType.ACCESS_TOKEN)));
        }

        @Test
        @DisplayName("also when that list and the list of access tokens share a value, which fails the start")
        void shouldLeaveSharedValueToValidation() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID + "," + API, ACCESS_TOKEN_AUDIENCE, API,
                    JwtPropertyKeys.ISSUERS.JWKS_CONTENT.formatted(ENTRY), "{\"keys\":[]}"));
            IssuerConfigResolver resolver = new IssuerConfigResolver(config, RetryConfig.defaults(), null, null);

            IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                    resolver::resolveIssuerConfigs);

            assertTrue(refusal.getMessage().contains("The audience [" + API + "] of issuer"), refusal.getMessage());
        }

        @Test
        @DisplayName("when the entry names no audience at all, as an application that only logs users in has it")
        void shouldLeaveEntryWithoutAudienceAlone() {
            Config config = config(Map.of(
                    JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(ENTRY), "true"));

            assertEquals(Optional.empty(), idTokenAudience(config));
        }

        @Test
        @DisplayName("when the entry is that of another issuer")
        void shouldLeaveOtherIssuerAlone() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API,
                    ISSUER_IDENTIFIER, "https://other.example.com/realms/main"));

            assertEquals(Optional.empty(), idTokenAudience(config));
        }

        @ParameterizedTest
        @ValueSource(strings = {"", "false", "perhaps"})
        @DisplayName("when the extension is not switched on")
        void shouldLeaveSwitchedOffExtensionAlone(String enabled) {
            Map<String, String> more = new HashMap<>(Map.of(EXPECTED_AUDIENCE, API));
            more.put(BffRuntimeConfig.ENABLED, enabled);

            assertEquals(Optional.empty(), idTokenAudience(config(more)));
        }

        @ParameterizedTest
        @ValueSource(strings = {ClientRuntimeConfig.ISSUER, ClientRuntimeConfig.CLIENT_ID})
        @DisplayName("when the client is not configured")
        void shouldLeaveMissingClientAlone(String clientKey) {
            Map<String, String> more = new HashMap<>(Map.of(EXPECTED_AUDIENCE, API));
            more.put(clientKey, "");

            assertEquals(Optional.empty(), idTokenAudience(config(more)));
        }

        @Test
        @DisplayName("for every other key of the entry and of the application")
        void shouldAnswerOnlyTheIdTokenAudience() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API));

            assertAll(
                    () -> assertEquals(Optional.of(API), config.getOptionalValue(EXPECTED_AUDIENCE, String.class)),
                    () -> assertEquals(Optional.empty(),
                            config.getOptionalValue(ACCESS_TOKEN_AUDIENCE, String.class)),
                    () -> assertEquals(Optional.empty(),
                            config.getOptionalValue("another.expected-id-token-audience", String.class)));
        }
    }
}
