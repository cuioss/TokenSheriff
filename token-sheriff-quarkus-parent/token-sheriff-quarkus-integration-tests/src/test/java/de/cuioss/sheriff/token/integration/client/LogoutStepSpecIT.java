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
package de.cuioss.sheriff.token.integration.client;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.EndSessionFlow;
import de.cuioss.sheriff.token.client.logout.LogoutStep;
import de.cuioss.sheriff.token.client.logout.PostLogoutRedirectValidator;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.TestRealm;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives the production {@link LogoutStep} against the real Keycloak container, realm {@code integration},
 * client {@code integration-client} (direct-access grant enabled, {@code *} registered as post-logout
 * redirect URI).
 * <p>
 * The wiring is the one an application performs: configuration and provider metadata come from
 * {@link RefreshEngineSupport} (revocation and end-session endpoints from the realm's own discovery
 * document, chain-validating TLS), the bundle from a real password grant, the revocation through a
 * production {@link RevocationClient} and the redirect through a production {@link EndSessionFlow}.
 * <p>
 * Each case proves its outcome on the server side, not only on the client: a revoked refresh token is
 * refused by Keycloak on a later refresh through the production {@link RefreshFlow}, and the returned
 * redirect is followed (without following any further redirect) and must be answered with a {@code 302}
 * to exactly the post-logout redirect URI carrying the state the result reports. The access-token
 * revocation is asserted as attempted and answered only: RFC 7009 answers {@code 200} even for a token the
 * server does not know, so the answer does not prove the token was live.
 * <p>
 * This integration test goes beyond the specification's client-module done-when gate by operator
 * decision. The log-level latch of the step ({@code WARN} {@code TokenSheriffClient-119} for the first
 * revocation failure, {@code DEBUG} for later ones) is pinned by the unit test {@code LogoutStepTest},
 * not here.
 */
@DisplayName("LogoutStep against real Keycloak")
class LogoutStepSpecIT extends BaseIntegrationTest {

    private static final String POST_LOGOUT_REDIRECT_URI = "https://localhost/callback";
    private static final String HINT_REFRESH_TOKEN = "refresh_token";
    private static final String HINT_ACCESS_TOKEN = "access_token";

    private ClientConfiguration configuration;
    private ClientAuthentication clientAuthentication;
    private RecordingRevocationClient revocationClient;
    private EndSessionFlow endSessionFlow;
    private LogoutStep logoutStep;

    @BeforeEach
    void assembleEngine() {
        configuration = RefreshEngineSupport.integrationClientConfiguration(
                RefreshEngineSupport.INTEGRATION_CLIENT_ID, RefreshEngineSupport.INTEGRATION_CLIENT_SECRET, List.of());
        clientAuthentication = RefreshEngineSupport.clientAuthentication(configuration);
        revocationClient = new RecordingRevocationClient(configuration);
        endSessionFlow = new EndSessionFlow(new PostLogoutRedirectValidator(Set.of(POST_LOGOUT_REDIRECT_URI)));
        logoutStep = new LogoutStep(revocationClient, endSessionFlow);
    }

    @Test
    @DisplayName("Should revoke both tokens and redirect with a generated state")
    void shouldRevokeAndRedirectWithGeneratedState() throws Exception {
        StoredToken bundle = acquireBundle();

        LogoutStep.LogoutResult result = logoutStep.logout(bundle, RefreshEngineSupport.integrationProviderMetadata(),
                clientAuthentication, POST_LOGOUT_REDIRECT_URI, null);

        assertBothRevokedSuccessfully(bundle);
        assertRefreshTokenRefused(bundle);
        assertRedirectAnswered(result);
    }

