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
package de.cuioss.sheriff.token.client.logout;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Optional;
import java.util.Set;
import java.util.logging.LogRecord;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The logout step: best-effort revocation of the removed bundle's tokens, refresh token first, with a
 * per-instance WARN-then-DEBUG failure latch, and an end-session redirect built only when it can be.
 * <p>
 * Revocation runs against a mock revocation endpoint answering a configurable status; the end-session
 * endpoint is never called, the step only builds the redirect URL. Debug logging is enabled for the
 * step so the no-token-in-logs assertions also cover the debug lines.
 */
@EnableTestLogger(debug = LogoutStep.class)
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("LogoutStep best-effort revocation and end-session redirect")
class LogoutStepTest {

    private static final String END_SESSION_ENDPOINT = "https://as.example.com/realms/demo/logout";
    private static final String REGISTERED_REDIRECT = "https://rp.example.com/postlogout";
    private static final String WARN_119 = "TokenSheriffClient-119";

    @Getter
    private final RevocationDispatcher moduleDispatcher = new RevocationDispatcher();

    private final EndSessionFlow endSessionFlow =
            new EndSessionFlow(new PostLogoutRedirectValidator(Set.of(REGISTERED_REDIRECT)));

    private ClientConfiguration config;
    private ProviderMetadata metadata;
    private String accessToken;
    private String refreshToken;
    private String idToken;

    @BeforeEach
    void setUp(URIBuilder uriBuilder) {
        moduleDispatcher.status(200);
        config = ClientConfiguration.builder()
                .issuer("https://" + Generators.letterStrings(3, 10).next() + ".example.com")
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
        metadata = new ProviderMetadata();
        metadata.revocationEndpoint = uriBuilder.addPathSegment("revoke").buildAsString();
        metadata.endSessionEndpoint = END_SESSION_ENDPOINT;
        // Disjoint length ranges keep the three generated tokens distinct.
        accessToken = Generators.letterStrings(20, 29).next();
        refreshToken = Generators.letterStrings(30, 39).next();
        idToken = Generators.letterStrings(40, 49).next();
    }

    @Test
    @DisplayName("Should revoke the refresh token first, then the access token, each with its hint")
    void shouldRevokeRefreshThenAccess(MockWebServer server) throws Exception {
        LogoutResult result = step().logout(bundle(), metadata, auth(), REGISTERED_REDIRECT, null);

        assertEquals(2, server.getRequestCount(), "both tokens must be revoked");
        String first = body(server.takeRequest());
        String second = body(server.takeRequest());
        assertAll("revocation order",
                () -> assertTrue(first.contains("token=" + refreshToken), "the refresh token goes first"),
                () -> assertTrue(first.contains("token_type_hint=refresh_token"), "first hint: refresh_token"),
                () -> assertTrue(second.contains("token=" + accessToken), "the access token goes second"),
                () -> assertTrue(second.contains("token_type_hint=access_token"), "second hint: access_token"),
                () -> assertNotNull(result.redirect(), "the redirect is still built"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LogoutStep.class);
    }

    @Test
    @DisplayName("Should revoke only the access token when the bundle carries no refresh token")
    void shouldRevokeOnlyAccessTokenWithoutRefreshToken(MockWebServer server) throws Exception {
        var bundle = new StoredToken(accessToken, null, idToken, null, null, null);

        step().logout(bundle, metadata, auth(), null, null);

        assertEquals(1, server.getRequestCount(), "only the access token can be revoked");
        assertTrue(body(server.takeRequest()).contains("token_type_hint=access_token"));
    }

    @Test
    @DisplayName("Should revoke only the access token, and log no WARN, when the stored refresh token is blank")
    void shouldRevokeOnlyAccessTokenWithBlankRefreshToken(MockWebServer server) throws Exception {
        var bundle = new StoredToken(accessToken, " ", idToken, null, null, null);

        step().logout(bundle, metadata, auth(), null, null);

        assertEquals(1, server.getRequestCount(), "a blank refresh token is not sent for revocation");
        String only = body(server.takeRequest());
        assertAll("access token only",
                () -> assertTrue(only.contains("token=" + accessToken), "the access token is revoked"),
                () -> assertTrue(only.contains("token_type_hint=access_token"), "with the access_token hint"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LogoutStep.class);
    }

    @Test
    @DisplayName("Should not throw on a revocation failure, attempt both tokens and log WARN 119 once")
    void shouldReportRevocationFailureWithoutThrowing(MockWebServer server) {
        moduleDispatcher.status(400);
        var step = step();
        var bundle = bundle();
        var clientAuth = auth();

        LogoutResult result = assertDoesNotThrow(
                () -> step.logout(bundle, metadata, clientAuth, REGISTERED_REDIRECT, null));

        assertAll("failed revocation",
                () -> assertEquals(2, server.getRequestCount(), "the second revocation is not skipped"),
                () -> assertNotNull(result.redirect(), "a revocation failure does not drop the redirect"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, WARN_119);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "failed again");
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("Should log later failures of the same instance at DEBUG only, a new instance warns again")
    void shouldLatchWarnPerInstance() {
        moduleDispatcher.status(400);
        var step = step();

        step.logout(bundle(), metadata, auth(), null, null);
        step.logout(bundle(), metadata, auth(), null, null);
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, WARN_119);

        step().logout(bundle(), metadata, auth(), null, null);
        long warnings = TestLoggerFactory.getTestHandler().getRecords().stream()
                .filter(logRecord -> String.valueOf(logRecord.getMessage()).contains(WARN_119))
                .count();
        assertEquals(2, warnings, "the latch is per instance: a second step reports its first failure");
    }

    @Test
    @DisplayName("Should warn again when revocation fails after it had worked in between")
    void shouldWarnAgainAfterALaterOutage() {
        var step = step();
        for (int status : new int[]{400, 400, 200, 400}) {
            moduleDispatcher.status(status);
            step.logout(bundle(), metadata, auth(), null, null);
        }

        assertEquals(2, TestLoggerFactory.getTestHandler().getRecords().stream()
                .filter(logRecord -> String.valueOf(logRecord.getMessage()).contains(WARN_119))
                .count(), "one WARN per outage: the second logout belongs to the first outage");
    }

    @Test
    @DisplayName("Should catch any unchecked exception from an overriding revoke")
    void shouldCatchUncheckedExceptionFromOverriddenRevoke() {
        var throwingClient = new RevocationClient(config) {
            @Override
            public void revoke(String revocationEndpoint, String token, @Nullable String tokenTypeHint,
                    ClientAuthentication clientAuthentication) {
                throw new IllegalStateException("overriding revoke failed");
            }
        };
        var step = new LogoutStep(throwingClient, endSessionFlow);
        var bundle = bundle();
        var clientAuth = auth();

        assertDoesNotThrow(() -> step.logout(bundle, metadata, clientAuth, null, null));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, WARN_119);
    }

    @Test
    @DisplayName("Should send nothing when the provider advertises no revocation endpoint")
    void shouldSendNothingWithoutRevocationEndpoint(MockWebServer server) {
        metadata.revocationEndpoint = null;

        LogoutResult result = step().logout(bundle(), metadata, auth(), REGISTERED_REDIRECT, null);

        assertEquals(0, server.getRequestCount(), "no revocation request may be sent");
        assertNotNull(result.redirect(), "the redirect does not depend on revocation");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LogoutStep.class);
    }

