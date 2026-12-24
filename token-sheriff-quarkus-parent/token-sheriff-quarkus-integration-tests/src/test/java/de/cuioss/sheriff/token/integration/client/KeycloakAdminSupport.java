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

import io.restassured.http.ContentType;
import io.restassured.specification.RequestSpecification;

import java.math.BigInteger;
import java.net.URI;
import java.security.interfaces.RSAPublicKey;
import java.util.*;

import static io.restassured.RestAssured.given;

/**
 * Registers ephemeral client material on the running Keycloak container through the Admin REST API.
 * <p>
 * A {@code private_key_jwt} client must have its <em>public</em> key known to the authorization server.
 * The obvious fixture — commit the key pair and register the public half inline in the realm import —
 * would put a real {@code BEGIN PRIVATE KEY} block into a public repository, so this module instead
 * generates the pair per test run and pushes the public half onto the client at fixture time. The realm
 * import consequently ships {@code use.jwks.string=true} with <em>no</em> {@code jwks.string}: there is
 * no stale key that could keep the tests green if this registration silently failed.
 * <p>
 * A back-channel logout spec needs a client whose {@code backchannel.logout.url} points at the compose
 * service {@code backchannel-sink} under a run-unique {@code clientId}, so that runs sharing the stack keep
 * their logout tokens apart. {@link #createBackChannelLogoutClient} therefore creates such a client per
 * run, and {@link #deleteClient} removes it again, so no ephemeral client outlives the run in the shared
 * realm.
 * <p>
 * Every call asserts its HTTP status and the write is read back and compared, so an unreachable admin
 * API, a rejected update, or a silently ignored attribute fails the fixture loudly rather than degrading
 * into a skipped or falsely passing test.
 * <p>
 * The admin credentials are the container bootstrap pair from {@code docker-compose.yml}
 * ({@code KC_BOOTSTRAP_ADMIN_USERNAME} / {@code KC_BOOTSTRAP_ADMIN_PASSWORD}); the admin interface is
 * reachable on {@link KeycloakUrlSupport#EXTERNAL_BASE} through the {@code 1443:8443} host port mapping.
 */
public final class KeycloakAdminSupport {

    /** Bootstrap admin user of the container, from {@code docker-compose.yml}. */
    private static final String ADMIN_USERNAME = "admin";

    /** Bootstrap admin password of the container, from {@code docker-compose.yml}. */
    private static final String ADMIN_PASSWORD = "admin";

    /** Built-in Keycloak client the bootstrap admin authenticates through. */
    private static final String ADMIN_CLI = "admin-cli";

    /** Realm the bootstrap admin lives in. */
    private static final String MASTER_REALM = "master";

    private static final String ATTRIBUTES = "attributes";
    private static final String JWKS_STRING = "jwks.string";
    private static final String USE_JWKS_STRING = "use.jwks.string";
    private static final String BACKCHANNEL_LOGOUT_URL = "backchannel.logout.url";
    private static final String BACKCHANNEL_LOGOUT_SESSION_REQUIRED = "backchannel.logout.session.required";
    private static final String CLIENTS_PATH = "/admin/realms/{realm}/clients";
    private static final String CLIENT_PATH = "/admin/realms/{realm}/clients/{id}";
    private static final String USER_GROUP_PATH = "/admin/realms/{realm}/users/{id}/groups/{group}";

    /**
     * Externally reachable Keycloak authority, split into base and port because
     * {@code BaseIntegrationTest} pins the global REST Assured port to the <em>application</em>
     * container; the admin calls must override it per request.
     */
    private static final URI EXTERNAL = URI.create(KeycloakUrlSupport.EXTERNAL_BASE);

    private KeycloakAdminSupport() {
        // utility class
    }

    /**
     * Registers {@code publicKey} as the sole signing JWK of {@code clientId}, replacing whatever the
     * client carried before, and verifies the write took effect.
     *
     * @param realm     the realm holding the client
     * @param clientId  the {@code clientId} (not the internal UUID) of the client to update
     * @param keyId     the {@code kid} the client assertions will reference
     * @param publicKey the public half of the freshly generated assertion signing key
     * @throws IllegalStateException if the client cannot be found, or if the stored JWKS does not match
     *         what was written — either way the {@code private_key_jwt} tests cannot be trusted
     */
    static void registerSigningJwk(String realm, String clientId, String keyId, RSAPublicKey publicKey) {
        String adminToken = adminAccessToken();
        String internalId = clientInternalId(adminToken, realm, clientId);
        String jwks = signingJwks(keyId, publicKey);

        Map<String, Object> representation = clientRepresentation(adminToken, realm, internalId);
        Map<String, Object> attributes = new HashMap<>(attributesOf(representation));
        attributes.put(USE_JWKS_STRING, "true");
        attributes.put(JWKS_STRING, jwks);
        representation.put(ATTRIBUTES, attributes);

        given().relaxedHTTPSValidation()
                .baseUri(baseUri()).port(EXTERNAL.getPort())
                .auth().oauth2(adminToken)
                .contentType(ContentType.JSON)
                .body(representation)
                .when().put(CLIENT_PATH, realm, internalId)
                .then().statusCode(204);

        Object stored = attributesOf(clientRepresentation(adminToken, realm, internalId)).get(JWKS_STRING);
        if (!jwks.equals(stored)) {
            throw new IllegalStateException("Keycloak did not persist the generated JWKS on client '"
                    + clientId + "' in realm '" + realm + "'; stored value was: " + stored);
        }
    }

