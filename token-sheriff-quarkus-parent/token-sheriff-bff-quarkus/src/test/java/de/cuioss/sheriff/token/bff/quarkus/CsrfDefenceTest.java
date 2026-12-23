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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.bff.quarkus.BffRequest.Proof;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.session.ResolvedSession;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.security.SecureRandom;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link CsrfDefence} and {@link CsrfTokens}: the anti-CSRF check of unsafe requests ({@code BFF-4},
 * ADR-0033 Q8).
 */
@DisplayName("Anti-CSRF check")
class CsrfDefenceTest {

    private static final String OWN = "https://app.example.com";
    private static final String TRUSTED = "https://admin.example.com";

    private final BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.CSRF_TRUSTED_ORIGINS, TRUSTED));

    private CsrfDefence defence(boolean token) {
        return new CsrfDefence(new BffSettings.Csrf(Set.of(OWN, TRUSTED), token), fixture.sessions, fixture.csrfTokens);
    }

    private static Proof proof(@Nullable String origin, @Nullable String fetchSite) {
        return new Proof(origin, fetchSite, null);
    }

    @Nested
    @DisplayName("Origin and Sec-Fetch-Site")
    class OriginCheck {

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"GET", "HEAD", "OPTIONS", "TRACE"})
        @DisplayName("passes a safe method (RFC 9110, section 9.2.1) whatever it carries")
        void shouldPassSafeMethod(String method) {
            assertEquals(Optional.empty(), defence(true).refusal(method, proof("https://evil.example", "cross-site"),
                    fixture.login()));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE", "CONNECT", "PROPFIND", "get"})
        @DisplayName("checks every other method")
        void shouldCheckUnsafeMethod(String method) {
            assertTrue(defence(false).refusal(method, Proof.NONE, null).isPresent());
        }

        @ParameterizedTest(name = "Origin {0}, Sec-Fetch-Site {1}")
        @CsvSource(nullValues = "-", value = {
                "https://app.example.com, -",
                "https://admin.example.com, cross-site",
                "HTTPS://APP.EXAMPLE.COM, -",
                "-, same-origin",
                "https://proxy-rewritten.example, same-origin"})
        @DisplayName("passes a request of a trusted origin, or one the browser marks same-origin")
        void shouldPass(@Nullable String origin, @Nullable String fetchSite) {
            assertEquals(Optional.empty(), defence(false).refusal("POST", proof(origin, fetchSite), null));
        }

        @ParameterizedTest(name = "Origin {0}, Sec-Fetch-Site {1}")
        @CsvSource(nullValues = "-", value = {
                "https://evil.example, -",
                "https://evil.example, cross-site",
                "https://app.example.com.evil.example, -",
                "https://app.example.com:8443, -",
                "http://app.example.com, -",
                "null, -",
                "https://sub.app.example.com, same-site",
                "-, -",
                "-, same-site",
                "-, cross-site",
                "-, none",
                "-, Same-Origin"})
        @DisplayName("refuses a foreign origin, and a request with neither proof")
        void shouldRefuse(@Nullable String origin, @Nullable String fetchSite) {
            Optional<String> refusal = defence(false).refusal("POST", proof(origin, fetchSite), null);

            assertTrue(refusal.isPresent());
            assertFalse(origin != null && refusal.get().contains(origin), "the reason quotes nothing of the request");
        }

        @Test
        @DisplayName("always trusts the origin of the redirect URI, and the origins the operator added")
        void shouldTrustConfiguredOrigins() {
            assertEquals(Set.of(OWN, TRUSTED), fixture.settings.csrf().trustedOrigins());
        }
    }

    @Nested
    @DisplayName("The anti-CSRF token")
    class Token {

        private final Proof sameOrigin = proof(null, "same-origin");

        private Proof with(@Nullable String token) {
            return new Proof(null, "same-origin", token);
        }

        @Test
        @DisplayName("is not asked for while it is not enabled")
        void shouldNotAskWhileOff() {
            CsrfDefence defence = defence(false);

            assertFalse(defence.checksToken());
            assertEquals(Optional.empty(), defence.refusal("POST", sameOrigin, fixture.login()));
        }

        @Test
        @DisplayName("refuses a request of a session that carries no token, or another one")
        void shouldRefuseMissingOrWrongToken() {
            CsrfDefence defence = defence(true);
            String session = fixture.login();
            String other = fixture.csrfTokens.csrfToken(fixture.sessions.resolve(fixture.login()).orElseThrow())
                    .orElseThrow();

            assertAll(
                    () -> assertTrue(defence.checksToken()),
                    () -> assertTrue(defence.refusal("POST", sameOrigin, session).isPresent(), "no token"),
                    () -> assertTrue(defence.refusal("POST", with(""), session).isPresent(), "an empty token"),
                    () -> assertTrue(defence.refusal("POST", with(other), session).isPresent(),
                            "the token of another session"));
        }

        @Test
        @DisplayName("passes a request that carries its session's token")
        void shouldPassOwnToken() {
            String session = fixture.login();
            String token = fixture.csrfTokens.csrfToken(fixture.sessions.resolve(session).orElseThrow()).orElseThrow();

            assertEquals(Optional.empty(), defence(true).refusal("POST", with(token), session));
        }

        @Test
        @DisplayName("is the same for the session's life, and of no use under another instance's key")
        void shouldBeStablePerSessionAndKey() {
            String session = fixture.login();
            ResolvedSession resolved = fixture.sessions.resolve(session).orElseThrow();
            CsrfTokens restarted = new CsrfTokens(new SecureRandom());

            String first = fixture.csrfTokens.csrfToken(resolved).orElseThrow();
            String second = fixture.csrfTokens.csrfToken(fixture.sessions.resolve(session).orElseThrow()).orElseThrow();

            assertAll(
                    () -> assertEquals(first, second),
                    () -> assertEquals(43, first.length(), "256 bits, base64url without padding"),
                    () -> assertTrue(fixture.csrfTokens.matches(resolved, first)),
                    () -> assertFalse(restarted.matches(resolved, first), "a restart draws a new key"));
        }

        @Test
        @DisplayName("fails at creation, not at the first request, when the platform lacks the algorithm")
        void shouldFailAtCreationWithoutAlgorithm() {
            SecureRandom random = new SecureRandom();

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> new CsrfTokens(random, "HmacNoSuchDigest"));

            assertTrue(failure.getMessage().contains("HmacNoSuchDigest"), failure.getMessage());
        }

        @Test
        @DisplayName("is no substitute for the origin check")
        void shouldStillCheckOrigin() {
            String session = fixture.login();
            String token = fixture.csrfTokens.csrfToken(fixture.sessions.resolve(session).orElseThrow()).orElseThrow();

            assertTrue(defence(true).refusal("POST", new Proof("https://evil.example", null, token), session)
                    .isPresent());
        }

        @Test
        @DisplayName("asks no token of a request without a live session")
        void shouldNotAskWithoutSession() {
            assertEquals(Optional.empty(), defence(true).refusal("POST", sameOrigin, null));
        }

        @Test
        @DisplayName("is stable for a session, differs between sessions and between processes")
        void shouldBindTokenToSessionAndKey() {
            var first = fixture.sessions.resolve(fixture.login()).orElseThrow();
            var second = fixture.sessions.resolve(fixture.login()).orElseThrow();
            CsrfTokens otherProcess = new CsrfTokens(new SecureRandom());

            assertAll(
                    () -> assertEquals(fixture.csrfTokens.csrfToken(first), fixture.csrfTokens.csrfToken(first)),
                    () -> assertNotEquals(fixture.csrfTokens.csrfToken(first), fixture.csrfTokens.csrfToken(second)),
                    () -> assertNotEquals(fixture.csrfTokens.csrfToken(first), otherProcess.csrfToken(first)),
                    () -> assertEquals(43, fixture.csrfTokens.csrfToken(first).orElseThrow().length(),
                            "256 bits, base64url without padding"));
        }
    }
}