    @Test
    @DisplayName("Should revoke both tokens and redirect with the supplied state")
    void shouldRevokeAndRedirectWithSuppliedState() throws Exception {
        StoredToken bundle = acquireBundle();
        String suppliedState = UUID.randomUUID().toString();

        LogoutStep.LogoutResult result = logoutStep.logout(bundle, RefreshEngineSupport.integrationProviderMetadata(),
                clientAuthentication, POST_LOGOUT_REDIRECT_URI, suppliedState);

        assertEquals(suppliedState, result.state(),
                "the result must report the supplied state, not a generated one");
        assertBothRevokedSuccessfully(bundle);
        assertRefreshTokenRefused(bundle);
        assertRedirectAnswered(result);
    }

    @Test
    @DisplayName("Should complete the logout and still redirect when the revocation endpoint fails")
    void shouldCompleteLogoutWhenRevocationEndpointFails() throws Exception {
        StoredToken bundle = acquireBundle();

        LogoutStep.LogoutResult result = assertDoesNotThrow(() -> logoutStep.logout(bundle,
                        unreachableRevocation(), clientAuthentication, POST_LOGOUT_REDIRECT_URI, null),
                "a failing revocation endpoint must never abort the logout");

        assertAll("best-effort revocation against a failing endpoint",
                () -> assertEquals(List.of(HINT_REFRESH_TOKEN, HINT_ACCESS_TOKEN),
                        revocationClient.recordedTokenTypeHints(),
                        "both revocations must have been attempted, refresh token first — the second proves a"
                                + " failure of the first does not skip it"),
                () -> assertEquals(2, revocationClient.recordedFailureCount(),
                        "both attempts must have genuinely failed — otherwise the failure branch is untested"),
                () -> assertNotNull(result.redirect(),
                        "a revocation failure must not cost the end-session redirect"));
        assertRedirectAnswered(result);
    }

    @Test
    @DisplayName("Should revoke both tokens and build no redirect when no redirect URI is given")
    void shouldRevokeWithoutRedirectUri() {
        StoredToken bundle = acquireBundle();

        LogoutStep.LogoutResult result = logoutStep.logout(bundle, RefreshEngineSupport.integrationProviderMetadata(),
                clientAuthentication, null, null);

        assertBothRevokedSuccessfully(bundle);
        assertRefreshTokenRefused(bundle);
        assertAll("no redirect without a redirect URI",
                () -> assertNull(result.redirect(), "no redirect may be built without a redirect URI"),
                () -> assertNull(result.state(), "no state is reported when no redirect was built"));
    }

    /**
     * Acquires a real token bundle from {@code integration-client} through the password grant and wraps it
     * as the stored bundle a caller has just removed from its store.
     */
    private static StoredToken acquireBundle() {
        TestRealm.TokenResponse acquired = TestRealm.createIntegrationRealm().obtainValidToken();
        assertNotNull(acquired.refreshToken(), "the integration client must issue a refresh token");
        assertNotNull(acquired.idToken(), "the openid-scoped grant must issue an ID token");
        assertNotNull(acquired.expiresInSeconds(), "Keycloak must report the access-token lifetime");
        return new StoredToken(acquired.accessToken(), acquired.refreshToken(), acquired.idToken(),
                null, Instant.now().plusSeconds(acquired.expiresInSeconds()), null);
    }

    private void assertBothRevokedSuccessfully(StoredToken bundle) {
        assertAll("both RFC 7009 revocations sent and answered",
                () -> assertEquals(List.of(HINT_REFRESH_TOKEN, HINT_ACCESS_TOKEN),
                        revocationClient.recordedTokenTypeHints(),
                        "the refresh token is revoked first, the access token second"),
                () -> assertEquals(List.of(bundle.refreshToken(), bundle.accessToken()),
                        revocationClient.recordedTokens(),
                        "each revocation must name the token its hint announces"),
                () -> assertEquals(0, revocationClient.recordedFailureCount(),
                        "Keycloak must answer both revocations with a success status"));
    }