    /**
     * Creates a confidential ({@code client-secret}) client that can obtain tokens through the
     * direct-access grant and that Keycloak notifies through OpenID Connect Back-Channel Logout, and
     * verifies that both back-channel attributes took effect.
     * <p>
     * The client has no front-channel logout and no {@code post.logout.redirect.uris}; the realm's default
     * client scopes apply, and the spec requests the {@code openid} scope on the grant. Delete it with
     * {@link #deleteClient} when the run is done.
     * <p>
     * Once the create request has returned {@code 201}, a failure of the lookup, the read-back or the
     * attribute check deletes the client again before the original failure is rethrown, because the caller
     * never learns that the client was created. A failing deletion is attached to that failure as
     * suppressed rather than replacing it.
     *
     * @param realm           the realm to create the client in
     * @param clientId        the run-unique {@code clientId}
     * @param secret          the client secret
     * @param logoutUrl       the URL Keycloak POSTs the logout token to
     * @param sessionRequired whether the logout token must carry {@code sid}
     * @throws IllegalStateException if Keycloak stored a different {@code backchannel.logout.url} or
     *         {@code backchannel.logout.session.required} than was written — a silently ignored attribute
     *         would let the back-channel logout spec observe the wrong token shape
     */
    public static void createBackChannelLogoutClient(String realm, String clientId, String secret, String logoutUrl,
            boolean sessionRequired) {
        String adminToken = adminAccessToken();
        Map<String, Object> attributes = new HashMap<>();
        attributes.put(BACKCHANNEL_LOGOUT_URL, logoutUrl);
        attributes.put(BACKCHANNEL_LOGOUT_SESSION_REQUIRED, String.valueOf(sessionRequired));

        Map<String, Object> representation = new HashMap<>();
        representation.put("clientId", clientId);
        representation.put("protocol", "openid-connect");
        representation.put("enabled", true);
        representation.put("publicClient", false);
        representation.put("clientAuthenticatorType", "client-secret");
        representation.put("secret", secret);
        representation.put("standardFlowEnabled", false);
        representation.put("directAccessGrantsEnabled", true);
        representation.put("frontchannelLogout", false);
        representation.put(ATTRIBUTES, attributes);

        adminRequest()
                .auth().oauth2(adminToken)
                .contentType(ContentType.JSON)
                .body(representation)
                .when().post(CLIENTS_PATH, realm)
                .then().statusCode(201);

        try {
            verifyBackChannelLogoutAttributes(adminToken, realm, clientId, logoutUrl, sessionRequired);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException | AssertionError failure) {
            // The client exists from here on, but the caller never learns that it was created: remove it
            // before rethrowing, so a failed fixture does not leave it in the shared realm. A failing
            // cleanup is attached as suppressed and never masks the original failure.
            try {
                deleteClient(realm, clientId);
            }
            // cui-rewrite:disable InvalidExceptionUsageRecipe
            catch (RuntimeException | AssertionError cleanupFailure) {
                failure.addSuppressed(cleanupFailure);
            }
            throw failure;
        }
    }

    private static void verifyBackChannelLogoutAttributes(String adminToken, String realm, String clientId,
            String logoutUrl, boolean sessionRequired) {
        String internalId = clientInternalId(adminToken, realm, clientId);
        Map<String, Object> stored = attributesOf(clientRepresentation(adminToken, realm, internalId));
        if (!logoutUrl.equals(stored.get(BACKCHANNEL_LOGOUT_URL))
                || !String.valueOf(sessionRequired).equals(stored.get(BACKCHANNEL_LOGOUT_SESSION_REQUIRED))) {
            throw new IllegalStateException("Keycloak did not persist the back-channel logout attributes on client '"
                    + clientId + "' in realm '" + realm + "'; stored " + BACKCHANNEL_LOGOUT_URL + "="
                    + stored.get(BACKCHANNEL_LOGOUT_URL) + ", " + BACKCHANNEL_LOGOUT_SESSION_REQUIRED + "="
                    + stored.get(BACKCHANNEL_LOGOUT_SESSION_REQUIRED));
        }
    }

