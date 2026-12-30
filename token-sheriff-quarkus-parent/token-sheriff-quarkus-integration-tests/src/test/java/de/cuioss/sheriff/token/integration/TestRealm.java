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
package de.cuioss.sheriff.token.integration;

import de.cuioss.sheriff.token.integration.security.DpopProofHelper;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Configuration and token acquisition for a single OIDC provider/realm.
 * <p>
 * Each instance encapsulates connection details, credentials, and declared
 * {@link Capability capabilities}. Factory methods create pre-configured
 * instances for each supported provider.
 * <p>
 * Adding a new IDP requires:
 * <ol>
 *     <li>A factory method here (connection details + capabilities)</li>
 *     <li>A registration entry in {@link TestProviders} (system property + factory)</li>
 *     <li>Issuer config in {@code application.properties} (with {@code %profile.} prefix)</li>
 *     <li>Docker service in {@code docker-compose.yml} (with compose profile)</li>
 * </ol>
 */
public class TestRealm {

    /**
     * Capabilities that an OIDC provider/realm may support. Tests use these to
     * declare which features they require — providers missing the required
     * capabilities are skipped with an INFO log, not silently hidden.
     */
    public enum Capability {
        /** Supports {@code offline_access} scope for refresh tokens. */
        OFFLINE_ACCESS,
        /** Token contains role claims usable for bearer auth. */
        ROLES,
        /** Token contains group claims usable for bearer auth. */
        GROUPS,
        /** Supports custom scopes beyond {@code openid profile email} (e.g. "read"). */
        CUSTOM_SCOPES,
        /** Access tokens are JWTs (not opaque). Required for access token validation tests. */
        JWT_ACCESS_TOKENS
    }

    // Keycloak connection constants
    private static final String KEYCLOAK_BASE_URL = "https://localhost:1443";
    private static final String TOKEN_ENDPOINT_TEMPLATE = "/realms/%s/protocol/openid-connect/token";

    // Integration realm constants
    private static final String INTEGRATION_REALM_ID = "integration";
    private static final String INTEGRATION_CLIENT_ID = "integration-client";
    private static final String INTEGRATION_CLIENT_SECRET = "integration-secret";
    private static final String INTEGRATION_USERNAME = "integration-user";
    private static final String INTEGRATION_PASSWORD = "integration-password";

    // DPoP client constants (same realm, different client with dpop.bound.access.tokens=true)
    private static final String DPOP_CLIENT_ID = "dpop-client";
    private static final String DPOP_CLIENT_SECRET = "dpop-secret";

    // Fast-refresh client constants (same realm, client with access.token.lifespan=35)
    private static final String REFRESH_FAST_CLIENT_ID = "refresh-fast-client";
    private static final String REFRESH_FAST_CLIENT_SECRET = "refresh-fast-secret";

    // JWE client constants (same realm, client with id_token_encrypted_response_alg/enc)
    private static final String JWE_CLIENT_ID = "jwe-client";
    private static final String JWE_CLIENT_SECRET = "jwe-secret";

    // Client-engine realm constants — the realm the client-engine specs resolve their endpoints from
    // through a real discovery round trip; the static KC_HOSTNAME makes every advertised endpoint the
    // externally reachable base. It mirrors the integration realm's clients.
    private static final String CLIENT_ENGINE_REALM_ID = "client-engine";

    /** {@code client-jwt} client of the client-engine realm; authenticates by signed assertion, not by secret. */
    private static final String PRIVATE_KEY_JWT_CLIENT_ID = "private-key-jwt-client";

    // Single-use refresh realm constants — realm-scoped because revokeRefreshToken and
    // refreshTokenMaxReuse are realm settings in Keycloak, not per-client ones.
    private static final String SINGLE_USE_REALM_ID = "single-use-refresh";
    private static final String SINGLE_USE_CLIENT_ID = "single-use-client";
    private static final String SINGLE_USE_CLIENT_SECRET = "single-use-secret";

