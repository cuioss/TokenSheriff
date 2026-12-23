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
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.cookiePair;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.stateOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The callback of {@code BFF-1}: the {@code 302} with {@code SameSite=Lax}, the navigation page with
 * {@code SameSite=Strict} (ADR-0033 Q4), the session cookie's attributes of {@code BFF-2}, and every refusal —
 * above all the callback without the pending-login cookie.
 */
@EnableTestLogger
@DisplayName("Login callback")
class BffEndpointsCallbackTest {

    private static final String SESSION_COOKIE = "__Host-sheriff-session";

    /** Starts a login and answers the request of its callback. */
    private static BffRequest callbackOf(BffFixture fixture, @Nullable String startQuery) {
        BffResponse start = fixture.endpoints.login(get(null, startQuery));
        return get(cookiePair(start, PendingLoginCookie.NAME), "code=c1&state=" + stateOf(start));
    }

    @Nested
    @DisplayName("A completed login")
    class Completed {

        @Test
        @DisplayName("answers 302 to the return address with SameSite=Lax, the default")
        void shouldRedirectToReturnAddress() {
            BffFixture fixture = new BffFixture();

            BffResponse response = fixture.endpoints.callback(callbackOf(fixture, "return=%2Fapp%2Finbox"));

            assertAll(
                    () -> assertEquals(302, response.status()),
                    () -> assertEquals(List.of("/app/inbox"), response.headerValues(BffResponse.LOCATION)),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                    () -> assertEquals(List.of("no-referrer"), response.headerValues("Referrer-Policy")));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                    BffLogMessages.INFO.LOGIN_COMPLETED.resolveIdentifierString());
        }

        @Test
        @DisplayName("sets the session cookie with the __Host- prefix, HttpOnly, Secure and SameSite=Lax")
        void shouldSetSessionCookieAttributes() {
            BffFixture fixture = new BffFixture();

            BffResponse response = fixture.endpoints.callback(callbackOf(fixture, null));

            String setCookie = response.headerValues(BffResponse.SET_COOKIE).stream()
                    .filter(value -> value.startsWith(SESSION_COOKIE + "=")).findFirst().orElseThrow();
            List<String> attributes = List.of(setCookie.split("; "));
            assertAll(
                    () -> assertTrue(attributes.contains("Path=/"), setCookie),
                    () -> assertTrue(attributes.contains("Secure"), setCookie),
                    () -> assertTrue(attributes.contains("HttpOnly"), setCookie),
                    () -> assertTrue(attributes.contains("SameSite=Lax"), setCookie),
                    () -> assertTrue(attributes.stream().noneMatch(attribute -> attribute.startsWith("Domain")),
                            "a __Host- cookie names no Domain: " + setCookie));
        }

        @Test
        @DisplayName("clears the pending-login cookie, which is taken once")
        void shouldClearPendingLoginCookie() {
            BffFixture fixture = new BffFixture();

            BffResponse response = fixture.endpoints.callback(callbackOf(fixture, null));

            assertTrue(response.headerValues(BffResponse.SET_COOKIE).contains(
                            "__Host-sheriff-login=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Lax"),
                    () -> "the callback clears the pending-login cookie: "
                            + response.headerValues(BffResponse.SET_COOKIE).size() + " cookies set");
        }

        @Test
        @DisplayName("opens a session the session-info view discloses")
        void shouldOpenSession() {
            BffFixture fixture = new BffFixture();

            String sessionCookie = fixture.login();

            assertEquals(200, fixture.endpoints.sessionInfo(get(sessionCookie, null)).status());
        }