    /**
     * Deletes {@code clientId} from {@code realm} and verifies it is gone.
     *
     * @param realm    the realm holding the client
     * @param clientId the {@code clientId} (not the internal UUID) of the client to delete
     * @throws IllegalStateException if the client does not exist, or still exists after the delete
     */
    public static void deleteClient(String realm, String clientId) {
        String adminToken = adminAccessToken();
        String internalId = clientInternalId(adminToken, realm, clientId);
        adminRequest()
                .auth().oauth2(adminToken)
                .when().delete(CLIENT_PATH, realm, internalId)
                .then().statusCode(204);
        if (!clientInternalIds(adminToken, realm, clientId).isEmpty()) {
            throw new IllegalStateException(
                    "Client '" + clientId + "' is still present in realm '" + realm + "' after its deletion");
        }
    }

    /**
     * Ends one session of a user at Keycloak, as an administrator does in the console. Keycloak then
     * notifies every client of that session that has a {@code backchannel.logout.url}.
     *
     * @param realm     the realm holding the session
     * @param sessionId the session's id, the {@code sid} of its tokens
     */
    public static void endSession(String realm, String sessionId) {
        adminRequest()
                .auth().oauth2(adminAccessToken())
                .when().delete("/admin/realms/{realm}/sessions/{session}", realm, sessionId)
                .then().statusCode(204);
    }

    /**
     * Adds a user to a group and verifies the membership.
     *
     * @param realm     the realm holding both
     * @param username  the user's name
     * @param groupName the name of a top-level group
     * @throws IllegalStateException if the user or the group does not exist, or the user is not a member
     *                               afterwards
     */
    public static void joinGroup(String realm, String username, String groupName) {
        String adminToken = adminAccessToken();
        String userId = userId(adminToken, realm, username);
        adminRequest()
                .auth().oauth2(adminToken)
                .when().put(USER_GROUP_PATH, realm, userId, groupId(adminToken, realm, groupName))
                .then().statusCode(204);
        if (!groupNamesOf(adminToken, realm, userId).contains(groupName)) {
            throw new IllegalStateException("User '" + username + "' is not a member of '" + groupName
                    + "' in realm '" + realm + "' after joining it");
        }
    }

    /**
     * Removes a user from a group and verifies that the membership is gone. A user who is no member is
     * left as it is.
     *
     * @param realm     the realm holding both
     * @param username  the user's name
     * @param groupName the name of a top-level group
     * @throws IllegalStateException if the user or the group does not exist, or the user is still a member
     *                               afterwards
     */
    public static void leaveGroup(String realm, String username, String groupName) {
        String adminToken = adminAccessToken();
        String userId = userId(adminToken, realm, username);
        adminRequest()
                .auth().oauth2(adminToken)
                .when().delete(USER_GROUP_PATH, realm, userId, groupId(adminToken, realm, groupName))
                .then().statusCode(204);
        if (groupNamesOf(adminToken, realm, userId).contains(groupName)) {
            throw new IllegalStateException("User '" + username + "' is still a member of '" + groupName
                    + "' in realm '" + realm + "' after leaving it");
        }
    }

    private static String userId(String adminToken, String realm, String username) {
        List<String> ids = adminRequest()
                .auth().oauth2(adminToken)
                .queryParam("username", username)
                .queryParam("exact", true)
                .when().get("/admin/realms/{realm}/users", realm)
                .then().statusCode(200)
                .extract().jsonPath().getList("id", String.class);
        if (ids.isEmpty()) {
            throw new IllegalStateException("Realm '" + realm + "' has no user '" + username + "'");
        }
        return ids.getFirst();
    }

