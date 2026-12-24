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
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.test.QuarkusExtensionTest;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A started application whose client authenticates with {@code private_key_jwt} refreshes a session's tokens
 * with that key ({@code BFF-10}): the request that finds them expired sends a {@code refresh_token} grant
 * whose client assertion the configured key signed. The application serves the identity provider's discovery
 * document and token endpoint itself.
 */
@Tag("quarkus-boot")
@DisplayName("A started application refreshes a session's tokens with private_key_jwt")
class BffPrivateKeyJwtRefreshBootTest {

    private static final String SUBJECT = "sub-alice";
    private static final int PORT = freePort();
    private static final Path KEY_FILE = keyFile();

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, Provider.class))
            .overrideConfigKey("quarkus.http.test-port", String.valueOf(PORT))
            .overrideConfigKey(ClientRuntimeConfig.ISSUER, "http://127.0.0.1:" + PORT + "/idp")
            .overrideConfigKey(ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt")
            .overrideConfigKey(ClientRuntimeConfig.CLIENT_SECRET, "")
            .overrideConfigKey(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, KEY_FILE.toString())
            .overrideConfigKey(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "client-key-1")
            .overrideConfigKey(BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM, "ES256")
            .overrideConfigKey("quarkus.http.auth.permission.api.paths", "/api/*")
            .overrideConfigKey("quarkus.http.auth.permission.api.policy", "authenticated");

    @Inject
    ServerSessionCookieBinding sessions;

    @Inject
    Provider provider;

    @ConfigProperty(name = ClientRuntimeConfig.ISSUER)
    String issuer;

    /** A port nothing listens on now: the issuer's address must be known before the application starts. */
    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("no free port", e);
        }
    }

    private static Path keyFile() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair keyPair = generator.generateKeyPair();
            Base64.Encoder encoder = Base64.getMimeEncoder(64, new byte[]{'\n'});
            Path file = Files.createTempFile("bff-client-key", ".pem");
            file.toFile().deleteOnExit();
            return Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n"
                    + encoder.encodeToString(keyPair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n"
                    + "-----BEGIN PUBLIC KEY-----\n" + encoder.encodeToString(keyPair.getPublic().getEncoded())
                    + "\n-----END PUBLIC KEY-----\n");
        } catch (IOException | GeneralSecurityException e) {
            throw new IllegalStateException("no key file", e);
        }
    }

    @Test
    @DisplayName("sends the refresh grant with an assertion of the configured key, and no client secret")
    void shouldRefreshWithClientAssertion() throws Exception {
        SessionRecord sessionRecord = SessionRecord.builder().iss(issuer).sub(SUBJECT).amr(List.of("pwd"))
                .groups(List.of()).build();
        String setCookie = sessions.bind(null, sessionRecord, new StoredToken("at-1", "rt-1", null, null,
                Instant.now().minusSeconds(60), SUBJECT)).orElseThrow().setCookieHeaders().getFirst();
        HttpRequest request = HttpRequest.newBuilder(URI.create(issuer).resolve("/api/me"))
                .timeout(Duration.ofSeconds(20)).header("Cookie", setCookie.substring(0, setCookie.indexOf(';')))
                .build();

        try (HttpClient client = HttpClient.newHttpClient()) {
            client.send(request, HttpResponse.BodyHandlers.discarding());
        }

        Map<String, String> grant = provider.lastGrant();
        String[] assertion = grant.getOrDefault("client_assertion", "").split("\\.");
        assertEquals(3, assertion.length, "a signed client assertion, but the grant held " + grant.keySet());
        JsonObject claims = decoded(assertion[1]);
        assertAll(
                () -> assertEquals("refresh_token", grant.get("grant_type")),
                () -> assertEquals("rt-1", grant.get("refresh_token")),
                () -> assertEquals("urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
                        grant.get("client_assertion_type")),
                () -> assertEquals("client-key-1", decoded(assertion[0]).getString("kid")),
                () -> assertEquals("bff-boot-client", claims.getString("iss")),
                () -> assertEquals("bff-boot-client", claims.getString("sub")),
                () -> assertFalse(grant.containsKey("client_secret")),
                () -> assertTrue(provider.sentNoAuthorization(), "no Basic credentials either"));
    }

    private static JsonObject decoded(String part) {
        return new JsonObject(new String(Base64.getUrlDecoder().decode(part), StandardCharsets.UTF_8));
    }

    /** The identity provider: it answers discovery and refuses every grant, keeping what the last one held. */
    @ApplicationScoped
    static class Provider {

        private final Map<String, String> grant = new ConcurrentHashMap<>();
        private final AtomicBoolean authorizationSent = new AtomicBoolean();

        @ConfigProperty(name = ClientRuntimeConfig.ISSUER)
        String issuer;

        void register(@Observes Router router) {
            router.get("/idp/.well-known/openid-configuration").handler(this::discover);
            router.post("/idp/token").handler(BodyHandler.create(false)).handler(this::redeem);
        }

        /** Read through a method: a field of the injected client proxy is not the bean's. */
        Map<String, String> lastGrant() {
            return Map.copyOf(grant);
        }

        boolean sentNoAuthorization() {
            return !authorizationSent.get();
        }

        private void discover(RoutingContext context) {
            context.response().putHeader("Content-Type", "application/json").end(new JsonObject()
                    .put("issuer", issuer)
                    .put("authorization_endpoint", issuer + "/authorize")
                    .put("token_endpoint", issuer + "/token")
                    .put("jwks_uri", issuer + "/jwks")
                    .put("code_challenge_methods_supported", List.of("S256"))
                    .put("token_endpoint_auth_methods_supported", List.of("private_key_jwt")).encode());
        }

        private void redeem(RoutingContext context) {
            context.request().formAttributes().forEach(entry -> grant.put(entry.getKey(), entry.getValue()));
            authorizationSent.set(context.request().headers().contains("Authorization"));
            context.response().setStatusCode(400).putHeader("Content-Type", "application/json")
                    .end("{\"error\":\"invalid_grant\"}");
        }
    }
}
