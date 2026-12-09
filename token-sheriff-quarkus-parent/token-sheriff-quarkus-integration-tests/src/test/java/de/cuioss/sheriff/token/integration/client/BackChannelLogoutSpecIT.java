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

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.logout.BackChannelLogoutHandler;
import de.cuioss.sheriff.token.client.logout.BackChannelLogoutResult;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenCheck;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator;
import de.cuioss.tools.logging.CuiLogger;
import io.restassured.path.json.JsonPath;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * OpenID Connect Back-Channel Logout 1.0 against the real Keycloak container ({@code CLIENT-35}).
 * <p>
 * Keycloak signs and delivers the logout tokens; the production {@link BackChannelLogoutHandler} maps them
 * to session selectors. Keycloak delivers them to the compose service {@code backchannel-sink}, and the
 * {@link BackChannelLogoutReceiver} reads them back through its loopback-only port. In {@code @BeforeAll} the
 * spec creates two ephemeral confidential clients in realm {@code integration} through
 * {@link KeycloakAdminSupport}, each with a run-unique {@code clientId} and the sink URL for that client as
 * its {@code backchannel.logout.url}: one asks for {@code sid} in the logout token
 * ({@code backchannel.logout.session.required=true}), the other does not. {@code @AfterAll} deletes both
 * clients and closes the receiver, so no ephemeral client is left in the realm.
 * <p>
 * Each case obtains an ID token for {@code integration-user} through the direct-access grant with one of the
 * clients and ends exactly that session with an RP-initiated end-session request carrying
 * {@code id_token_hint} and {@code client_id} — never with an admin log-out of the user, so the sessions
 * other specs hold for the shared user are untouched. The captured token is handled by a
 * {@link BackChannelLogoutHandler} over a {@link LogoutTokenValidator} whose {@link TokenValidator} loads the
 * realm JWKS over the chain-validating test truststore, as {@link PushedAuthorizationFlowSpecIT} wires it.
 */
@DisplayName("Back-channel logout tokens from real Keycloak mapped to session selectors")
class BackChannelLogoutSpecIT extends BaseIntegrationTest {

    private static final CuiLogger LOGGER = new CuiLogger(BackChannelLogoutSpecIT.class);

    private static final String REALM = "integration";
    private static final String ISSUER = KeycloakUrlSupport.EXTERNAL_BASE + "/realms/" + REALM;
    private static final String DISCOVERY_CLIENT_ID = "integration-client";
    private static final String DISCOVERY_CLIENT_SECRET = "integration-secret";
    private static final String USERNAME = "integration-user";
    private static final String PASSWORD = "integration-password";

    private static final String RUN_ID = UUID.randomUUID().toString().substring(0, 8);
    private static final String SID_CLIENT_ID = "backchannel-sid-" + RUN_ID;
    private static final String SUB_CLIENT_ID = "backchannel-sub-" + RUN_ID;
    private static final String CLIENT_SECRET = "backchannel-secret-" + RUN_ID;

    private static final Duration DELIVERY_TIMEOUT = Duration.ofSeconds(15);
    private static final Duration FRESHNESS_WINDOW = Duration.ofMinutes(5);
    private static final int REPLAY_GUARD_CAPACITY = 64;

    private static BackChannelLogoutReceiver receiver;
    private static ProviderMetadata metadata;
    private static TokenValidator tokenValidator;
    private static boolean sidClientCreated;
    private static boolean subClientCreated;

    @BeforeAll
    static void createClientsAndReceiver() throws Exception {
        receiver = new BackChannelLogoutReceiver();
        metadata = new DiscoveryResolver(discoveryConfiguration()).resolve();
        tokenValidator = tokenValidator(Objects.requireNonNull(metadata.jwksUri, "realm advertises no jwks_uri"));
        KeycloakAdminSupport.createBackChannelLogoutClient(REALM, SID_CLIENT_ID, CLIENT_SECRET,
                receiver.url(SID_CLIENT_ID), true);
        sidClientCreated = true;
        KeycloakAdminSupport.createBackChannelLogoutClient(REALM, SUB_CLIENT_ID, CLIENT_SECRET,
                receiver.url(SUB_CLIENT_ID), false);
        subClientCreated = true;
    }