    /**
     * The server-side proof of the refresh-token revocation: Keycloak refuses a refresh with it as
     * {@code invalid_grant} (RFC 6749 §5.2), which the production flow raises as
     * {@link CredentialRejectedException}. Asserting that narrower type, rather than any
     * {@link TransportException}, keeps a client-authentication failure, a wrong endpoint, a {@code 5xx} or a
     * connection error from passing as proof: only a server that judged the refresh token and declared it
     * invalid produces it.
     */
    private void assertRefreshTokenRefused(StoredToken bundle) {
        RefreshFlow refreshFlow = RefreshEngineSupport.refreshFlow(configuration,
                RefreshEngineSupport.accessTokenBridge(RefreshEngineSupport.integrationTokenValidator()));
        ProviderMetadata metadata = RefreshEngineSupport.integrationProviderMetadata();
        String refreshToken = bundle.refreshToken();
        assertNotNull(refreshToken, "the bundle carries a refresh token");
        assertThrows(CredentialRejectedException.class, () -> refreshFlow.refresh(metadata, refreshToken),
                "Keycloak must refuse a refresh with the refresh token the logout revoked as invalid_grant");
    }

    /**
     * Requests the returned redirect without following redirects and checks Keycloak answers it with a
     * {@code 302} to exactly the post-logout redirect URI carrying the reported state, and that the
     * reported state passes the session-bound state check.
     */
    private void assertRedirectAnswered(LogoutStep.LogoutResult result) throws Exception {
        String redirect = result.redirect();
        String state = result.state();
        assertNotNull(redirect, "the logout must return an end-session redirect");
        assertNotNull(state, "a returned redirect must come with the state it carries");

        HttpResponse<String> response = get(redirect);

        assertEquals(302, response.statusCode(),
                "Keycloak must answer the end-session redirect with a 302 to the post-logout redirect URI");
        String location = response.headers().firstValue("Location").orElse(null);
        assertEquals(POST_LOGOUT_REDIRECT_URI + "?state=" + URLEncoder.encode(state, StandardCharsets.UTF_8),
                location, "Location must be exactly the redirect URI with the reported state as its only parameter");
        assertDoesNotThrow(() -> endSessionFlow.verifyPostLogoutState(state, state),
                "the state the result reports must pass the post-logout state check");
    }

    private static HttpResponse<String> get(String url) throws Exception {
        HttpClient client = HttpClient.newBuilder()
                .sslContext(RefreshEngineSupport.chainValidatingSslContext())
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    /**
     * Provider metadata whose revocation endpoint is a live but wrong path on the container, so the
     * failure is a prompt non-success status inside the production {@code RevocationClient} rather than
     * a connect timeout.
     */
    private static ProviderMetadata unreachableRevocation() {
        ProviderMetadata metadata = RefreshEngineSupport.integrationProviderMetadata();
        metadata.revocationEndpoint = metadata.revocationEndpoint + "-does-not-exist";
        return metadata;
    }

    /**
     * Revocation client that records every RFC 7009 call before delegating to the production
     * implementation, so the logout step's revocations are observed as actual calls.
     */
    private static final class RecordingRevocationClient extends RevocationClient {

        private final List<String> tokenTypeHints = new ArrayList<>();
        private final List<String> tokens = new ArrayList<>();
        private final List<TransportException> failures = new ArrayList<>();

        RecordingRevocationClient(ClientConfiguration configuration) {
            super(configuration);
        }

        @Override
        public void revoke(String revocationEndpoint, String token, String tokenTypeHint,
                ClientAuthentication clientAuthentication) {
            tokenTypeHints.add(tokenTypeHint);
            tokens.add(token);
            try {
                super.revoke(revocationEndpoint, token, tokenTypeHint, clientAuthentication);
            } catch (TransportException failure) {
                // Recorded, then rethrown unchanged: the logout step's best-effort catch is the behaviour
                // under test, so this must not absorb the failure on its behalf.
                failures.add(failure);
                throw failure;
            }
        }

        List<String> recordedTokenTypeHints() {
            return List.copyOf(tokenTypeHints);
        }

        List<String> recordedTokens() {
            return List.copyOf(tokens);
        }

        int recordedFailureCount() {
            return failures.size();
        }
    }
}
