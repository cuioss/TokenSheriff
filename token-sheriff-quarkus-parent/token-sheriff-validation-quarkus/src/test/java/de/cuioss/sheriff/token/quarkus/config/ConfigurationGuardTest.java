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

import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ConfigurationGuard: no key and no issuer is dropped without a word")
class ConfigurationGuardTest {

    private static final String ISSUER = "keycloak";

    /** The constants of {@link JwtPropertyKeys} that are a prefix or a fragment and no key. */
    private static final Set<String> NO_KEYS = Set.of("PREFIX", "DOT_JWKS", "DOT_ENABLED", "BASE", "JWKS_BASE",
            "HTTP_BASE", "DPOP_BASE", "MULTI_KEY_PREFIX");

    /** Every key constant of {@link JwtPropertyKeys} below {@code sheriff.token.}, read by reflection. */
    static Stream<String> declaredKeys() {
        Set<String> keys = new TreeSet<>();
        collectKeys(JwtPropertyKeys.class, keys);
        return keys.stream();
    }

    private static void collectKeys(Class<?> type, Set<String> keys) {
        for (Field field : type.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers) && field.getType() == String.class
                    && !NO_KEYS.contains(field.getName())) {
                try {
                    String key = (String) field.get(null);
                    if (key.startsWith(JwtPropertyKeys.PREFIX + ".")) {
                        keys.add(key);
                    }
                } catch (IllegalAccessException e) {
                    throw new AssertionError(field.getName(), e);
                }
            }
        }
        for (Class<?> nested : type.getDeclaredClasses()) {
            collectKeys(nested, keys);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("declaredKeys")
    @DisplayName("should accept every key of JwtPropertyKeys")
    void shouldAcceptEveryDeclaredKey(String key) {
        String value;
        if (key.endsWith("enabled") || key.endsWith("-validator") || key.endsWith("-issuer")) {
            value = "true";
        } else if (JwtPropertyKeys.DPOP.PUBLIC_ORIGIN.equals(key)) {
            value = "https://resource.example.org";
        } else {
            value = "value";
        }

        assertDoesNotThrow(() -> ConfigurationGuard.check(config(Map.of(key.formatted(ISSUER), value))));
    }

    @Test
    @DisplayName("should list no key that JwtPropertyKeys does not declare")
    void shouldListDeclaredKeysOnly() {
        Set<String> declared = new TreeSet<>(declaredKeys().toList());
        Set<String> listed = new TreeSet<>(ConfigurationGuard.GLOBAL_KEYS);
        listed.addAll(ConfigurationGuard.ISSUER_KEYS);

        assertEquals(declared, listed, "a key added to JwtPropertyKeys is added to ConfigurationGuard as well");
    }

    @Test
    @DisplayName("should accept the path of a decryption key by id")
    void shouldAcceptMultiKeyPath() {
        assertDoesNotThrow(() -> ConfigurationGuard.check(config(Map.of(
                JwtPropertyKeys.JWE.MULTI_KEY_PREFIX + "key-1.path", "/etc/keys/key-1.pem"))));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "sheriff.token.issuers.keycloak.dpop.requird",
            "sheriff.token.issuers.keycloak.jwks.http.verify-hostnme",
            "sheriff.token.issuers.keycloak.expected-audience[0]",
            "sheriff.token.issuers.keycloak",
            "sheriff.token.issuer.keycloak.enabled",
            "sheriff.token.enabled",
            "sheriff.token.retry.enable",
            "sheriff.token.jwe.decryption-keys.key-1.pth",
            "sheriff.token.jwe.decryption-keys.key-1",
            "sheriff.token.parser"})
    @DisplayName("should refuse a key the extension does not know, naming it")
    void shouldRefuseUnknownKey(String name) {
        Config config = config(Map.of(name, "true"));

        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> ConfigurationGuard.check(config));

        assertEquals("Unknown Token-Sheriff property [" + name + "]. The extension knows no such key, so the value"
                + " would be ignored. Correct the spelling or remove it.", refusal.getMessage());
    }

    @Test
    @DisplayName("should name every unknown key at once")
    void shouldNameEveryUnknownKey() {
        Config config = config(Map.of("sheriff.token.b", "1", "sheriff.token.a", "2"));

        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> ConfigurationGuard.check(config));

        assertTrue(refusal.getMessage().startsWith("Unknown Token-Sheriff properties [sheriff.token.a, sheriff.token.b]."),
                refusal.getMessage());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "sheriff.token.issuers.\"idp.example\".enabled",
            "sheriff.token.issuers.\"idp\".enabled",
            "sheriff.token.jwe.decryption-keys.\"key.1\".path"})
    @DisplayName("should refuse a quoted name segment instead of cutting it at the first dot")
    void shouldRefuseQuotedSegment(String name) {
        Config config = config(Map.of(name, "true"));

        IllegalStateException refusal = assertThrows(IllegalStateException.class, () -> ConfigurationGuard.check(config));

        assertAll(
                () -> assertTrue(refusal.getMessage().contains(name), refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains("quoted name segment"), refusal.getMessage()));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "SHERIFF_TOKEN_ISSUERS_KEYCLOAK_ENABLED",
            "SHERIFF_TOKEN_ISSUERS_KEYCLOAK_DPOP_REQUIRED",
            "SHERIFF_TOKEN_UNKNOWN",
            "sheriff.bff.anything",
            "quarkus.log.category.\"de.cuioss.sheriff.token\".level",
            "%dev.sheriff.token.unknown"})
    @DisplayName("should leave a name alone that is not a dotted name below sheriff.token.")
    void shouldNotRefuseOtherNames(String name) {
        assertDoesNotThrow(() -> ConfigurationGuard.check(config(Map.of(name, "true"))));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            JwtPropertyKeys.KEYCLOAK.DEFAULT_ROLES_MAPPER_ENABLED,
            JwtPropertyKeys.KEYCLOAK.DEFAULT_GROUPS_MAPPER_ENABLED,
            JwtPropertyKeys.HEALTH.JWKS.REPORT_EXTERNAL_VALIDATOR,
            JwtPropertyKeys.HEALTH.JWKS.DISCLOSE_ISSUER,
            JwtPropertyKeys.RETRY.ENABLED,
            JwtPropertyKeys.ACCESSLOG.ENABLED,
            "sheriff.token.issuers.keycloak.enabled"})
    @DisplayName("should refuse a mistyped boolean that a bean would read only later")
    void shouldRefuseMistypedBoolean(String key) {
        for (String value : new String[]{"ture", "\"true\"", "enabled"}) {
            Config config = config(Map.of(key, value));

            IllegalStateException refusal = assertThrows(IllegalStateException.class,
                    () -> ConfigurationGuard.check(config), value);

            assertTrue(refusal.getMessage().startsWith("Property '" + key + "' must be 'true' or 'false', but was '"),
                    refusal.getMessage());
        }
    }

    @ParameterizedTest(name = "public-origin={0}")
    @ValueSource(strings = {"https://api.example.com/app", "https://user:secret@api.example.com", "ftp://api.example.com",
            "host.invalid", "https://api.example.com:65536", "https://api.example.com?x=1", "https://api.example.com#top", "https://exa mple.com"})
    @DisplayName("Should refuse a public origin that is no origin, without repeating the value")
    void shouldRefuseInvalidPublicOrigin(String value) {
        Config config = config(Map.of(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN, value));

        IllegalStateException refusal = assertThrows(IllegalStateException.class,
                () -> ConfigurationGuard.check(config));

        assertAll(
                () -> assertTrue(refusal.getMessage().contains(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN), refusal.getMessage()),
                () -> assertFalse(refusal.getMessage().contains(value), "the value may hold user information"));
    }

    @Test
    @DisplayName("Should give a public origin without blanks and trailing slash, and nothing for a blank value")
    void shouldNormalisePublicOrigin() {
        assertAll(
                () -> assertEquals(Optional.of("https://api.example.com:8443"),
                        ConfigurationGuard.checkedPublicOrigin(" https://api.example.com:8443/ ")),
                () -> assertEquals(Optional.empty(), ConfigurationGuard.checkedPublicOrigin("  ")),
                () -> assertEquals(Optional.of("https://api.example.com:65535"),
                        ConfigurationGuard.checkedPublicOrigin("https://api.example.com:65535")),
                () -> assertDoesNotThrow(() -> ConfigurationGuard
                        .check(config(Map.of(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN, "http://[::1]:8080")))));
    }

    @Test
    @DisplayName("Should refuse port 0 as public origin: no request arrives at it, so no proof can match")
    void shouldRefusePortZeroAsPublicOrigin() {
        IllegalStateException refusal = assertThrows(IllegalStateException.class,
                () -> ConfigurationGuard.checkedPublicOrigin("https://api.example.com:0"));

        assertTrue(refusal.getMessage().contains(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN), refusal.getMessage());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"https://api.example.com", "https://api.example.com:1", "https://api.example.com:65535"})
    @DisplayName("Should accept a public origin without a port and with a port from 1 to 65535")
    void shouldAcceptPublicOriginWithoutPortAndWithPortInRange(String origin) {
        assertEquals(Optional.of(origin), ConfigurationGuard.checkedPublicOrigin(origin));
    }

    @ParameterizedTest(name = "{1} listed as {0}")
    @CsvSource({"sheriff.token.retry.max.attempts, SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS",
            "sheriff.token.issuers.keycloak.jwks.http.well.known.url, SHERIFF_TOKEN_ISSUERS_KEYCLOAK_JWKS_HTTP_WELL_KNOWN_URL",
            "sheriff.token.issuers.my.idp.jwks.http.well.known.url, SHERIFF_TOKEN_ISSUERS_MY_IDP_JWKS_HTTP_WELL_KNOWN_URL",
            "sheriff.token.dpop.public.origin, sheriff_token_dpop_public_origin"})
    @DisplayName("Should accept a known key in the spelling its environment variable is listed with")
    void shouldAcceptEnvironmentSpelling(String listed, String variable) {
        Config config = config(Map.of(listed, "https://resource.example.org"));

        assertDoesNotThrow(() -> ConfigurationGuard.check(config, Set.of(variable)));
    }

    @Test
    @DisplayName("Should refuse the dotted spelling of a dashed key when no environment variable gives it")
    void shouldRefuseEnvironmentSpellingWithoutVariable() {
        Config config = config(Map.of("sheriff.token.retry.max.attempts", "3"));
        Set<String> otherVariables = Set.of("PATH", "SHERIFF_TOKEN_RETRY_ENABLED");

        IllegalStateException refusal = assertThrows(IllegalStateException.class,
                () -> ConfigurationGuard.check(config, otherVariables));

        assertTrue(refusal.getMessage().contains("sheriff.token.retry.max.attempts"), refusal.getMessage());
    }

    @ParameterizedTest(name = "{1}")
    @CsvSource({"sheriff.token.retry.max.attemps, SHERIFF_TOKEN_RETRY_MAX_ATTEMPS",
            "sheriff.token.issuers.keycloak.dpop.requird, SHERIFF_TOKEN_ISSUERS_KEYCLOAK_DPOP_REQUIRD",
            "sheriff.token.issuers.dpop.required, SHERIFF_TOKEN_ISSUERS_DPOP_REQUIRED"})
    @DisplayName("Should refuse an environment variable that names no key")
    void shouldRefuseUnknownEnvironmentVariable(String listed, String variable) {
        Config config = config(Map.of(listed, "true"));
        Set<String> variables = Set.of(variable);

        assertThrows(IllegalStateException.class, () -> ConfigurationGuard.check(config, variables));
    }

    private static Config config(Map<String, String> settings) {
        return new TestConfig(new HashMap<>(settings));
    }
}
