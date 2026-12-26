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

import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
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

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The client id is no audience of bearer tokens ({@code BFF-12}): the start is refused when the audience list
 * of access tokens of the login's issuer entry holds it, unless the integrator accepts that.
 */
@DisplayName("The client id as an audience of bearer tokens")
class LoginIssuerAudienceTest {

    private static final String ISSUER = "https://idp.example.com/realms/main";
    private static final String CLIENT_ID = "my-client";
    private static final String API = "https://api";
    private static final String ENTRY = "main";

    private static final String ENABLED = JwtPropertyKeys.ISSUERS.ENABLED.formatted(ENTRY);
    private static final String ISSUER_IDENTIFIER = JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(ENTRY);
    private static final String EXPECTED_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ENTRY);
    private static final String ACCESS_TOKEN_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE
            .formatted(ENTRY);
    private static final String SHARED_ALLOWED = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED
            .formatted(ENTRY);

    /** A switched-on extension whose login issuer has the entry {@code main}, plus {@code more}; an empty value removes a key. */
    private static SmallRyeConfigBuilder builder(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, ISSUER);
        properties.put(ClientRuntimeConfig.CLIENT_ID, CLIENT_ID);
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "bff-client-secret-for-tests");
        properties.put(ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback");
        properties.put(ClientRuntimeConfig.SCOPES, "openid");
        properties.put(ENABLED, "true");
        properties.put(ISSUER_IDENTIFIER, ISSUER);
        properties.putAll(more);
        properties.values().removeIf(String::isEmpty);
        return new SmallRyeConfigBuilder().addDefaultInterceptors().addDiscoveredInterceptors()
                .withDefaultValues(properties);
    }

    private static Config config(Map<String, String> more) {
        return builder(more).build();
    }

    /** The entry {@code main} given by environment variables alone, with {@code audiences} expected of every token. */
    private static Config configWithEntryFromEnvironment(String audiences) {
        Map<String, String> environment = Map.of(
                "SHERIFF_TOKEN_ISSUERS_MAIN_ENABLED", "true",
                "SHERIFF_TOKEN_ISSUERS_MAIN_ISSUER_IDENTIFIER", ISSUER,
                "SHERIFF_TOKEN_ISSUERS_MAIN_EXPECTED_AUDIENCE", audiences);
        Map<String, String> noDottedEntry = Map.of(ENABLED, "", ISSUER_IDENTIFIER, "");
        return builder(noDottedEntry).withSources(new EnvConfigSource(environment, 300)).build();
    }

    private static String refusal(Config config) {
        return assertThrows(IllegalStateException.class, () -> BffConfigMapper.validate(config)).getMessage();
    }

    @Nested
    @DisplayName("fails the start")
    class Refused {

        @Test
        @DisplayName("for expected-audience=my-client,https://api, naming the setting and the ways out")
        void shouldRefuseClientIdBesideApi() {
            String message = refusal(config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID + "," + API)));

            assertAll(
                    () -> assertTrue(message.contains("'" + EXPECTED_AUDIENCE + "'"), message),
                    () -> assertTrue(message.contains("'" + ClientRuntimeConfig.CLIENT_ID + "'"), message),
                    () -> assertTrue(message.contains("Remove the client id from the list"), message),
                    () -> assertTrue(message.contains("'" + SHARED_ALLOWED + "=true'"), message));
        }

        @Test
        @DisplayName("and tells an application that takes no bearer tokens which setting takes the place of the list")
        void shouldNameSettingOfLoginOnlyApplication() {
            String message = refusal(config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID)));

            assertTrue(message.contains("An application that takes no bearer tokens sets '"
                    + JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(ENTRY)
                    + "=true' in place of the list; one that takes them must not"), message);
        }

        @Test
        @DisplayName("when the list names the client id by an expression")
        void shouldRefuseExpression() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, "${" + ClientRuntimeConfig.CLIENT_ID + "}," + API));

            assertTrue(refusal(config).contains(EXPECTED_AUDIENCE));
        }

        @Test
        @DisplayName("when environment variables alone give the entry")
        void shouldRefuseEntryFromEnvironment() {
            assertTrue(refusal(configWithEntryFromEnvironment(CLIENT_ID + "," + API)).contains(EXPECTED_AUDIENCE));
        }

        @ParameterizedTest
        @ValueSource(strings = {"my-client", " my-client , https://api", "https://api,my-client"})
        @DisplayName("wherever the client id stands in the list")
        void shouldRefuseAnyPosition(String audiences) {
            assertTrue(refusal(config(Map.of(EXPECTED_AUDIENCE, audiences))).contains(EXPECTED_AUDIENCE));
        }

        @Test
        @DisplayName("for the list of access tokens, which takes the place of expected-audience")
        void shouldRefuseAccessTokenList() {
            String message = refusal(config(Map.of(EXPECTED_AUDIENCE, API,
                    ACCESS_TOKEN_AUDIENCE, API + "," + CLIENT_ID)));

            assertTrue(message.contains("'" + ACCESS_TOKEN_AUDIENCE + "'"), message);
        }

        @Test
        @DisplayName("also beside audience-validation-disabled=true: a list that is set is checked")
        void shouldRefuseBesideDisabledAudienceValidation() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID,
                    JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(ENTRY), "true"));

            assertTrue(refusal(config).contains(EXPECTED_AUDIENCE));
        }

        @Test
        @DisplayName("also when the integrator names another audience for ID tokens")
        void shouldRefuseBesideExplicitIdTokenAudience() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID + "," + API,
                    JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE.formatted(ENTRY), "another-client"));

            assertTrue(refusal(config).contains(EXPECTED_AUDIENCE));
        }

        @ParameterizedTest
        @ValueSource(strings = {"false", "perhaps"})
        @DisplayName("while the switch does not read as true")
        void shouldRefuseWithSwitchOff(String allowed) {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID + "," + API, SHARED_ALLOWED, allowed));

            assertTrue(refusal(config).contains(EXPECTED_AUDIENCE));
        }
    }

    @Nested
    @DisplayName("lets the application start")
    class Accepted {

        @Test
        @DisplayName("with the switch set, and names the entry for the warning")
        void shouldAcceptWithSwitch() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID + "," + API, SHARED_ALLOWED, "true"));

            assertAll(
                    () -> assertDoesNotThrow(() -> BffConfigMapper.validate(config)),
                    () -> assertEquals(List.of(ENTRY), BffConfigMapper.entriesAcceptingClientIdOfBearerTokens(config)));
        }

        @Test
        @DisplayName("with the audience of the API alone, and names no entry")
        void shouldAcceptApiAlone() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API));

            assertAll(
                    () -> assertDoesNotThrow(() -> BffConfigMapper.validate(config)),
                    () -> assertEquals(List.of(), BffConfigMapper.entriesAcceptingClientIdOfBearerTokens(config)));
        }

        @Test
        @DisplayName("with the switch set although the list does not hold the client id, and names no entry")
        void shouldNotWarnWithoutSharedValue() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, API, SHARED_ALLOWED, "true"));

            assertEquals(List.of(), BffConfigMapper.entriesAcceptingClientIdOfBearerTokens(config));
        }

        @Test
        @DisplayName("when a list of access tokens without the client id takes the place of expected-audience")
        void shouldReadTheListThatApplies() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID, ACCESS_TOKEN_AUDIENCE, API));

            assertDoesNotThrow(() -> BffConfigMapper.validate(config));
        }

        @Test
        @DisplayName("when it only logs users in: no audience list, audience-validation-disabled=true")
        void shouldAcceptLoginOnly() {
            Config config = config(Map.of(
                    JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(ENTRY), "true"));

            assertDoesNotThrow(() -> BffConfigMapper.validate(config));
        }

        @Test
        @DisplayName("when the entry that holds the client id is that of another issuer")
        void shouldIgnoreOtherIssuer() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID,
                    ISSUER_IDENTIFIER, "https://other.example.com/realms/main"));

            assertDoesNotThrow(() -> BffConfigMapper.validate(config));
        }

        @Test
        @DisplayName("when the entry that holds the client id is not enabled")
        void shouldIgnoreDisabledEntry() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, CLIENT_ID, ENABLED, "false"));

            assertDoesNotThrow(() -> BffConfigMapper.validate(config));
        }

        @Test
        @DisplayName("when the extension is not switched on, and names no entry")
        void shouldIgnoreSwitchedOffExtension() {
            Map<String, String> more = new HashMap<>(Map.of(EXPECTED_AUDIENCE, CLIENT_ID, SHARED_ALLOWED, "true"));
            more.put(BffRuntimeConfig.ENABLED, "");
            Config config = config(more);

            assertAll(
                    () -> assertDoesNotThrow(() -> BffConfigMapper.validate(config)),
                    () -> assertEquals(List.of(), BffConfigMapper.entriesAcceptingClientIdOfBearerTokens(config)));
        }
    }
}