    @AfterAll
    static void deleteClientsAndReceiver() throws Exception {
        try {
            // Each deletion runs on its own, so a failing deletion of one client never skips the other;
            // assertAll reports every failure.
            assertAll("delete the ephemeral back-channel logout clients",
                    () -> {
                        if (sidClientCreated) {
                            KeycloakAdminSupport.deleteClient(REALM, SID_CLIENT_ID);
                        }
                    },
                    () -> {
                        if (subClientCreated) {
                            KeycloakAdminSupport.deleteClient(REALM, SUB_CLIENT_ID);
                        }
                    });
        } finally {
            if (receiver != null) {
                receiver.close();
            }
            if (tokenValidator != null) {
                tokenValidator.close();
            }
        }
    }

    @Test
    @DisplayName("Should select the single session named by sid for a session-required client")
    void shouldSelectSessionBySid() throws Exception {
        IdTokenClaims idToken = obtainIdToken(SID_CLIENT_ID);
        String logoutToken = endSessionAndCaptureLogoutToken(idToken, SID_CLIENT_ID);

        BackChannelLogoutResult result = handler(SID_CLIENT_ID).handle(logoutToken);

        assertTrue(result.isAccepted(), "Keycloak's logout token must be accepted, got " + result);
        LogoutSessionSelector selector = result.getSelector().orElseThrow();
        LogoutSessionSelector.BySession bySession = assertInstanceOf(LogoutSessionSelector.BySession.class, selector,
                "a logout token carrying sid must select one session");
        assertAll("the selector names the realm and the ended session",
                () -> assertEquals(ISSUER, bySession.issuer()),
                () -> assertEquals(idToken.sid(), bySession.sessionId(),
                        "the selected sid must be the sid of the ID token whose session was ended"));
    }

    @Test
    @DisplayName("Should select every session of the subject for a client that does not require sid")
    void shouldSelectSessionsBySubject() throws Exception {
        IdTokenClaims idToken = obtainIdToken(SUB_CLIENT_ID);
        String logoutToken = endSessionAndCaptureLogoutToken(idToken, SUB_CLIENT_ID);

        BackChannelLogoutResult result = handler(SUB_CLIENT_ID).handle(logoutToken);

        assertTrue(result.isAccepted(), "Keycloak's logout token must be accepted, got " + result);
        LogoutSessionSelector selector = result.getSelector().orElseThrow();
        LogoutSessionSelector.BySubject bySubject = assertInstanceOf(LogoutSessionSelector.BySubject.class, selector,
                "a logout token without sid must select the sessions of its subject");
        assertAll("the selector names the realm and the user",
                () -> assertEquals(ISSUER, bySubject.issuer()),
                () -> assertEquals(idToken.sub(), bySubject.subject(),
                        "the selected sub must be the sub of the ID token whose session was ended"));
    }

    @Test
    @DisplayName("Should refuse the same logout token handed to the same handler a second time as replayed")
    void shouldRefuseReplayedLogoutToken() throws Exception {
        IdTokenClaims idToken = obtainIdToken(SID_CLIENT_ID);
        String logoutToken = endSessionAndCaptureLogoutToken(idToken, SID_CLIENT_ID);
        BackChannelLogoutHandler handler = handler(SID_CLIENT_ID);

        BackChannelLogoutResult first = handler.handle(logoutToken);
        BackChannelLogoutResult second = handler.handle(logoutToken);

        assertAll("the replay guard admits the token once",
                () -> assertTrue(first.isAccepted(), "the first delivery must be accepted, got " + first),
                () -> assertEquals(Optional.of(LogoutTokenCheck.REPLAYED), second.getFailedCheck(),
                        "the second delivery must be refused as replayed"),
                () -> assertTrue(second.getSelector().isEmpty(), "a refused token must carry no selector"));
    }

    @Test
    @DisplayName("Should refuse a Keycloak-signed logout token addressed to a different audience")
    void shouldRefuseLogoutTokenForOtherAudience() throws Exception {
        IdTokenClaims idToken = obtainIdToken(SID_CLIENT_ID);
        String logoutToken = endSessionAndCaptureLogoutToken(idToken, SID_CLIENT_ID);

        BackChannelLogoutResult result = handler("not-" + SID_CLIENT_ID).handle(logoutToken);

        assertAll("a token for another client is refused on its audience",
                () -> assertEquals(Optional.of(LogoutTokenCheck.AUDIENCE), result.getFailedCheck(),
                        "the token must pass signature, type and issuer and be refused on aud, got " + result),
                () -> assertTrue(result.getSelector().isEmpty(), "a refused token must carry no selector"));
    }

