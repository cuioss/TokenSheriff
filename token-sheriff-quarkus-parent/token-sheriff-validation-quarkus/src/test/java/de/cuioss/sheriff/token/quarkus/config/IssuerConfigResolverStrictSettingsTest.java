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
package de.cuioss.sheriff.token.quarkus.config;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * A setting of an issuer that says something else than it seems to stops the start: a boolean that is
 * neither {@code true} nor {@code false}, more than one source of keys, a list of client ids without a
 * client, and an audience list beside the switch that turns the audience check off.
 */
@DisplayName("IssuerConfigResolver: settings that would switch a check off without a word")
class IssuerConfigResolverStrictSettingsTest {

    private static final String ISSUER = "test";

    private static final List<String> BOOLEANS = List.of(
            JwtPropertyKeys.ISSUERS.ENABLED,
            JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED,
            JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED,
            JwtPropertyKeys.ISSUERS.CLAIM_SUB_OPTIONAL,
            JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_AUDIENCE_OPTIONAL,
            JwtPropertyKeys.ISSUERS.DPOP_ENABLED,
            JwtPropertyKeys.ISSUERS.DPOP_REQUIRED,
            JwtPropertyKeys.ISSUERS.ALLOW_INSECURE_HTTP,
            JwtPropertyKeys.ISSUERS.VERIFY_HOSTNAME,
            JwtPropertyKeys.ISSUERS.ALLOW_LOOPBACK_EGRESS,
            JwtPropertyKeys.ISSUERS.INITIAL_LOAD_RETRY);

    private static final Map<String, String> SOURCE_VALUES = Map.of(
            JwtPropertyKeys.ISSUERS.JWKS_URL, "https://example.com/jwks",
            JwtPropertyKeys.ISSUERS.WELL_KNOWN_URL, "https://example.com/.well-known/openid-configuration",
            JwtPropertyKeys.ISSUERS.JWKS_FILE_PATH, "/etc/keys/jwks.json",
            JwtPropertyKeys.ISSUERS.JWKS_CONTENT, "{\"keys\":[]}");

    static Stream<Arguments> mistypedBooleans() {
        return BOOLEANS.stream().flatMap(template -> Stream.of("ture", "\"true\"", "enabled", "1", "yes")
                .map(value -> Arguments.of(template, value)));
    }

    static Stream<Arguments> validBooleans() {
        return BOOLEANS.stream().flatMap(template -> Stream.of("true", "false", "TRUE", " false ")
                .map(value -> Arguments.of(template, value)));
    }

    static Stream<Arguments> keySourcePairs() {
        List<String> sources = JwtPropertyKeys.ISSUERS.KEY_SOURCES;
        Stream.Builder<Arguments> pairs = Stream.builder();
        for (int first = 0; first < sources.size(); first++) {
            for (int second = first + 1; second < sources.size(); second++) {
                pairs.add(Arguments.of(sources.get(first), sources.get(second)));
            }
        }
        return pairs.build();
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("mistypedBooleans")
    @DisplayName("should refuse a boolean that is neither true nor false, naming the property")
    void shouldRefuseMistypedBoolean(String template, String value) {
        Map<String, String> settings = issuerWithDpop();
        settings.put(key(template), value);

        IllegalStateException refusal = assertThrows(IllegalStateException.class, resolver(settings)::resolveIssuerConfigs);

        assertTrue(refusal.getMessage().contains("Property '" + key(template) + "' must be 'true' or 'false'"),
                refusal.getMessage());
    }

    @ParameterizedTest(name = "{0} = {1}")
    @MethodSource("validBooleans")
    @DisplayName("should read true and false in any letter case and with blanks around")
    void shouldReadValidBoolean(String template, String value) {
        Map<String, String> settings = issuerWithDpop();
        settings.put(key(template), value);
        boolean configured = Boolean.parseBoolean(value.trim());
        if (JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.equals(template) && configured) {
            settings.remove(key(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE));
        }
        if (JwtPropertyKeys.ISSUERS.DPOP_ENABLED.equals(template) && !configured) {
            settings.remove(key(JwtPropertyKeys.ISSUERS.DPOP_REQUIRED));
        }
        if (JwtPropertyKeys.ISSUERS.ENABLED.equals(template) && !configured) {
            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    resolver(settings)::resolveIssuerConfigs);
            assertEquals("No enabled issuer configurations found", refusal.getMessage());
            return;
        }

        List<IssuerConfig> issuers = resolver(settings).resolveIssuerConfigs();

        assertEquals(1, issuers.size());
    }

    @Test
    @DisplayName("should require DPoP when dpop.required is true, and refuse 'ture' instead of reading it as false")
    void shouldNotReadMistypedDpopRequiredAsFalse() {
        Map<String, String> settings = issuerWithDpop();
        assertTrue(resolver(settings).resolveIssuerConfigs().getFirst().getDpopConfig().isRequired(),
                "the control: dpop.required=true requires DPoP");
        settings.put(key(JwtPropertyKeys.ISSUERS.DPOP_REQUIRED), "ture");

        assertThrows(IllegalStateException.class, resolver(settings)::resolveIssuerConfigs,
                "a mistyped value must not start the application with DPoP not required");
    }

