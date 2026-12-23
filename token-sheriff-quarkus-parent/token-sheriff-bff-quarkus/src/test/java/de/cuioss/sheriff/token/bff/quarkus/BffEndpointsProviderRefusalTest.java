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
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.cookiePair;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.sameOriginGet;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.stateOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * What a callback answers when the token endpoint refuses, over the real client engine and a token endpoint
 * on the loopback interface, so the exceptions are the ones the engine throws: a refused code and a refused
 * client authentication answer {@code 400}, for a login and for a step-up, and only a provider that cannot be
 * used answers {@code 502} ({@code BFF-7}).
 */
@EnableTestLogger
@DisplayName("Callback while the token endpoint refuses")
class BffEndpointsProviderRefusalTest {

    private final ProviderStub provider = new ProviderStub(false);

    @AfterEach
    void stopProvider() {
        provider.close();
    }

    private BffResponse loginCallback(ProducedBff bff) {
        BffResponse start = bff.endpoints.login(get(null, null));
        return bff.endpoints.callback(get(cookiePair(start, PendingLoginCookie.NAME),
                "code=c1&state=" + stateOf(start)));
    }

    private BffResponse stepUpCallback(ProducedBff bff) {
        SessionRecord sessionRecord = SessionRecord.builder().iss(provider.issuer()).sub("sub-alice")
                .amr(List.of()).groups(List.of()).build();
        String setCookie = bff.sessions.bind(null, sessionRecord, new StoredToken("at-1", null, null, null, null,
                "sub-alice")).orElseThrow().setCookieHeaders().getFirst();
        String cookie = setCookie.substring(0, setCookie.indexOf(';'));
        BffResponse start = bff.endpoints.stepUp(sameOriginGet(cookie, "max_age=5"));
        assertEquals(302, start.status(), "the step-up starts");
        return bff.endpoints.callback(get(cookie, "code=c1&state=" + stateOf(start)));
    }

    private void refuseClientAuthentication() {
        provider.tokenStatus = 401;
        provider.tokenError = "invalid_client";
    }

    @Nested
    @DisplayName("Login")
    class Login {

        @Test
        @DisplayName("answers 400 when the provider refuses the code with invalid_grant")
        void shouldAnswer400ForRefusedCode() {
            BffResponse response = loginCallback(new ProducedBff(provider.issuer(), Map.of()));

            assertAll(
                    () -> assertEquals(400, response.status()),
                    () -> assertEquals(BffProblem.LOGIN_REFUSED.body(), response.body()),
                    () -> assertEquals(1, provider.tokenRequests.size(), "the code reached the token endpoint"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "TokenSheriffBff-100: Login refused: CredentialRejectedException");
        }

        @Test
        @DisplayName("answers 400 and logs an error when the provider refuses the client authentication")
        void shouldAnswer400ForRefusedClientAuthentication() {
            refuseClientAuthentication();

            BffResponse response = loginCallback(new ProducedBff(provider.issuer(), Map.of()));

            assertAll(
                    () -> assertEquals(400, response.status()),
                    () -> assertEquals(BffProblem.LOGIN_REFUSED.body(), response.body()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                    "TokenSheriffBff-202: The identity provider refused the client authentication during code exchange");
        }

        @Test
        @DisplayName("answers 502 when the token endpoint fails with a server error")
        void shouldAnswer502ForServerError() {
            provider.tokenStatus = 500;

            BffResponse response = loginCallback(new ProducedBff(provider.issuer(), Map.of()));

            assertEquals(502, response.status());
        }
    }

    @Nested
    @DisplayName("Step-up")
    class StepUp {

        private final Map<String, String> stepUpOn = Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true");

        @Test
        @DisplayName("answers 400 when the provider refuses the code with invalid_grant")
        void shouldAnswer400ForRefusedCode() {
            BffResponse response = stepUpCallback(new ProducedBff(provider.issuer(), stepUpOn));

            assertAll(
                    () -> assertEquals(400, response.status()),
                    () -> assertEquals(BffProblem.STEP_UP_REFUSED.body(), response.body()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "TokenSheriffBff-105: Step-up refused: CredentialRejectedException");
        }

        @Test
        @DisplayName("answers 400 and logs an error when the provider refuses the client authentication")
        void shouldAnswer400ForRefusedClientAuthentication() {
            refuseClientAuthentication();

            BffResponse response = stepUpCallback(new ProducedBff(provider.issuer(), stepUpOn));

            assertAll(
                    () -> assertEquals(400, response.status()),
                    () -> assertEquals(BffProblem.STEP_UP_REFUSED.body(), response.body()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.ERROR,
                    "TokenSheriffBff-202: The identity provider refused the client authentication during step-up"
                            + " code exchange");
        }

        @Test
        @DisplayName("answers 502 when the token endpoint fails with a server error")
        void shouldAnswer502ForServerError() {
            provider.tokenStatus = 500;

            BffResponse response = stepUpCallback(new ProducedBff(provider.issuer(), stepUpOn));

            assertEquals(502, response.status());
        }
    }
}
