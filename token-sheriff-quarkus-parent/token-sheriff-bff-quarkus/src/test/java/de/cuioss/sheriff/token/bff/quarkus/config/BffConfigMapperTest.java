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

import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.ParMode;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationLimits;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionInfoClaimFilter;
import de.cuioss.sheriff.token.session.SessionStepUpLimits;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The configuration of {@code BFF-8}: the defaults, every limit checked when the configuration is mapped, a
 * key whose feature is absent refused, and a key the extension does not know refused.
 */
@DisplayName("BFF configuration mapping and boot validation")
class BffConfigMapperTest {

    private static final String ISSUER = "https://issuer.example.com";

    /** A switched-on extension over a shared-secret client, plus {@code more}; an empty value removes a key. */
    private static Config enabled(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, ISSUER);
        properties.put(ClientRuntimeConfig.CLIENT_ID, "bff-client");
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "bff-client-secret-for-tests");
        properties.put(ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback");
        properties.put(ClientRuntimeConfig.SCOPES, "openid");
        properties.putAll(more);
        properties.values().removeIf(String::isEmpty);
        return config(properties);
    }

    private static Config config(Map<String, String> properties) {
        return new SmallRyeConfigBuilder().withDefaultValues(properties).build();
    }

    @Nested
    @DisplayName("Defaults")
    class Defaults {

        private final BffSettings settings = BffConfigMapper.map(enabled(Map.of()));

        @Test
        @DisplayName("serves under /auth with the session-info view at /auth/session")
        void shouldDefaultPaths() {
            BffSettings.Paths paths = settings.paths();

            assertAll(
                    () -> assertEquals("/auth", paths.root()),
                    () -> assertEquals("/auth/login", paths.login()),
                    () -> assertEquals("/auth/callback", paths.callback()),
                    () -> assertEquals("/auth/logout", paths.logout()),
                    () -> assertEquals("/auth/backchannel-logout", paths.backChannelLogout()),
                    () -> assertEquals("/auth/step-up", paths.stepUp()),
                    () -> assertEquals("/auth/step-up/return", paths.stepUpReturn()),
                    () -> assertEquals("/auth/session", paths.sessionInfo()));
        }

        @Test
        @DisplayName("names the session cookie __Host-sheriff-session with SameSite=Lax")
        void shouldDefaultSessionCookie() {
            assertEquals(new BffSettings.SessionCookie("__Host-sheriff-session", ServerSessionCookieBinding.SameSite.LAX),
                    settings.sessionCookie());
            assertFalse(settings.navigatesByPage());
        }

        @Test
        @DisplayName("takes the limits of the session module and of the pending-login store")
        void shouldDefaultLimits() {
            SessionConfiguration session = settings.limits().session();

            assertAll(
                    () -> assertEquals(SessionConfiguration.DEFAULT_LIFETIME, session.getLifetime()),
                    () -> assertEquals(SessionConfiguration.DEFAULT_IDLE_TIMEOUT, session.getIdleTimeout()),
                    () -> assertEquals(SessionConfiguration.DEFAULT_MAX_SESSIONS, session.getMaxSessions()),
                    () -> assertEquals(SessionConfiguration.DEFAULT_MAX_SESSIONS_PER_SUBJECT,
                            session.getMaxSessionsPerSubject()),
                    () -> assertEquals(PendingAuthorizationLimits.defaults(), settings.limits().pendingLogin()),
                    () -> assertEquals(Optional.empty(), settings.limits().stepUpSettings()));
        }

        @Test
        @DisplayName("uses PAR where the provider offers it and neither DPoP nor private_key_jwt")
        void shouldDefaultFlow() {
            assertEquals(new BffSettings.Flow(ParMode.AUTO, false, null), settings.flow());
            assertEquals(Optional.empty(), settings.flow().privateKeyJwtSettings());
        }

        @Test
        @DisplayName("builds no end-session redirect and serves no back-channel logout")
        void shouldDefaultLogout() {
            assertNull(settings.logout().postLogoutRedirectUri());
            assertEquals(Optional.empty(), settings.logout().backChannelSettings());
        }

        @Test
        @DisplayName("discloses no claim through the session-info view")
        void shouldDefaultSessionInfoClaims() {
            assertEquals(new SessionInfoClaimFilter(List.of(), List.of()), settings.sessionInfoClaims());
        }
    }

    @Nested
    @DisplayName("Configured values")
    class Configured {

        @Test
        @DisplayName("maps every key of the session, the cookie and the pending-login store")
        void shouldMapSessionKeys() {
            BffSettings settings = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.ROOT_PATH, "/bff/v1",
                    BffRuntimeConfig.SESSION_INFO_PATH, "/api/me",
                    BffRuntimeConfig.SESSION_COOKIE_NAME, "__Host-app",
                    BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "STRICT",
                    BffRuntimeConfig.SESSION_LIFETIME, "PT8H",
                    BffRuntimeConfig.SESSION_IDLE_TIMEOUT, "PT15M",
                    BffRuntimeConfig.SESSION_MAX_SESSIONS, "500",
                    BffRuntimeConfig.SESSION_MAX_SESSIONS_PER_SUBJECT, "3")));
            BffSettings.Limits limits = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.PENDING_LOGIN_LIFETIME, "PT2M",
                    BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, "8",
                    BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL, "200"))).limits();

            SessionConfiguration session = settings.limits().session();
            assertAll(
                    () -> assertEquals(new BffSettings.Paths("/bff/v1", "/api/me", false, false), settings.paths()),
                    () -> assertEquals(new BffSettings.SessionCookie("__Host-app",
                            ServerSessionCookieBinding.SameSite.STRICT), settings.sessionCookie()),
                    () -> assertTrue(settings.navigatesByPage()),
                    () -> assertEquals(Duration.ofHours(8), session.getLifetime()),
                    () -> assertEquals(Duration.ofMinutes(15), session.getIdleTimeout()),
                    () -> assertEquals(500, session.getMaxSessions()),
                    () -> assertEquals(3, session.getMaxSessionsPerSubject()),
                    () -> assertEquals(new PendingAuthorizationLimits(Duration.ofMinutes(2), 8, 200),
                            limits.pendingLogin()));
        }

        @Test
        @DisplayName("maps the step-up keys when the step-up is switched on")
        void shouldMapStepUpKeys() {
            BffSettings.StepUp defaults = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.STEP_UP_ENABLED, "true"))).limits().stepUpSettings().orElseThrow();
            BffSettings.StepUp configured = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.STEP_UP_ENABLED, "true",
                    BffRuntimeConfig.STEP_UP_LIFETIME, "PT3M",
                    BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS, "50",
                    BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT, "2",
                    BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW, "PT10S"))).limits().stepUpSettings().orElseThrow();

            assertAll(
                    () -> assertEquals(new BffSettings.StepUp(SessionStepUpLimits.defaults(), Duration.ZERO), defaults),
                    () -> assertEquals(Duration.ofMinutes(3), configured.limits().getLifetime()),
                    () -> assertEquals(50, configured.limits().getMaxTransactions()),
                    () -> assertEquals(2, configured.limits().getMaxTransactionsPerSubject()),
                    () -> assertEquals(Duration.ofSeconds(10), configured.allowedClockSkew()));
        }

        @Test
        @DisplayName("maps the logout keys")
        void shouldMapLogoutKeys() {
            BffSettings.Logout defaults = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true"))).logout();
            BffSettings.Logout configured = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "https://app.example.com/bye",
                    BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true",
                    BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW, "PT10M",
                    BffRuntimeConfig.BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY, "64"))).logout();

            assertEquals(Optional.of(new BffSettings.BackChannel(Duration.ofMinutes(2), 10_000)),
                    defaults.backChannelSettings());
            assertEquals(new BffSettings.Logout("https://app.example.com/bye",
                    new BffSettings.BackChannel(Duration.ofMinutes(10), 64)), configured);
        }

        @Test
        @DisplayName("maps the flow opt-ins: PAR mode, DPoP and the key of private_key_jwt")
        void shouldMapFlowKeys() {
            BffSettings.Flow flow = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.PAR, "Required",
                    BffRuntimeConfig.DPOP_ENABLED, "true",
                    ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt",
                    ClientRuntimeConfig.CLIENT_SECRET, "",
                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, "/run/secrets/client-key.pem",
                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "key-1"))).flow();
            BffSettings.Flow withAlgorithm = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.PAR, "disabled",
                    ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt",
                    ClientRuntimeConfig.CLIENT_SECRET, "",
                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, "/run/secrets/client-key.pem",
                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "key-1",
                    BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM, "ES256"))).flow();

            assertEquals(new BffSettings.Flow(ParMode.REQUIRED, true, new BffSettings.PrivateKeyJwt(
                    Path.of("/run/secrets/client-key.pem"), "key-1", "RS256")), flow);
            assertEquals(new BffSettings.Flow(ParMode.DISABLED, false, new BffSettings.PrivateKeyJwt(
                    Path.of("/run/secrets/client-key.pem"), "key-1", "ES256")), withAlgorithm);
        }

        @Test
        @DisplayName("maps the allowlist and the default view onto the session module's claim filter")
        void shouldMapSessionInfoClaims() {
            BffSettings settings = BffConfigMapper.map(enabled(Map.of(
                    BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, "name,email,locale",
                    BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW, "name,locale")));

            assertEquals(new SessionInfoClaimFilter(List.of("name", "email", "locale"), List.of("name", "locale")),
                    settings.sessionInfoClaims());
        }

        @Test
        @DisplayName("accepts an http post-logout redirect URI only together with allow-insecure-http")
        void shouldAcceptInsecurePostLogoutUriOnlyWhenAllowed() {
            Map<String, String> properties = Map.of(
                    ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true",
                    ClientRuntimeConfig.ISSUER, "http://localhost:8080/realms/test",
                    ClientRuntimeConfig.REDIRECT_URI, "http://localhost:8081/auth/callback",
                    BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "http://localhost:8081/bye");

            assertEquals("http://localhost:8081/bye",
                    BffConfigMapper.map(enabled(properties)).logout().postLogoutRedirectUri());
        }
    }

    @Nested
    @DisplayName("Boot validation")
    class Validation {

        @Test
        @DisplayName("passes without any key of the extension, and with a valid configuration")
        void shouldPassValidConfigurations() {
            Config off = config(Map.of(ClientRuntimeConfig.ISSUER, ISSUER));
            Config indexed = enabled(Map.of(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS + "[0]", "name"));

            assertAll(
                    () -> assertFalse(BffConfigMapper.isEnabled(off)),
                    () -> assertTrue(BffConfigMapper.isEnabled(enabled(Map.of()))),
                    () -> assertDoesNotThrow(() -> BffConfigMapper.validate(off)),
                    () -> assertDoesNotThrow(() -> BffConfigMapper.validate(enabled(Map.of()))),
                    () -> assertDoesNotThrow(() -> BffConfigMapper.validate(indexed),
                            "an indexed list key is the key itself"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"sheriff.bff.sesion.lifetime", "sheriff.bff.csrf.enabled", "sheriff.bff.root",
                "sheriff.bff.session-cookie.domain"})
        @DisplayName("refuses a key the extension does not know, switched on or not")
        void shouldRefuseUnknownKey(String key) {
            Config on = enabled(Map.of(key, "x"));
            Config off = config(Map.of(key, "x"));

            IllegalStateException whenOn = assertThrows(IllegalStateException.class, () -> BffConfigMapper.validate(on));
            IllegalStateException whenOff = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(off));

            assertTrue(whenOn.getMessage().contains(key), whenOn.getMessage());
            assertTrue(whenOff.getMessage().contains(key), whenOff.getMessage());
        }

        @Test
        @DisplayName("names every unknown key at once")
        void shouldNameEveryUnknownKey() {
            Config config = enabled(Map.of("sheriff.bff.a", "1", "sheriff.bff.b", "2"));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains("[sheriff.bff.a, sheriff.bff.b]"), failure.getMessage());
        }

        @ParameterizedTest
        @ValueSource(strings = {BffRuntimeConfig.ROOT_PATH, BffRuntimeConfig.SESSION_LIFETIME,
                BffRuntimeConfig.STEP_UP_ENABLED, BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, BffRuntimeConfig.PAR})
        @DisplayName("refuses a key of the extension while the extension is not switched on")
        void shouldRefuseKeyWhileOff(String key) {
            Config config = config(Map.of(key, "true"));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains("'" + key + "'"), failure.getMessage());
            assertTrue(failure.getMessage().contains(BffRuntimeConfig.ENABLED), failure.getMessage());
        }

        @Test
        @DisplayName("accepts the switch alone while the extension is not switched on")
        void shouldAcceptSwitchAloneWhileOff() {
            Config config = config(Map.of(BffRuntimeConfig.ENABLED, "false"));

            assertDoesNotThrow(() -> BffConfigMapper.validate(config),
                    "the switch names the feature itself, so it is no key of an absent feature");
        }

        @Test
        @DisplayName("refuses a list key written element by element while the extension is not switched on")
        void shouldRefuseIndexedKeyWhileOff() {
            Config config = config(Map.of(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS + "[0]", "email"));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains("'" + BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS + "' is set"),
                    failure.getMessage());
        }

        static Stream<Arguments> keysOfAbsentFeatures() {
            return Stream.of(
                    Arguments.of(BffRuntimeConfig.STEP_UP_LIFETIME, "PT3M", BffRuntimeConfig.STEP_UP_ENABLED),
                    Arguments.of(BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS, "5", BffRuntimeConfig.STEP_UP_ENABLED),
                    Arguments.of(BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT, "2",
                            BffRuntimeConfig.STEP_UP_ENABLED),
                    Arguments.of(BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW, "PT10S", BffRuntimeConfig.STEP_UP_ENABLED),
                    Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW, "PT1M",
                            BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED),
                    Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY, "64",
                            BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED),
                    Arguments.of(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, "/key.pem", ClientRuntimeConfig.AUTH_METHOD),
                    Arguments.of(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "key-1", ClientRuntimeConfig.AUTH_METHOD),
                    Arguments.of(BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM, "ES256", ClientRuntimeConfig.AUTH_METHOD));
        }

        @ParameterizedTest(name = "{0} without {2}")
        @MethodSource("keysOfAbsentFeatures")
        @DisplayName("refuses a key whose feature is absent, naming the key and the switch")
        void shouldRefuseKeyOfAbsentFeature(String key, String value, String featureSwitch) {
            Config config = enabled(Map.of(key, value));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains("'" + key + "'"), failure.getMessage());
            assertTrue(failure.getMessage().contains("'" + featureSwitch + "'"), failure.getMessage());
        }

        @Test
        @DisplayName("refuses an explicitly switched-off feature that still carries a key")
        void shouldRefuseKeyOfSwitchedOffFeature() {
            Config config = enabled(Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "false",
                    BffRuntimeConfig.STEP_UP_LIFETIME, "PT3M"));

            assertThrows(IllegalStateException.class, () -> BffConfigMapper.validate(config));
        }

        static Stream<Arguments> invalidValues() {
            Map<String, String> stepUp = Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true");
            Map<String, String> backChannel = Map.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true");
            return Stream.of(
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "auth", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/auth/", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a b", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a//b", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a/../b", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a/./b", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a/..", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a/.", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/a?b", Map.of()),
                    Arguments.of(BffRuntimeConfig.ROOT_PATH, "/" + "a".repeat(BffConfigMapper.MAX_PATH_LENGTH), Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_INFO_PATH, "session", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_INFO_PATH, "/auth/login", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_INFO_PATH, "/auth/callback", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_INFO_PATH, "/auth/step-up/return", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_NAME, "sheriff-session", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_NAME, "__Host-", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_NAME, "__Host-a b", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_NAME, "__Host-a;b", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_NAME, "__Host-sheriff-login", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "none", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "relaxed", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_LIFETIME, "PT0S", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_LIFETIME, "soon", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_IDLE_TIMEOUT, "PT2H", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_MAX_SESSIONS, "0", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_MAX_SESSIONS, "many", Map.of()),
                    Arguments.of(BffRuntimeConfig.SESSION_MAX_SESSIONS_PER_SUBJECT, "-1", Map.of()),
                    Arguments.of(BffRuntimeConfig.PENDING_LOGIN_LIFETIME, "PT10S", Map.of()),
                    Arguments.of(BffRuntimeConfig.PENDING_LOGIN_LIFETIME, "PT1H", Map.of()),
                    Arguments.of(BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, "0", Map.of()),
                    Arguments.of(BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL, "5", Map.of()),
                    Arguments.of(BffRuntimeConfig.STEP_UP_LIFETIME, "PT1S", stepUp),
                    Arguments.of(BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS, "0", stepUp),
                    Arguments.of(BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT, "0", stepUp),
                    Arguments.of(BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW, "PT5M1S", stepUp),
                    Arguments.of(BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW, "-PT1S", stepUp),
                    Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW, "PT0S", backChannel),
                    Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW, "-PT1S", backChannel),
                    Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW, "PT10M1S", backChannel),
                    Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY, "0", backChannel),
                    Arguments.of(BffRuntimeConfig.PAR, "sometimes", Map.of()),
                    Arguments.of(BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "http://app.example.com/bye", Map.of()),
                    Arguments.of(BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "https://app.example.com/bye#top",
                            Map.of()),
                    Arguments.of(BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "ftp://app.example.com/bye",
                            Map.of(ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true")),
                    Arguments.of(BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "/bye", Map.of()),
                    Arguments.of(BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "https:///bye", Map.of()),
                    Arguments.of(BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "not a uri", Map.of()));
        }

        @ParameterizedTest(name = "{0}={1}")
        @MethodSource("invalidValues")
        @DisplayName("refuses a value outside its bounds, naming the key")
        void shouldRefuseInvalidValue(String key, String value, Map<String, String> feature) {
            Map<String, String> properties = new HashMap<>(feature);
            properties.put(key, value);
            Config config = enabled(properties);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains(key), failure.getMessage());
        }

        @Test
        @DisplayName("refuses a default view that names a claim outside the allowlist")
        void shouldRefuseDefaultViewOutsideAllowlist() {
            Config config = enabled(Map.of(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, "name",
                    BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW, "name,email"));

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains(BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW), failure.getMessage());
            assertTrue(failure.getMessage().contains(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS),
                    failure.getMessage());
        }

        static Stream<Arguments> unusableClients() {
            return Stream.of(
                    Arguments.of(Map.of(ClientRuntimeConfig.ISSUER, ""), ClientRuntimeConfig.ISSUER),
                    Arguments.of(Map.of(ClientRuntimeConfig.CLIENT_ID, ""), ClientRuntimeConfig.CLIENT_ID),
                    Arguments.of(Map.of(ClientRuntimeConfig.REDIRECT_URI, ""), ClientRuntimeConfig.REDIRECT_URI),
                    Arguments.of(Map.of(ClientRuntimeConfig.CLIENT_SECRET, ""), ClientRuntimeConfig.CLIENT_SECRET),
                    Arguments.of(Map.of(ClientRuntimeConfig.AUTH_METHOD, "client_secret_post",
                            ClientRuntimeConfig.CLIENT_SECRET, ""), ClientRuntimeConfig.CLIENT_SECRET),
                    Arguments.of(Map.of(ClientRuntimeConfig.AUTH_METHOD, "client_secret_jwt"), "invalid"),
                    Arguments.of(Map.of(ClientRuntimeConfig.AUTH_METHOD, "tls_client_auth",
                            ClientRuntimeConfig.CLIENT_SECRET, ""), "tls_client_auth"),
                    Arguments.of(Map.of(ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt",
                            ClientRuntimeConfig.CLIENT_SECRET, "",
                            BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "key-1"), BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE),
                    Arguments.of(Map.of(ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt",
                                    ClientRuntimeConfig.CLIENT_SECRET, "",
                                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, "/key.pem"),
                            BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID));
        }

        @ParameterizedTest(name = "{1}")
        @MethodSource("unusableClients")
        @DisplayName("refuses a switched-on extension over a client it cannot use")
        void shouldRefuseUnusableClient(Map<String, String> properties, String named) {
            Config config = enabled(properties);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> BffConfigMapper.validate(config));

            assertTrue(failure.getMessage().contains(named), failure.getMessage());
        }
    }
}