    // Token-kinds realm constants — a realm of its own because its issuer entry sets an audience list for
    // each kind of token. Its client maps an API audience into the access token only.
    private static final String TOKEN_KINDS_REALM_ID = "token-kinds";
    private static final String TOKEN_KINDS_CLIENT_ID = "token-kind-client";
    private static final String TOKEN_KINDS_CLIENT_SECRET = "token-kind-secret";

    // Benchmark realm constants
    private static final String BENCHMARK_REALM_ID = "benchmark";
    private static final String BENCHMARK_CLIENT_ID = "benchmark-client";
    private static final String BENCHMARK_CLIENT_SECRET = "benchmark-secret";
    private static final String BENCHMARK_USERNAME = "benchmark-user";
    private static final String BENCHMARK_PASSWORD = "benchmark-password";

    /** Keycloak capabilities shared by integration/benchmark realms. */
    private static final Set<Capability> KEYCLOAK_CAPABILITIES =
            EnumSet.of(Capability.ROLES, Capability.GROUPS, Capability.CUSTOM_SCOPES, Capability.JWT_ACCESS_TOKENS);

    // Zitadel connection constants (HTTP — tlsMode=disabled for integration tests)
    private static final String ZITADEL_BASE_URL = "http://localhost:3080";
    private static final String ZITADEL_TOKEN_ENDPOINT = "/oauth/v2/token";

    /** Path to credentials file generated by the Zitadel setup script. */
    private static final Path ZITADEL_CREDENTIALS_PATH = Path.of("target/zitadel-credentials.properties");

    /**
     * Zitadel capabilities — JWT access tokens only for now.
     * Zitadel Actions v1 don't populate user grants in client_credentials flow,
     * so roles/groups claims cannot be injected. This limits Zitadel to token
     * validation and string return tests. Roles/groups support requires Zitadel
     * Actions v2 or a different token acquisition flow (e.g. authorization_code).
     */
    private static final Set<Capability> ZITADEL_CAPABILITIES =
            EnumSet.of(Capability.JWT_ACCESS_TOKENS);

    /** Default scopes for providers that don't specify their own. */
    private static final String DEFAULT_SCOPES = "openid profile email";

    private enum GrantType {PASSWORD, CLIENT_CREDENTIALS}

    private final String realmIdentifier;
    private final String clientId;
    private final String clientSecret;
    private final String baseUrl;
    private final String tokenEndpoint;
    private final String providerName;
    private final Set<Capability> capabilities;
    private final String defaultScopes;
    private final GrantType grantType;
    private final String username;           // only for PASSWORD
    private final String password;           // only for PASSWORD
    private final Map<String, String> extraHeaders; // e.g. Host header for Zitadel

    /** ROPC constructor (Keycloak, Dex). */
    private TestRealm(String realmIdentifier, String clientId, String clientSecret,
            String username, String password, String baseUrl,
            String tokenEndpoint, String providerName,
            Set<Capability> capabilities) {
        this(realmIdentifier, clientId, clientSecret, username, password,
                baseUrl, tokenEndpoint, providerName, capabilities, DEFAULT_SCOPES);
    }

    /** ROPC constructor with custom default scopes. */
    private TestRealm(String realmIdentifier, String clientId, String clientSecret,
            String username, String password, String baseUrl,
            String tokenEndpoint, String providerName,
            Set<Capability> capabilities, String defaultScopes) {
        this.realmIdentifier = realmIdentifier;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.baseUrl = baseUrl;
        this.tokenEndpoint = tokenEndpoint;
        this.providerName = providerName;
        this.capabilities = EnumSet.copyOf(capabilities);
        this.defaultScopes = defaultScopes;
        this.grantType = GrantType.PASSWORD;
        this.username = username;
        this.password = password;
        this.extraHeaders = Map.of();
    }

    /** Client credentials constructor (Zitadel). */
    private TestRealm(String realmIdentifier, String clientId, String clientSecret,
            String baseUrl, String tokenEndpoint, String providerName,
            Set<Capability> capabilities, String defaultScopes,
            Map<String, String> extraHeaders) {
        this.realmIdentifier = realmIdentifier;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.baseUrl = baseUrl;
        this.tokenEndpoint = tokenEndpoint;
        this.providerName = providerName;
        this.capabilities = EnumSet.copyOf(capabilities);
        this.defaultScopes = defaultScopes;
        this.grantType = GrantType.CLIENT_CREDENTIALS;
        this.username = null;
        this.password = null;
        this.extraHeaders = Map.copyOf(extraHeaders);
    }