    /** The one input a no-redirect case withholds; every other redirect input is present. */
    enum MissingRedirectInput {
        END_SESSION_ENDPOINT("the provider advertises no end-session endpoint"),
        ID_TOKEN("the bundle carries no ID token"),
        REDIRECT_URI("no post-logout redirect URI is given");

        private final String description;

        MissingRedirectInput(String description) {
            this.description = description;
        }

        @Override
        public String toString() {
            return description;
        }
    }

    @ParameterizedTest(name = "Should build no redirect when {0}")
    @EnumSource(MissingRedirectInput.class)
    @DisplayName("Should build no redirect when one redirect input is missing")
    void shouldBuildNoRedirectWhenAnInputIsMissing(MissingRedirectInput missing) {
        if (missing == MissingRedirectInput.END_SESSION_ENDPOINT) {
            metadata.endSessionEndpoint = null;
        }
        var bundle = missing == MissingRedirectInput.ID_TOKEN
                ? new StoredToken(accessToken, refreshToken, null, null, null, null)
                : bundle();
        @Nullable String redirectUri = missing == MissingRedirectInput.REDIRECT_URI ? null : REGISTERED_REDIRECT;

        assertNoRedirect(step().logout(bundle, metadata, auth(), redirectUri, null));
    }

    @Test
    @DisplayName("Should revoke both tokens and build no redirect, without throwing, for a blank state")
    void shouldBuildNoRedirectForBlankState(MockWebServer server) {
        var step = step();
        var bundle = bundle();
        var clientAuth = auth();

        LogoutResult result = assertDoesNotThrow(
                () -> step.logout(bundle, metadata, clientAuth, REGISTERED_REDIRECT, " "));

        assertNoRedirect(result);
        assertEquals(2, server.getRequestCount(), "both tokens are revoked before the redirect is attempted");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG,
                IllegalArgumentException.class.getName());
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, LogoutStep.class);
        assertNoTokenLogged();
    }

    @Test
    @DisplayName("Should build no redirect, and not throw, for an unregistered redirect URI")
    void shouldBuildNoRedirectForUnregisteredRedirectUri() {
        var step = step();
        var bundle = bundle();
        var clientAuth = auth();

        LogoutResult result = assertDoesNotThrow(
                () -> step.logout(bundle, metadata, clientAuth, "https://attacker.example.com/cb", null));

        assertNoRedirect(result);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "could not be built");
    }

    @Test
    @DisplayName("Should generate a state when none is supplied and report it in the result")
    void shouldReportGeneratedState() {
        LogoutResult result = step().logout(bundle(), metadata, auth(), REGISTERED_REDIRECT, null);

        String state = result.state();
        String redirect = result.redirect();
        assertNotNull(state, "a generated state is reported");
        assertNotNull(redirect, "the redirect is built");
        assertAll("generated state",
                () -> assertTrue(state.matches("[A-Za-z0-9_-]{43}"), "a base64url 32-byte state: " + state),
                () -> assertTrue(redirect.contains("state=" + state), "the redirect carries the reported state"),
                () -> assertDoesNotThrow(() -> endSessionFlow.verifyPostLogoutState(state, state),
                        "the reported state is the one to verify on the way back"));
    }

    @Test
    @DisplayName("Should use and report a supplied state")
    void shouldReportSuppliedState() {
        String supplied = Generators.letterStrings(20, 40).next();

        LogoutResult result = step().logout(bundle(), metadata, auth(), REGISTERED_REDIRECT, supplied);

        String redirect = result.redirect();
        assertNotNull(redirect, "the redirect is built");
        assertAll("supplied state",
                () -> assertEquals(supplied, result.state(), "the supplied state is reported"),
                () -> assertTrue(redirect.contains("state=" + supplied), "the redirect carries the supplied state"));
    }

    @Test
    @DisplayName("Should render neither the ID token nor the state in the result's string form")
    void shouldRedactResultInToString() {
        LogoutResult result = step().logout(bundle(), metadata, auth(), REGISTERED_REDIRECT, null);

        String rendered = result.toString();

        String state = result.state();
        assertNotNull(state, "a state is reported with the redirect");
        assertAll("redaction",
                () -> assertFalse(rendered.contains(idToken), "the ID token in the redirect must not be rendered"),
                () -> assertFalse(rendered.contains(state), "the state must not be rendered"),
                () -> assertTrue(rendered.contains("<redacted>"), "the values' presence stays visible"));
    }

    @Test
    @DisplayName("Should hold absent values as null components and render them as empty")
    void shouldHoldAbsentValuesAsNull() {
        LogoutResult result = step().logout(bundle(), metadata, auth(), null, null);

        assertAll("no redirect, no state",
                () -> assertEquals(new LogoutResult(null, null), result,
                        "an absent redirect and state are null components, not stored containers"),
                () -> assertEquals("LogoutResult[redirect=empty, state=empty]", result.toString(),
                        "absence stays visible in the string form"));
    }

    @Test
    @DisplayName("Should reject null construction and logout arguments")
    void shouldRejectNullArguments() {
        var revocationClient = new RevocationClient(config);
        var step = step();
        var bundle = bundle();
        var clientAuth = auth();

        assertAll("null arguments",
                () -> assertThrows(NullPointerException.class, () -> new LogoutStep(null, endSessionFlow)),
                () -> assertThrows(NullPointerException.class, () -> new LogoutStep(revocationClient, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> step.logout(null, metadata, clientAuth, null, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> step.logout(bundle, null, clientAuth, null, null)),
                () -> assertThrows(NullPointerException.class,
                        () -> step.logout(bundle, metadata, null, null, null)));
    }

    private LogoutStep step() {
        return new LogoutStep(new RevocationClient(config), endSessionFlow);
    }

    private StoredToken bundle() {
        return new StoredToken(accessToken, refreshToken, idToken, null, null, null);
    }

    private ClientSecretBasicAuth auth() {
        return new ClientSecretBasicAuth(config.getClientId(), config.getClientSecret());
    }

    private static String body(RecordedRequest request) {
        return request.getBody() == null ? "" : request.getBody().utf8();
    }

    private static void assertNoRedirect(LogoutResult result) {
        assertAll("no redirect",
                () -> assertNull(result.redirect(), "no redirect may be built"),
                () -> assertNull(result.state(), "no state is reported without a redirect"));
    }

    /** No captured record, at any level, carries the access, refresh or ID token. */
    private void assertNoTokenLogged() {
        for (LogRecord logRecord : TestLoggerFactory.getTestHandler().getRecords()) {
            String message = String.valueOf(logRecord.getMessage());
            assertAll("no token value in: " + message,
                    () -> assertFalse(message.contains(accessToken), "the access token must not be logged"),
                    () -> assertFalse(message.contains(refreshToken), "the refresh token must not be logged"),
                    () -> assertFalse(message.contains(idToken), "the ID token must not be logged"));
        }
    }

    /** Revocation-endpoint dispatcher answering a configurable HTTP status. */
    static final class RevocationDispatcher implements ModuleDispatcherElement {

        private int status = 200;

        void status(int status) {
            this.status = status;
        }

        @Override
        public String getBaseUrl() {
            return "/revoke";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.POST);
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            return Optional.of(new MockResponse(status, Headers.of("Content-Type", "application/json"), ""));
        }
    }
}