    /**
     * Ends the one session the ID token belongs to through RP-initiated logout and returns the logout token
     * Keycloak delivered to the sink for it.
     */
    private static String endSessionAndCaptureLogoutToken(IdTokenClaims idToken, String clientId) throws Exception {
        receiver.clear(clientId);
        String endSession = Objects.requireNonNull(metadata.endSessionEndpoint, "realm advertises no end_session_endpoint")
                + "?" + param("id_token_hint", idToken.raw())
                + "&" + param("client_id", clientId);
        HttpResponse<String> response = engineClient().send(HttpRequest.newBuilder(URI.create(endSession)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        LOGGER.debug("End-session response for %s: status=%s", clientId, response.statusCode());
        assertTrue(response.statusCode() < 400,
                "Keycloak must accept the RP-initiated end-session request, got status " + response.statusCode());
        return receiver.awaitToken(clientId, DELIVERY_TIMEOUT);
    }

    /** Obtains an ID token for the integration user through the direct-access grant with {@code clientId}. */
    private static IdTokenClaims obtainIdToken(String clientId) throws Exception {
        String form = param("grant_type", "password")
                + "&" + param("client_id", clientId)
                + "&" + param("client_secret", CLIENT_SECRET)
                + "&" + param("username", USERNAME)
                + "&" + param("password", PASSWORD)
                + "&" + param("scope", "openid");
        HttpResponse<String> response = engineClient().send(HttpRequest.newBuilder()
                .uri(URI.create(Objects.requireNonNull(metadata.tokenEndpoint, "realm advertises no token_endpoint")))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(form))
                .build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, response.statusCode(), "the direct-access grant must succeed for " + clientId);
        String raw = JsonPath.from(response.body()).getString("id_token");
        assertNotNull(raw, "Keycloak must issue an id_token for the openid-scoped grant");
        String[] parts = raw.split("\\.");
        JsonPath claims = JsonPath.from(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        IdTokenClaims idToken = new IdTokenClaims(raw, claims.getString("sub"), claims.getString("sid"));
        assertAll("the ID token names the user and its session",
                () -> assertNotNull(idToken.sub(), "the ID token must carry sub"),
                () -> assertNotNull(idToken.sid(), "the ID token must carry sid"));
        return idToken;
    }

    /** A handler whose validator expects the realm issuer and {@code expectedAudience}. */
    private static BackChannelLogoutHandler handler(String expectedAudience) {
        return new BackChannelLogoutHandler(LogoutTokenValidator.builder()
                .tokenValidator(tokenValidator)
                .expectedIssuer(ISSUER)
                .expectedAudience(expectedAudience)
                .freshnessWindow(FRESHNESS_WINDOW)
                .replayGuardCapacity(REPLAY_GUARD_CAPACITY)
                .clock(Clock.systemUTC())
                .build());
    }

    private static ClientConfiguration discoveryConfiguration() {
        return ClientConfiguration.builder()
                .issuer(ISSUER)
                .clientId(DISCOVERY_CLIENT_ID)
                .clientSecret(DISCOVERY_CLIENT_SECRET)
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .sslContext(RefreshEngineSupport.chainValidatingSslContext())
                // The host-mapped Keycloak is reached on localhost.
                .allowLoopbackEgress(true)
                .build();
    }

    private static TokenValidator tokenValidator(String jwksUri) {
        HttpJwksLoaderConfig jwksConfig = HttpJwksLoaderConfig.builder()
                .jwksUrl(jwksUri)
                .issuerIdentifier(ISSUER)
                .sslContext(RefreshEngineSupport.chainValidatingSslContext())
                .allowLoopbackEgress(true)
                .build();
        return TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder()
                        .issuerIdentifier(ISSUER)
                        .audienceValidationDisabled(true)
                        .httpJwksLoaderConfig(jwksConfig)
                        .build())
                .build();
    }

    private static HttpClient engineClient() {
        return HttpClient.newBuilder()
                .sslContext(RefreshEngineSupport.chainValidatingSslContext())
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    private static String param(String key, String value) {
        return URLEncoder.encode(key, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** The raw ID token and the two claims a selector is compared against. */
    private record IdTokenClaims(String raw, @Nullable String sub, @Nullable String sid) {
    }
}
