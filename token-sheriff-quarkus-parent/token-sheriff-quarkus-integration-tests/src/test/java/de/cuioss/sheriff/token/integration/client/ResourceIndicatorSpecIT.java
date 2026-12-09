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

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.flow.ClientCredentialsFlow;
import de.cuioss.sheriff.token.client.flow.InvalidTargetException;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.token.RotationResult;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.TestRealm;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.tools.logging.CuiLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Resource indicators (RFC 8707, requirement {@code CLIENT-34}) on the token requests, driven through
 * the production client engine against the real Keycloak container — no hand-rolled token request.
 * <p>
 * Two legs are covered:
 * <ul>
 *   <li>the {@code client_credentials} grant of the {@code integration} realm's service-account client,
 *       run through {@link ClientCredentialsFlow} with one and then two configured resources;</li>
 *   <li>the {@code refresh_token} grant of the {@code client-engine} realm, redeeming a refresh token
 *       acquired through the direct-access grant with the per-call resource overload
 *       {@link RefreshFlow#refresh(de.cuioss.sheriff.token.client.discovery.ProviderMetadata, String, List, List)}.</li>
 * </ul>
 * The Keycloak test server does not implement RFC 8707. For a single {@code resource} parameter the
 * observable contract is acceptance: the server accepts or ignores the parameter and never refuses it with
 * {@code invalid_target}, so the single-resource and refresh legs assert that a validated token is issued
 * and no {@link InvalidTargetException} is raised. There is deliberately no assertion on the token's
 * {@code aud} claim.
 * <p>
 * The multi-value wire form (one {@code resource} parameter per entry, RFC 8707 §2) is pinned by
 * {@code ResourceIndicatorWireFormatTest} in the client module, together with parameter name, order and
 * encoding. Keycloak refuses the request that carries two {@code resource} parameters with HTTP 400, so
 * against this server the observable contract for the two-resource case is a plain
 * {@link TransportException} naming status 400 — never an {@link InvalidTargetException}.
 */
@DisplayName("Resource indicators against real Keycloak")
class ResourceIndicatorSpecIT extends BaseIntegrationTest {

    private static final CuiLogger LOGGER = new CuiLogger(ResourceIndicatorSpecIT.class);

    private static final String RESOURCE = "https://resource.example/api";
    private static final String SECOND_RESOURCE = "https://resource.example/reports";

    private static final String FAST_CLIENT_ID = "refresh-fast-client";
    private static final String FAST_CLIENT_SECRET = "refresh-fast-secret";

    private static final List<String> REFRESH_SCOPES = List.of("openid", "profile", "email");

    @Test
    @DisplayName("Should issue a client_credentials token when one resource is configured")
    void shouldIssueClientCredentialsTokenWithOneResource() {
        AccessTokenContent token = assertDoesNotThrow(() -> obtainClientCredentialsToken(List.of(RESOURCE)),
                "Keycloak must accept or ignore a single resource, never refuse it with invalid_target");

        assertIssuedByIntegrationRealm(token);
    }

    /**
     * Two configured resources go on the wire as two {@code resource} parameters (pinned by
     * {@code ResourceIndicatorWireFormatTest}). Keycloak does not implement RFC 8707 and answers this
     * request with HTTP 400; that refusal must surface as a plain {@link TransportException}, never as
     * the typed {@link InvalidTargetException}.
     */
    @Test
    @DisplayName("Keycloak does not implement RFC 8707 and refuses two resource parameters with HTTP 400")
    void shouldSurfaceKeycloakRefusalOfRepeatedResourceParameterAsPlainTransportException() {
        TransportException thrown = assertThrows(TransportException.class,
                () -> obtainClientCredentialsToken(List.of(RESOURCE, SECOND_RESOURCE)),
                "Keycloak refuses two resource parameters, so two resources must not yield a token");
        LOGGER.debug("two-resource refusal: %s", thrown.getMessage());

        assertAll("Keycloak refusal of repeated resource parameters",
                () -> assertEquals(TransportException.class, thrown.getClass(),
                        "a 400 that does not name invalid_target must stay a plain TransportException"),
                () -> assertNotNull(thrown.getMessage(), "the refusal must carry a detail message"),
                () -> assertTrue(thrown.getMessage().contains("400"),
                        "the refusal must name HTTP status 400, was: " + thrown.getMessage()));
    }

    @Test
    @DisplayName("Should rotate a refresh token when the refresh names a per-call resource")
    void shouldRefreshWithPerCallResource() {
        TestRealm.TokenResponse acquired = TestRealm.createClientEngineFastRefreshRealm().obtainValidToken();
        assertNotNull(acquired.refreshToken(), "the fast-expiry client must issue a refresh token");

        ClientConfiguration configuration =
                RefreshEngineSupport.clientConfiguration(FAST_CLIENT_ID, FAST_CLIENT_SECRET, List.of());
        // The validator schedules cache eviction that only close() stops, so it lives for this flow only.
        try (TokenValidator validator = RefreshEngineSupport.tokenValidator()) {
            RefreshFlow refreshFlow = RefreshEngineSupport.refreshFlow(configuration,
                    RefreshEngineSupport.accessTokenBridge(validator));

            RotationResult rotation = assertDoesNotThrow(
                    () -> refreshFlow.refresh(RefreshEngineSupport.discoveredProviderMetadata(),
                            acquired.refreshToken(), REFRESH_SCOPES, List.of(RESOURCE)),
                    "Keycloak must accept or ignore a per-call resource on the refresh, never refuse it with "
                            + "invalid_target");
            LOGGER.debug("refresh with resource rotated=%s", rotation.rotated());

            assertAll("refresh with a per-call resource",
                    () -> assertTrue(rotation.rotated(), "the AS must issue a rotated token"),
                    () -> assertNotEquals(acquired.refreshToken(), rotation.refreshToken(),
                            "the rotated refresh token must differ from the redeemed one"),
                    () -> assertEquals(RefreshEngineSupport.ISSUER, rotation.accessToken().getIssuer(),
                            "the validated access token must carry the realm's issuer identity"));
        }
    }

    /**
     * Runs the production client-credentials flow for the {@code integration} realm's service-account
     * client with {@code resources} configured. The validator is closed once the token request and its
     * validation are done, so its cache-eviction scheduling never outlives the flow.
     */
    private static AccessTokenContent obtainClientCredentialsToken(List<String> resources) {
        ClientConfiguration configuration = RefreshEngineSupport.integrationClientConfiguration(
                RefreshEngineSupport.INTEGRATION_CLIENT_ID, RefreshEngineSupport.INTEGRATION_CLIENT_SECRET,
                resources);
        try (TokenValidator validator = RefreshEngineSupport.integrationTokenValidator()) {
            TokenValidationBridge bridge = RefreshEngineSupport.accessTokenBridge(validator);
            ClientCredentialsFlow flow = new ClientCredentialsFlow(configuration,
                    new TokenEndpointClient(configuration), bridge,
                    RefreshEngineSupport.clientAuthentication(configuration));
            return flow.obtainToken(RefreshEngineSupport.integrationProviderMetadata());
        }
    }

    private static void assertIssuedByIntegrationRealm(AccessTokenContent token) {
        assertAll("client_credentials token",
                () -> assertNotNull(token, "a validated access token must be issued"),
                () -> assertEquals(RefreshEngineSupport.INTEGRATION_ISSUER, token.getIssuer(),
                        "the validated access token must carry the integration realm's issuer identity"));
    }
}
