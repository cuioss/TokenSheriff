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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The login start of {@code BFF-1}: the redirect, the attributes of the pending-login cookie of
 * {@code BFF-2}, and the {@code 503} and {@code 502} answers.
 */
@EnableTestLogger
@DisplayName("Login start")
class BffEndpointsLoginStartTest {

    private static BffRequest from(String source) {
        return new BffRequest("GET", null, null, source, null, BffRequest.Proof.NONE, "");
    }

    @Test
    @DisplayName("keeps a source's newest login when the source is at its own bound")
    void shouldEvictOwnOldestAtSourceBound() {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, "1"));
        BffResponse first = fixture.endpoints.login(get(null, null));

        BffResponse second = fixture.endpoints.login(get(null, null));

        assertEquals(302, second.status(), "one source cannot fill the store: it loses its own oldest login");
        assertEquals(400, fixture.endpoints.callback(get(BffFixture.cookiePair(first, PendingLoginCookie.NAME),
                "code=c1&state=" + BffFixture.stateOf(first))).status(), "the evicted login cannot be completed");
    }

    @Test
    @DisplayName("redirects to the identity provider and sets the pending-login cookie")
    void shouldRedirectWithPendingLoginCookie() {
        BffFixture fixture = new BffFixture();

        BffResponse response = fixture.endpoints.login(get(null, null));

        List<String> setCookies = response.headerValues(BffResponse.SET_COOKIE);
        assertAll(
                () -> assertEquals(302, response.status()),
                () -> assertEquals(List.of(BffFixture.ISSUER + "/authorize?response_mode=query&state="
                        + fixture.engine.contexts.getFirst().state()), response.headerValues(BffResponse.LOCATION)),
                () -> assertEquals(1, setCookies.size(), "the start sets the pending-login cookie and no other"),
                () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                () -> assertEquals(List.of("no-referrer"), response.headerValues("Referrer-Policy")));
    }

    @Test
    @DisplayName("gives the pending-login cookie the __Host- prefix, HttpOnly, Secure, SameSite=Lax and the store's lifetime")
    void shouldSetPendingLoginCookieAttributes() {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.PENDING_LOGIN_LIFETIME, "PT2M"));

        String setCookie = fixture.endpoints.login(get(null, null)).headerValues(BffResponse.SET_COOKIE).getFirst();

        List<String> attributes = List.of(setCookie.split("; "));
        assertAll(
                () -> assertTrue(attributes.getFirst().startsWith("__Host-sheriff-login="), setCookie),
                () -> assertEquals(List.of("Max-Age=120", "Path=/", "Secure", "HttpOnly", "SameSite=Lax"),
                        attributes.subList(1, attributes.size()),
                        "a __Host- cookie has Path=/ and Secure and names no Domain"));
    }

    @Test
    @DisplayName("stores the checked return address in the pending-login cookie")
    void shouldCarryReturnAddress() {
        BffFixture fixture = new BffFixture();

        BffResponse response = fixture.endpoints.login(get(null, "return=%2Fapp%2Finbox%3Ftab%3D2"));

        PendingLoginCookie cookie = PendingLoginCookie.read(
                BffFixture.cookiePair(response, PendingLoginCookie.NAME)).orElseThrow();
        assertEquals("/app/inbox?tab=2", cookie.returnAddress());
    }

    @ParameterizedTest(name = "return={0}")
    @ValueSource(strings = {"https%3A%2F%2Fevil.example%2F", "%2F%2Fevil.example%2F", "%2F%5Cevil.example", "app",
            "%2Fapp%0D%0ASet-Cookie%3A%20x%3D1"})
    @DisplayName("replaces a return address that leaves this origin by the root path")
    void shouldReplaceForeignReturnAddress(String encodedReturn) {
        BffFixture fixture = new BffFixture();

        BffResponse response = fixture.endpoints.login(get(null, "return=" + encodedReturn));

        PendingLoginCookie cookie = PendingLoginCookie.read(
                BffFixture.cookiePair(response, PendingLoginCookie.NAME)).orElseThrow();
        assertEquals("/", cookie.returnAddress());
    }

    @Test
    @DisplayName("answers 503 with Retry-After when the pending-login store is at its bound")
    void shouldAnswer503WhenPendingStoreIsFull() {
        BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL, "100",
                BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, "1"));
        for (int source = 0; source < 100; source++) {
            assertEquals(302, fixture.endpoints.login(from("198.51.100." + source)).status());
        }

        BffResponse response = fixture.endpoints.login(from("203.0.113.1"));

        assertAll(
                () -> assertEquals(503, response.status()),
                () -> assertEquals(List.of("60"), response.headerValues("Retry-After")),
                () -> assertEquals(List.of("application/problem+json"),
                        response.headerValues(BffResponse.CONTENT_TYPE)),
                () -> assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE),
                        "a refused start sets no pending-login cookie"),
                () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                BffLogMessages.WARN.CAPACITY_REACHED.resolveIdentifierString());
    }

    @Test
    @DisplayName("starts no login whose store reference does not fit the cookie, and releases its record")
    void shouldReleaseLoginThatDoesNotFitCookie() {
        BffFixture fixture = new BffFixture();
        List<String> released = new ArrayList<>();
        String reference = "r".repeat(PendingLoginCookie.MAX_VALUE_LENGTH);
        PendingAuthorizationStore store = new PendingAuthorizationStore() {
            @Override
            public String put(String sourceKey, String binding, FlowContext context) {
                return reference;
            }

            @Override
            public Optional<FlowContext> take(@Nullable String taken, @Nullable String binding) {
                return Optional.empty();
            }

            @Override
            public boolean release(@Nullable String releasedReference) {
                return released.add(releasedReference);
            }
        };
        BffEndpoints endpoints = new BffEndpoints(fixture.settings, new BffEndpoints.Parts(fixture.engine, store,
                fixture.sessions, fixture.sessionInfo, null, null, new BffEndpoints.Hooks(
                        new CsrfDefence(fixture.settings.csrf(), fixture.sessions, fixture.csrfTokens),
                        BffFixture.SAME_ORIGIN_PATHS, fixture.augmentation)));
        BffRequest request = get(null, null);

        IllegalStateException failure = assertThrows(IllegalStateException.class, () -> endpoints.login(request));

        assertEquals(List.of(reference), released, "the record of the login that cannot be completed is released");
        assertFalse(failure.getMessage().contains(reference), "the reference is not quoted");
    }

    @Test
    @DisplayName("answers 502 when the identity provider cannot be reached")
    void shouldAnswer502WhenProviderIsUnreachable() {
        BffFixture fixture = new BffFixture();
        fixture.engine.authorizeFailure = new TransportException("discovery failed: secret-detail");

        BffResponse response = fixture.endpoints.login(get(null, null));

        assertAll(
                () -> assertEquals(502, response.status()),
                () -> assertEquals(List.of("application/problem+json"),
                        response.headerValues(BffResponse.CONTENT_TYPE)),
                () -> assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE)),
                () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                BffLogMessages.WARN.PROVIDER_UNUSABLE.resolveIdentifierString());
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "secret-detail");
    }

    @Test
    @DisplayName("answers 502 when the provider's metadata does not allow the request")
    void shouldAnswer502WhenProviderMetadataIsUnusable() {
        BffFixture fixture = new BffFixture();
        fixture.engine.authorizeFailure = new IllegalStateException("no authorization endpoint");

        BffResponse response = fixture.endpoints.login(get(null, null));

        assertEquals(502, response.status());
        assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE),
                "a start that failed sets no pending-login cookie");
    }
}