    @ParameterizedTest(name = "{0} with {1}")
    @MethodSource("keySourcePairs")
    @DisplayName("should refuse two sources of keys, naming both properties")
    void shouldRefuseTwoKeySources(String firstTemplate, String secondTemplate) {
        Map<String, String> settings = issuerWithoutKeySource();
        settings.put(key(firstTemplate), SOURCE_VALUES.get(firstTemplate));
        settings.put(key(secondTemplate), SOURCE_VALUES.get(secondTemplate));

        IllegalStateException refusal = assertThrows(IllegalStateException.class, resolver(settings)::resolveIssuerConfigs);

        assertAll(
                () -> assertTrue(refusal.getMessage().contains("more than one source of its keys"), refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains(key(firstTemplate)), refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains(key(secondTemplate)), refusal.getMessage()));
    }

    @Test
    @DisplayName("should accept each source of keys on its own")
    void shouldAcceptOneKeySource() {
        for (String template : List.of(JwtPropertyKeys.ISSUERS.JWKS_URL, JwtPropertyKeys.ISSUERS.WELL_KNOWN_URL,
                JwtPropertyKeys.ISSUERS.JWKS_CONTENT)) {
            Map<String, String> settings = issuerWithoutKeySource();
            settings.put(key(template), SOURCE_VALUES.get(template));

            assertEquals(1, resolver(settings).resolveIssuerConfigs().size(), template);
        }
    }

    @ParameterizedTest(name = "expected-client-id = \"{0}\"")
    @MethodSource("clientIdListsWithoutClient")
    @DisplayName("should refuse a list of client ids that names no client")
    void shouldRefuseClientIdListWithoutClient(String value) {
        Map<String, String> settings = issuer();
        settings.put(key(JwtPropertyKeys.ISSUERS.EXPECTED_CLIENT_ID), value);

        IllegalStateException refusal = assertThrows(IllegalStateException.class, resolver(settings)::resolveIssuerConfigs);

        assertTrue(refusal.getMessage().contains("Property '" + key(JwtPropertyKeys.ISSUERS.EXPECTED_CLIENT_ID)
                + "' is set and names no value"), refusal.getMessage());
    }

    static Stream<String> clientIdListsWithoutClient() {
        return Stream.of(",", " , ,", " ");
    }

    @Test
    @DisplayName("should read a list of client ids")
    void shouldReadClientIds() {
        Map<String, String> settings = issuer();
        settings.put(key(JwtPropertyKeys.ISSUERS.EXPECTED_CLIENT_ID), "first, second,");

        assertEquals(Set.of("first", "second"),
                resolver(settings).resolveIssuerConfigs().getFirst().getExpectedClientId());
    }

    @Test
    @DisplayName("should refuse expected-audience beside audience-validation-disabled=true, naming both")
    void shouldRefuseAudienceBesideDisabledCheck() {
        Map<String, String> settings = issuer();
        settings.put(key(JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED), "true");

        IllegalStateException refusal = assertThrows(IllegalStateException.class, resolver(settings)::resolveIssuerConfigs);

        assertAll(
                () -> assertTrue(refusal.getMessage().contains(key(JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED)),
                        refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains(key(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE)),
                        refusal.getMessage()));
    }

    @Test
    @DisplayName("should accept expected-audience beside audience-validation-disabled=false")
    void shouldAcceptAudienceBesideEnabledCheck() {
        Map<String, String> settings = issuer();
        settings.put(key(JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED), "false");

        assertEquals(Set.of("api"), resolver(settings).resolveIssuerConfigs().getFirst().getExpectedAudience());
    }

    @Test
    @DisplayName("should accept a list per kind of token beside audience-validation-disabled=true")
    void shouldAcceptListPerKindBesideDisabledCheck() {
        Map<String, String> settings = issuer();
        settings.remove(key(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE));
        settings.put(key(JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE), "api");
        settings.put(key(JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED), "true");

        assertEquals(1, resolver(settings).resolveIssuerConfigs().size(),
                "the combination is sanctioned: the list of the kind is applied and a WARN says so");
    }

    private static String key(String template) {
        return template.formatted(ISSUER);
    }

    private static Map<String, String> issuerWithoutKeySource() {
        Map<String, String> settings = new HashMap<>();
        settings.put(key(JwtPropertyKeys.ISSUERS.ENABLED), "true");
        settings.put(key(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER), "https://example.com");
        settings.put(key(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE), "api");
        return settings;
    }

    private static Map<String, String> issuer() {
        Map<String, String> settings = issuerWithoutKeySource();
        settings.put(key(JwtPropertyKeys.ISSUERS.JWKS_URL), SOURCE_VALUES.get(JwtPropertyKeys.ISSUERS.JWKS_URL));
        return settings;
    }

    private static Map<String, String> issuerWithDpop() {
        Map<String, String> settings = issuer();
        settings.put(key(JwtPropertyKeys.ISSUERS.DPOP_ENABLED), "true");
        settings.put(key(JwtPropertyKeys.ISSUERS.DPOP_REQUIRED), "true");
        return settings;
    }

    private static IssuerConfigResolver resolver(Map<String, String> settings) {
        return new IssuerConfigResolver(new TestConfig(settings), RetryConfig.defaults(), null, null);
    }
}
