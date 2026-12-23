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
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The checks {@link BffConfigMapper} gained with the request-side behaviour: the {@code openid} scope a login
 * needs, and the {@code sheriff.bff.csrf.*} keys of {@code BFF-4}.
 */
@DisplayName("BffConfigMapper: the openid scope and the CSRF keys")
class BffConfigMapperRequestSideTest {

    private static Config enabled(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, "https://issuer.example.com");
        properties.put(ClientRuntimeConfig.CLIENT_ID, "bff-client");
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "bff-client-secret-for-tests");
        properties.put(ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback");
        properties.put(ClientRuntimeConfig.SCOPES, "openid");
        properties.putAll(more);
        properties.values().removeIf(String::isEmpty);
        return new SmallRyeConfigBuilder().withDefaultValues(properties).build();
    }

    @Nested
    @DisplayName("The openid scope")
    class OpenidScope {

        @ParameterizedTest(name = "scopes \"{0}\"")
        @ValueSource(strings = {"", "profile", "profile,email", "OpenID"})
        @DisplayName("refuses the start when the client's scopes lack openid, naming the key")
        void shouldRefuseScopesWithoutOpenid(String scopes) {
            Config config = enabled(Map.of(ClientRuntimeConfig.SCOPES, scopes));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains(ClientRuntimeConfig.SCOPES), failure.getMessage());
        }

        @ParameterizedTest(name = "scopes \"{0}\"")
        @ValueSource(strings = {"openid", "profile,openid,email"})
        @DisplayName("accepts scopes that hold openid")
        void shouldAcceptScopesWithOpenid(String scopes) {
            Config config = enabled(Map.of(ClientRuntimeConfig.SCOPES, scopes));

            assertDoesNotThrow(() -> BffConfigMapper.validate(config));
        }

        @Test
        @DisplayName("does not ask for the scope while the extension is switched off")
        void shouldNotAskWhileOff() {
            Config config = new SmallRyeConfigBuilder().withDefaultValues(Map.of(
                    ClientRuntimeConfig.ISSUER, "https://issuer.example.com",
                    ClientRuntimeConfig.CLIENT_ID, "plain-client")).build();

            assertDoesNotThrow(() -> BffConfigMapper.validate(config));
        }
    }

    @Nested
    @DisplayName("The CSRF keys")
    class Csrf {

        @Test
        @DisplayName("trusts the origin of the redirect URI and enables no anti-CSRF token by default")
        void shouldDefault() {
            BffSettings.Csrf csrf = BffConfigMapper.map(enabled(Map.of())).csrf();

            assertAll(
                    () -> assertEquals(Set.of("https://app.example.com"), csrf.trustedOrigins()),
                    () -> assertFalse(csrf.token()));
        }

        @Test
        @DisplayName("adds the configured origins, in their serialized form, and enables the token")
        void shouldMapConfiguredKeys() {
            BffSettings.Csrf csrf = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.CSRF_TRUSTED_ORIGINS, "https://Admin.Example.com,https://app.example.com:8443",
                    BffRuntimeConfig.CSRF_TOKEN_ENABLED, "true"))).csrf();

            assertAll(
                    () -> assertEquals(Set.of("https://app.example.com", "https://admin.example.com",
                            "https://app.example.com:8443"), csrf.trustedOrigins()),
                    () -> assertTrue(csrf.token()));
        }

        @Test
        @DisplayName("names the origin of a redirect URI on a default port without the port")
        void shouldDropDefaultPort() {
            BffSettings.Csrf csrf = BffConfigMapper.map(enabled(Map.of(
                    ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com:443/auth/callback"))).csrf();

            assertEquals(Set.of("https://app.example.com"), csrf.trustedOrigins());
        }

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"https://app example.com", "app.example.com", "https://app.example.com/path", "https://app.example.com/",
                "https://app.example.com?x=1", "https://app.example.com#top", "https://user@app.example.com",
                "ftp://app.example.com", "http://app.example.com", "https://", "https:app.example.com", "null", "*",
                "not a uri"})
        @DisplayName("refuses a trusted origin that is no https origin, naming the key")
        void shouldRefuseInvalidOrigin(String origin) {
            Config config = enabled(Map.of(BffRuntimeConfig.CSRF_TRUSTED_ORIGINS, origin));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.map(config));

            assertTrue(failure.getMessage().contains(BffRuntimeConfig.CSRF_TRUSTED_ORIGINS), failure.getMessage());
        }

        @Test
        @DisplayName("accepts an http origin only together with allow-insecure-http")
        void shouldAcceptHttpOriginOnlyWhenAllowed() {
            BffSettings.Csrf csrf = BffConfigMapper.map(enabled(Map.of(
                    ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true",
                    ClientRuntimeConfig.ISSUER, "http://localhost:8080/realms/test",
                    ClientRuntimeConfig.REDIRECT_URI, "http://localhost:8081/auth/callback",
                    BffRuntimeConfig.CSRF_TRUSTED_ORIGINS, "http://localhost:3000"))).csrf();

            assertEquals(Set.of("http://localhost:8081", "http://localhost:3000"), csrf.trustedOrigins());
        }

        @Test
        @DisplayName("knows no key that switches the check off")
        void shouldOfferNoDisableKey() {
            assertTrue(BffRuntimeConfig.KNOWN_KEYS.stream().filter(key -> key.contains("csrf"))
                            .allMatch(Set.of(BffRuntimeConfig.CSRF_TRUSTED_ORIGINS,
                                    BffRuntimeConfig.CSRF_TOKEN_ENABLED)::contains),
                    "the only CSRF keys add an origin or the second proof");
            Config config = enabled(Map.of("sheriff.bff.csrf.enabled", "false"));

            assertThrows(IllegalStateException.class, () -> BffConfigMapper.validate(config));
        }
    }
}