    /**
     * Returns the provider name for display in test output.
     */
    public String getProviderName() {
        return providerName;
    }

    /**
     * Returns whether this realm supports the given capability.
     */
    public boolean hasCapability(Capability capability) {
        return capabilities.contains(capability);
    }

    /**
     * Returns whether this realm supports <em>all</em> of the given capabilities.
     */
    public boolean hasAllCapabilities(Capability... required) {
        return capabilities.containsAll(Set.of(required));
    }

    /**
     * Returns the immutable set of capabilities this realm supports.
     */
    public Set<Capability> getCapabilities() {
        return Set.copyOf(capabilities);
    }

    /**
     * Returns the provider's realm identifier, for callers that must name the realm on an
     * out-of-band API such as the Keycloak admin endpoint.
     */
    public String getRealmIdentifier() {
        return realmIdentifier;
    }

    /**
     * Returns the client this realm acquires as, for callers that must name the client on an
     * out-of-band API such as the Keycloak admin endpoint.
     */
    public String getClientId() {
        return clientId;
    }

    // === Factory methods ===

    public static TestRealm createIntegrationRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, INTEGRATION_CLIENT_ID, INTEGRATION_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * A valid token without any right: the user {@code no-rights-user} has no role and no group, and
     * {@code no-rights-client} of the integration realm leaves out the {@code read} scope. The client
     * maps the API audience into the access token, so the token passes validation and only the
     * requirements of an endpoint refuse it.
     */
    public static TestRealm createNoRightsRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, "no-rights-client", "no-rights-secret",
                "no-rights-user", "no-rights-password",
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak-NoRights", EnumSet.of(Capability.JWT_ACCESS_TOKENS));
    }

    /**
     * A valid token with the {@code read} scope and nothing else: {@code integration-client} grants the
     * scope, and the user {@code no-rights-user} has no role and no group. An endpoint that asks for the
     * scope and for a role or group is left with the role and the group to refuse.
     */
    public static TestRealm createScopeOnlyRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, INTEGRATION_CLIENT_ID, INTEGRATION_CLIENT_SECRET,
                "no-rights-user", "no-rights-password",
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak-ScopeOnly", EnumSet.of(Capability.JWT_ACCESS_TOKENS, Capability.CUSTOM_SCOPES));
    }

    /**
     * A token the application's own validation rule refuses — uses {@code rule-refused-client} in the
     * integration realm. Its tokens differ from those of {@link #createIntegrationRealm()} in the
     * authorized party only, which is the mark {@code RefusedClientRule} of the application looks for.
     */
    public static TestRealm createRuleRefusedRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, "rule-refused-client", "rule-refused-secret",
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak-RuleRefused", KEYCLOAK_CAPABILITIES);
    }

    /**
     * A token that expires soon — uses {@code refresh-fast-client} in the integration realm with
     * {@code access.token.lifespan=35}. Its tokens carry the audience and rights of
     * {@link #createIntegrationRealm()}, so the application accepts them until they expire.
     */
    public static TestRealm createShortLivedTokenRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, REFRESH_FAST_CLIENT_ID, REFRESH_FAST_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak-ShortLived", KEYCLOAK_CAPABILITIES);
    }

    /**
     * DPoP testing — uses {@code dpop-client} in the integration realm
     * with {@code dpop.bound.access.tokens=true}.
     */
    public static TestRealm createDpopRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, DPOP_CLIENT_ID, DPOP_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * JWE testing — uses {@code jwe-client} in the integration realm
     * with encrypted ID token response configured.
     */
    public static TestRealm createJweRealm() {
        return new TestRealm(
                INTEGRATION_REALM_ID, JWE_CLIENT_ID, JWE_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(INTEGRATION_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * Client-engine counterpart of {@link #createIntegrationRealm()}.
     * <p>
     * Same client and user, but in the {@code client-engine} realm. The static {@code KC_HOSTNAME} makes
     * the realm advertise the externally reachable base — so a spec acquiring here can drive the refresh
     * leg against endpoints resolved from the realm's own discovery document rather than from
     * hand-maintained constants.
     */
    public static TestRealm createClientEngineRealm() {
        return new TestRealm(
                CLIENT_ENGINE_REALM_ID, INTEGRATION_CLIENT_ID, INTEGRATION_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(CLIENT_ENGINE_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /** Client-engine counterpart of {@link #createDpopRealm()}. */
    public static TestRealm createClientEngineDpopRealm() {
        return new TestRealm(
                CLIENT_ENGINE_REALM_ID, DPOP_CLIENT_ID, DPOP_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(CLIENT_ENGINE_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * Refresh testing — uses {@code refresh-fast-client} in the client-engine realm
     * with {@code access.token.lifespan=35}, so a freshly issued access token becomes
     * proactively refresh-eligible within seconds of issue.
     */
    public static TestRealm createClientEngineFastRefreshRealm() {
        return new TestRealm(
                CLIENT_ENGINE_REALM_ID, REFRESH_FAST_CLIENT_ID, REFRESH_FAST_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(CLIENT_ENGINE_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * Client-engine {@code private-key-jwt-client}, which authenticates with a signed client assertion
     * and therefore has no shared secret.
     * <p>
     * This instance names the realm and client for a spec that registers assertion key material and
     * drives its own acquisition; it deliberately carries a {@code null} secret, so the shared
     * secret-posting acquisition methods refuse it rather than posting a bogus credential — see
     * {@link #requireSharedSecret()}.
     */
    public static TestRealm createClientEnginePrivateKeyJwtRealm() {
        return new TestRealm(
                CLIENT_ENGINE_REALM_ID, PRIVATE_KEY_JWT_CLIENT_ID, null,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(CLIENT_ENGINE_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * Realm that enforces single-use refresh tokens: {@code revokeRefreshToken=true} with
     * {@code refreshTokenMaxReuse=0}, so the authorization server refuses a token it has already
     * redeemed.
     * <p>
     * Separate from the client-engine realm because both settings are realm-scoped in Keycloak —
     * enabling them there would change the posture every other client-engine spec relies on.
     */
    public static TestRealm createSingleUseRefreshRealm() {
        return new TestRealm(
                SINGLE_USE_REALM_ID, SINGLE_USE_CLIENT_ID, SINGLE_USE_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(SINGLE_USE_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * Realm whose access tokens and ID tokens carry different audiences: the client
     * {@code token-kind-client} maps {@code https://api.token-kinds.example} into the access token,
     * and the ID token carries the client id, as OpenID Connect Core requires.
     * <p>
     * The application validates its tokens through the issuer {@code token-kinds}, which expects one
     * audience of access tokens and another of ID tokens.
     */
    public static TestRealm createTokenKindsRealm() {
        return new TestRealm(
                TOKEN_KINDS_REALM_ID, TOKEN_KINDS_CLIENT_ID, TOKEN_KINDS_CLIENT_SECRET,
                INTEGRATION_USERNAME, INTEGRATION_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(TOKEN_KINDS_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    public static TestRealm createBenchmarkRealm() {
        return new TestRealm(
                BENCHMARK_REALM_ID, BENCHMARK_CLIENT_ID, BENCHMARK_CLIENT_SECRET,
                BENCHMARK_USERNAME, BENCHMARK_PASSWORD,
                KEYCLOAK_BASE_URL, TOKEN_ENDPOINT_TEMPLATE.formatted(BENCHMARK_REALM_ID),
                "Keycloak", KEYCLOAK_CAPABILITIES);
    }

    /**
     * Dex — lightweight, OpenID Certified provider for multi-IDP validation.
     * <p>
     * Access tokens are valid JWTs (RS256-signed) but do not include a {@code scope}
     * claim, which is optional per RFC 9068 Section 2.2.
     * <p>
     * Dex supports {@code groups} natively (via static user config + {@code groups}
     * scope) but does not support custom scopes (rejects unknown scopes with 400)
     * or arbitrary custom claims like {@code roles} in the local connector.
     */
    public static TestRealm createDexProvider() {
        return new TestRealm(
                "dex", "dex-client", "dex-secret",
                "dex-user@example.com", "dex-password",
                "https://localhost:2556", "/dex/token",
                "Dex",
                EnumSet.of(Capability.OFFLINE_ACCESS, Capability.JWT_ACCESS_TOKENS, Capability.GROUPS),
                "openid profile email groups");
    }

    /**
     * Zitadel — OpenID Certified provider using {@code client_credentials} grant.
     * <p>
     * Credentials are dynamically generated by {@code setup.sh} and read from
     * {@code target/zitadel-credentials.properties}. The machine user has
     * {@code ACCESS_TOKEN_TYPE_JWT} so access tokens are signed JWTs.
     * <p>
     * Currently limited to token validation tests (no roles/groups — Zitadel
     * Actions v1 don't populate grants in client_credentials flow).
     */
    public static TestRealm createZitadelProvider() {
        Properties credentials = loadZitadelCredentials();

        String clientId = credentials.getProperty("zitadel.service.client-id");
        String clientSecret = credentials.getProperty("zitadel.service.client-secret");
        String projectId = credentials.getProperty("zitadel.project.id");

        // No openid scope — avoids id_token with different signing key timing
        String defaultScopes = "profile email urn:zitadel:iam:org:project:id:" + projectId + ":aud";

        // Zitadel EXTERNALDOMAIN=zitadel, so Host header must match
        return new TestRealm(
                "zitadel", clientId, clientSecret,
                ZITADEL_BASE_URL, ZITADEL_TOKEN_ENDPOINT,
                "Zitadel", ZITADEL_CAPABILITIES,
                defaultScopes,
                Map.of("Host", "zitadel:8080"));
    }

    private static Properties loadZitadelCredentials() {
        var properties = new Properties();
        try (var reader = Files.newBufferedReader(ZITADEL_CREDENTIALS_PATH)) {
            properties.load(reader);
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to load Zitadel credentials from " + ZITADEL_CREDENTIALS_PATH
                            + ". Ensure the Zitadel setup script has run successfully.", e);
        }
        return properties;
    }

    // === Token acquisition ===

    /**
     * Obtains a valid token with the provider's default scopes.
     * <p>
     * Default scopes are provider-specific because IDPs reject unrecognized scopes
     * (e.g., Dex supports {@code groups} but not {@code read}; Keycloak requires
     * scopes to be registered as client scopes).
     */
    public TokenResponse obtainValidToken() {
        return obtainValidTokenWithScopes(defaultScopes);
    }

    /**
     * Obtains a valid token with specific scopes.
     */
    public TokenResponse obtainValidTokenWithScopes(String scopes) {
        requireSharedSecret();
        RequestSpecification request = given()
                .baseUri(baseUrl)
                .contentType("application/x-www-form-urlencoded")
                .formParam("client_id", clientId)
                .formParam("client_secret", clientSecret)
                .formParam("scope", scopes);

        extraHeaders.forEach(request::header);

        switch (grantType) {
            case PASSWORD -> request
                    .formParam("grant_type", "password")
                    .formParam("username", username)
                    .formParam("password", password);
            case CLIENT_CREDENTIALS -> request
                    .formParam("grant_type", "client_credentials");
        }

        Response tokenResponse = request.when().post(tokenEndpoint);

        assertEquals(200, tokenResponse.statusCode(),
                "Token request failed for " + this + ". Response: "
                        + tokenResponse.body().asString());

        Map<String, Object> tokenData = tokenResponse.jsonPath().getMap("");
        var response = new TokenResponse(
                (String) tokenData.get("access_token"),
                (String) tokenData.get("id_token"),
                (String) tokenData.get("refresh_token"),
                readExpiresInSeconds(tokenData));

        validateToken(response.accessToken(), "Access token from " + this);
        // ID token is not returned by client_credentials grant (Zitadel)
        if (response.idToken() != null) {
            validateToken(response.idToken(), "ID token from " + this);
        }
        if (response.refreshToken() != null) {
            validateToken(response.refreshToken(), "Refresh token from " + this);
        }

        return response;
    }

    /**
     * Obtains a valid token with all required scopes for bearer token tests.
     * Includes the "read" scope required by the BearerToken annotations.
     */
    public TokenResponse obtainValidTokenWithAllScopes() {
        return obtainValidTokenWithScopes("openid profile email read");
    }

    /**
     * Obtains a DPoP-bound token by sending a DPoP proof header with the token request.
     * The returned access token will contain a {@code cnf.jkt} claim.
     * <p>
     * DPoP requires ROPC — only supported by Keycloak realms.
     *
     * @throws IllegalStateException if this realm does not use PASSWORD grant type
     */
    public TokenResponse obtainDpopBoundToken(DpopProofHelper dpopHelper) {
        if (grantType != GrantType.PASSWORD) {
            throw new IllegalStateException(
                    "DPoP token acquisition requires PASSWORD grant type, but " + this
                            + " uses " + grantType);
        }
        requireSharedSecret();

        String tokenUrl = baseUrl + tokenEndpoint;
        String dpopProof = dpopHelper.createTokenEndpointProof(tokenUrl);

        Response tokenResponse = given()
                .baseUri(baseUrl)
                .contentType("application/x-www-form-urlencoded")
                .header("DPoP", dpopProof)
                .formParam("client_id", clientId)
                .formParam("client_secret", clientSecret)
                .formParam("username", username)
                .formParam("password", password)
                .formParam("grant_type", "password")
                .formParam("scope", "openid profile email")
                .when()
                .post(tokenEndpoint);

        assertEquals(200, tokenResponse.statusCode(),
                "Should be able to obtain DPoP-bound tokens from " + this
                        + ". Response: " + tokenResponse.body().asString());

        Map<String, Object> tokenData = tokenResponse.jsonPath().getMap("");

        String accessToken = (String) tokenData.get("access_token");
        String idToken = (String) tokenData.get("id_token");
        String refreshToken = (String) tokenData.get("refresh_token");

        validateToken(accessToken, "DPoP-bound access token");
        validateToken(idToken, "ID token");
        validateToken(refreshToken, "Refresh token");

        return new TokenResponse(accessToken, idToken, refreshToken, readExpiresInSeconds(tokenData));
    }

    @Override
    public String toString() {
        return providerName + "/" + realmIdentifier;
    }

    /**
     * Refuses an acquisition that would post a {@code client_secret} for a client that has none.
     * <p>
     * Without this the request would carry a literal {@code "null"} secret and the authorization server
     * would answer {@code invalid_client}, which reads as a realm misconfiguration rather than as the
     * fixture misuse it is: a {@code client-jwt} client authenticates with a signed assertion, so its
     * acquisition belongs to the spec that owns the assertion key, not to this shared helper.
     *
     * @throws IllegalStateException if this realm carries no shared secret
     */
    private void requireSharedSecret() {
        if (clientSecret == null) {
            throw new IllegalStateException(this + " authenticates with a signed client assertion and has "
                    + "no shared secret; acquire through the spec that owns the assertion key instead.");
        }
    }

    private void validateToken(String token, String tokenType) {
        assertNotNull(token, tokenType + " should not be null");
        assertFalse(token.isEmpty(), tokenType + " should not be empty");
    }

    /**
     * Reads the {@code expires_in} field from a token endpoint response.
     *
     * @param tokenData the parsed token endpoint response body
     * @return the access token lifetime in seconds, or {@code null} when the provider
     *         omitted {@code expires_in}
     */
    private static Integer readExpiresInSeconds(Map<String, Object> tokenData) {
        return tokenData.get("expires_in") instanceof Number lifetime ? lifetime.intValue() : null;
    }

    /**
     * Response object containing the different token types.
     *
     * @param accessToken     the access token
     * @param idToken         the ID token, {@code null} for grants that issue none
     * @param refreshToken    the refresh token, {@code null} for grants that issue none
     * @param expiresInSeconds the access token lifetime in seconds as reported by the
     *                        provider, {@code null} when the provider omitted it
     */
    public record TokenResponse(String accessToken, String idToken, String refreshToken,
    Integer expiresInSeconds) {
    }
}