    private static String groupId(String adminToken, String realm, String groupName) {
        List<Map<String, Object>> groups = adminRequest()
                .auth().oauth2(adminToken)
                .queryParam("search", groupName)
                .queryParam("exact", true)
                .when().get("/admin/realms/{realm}/groups", realm)
                .then().statusCode(200)
                .extract().jsonPath().getList("");
        return groups.stream()
                .filter(group -> groupName.equals(group.get("name")))
                .map(group -> String.valueOf(group.get("id")))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException(
                        "Realm '" + realm + "' has no group '" + groupName + "'"));
    }

    private static List<String> groupNamesOf(String adminToken, String realm, String userId) {
        return adminRequest()
                .auth().oauth2(adminToken)
                .when().get("/admin/realms/{realm}/users/{id}/groups", realm, userId)
                .then().statusCode(200)
                .extract().jsonPath().getList("name", String.class);
    }

    /**
     * @return an access token for the bootstrap admin, obtained from the {@code master} realm
     */
    private static String adminAccessToken() {
        return adminRequest()
                .contentType(ContentType.URLENC)
                .formParam("grant_type", "password")
                .formParam("client_id", ADMIN_CLI)
                .formParam("username", ADMIN_USERNAME)
                .formParam("password", ADMIN_PASSWORD)
                .when().post("/realms/{realm}/protocol/openid-connect/token", MASTER_REALM)
                .then().statusCode(200)
                .extract().path("access_token");
    }

    /**
     * @param adminToken the admin bearer token
     * @param realm      the realm to search
     * @param clientId   the {@code clientId} to resolve
     * @return the internal UUID Keycloak addresses the client by
     * @throws IllegalStateException if no client with that {@code clientId} exists in the realm
     */
    private static String clientInternalId(String adminToken, String realm, String clientId) {
        List<String> ids = clientInternalIds(adminToken, realm, clientId);
        if (ids.isEmpty()) {
            throw new IllegalStateException(
                    "Realm '" + realm + "' has no client with clientId '" + clientId + "'");
        }
        return ids.getFirst();
    }

    /**
     * @param adminToken the admin bearer token
     * @param realm      the realm to search
     * @param clientId   the {@code clientId} to resolve
     * @return the internal UUIDs of the clients with that {@code clientId}, empty when there is none
     */
    private static List<String> clientInternalIds(String adminToken, String realm, String clientId) {
        return adminRequest()
                .auth().oauth2(adminToken)
                .queryParam("clientId", clientId)
                .when().get(CLIENTS_PATH, realm)
                .then().statusCode(200)
                .extract().jsonPath().getList("id", String.class);
    }

    /**
     * @param adminToken the admin bearer token
     * @param realm      the realm holding the client
     * @param internalId the client's internal UUID
     * @return a mutable copy of the client's representation
     */
    private static Map<String, Object> clientRepresentation(String adminToken, String realm, String internalId) {
        return new HashMap<>(adminRequest()
                .auth().oauth2(adminToken)
                .when().get(CLIENT_PATH, realm, internalId)
                .then().statusCode(200)
                .extract().jsonPath().getMap(""));
    }

    /**
     * @param representation a client representation
     * @return its {@code attributes} map, or an empty map when the client carries none
     */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> attributesOf(Map<String, Object> representation) {
        Object attributes = representation.get(ATTRIBUTES);
        return attributes instanceof Map ? (Map<String, Object>) attributes : Map.of();
    }

    /**
     * @return a request specification addressing the Keycloak admin interface, overriding the global
     *         REST Assured host/port that points at the application container
     */
    private static RequestSpecification adminRequest() {
        return given().relaxedHTTPSValidation().baseUri(baseUri()).port(EXTERNAL.getPort());
    }

    private static String baseUri() {
        return EXTERNAL.getScheme() + "://" + EXTERNAL.getHost();
    }

    /**
     * Renders a single-key JWK Set for {@code publicKey}. All emitted values are base64url or literals,
     * so no JSON escaping is required.
     *
     * @param keyId     the {@code kid}
     * @param publicKey the RSA public key to publish
     * @return the JWKS document Keycloak stores in {@code jwks.string}
     */
    private static String signingJwks(String keyId, RSAPublicKey publicKey) {
        return "{\"keys\":[{\"kty\":\"RSA\",\"use\":\"sig\",\"kid\":\"" + keyId
                + "\",\"alg\":\"RS256\",\"n\":\"" + base64Url(publicKey.getModulus())
                + "\",\"e\":\"" + base64Url(publicKey.getPublicExponent()) + "\"}]}";
    }

    /**
     * Encodes an RSA parameter the way RFC 7518 §6.3.1 requires: the unsigned big-endian magnitude,
     * base64url without padding. {@link BigInteger#toByteArray()} prepends a zero byte whenever the high
     * bit is set, which must be stripped.
     *
     * @param value the RSA modulus or exponent
     * @return the base64url-encoded magnitude
     */
    private static String base64Url(BigInteger value) {
        byte[] magnitude = value.toByteArray();
        int offset = 0;
        while (offset < magnitude.length - 1 && magnitude[offset] == 0) {
            offset++;
        }
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Arrays.copyOfRange(magnitude, offset, magnitude.length));
    }
}
