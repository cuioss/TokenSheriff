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
import de.cuioss.sheriff.token.commons.error.TransportException;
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
import java.util.function.UnaryOperator;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.post;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Logout and back-channel logout of {@code BFF-1}: {@code POST} only, the clearing cookies, and the
 * {@code 404} of a binding that cannot end a session on the provider's behalf.
 */
@EnableTestLogger
@DisplayName("Logout")
class BffEndpointsLogoutTest {

    @Nested
    @DisplayName("RP-initiated logout")
    class RpInitiated {

        @Test
        @DisplayName("is never served for GET")
        void shouldRefuseGet() {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();

            BffResponse response = fixture.endpoints.logout(get(session, null));

            assertAll(
                    () -> assertEquals(405, response.status()),
                    () -> assertEquals(List.of("POST"), response.headerValues("Allow")),
                    () -> assertEquals(0, fixture.engine.logouts),
                    () -> assertEquals(200, fixture.endpoints.sessionInfo(get(session, null)).status(),
                            "the session is still live"));
        }

        @Test
        @DisplayName("ends the session and answers 204 with the clearing cookie when no redirect is built")
        void shouldEndSession() {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();

            BffResponse response = fixture.endpoints.logout(post(session, null));

            assertAll(
                    () -> assertEquals(204, response.status()),
                    () -> assertEquals(fixture.sessions.clearingSetCookieHeaders(),
                            response.headerValues(BffResponse.SET_COOKIE)),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                    () -> assertEquals(401, fixture.endpoints.sessionInfo(get(session, null)).status()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                    BffLogMessages.INFO.LOGOUT_COMPLETED.resolveIdentifierString());
        }

        @Test
        @DisplayName("names the end-session redirect in a JSON body")
        void shouldNameEndSessionRedirect() {
            BffFixture fixture = new BffFixture();
            fixture.engine.logoutRedirect = BffFixture.ISSUER + "/logout?state=s1";
            String session = fixture.login();

            BffResponse response = fixture.endpoints.logout(post(session, null));

            assertAll(
                    () -> assertEquals(200, response.status()),
                    () -> assertEquals(List.of("application/json"), response.headerValues(BffResponse.CONTENT_TYPE)),
                    () -> assertEquals("{\"redirect\":\"" + BffFixture.ISSUER + "/logout?state=s1\"}",
                            response.body()),
                    () -> assertEquals(fixture.sessions.clearingSetCookieHeaders(),
                            response.headerValues(BffResponse.SET_COOKIE)));
        }

        @Test
        @DisplayName("clears the cookie also when the request carries no session")
        void shouldClearCookieWithoutSession() {
            BffFixture fixture = new BffFixture();

            BffResponse response = fixture.endpoints.logout(post(null, null));

            assertEquals(204, response.status());
            assertEquals(fixture.sessions.clearingSetCookieHeaders(), response.headerValues(BffResponse.SET_COOKIE));
        }

        @Test
        @DisplayName("ends the session here when the identity provider cannot be reached")
        void shouldEndSessionLocallyWhenProviderIsUnreachable() {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();
            fixture.engine.logoutFailure = new TransportException("discovery failed");

            BffResponse response = fixture.endpoints.logout(post(session, null));

            assertAll(
                    () -> assertEquals(204, response.status()),
                    () -> assertEquals(fixture.sessions.clearingSetCookieHeaders(),
                            response.headerValues(BffResponse.SET_COOKIE)),
                    () -> assertEquals(401, fixture.endpoints.sessionInfo(get(session, null)).status(),
                            "the session is ended although nothing was revoked"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.LOGOUT_LOCAL_ONLY.resolveIdentifierString());
        }

        @Test
        @DisplayName("answers 500 with the clearing cookie when the session's tokens could not be cleared")
        void shouldAnswer500WhenTokensCannotBeCleared() {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();
            fixture.engine.logoutFailure = new IllegalStateException("token store unavailable");

            BffResponse response = fixture.endpoints.logout(post(session, null));

            assertEquals(500, response.status());
            assertEquals(fixture.sessions.clearingSetCookieHeaders(), response.headerValues(BffResponse.SET_COOKIE));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                    BffLogMessages.ERROR.LOGOUT_FAILED.resolveIdentifierString());
        }

        @Test
        @DisplayName("answers 500 when the local end fails after the identity provider was unreachable")
        void shouldAnswer500WhenLocalEndFails() {
            BffFixture fixture = new BffFixture(Map.of(), sessions -> new DelegatingSessions(sessions) {
                @Override
                public Optional<StoredToken> end(@Nullable String cookieHeader) {
                    throw new IllegalStateException("token store unavailable");
                }
            }, null);
            fixture.engine.logoutFailure = new TransportException("discovery failed");

            BffResponse response = fixture.endpoints.logout(post(fixture.login(), null));

            assertEquals(500, response.status());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                    BffLogMessages.ERROR.LOGOUT_FAILED.resolveIdentifierString());
        }
    }