        @Test
        @DisplayName("answers a same-origin page that navigates on with SameSite=Strict")
        void shouldAnswerNavigationPageWithStrict() {
            BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));

            BffRequest callback = callbackOf(fixture, "return=%2Fapp%3Fa%3D1%26b%3D2");

            BffResponse response = fixture.endpoints.callback(callback);
            int redeemedByPage = fixture.engine.redemptions;
            BffResponse completed = fixture.endpoints.loginReturn(callback);

            String body = response.body();
            assertNotNull(body);
            String target = "/auth/login/return?" + String.valueOf(callback.rawQuery()).replace("&", "&amp;");
            assertAll(
                    () -> assertEquals(200, response.status()),
                    () -> assertEquals(List.of(), response.headerValues(BffResponse.LOCATION),
                            "a redirect would carry no Strict cookie to its target"),
                    () -> assertEquals(List.of("text/html; charset=utf-8"),
                            response.headerValues(BffResponse.CONTENT_TYPE)),
                    () -> assertTrue(body.contains("<meta http-equiv=\"refresh\" content=\"0;url=" + target + "\">"),
                            body),
                    () -> assertTrue(body.contains("<a href=\"" + target + "\">"), body),
                    () -> assertEquals(List.of("default-src 'none'; frame-ancestors 'none'"),
                            response.headerValues("Content-Security-Policy")),
                    () -> assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE),
                            "the page neither sets the session cookie nor clears the pending login"),
                    () -> assertEquals(0, redeemedByPage, "the page redeems nothing"),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                    () -> assertEquals(List.of("no-referrer"), response.headerValues("Referrer-Policy")),
                    () -> assertEquals(302, completed.status()),
                    () -> assertEquals(List.of("/app?a=1&b=2"), completed.headerValues(BffResponse.LOCATION)),
                    () -> assertTrue(cookieAttributes(completed).contains("SameSite=Strict")));
        }

        @Test
        @DisplayName("ends the session the browser holds when the Strict return completes the login")
        void shouldReplaceHeldSessionAtStrictReturn() {
            BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));
            String held = fixture.login();
            BffRequest callback = callbackOf(fixture, null);

            BffResponse completed = fixture.endpoints.loginReturn(
                    get(held + "; " + callback.cookieHeader(), callback.rawQuery()));

            String replaced = cookiePair(completed, fixture.settings.sessionCookie().name());
            assertAll(
                    () -> assertEquals(401, fixture.endpoints.sessionInfo(get(held, null)).status()),
                    () -> assertEquals(200, fixture.endpoints.sessionInfo(get(replaced, null)).status()));
        }

        @Test
        @DisplayName("refuses a Strict return without the pending-login cookie of its login, and uses up nothing")
        void shouldRefuseStrictReturnWithoutPendingLoginCookie() {
            BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));
            BffRequest callback = callbackOf(fixture, null);

            BffResponse forged = fixture.endpoints.loginReturn(get(null, callback.rawQuery()));
            BffResponse repeated = fixture.endpoints.loginReturn(get(callback.cookieHeader(), "code=c1&state=s&state=t"));
            BffResponse completed = fixture.endpoints.loginReturn(callback);

            assertAll(
                    () -> assertEquals(400, forged.status()),
                    () -> assertEquals(List.of(), forged.headerValues(BffResponse.SET_COOKIE)),
                    () -> assertEquals(400, repeated.status()),
                    () -> assertEquals(302, completed.status(), "the forged return used up nothing"));
        }

        @Test
        @DisplayName("does not serve the Strict return while the session cookie is Lax")
        void shouldNotServeReturnWithLax() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);

            assertEquals(404, fixture.endpoints.loginReturn(callback).status());
            assertEquals(302, fixture.endpoints.callback(callback).status(), "the login is still pending");
        }

        @Test
        @DisplayName("escapes the return address in the navigation page")
        void shouldEscapeReturnAddressInNavigationPage() {
            BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, "strict"));

            BffRequest callback = callbackOf(fixture, null);

            BffResponse response = fixture.endpoints.callback(get(callback.cookieHeader(),
                    callback.rawQuery() + "&x=%22%3E%3Cscript%3Ealert(1)%3C/script%3E'&y=<b>\"q\"</b>"));

            String body = response.body();
            assertNotNull(body);
            assertTrue(body.contains("&amp;x=%22%3E%3Cscript%3Ealert(1)%3C/script%3E&#39;"
                    + "&amp;y=&lt;b&gt;&quot;q&quot;&lt;/b&gt;\""), body);
            assertFalse(body.contains("<b>"), body);
            assertFalse(body.contains("<script"), body);
        }

        private static List<String> cookieAttributes(BffResponse response) {
            return List.of(response.headerValues(BffResponse.SET_COOKIE).stream()
                    .filter(value -> value.startsWith(SESSION_COOKIE + "=")).findFirst().orElseThrow().split("; "));
        }
    }

    @Nested
    @DisplayName("A refused callback")
    class Refused {

        @Test
        @DisplayName("without the pending-login cookie is refused and uses up nothing")
        void shouldRefuseCallbackWithoutPendingLoginCookie() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);

            BffResponse response = fixture.endpoints.callback(get(null, callback.rawQuery()));

            assertAll(
                    () -> assertEquals(400, response.status()),
                    () -> assertEquals(List.of("application/problem+json"),
                            response.headerValues(BffResponse.CONTENT_TYPE)),
                    () -> assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE),
                            "a forged callback neither sets nor clears a cookie"),
                    () -> assertEquals(0, fixture.engine.redemptions, "the code is not redeemed"),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.LOGIN_REFUSED.resolveIdentifierString());
            assertEquals(302, fixture.endpoints.callback(callback).status(),
                    "the pending login is still there for the browser that started it");
        }

        @Test
        @DisplayName("with the pending-login cookie of another login is refused and uses up nothing")
        void shouldRefuseCallbackWithCookieOfAnotherLogin() {
            BffFixture fixture = new BffFixture();
            BffRequest victim = callbackOf(fixture, null);
            BffRequest attacker = callbackOf(fixture, null);

            BffResponse response = fixture.endpoints.callback(get(victim.cookieHeader(), attacker.rawQuery()));

            assertEquals(400, response.status());
            assertEquals(0, fixture.engine.redemptions);
            assertEquals(302, fixture.endpoints.callback(victim).status(), "the victim's login is untouched");
        }

        @Test
        @DisplayName("that is replayed is refused: the pending login is taken once")
        void shouldRefuseReplayedCallback() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);
            fixture.endpoints.callback(callback);

            BffResponse replay = fixture.endpoints.callback(callback);

            assertAll(
                    () -> assertEquals(400, replay.status()),
                    () -> assertEquals(1, fixture.engine.redemptions, "the code is redeemed once"),
                    () -> assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                            replay.headerValues(BffResponse.SET_COOKIE)));
        }

        @Test
        @DisplayName("that repeats a parameter is refused before anything is read")
        void shouldRefuseRepeatedParameter() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);

            BffResponse response = fixture.endpoints.callback(
                    get(callback.cookieHeader(), callback.rawQuery() + "&code=c2"));

            assertEquals(400, response.status());
            assertEquals(0, fixture.engine.redemptions);
        }

        @Test
        @DisplayName("the identity provider refuses answers 400 and clears the pending-login cookie")
        void shouldAnswer400WhenProviderRefuses() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);
            fixture.engine.redeemFailure = new ClientProtocolException("invalid_grant: secret-detail");

            BffResponse response = fixture.endpoints.callback(callback);

            assertEquals(400, response.status());
            assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                    response.headerValues(BffResponse.SET_COOKIE));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "ClientProtocolException");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "secret-detail");
        }

        @Test
        @DisplayName("answers 502 when the token endpoint cannot be reached")
        void shouldAnswer502WhenTokenEndpointIsUnreachable() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);
            fixture.engine.redeemFailure = new TransportException("connection refused");

            BffResponse response = fixture.endpoints.callback(callback);

            assertEquals(502, response.status());
            assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                    response.headerValues(BffResponse.SET_COOKIE));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.PROVIDER_UNUSABLE.resolveIdentifierString());
        }

        @Test
        @DisplayName("answers 503 with Retry-After when the session store is at its bound")
        void shouldAnswer503WhenSessionStoreIsFull() {
            BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.SESSION_MAX_SESSIONS, "1"));
            fixture.login();
            fixture.engine.subject = "sub-bob";

            BffResponse response = fixture.endpoints.callback(callbackOf(fixture, null));

            assertAll(
                    () -> assertEquals(503, response.status()),
                    () -> assertEquals(List.of("60"), response.headerValues("Retry-After")),
                    () -> assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                            response.headerValues(BffResponse.SET_COOKIE)));
        }

        @Test
        @DisplayName("is refused when a claim of the ID token cannot be read into the session")
        void shouldRefuseUnreadableClaim() {
            BffFixture fixture = new BffFixture();
            BffRequest callback = callbackOf(fixture, null);
            fixture.engine.idTokenMembers = "\"acr\":5";

            BffResponse response = fixture.endpoints.callback(callback);

            assertEquals(400, response.status());
            assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                    response.headerValues(BffResponse.SET_COOKIE), "no session cookie is set");
        }

        @Test
        @DisplayName("is refused when the binding opens no session")
        void shouldRefuseWhenNoSessionIsBound() {
            BffFixture fixture = new BffFixture(Map.of(), sessions -> new DelegatingSessions(sessions) {
                @Override
                public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
                        StoredToken tokens) {
                    return Optional.empty();
                }
            }, null);

            BffResponse response = fixture.endpoints.callback(callbackOf(fixture, null));

            assertEquals(400, response.status());
            assertEquals(List.of(PendingLoginCookie.clearingSetCookieHeader()),
                    response.headerValues(BffResponse.SET_COOKIE));
        }

        @Test
        @DisplayName("without a state is refused when the step-up is off")
        void shouldRefuseCallbackWithoutState() {
            BffFixture fixture = new BffFixture();

            BffResponse response = fixture.endpoints.callback(get(null, "code=c1"));

            assertEquals(400, response.status());
        }

        @Test
        @DisplayName("without a state is refused when the step-up is on: it is no step-up's return either")
        void shouldRefuseCallbackWithoutStateWhenStepUpIsOn() {
            BffFixture fixture = new BffFixture(Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true"));

            String session = fixture.login();
            int redeemedByLogin = fixture.engine.redemptions;

            BffResponse response = fixture.endpoints.callback(get(session, "code=c1"));

            assertEquals(400, response.status());
            assertEquals(redeemedByLogin, fixture.engine.redemptions, "the callback redeems nothing");
        }

        @Test
        @DisplayName("without a query is refused")
        void shouldRefuseCallbackWithoutQuery() {
            BffFixture fixture = new BffFixture();

            BffResponse response = fixture.endpoints.callback(get(null, null));

            assertEquals(400, response.status());
        }
    }
}