    @Nested
    @DisplayName("Back-channel logout")
    class BackChannel {

        private static final Map<String, String> ON = Map.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true");

        @Test
        @DisplayName("answers 404 when the endpoint is off")
        void shouldAnswer404WhenOff() {
            BffFixture fixture = new BffFixture();

            assertEquals(404, fixture.endpoints.backChannelLogout(post(null, "logout_token=x")).status());
        }

        @Test
        @DisplayName("answers 404 over a binding that cannot end a session on the provider's behalf")
        void shouldAnswer404WhenBindingCannotTerminate() {
            BffFixture fixture = new BffFixture(ON, sessions -> new DelegatingSessions(sessions) {
                @Override
                public IdpTermination idpTermination() {
                    return IdpTermination.UNSUPPORTED;
                }
            }, LogoutTokens.handler());
            String session = fixture.login();

            BffResponse response = fixture.endpoints.backChannelLogout(post(null, LogoutTokens.form(LogoutTokens.logoutToken("jti-1"))));

            assertEquals(404, response.status());
            assertEquals(200, fixture.endpoints.sessionInfo(get(session, null)).status(), "no session is ended");
        }

        @Test
        @DisplayName("is served for POST only")
        void shouldRefuseGet() {
            BffFixture fixture = new BffFixture(ON, UnaryOperator.identity(), LogoutTokens.handler());

            BffResponse response = fixture.endpoints.backChannelLogout(get(null, null));

            assertEquals(405, response.status());
            assertEquals(List.of("POST"), response.headerValues("Allow"));
        }

        @Test
        @DisplayName("ends the session an accepted logout token names")
        void shouldEndNamedSession() {
            BffFixture fixture = new BffFixture(ON, UnaryOperator.identity(), LogoutTokens.handler());
            String session = fixture.login();

            BffResponse response = fixture.endpoints.backChannelLogout(post(null, LogoutTokens.form(LogoutTokens.logoutToken("jti-2"))));

            assertAll(
                    () -> assertEquals(200, response.status()),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                    () -> assertEquals(401, fixture.endpoints.sessionInfo(get(session, null)).status()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.INFO,
                    "TokenSheriffBff-4: Back-channel logout ended 1 session(s)");
        }

        @Test
        @DisplayName("refuses a logout token whose signature does not verify")
        void shouldRefuseTamperedToken() {
            BffFixture fixture = new BffFixture(ON, UnaryOperator.identity(), LogoutTokens.handler());
            String session = fixture.login();
            String token = LogoutTokens.logoutToken("jti-3");
            String tampered = token.substring(0, token.length() - 4) + (token.endsWith("AAAA") ? "BBBB" : "AAAA");

            BffResponse response = fixture.endpoints.backChannelLogout(post(null, LogoutTokens.form(tampered)));

            assertEquals(400, response.status());
            assertEquals(200, fixture.endpoints.sessionInfo(get(session, null)).status(), "no session is ended");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    BffLogMessages.WARN.BACK_CHANNEL_LOGOUT_REFUSED.resolveIdentifierString());
        }

        @Test
        @DisplayName("refuses a request without a logout token")
        void shouldRefuseMissingToken() {
            BffFixture fixture = new BffFixture(ON, UnaryOperator.identity(), LogoutTokens.handler());

            assertEquals(400, fixture.endpoints.backChannelLogout(post(null, null)).status());
        }
    }
}
