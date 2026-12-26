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

import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import io.quarkus.builder.Version;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.vertx.core.json.JsonObject;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import io.vertx.ext.web.handler.BodyHandler;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.math.BigInteger;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URL;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A started application that logs users in and takes bearer tokens names one audience, that of its API
 * ({@code BFF-12}): the extension checks the ID token of a login against the client, so the login succeeds,
 * and that ID token is no bearer token. The application serves the identity provider itself: its discovery
 * document and a token endpoint that issues a signed access token for the API and a signed ID token for the
 * client.
 */
@Tag("quarkus-boot")
@DisplayName("A started application with the audience of its API alone")
class BffTokenKindBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String API = "https://api";
    private static final String ENTRY = "main";
    private static final String KEY_ID = "idp-key";
    private static final String SIGNING_KEY = "test.idp.signing-key";
    private static final int PORT = freePort();
    private static final KeyPair KEYS = keyPair();

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, Provider.class, BearerResource.class))
            .setForcedDependencies(List.of(Dependency.of("io.quarkus", "quarkus-rest", Version.getVersion())))
            .overrideConfigKey("quarkus.http.test-port", String.valueOf(PORT))
            .overrideConfigKey(ClientRuntimeConfig.ISSUER, "http://127.0.0.1:" + PORT + "/idp")
            .overrideConfigKey(SIGNING_KEY, Base64.getEncoder().encodeToString(KEYS.getPrivate().getEncoded()))
            .overrideConfigKey(JwtPropertyKeys.ISSUERS.ENABLED.formatted(ENTRY), "true")
            .overrideConfigKey(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(ENTRY),
                    "http://127.0.0.1:" + PORT + "/idp")
            .overrideConfigKey(JwtPropertyKeys.ISSUERS.JWKS_CONTENT.formatted(ENTRY), jwks())
            // The audience of the API alone: the client id is in no audience list.
            .overrideConfigKey(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ENTRY), API);

    @TestHTTPResource("/")
    URL base;

    @Inject
    Provider provider;

    /** A port nothing listens on now: the issuer's address must be known before the application starts. */
    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new IllegalStateException("no free port", e);
        }
    }

    private static KeyPair keyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("no key pair", e);
        }
    }

    /** The public key as the JWKS the issuer entry is configured with. */
    private static String jwks() {
        RSAPublicKey key = (RSAPublicKey) KEYS.getPublic();
        return new JsonObject().put("keys", List.of(new JsonObject().put("kty", "RSA").put("kid", KEY_ID)
                .put("use", "sig").put("alg", "RS256").put("n", unsigned(key.getModulus()))
                .put("e", unsigned(key.getPublicExponent())))).encode();
    }

    private static String unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        byte[] magnitude = bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(magnitude);
    }

    private HttpResponse<String> get(String path, String... headers) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base.toString()).resolve(path))
                .timeout(TIMEOUT);
        if (headers.length > 0) {
            request.headers(headers);
        }
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    /** The cookies a response sets, as the {@code Cookie} header that returns them. */
    private static String cookiesOf(HttpResponse<String> response) {
        return response.headers().allValues("Set-Cookie").stream().map(value -> value.split(";")[0])
                .collect(Collectors.joining("; "));
    }

    private static String parameter(String address, String name) {
        for (String pair : URI.create(address).getRawQuery().split("&")) {
            if (pair.startsWith(name + "=")) {
                return URLDecoder.decode(pair.substring(name.length() + 1), StandardCharsets.UTF_8);
            }
        }
        throw new AssertionError("no parameter " + name + " in " + address);
    }

    /** Runs a login through the endpoints of the extension; the identity provider answers every code. */
    private String loggedInSession() throws IOException, InterruptedException {
        HttpResponse<String> start = get("auth/login");
        assertEquals(302, start.statusCode(), "the login start redirects to the identity provider");
        String authorize = start.headers().firstValue("Location").orElseThrow();
        // The provider puts the code into the ID token as its nonce.
        HttpResponse<String> callback = get("auth/callback?code="
                + URLEncoder.encode(parameter(authorize, "nonce"), StandardCharsets.UTF_8) + "&state="
                + URLEncoder.encode(parameter(authorize, "state"), StandardCharsets.UTF_8), "Cookie", cookiesOf(start));
        assertEquals(302, callback.statusCode(), "the callback completes the login: " + callback.body());
        return cookiesOf(callback);
    }

    @Test
    @DisplayName("logs a user in, and refuses the ID token of that login as a bearer token")
    void shouldLogInAndRefuseIdTokenAsBearer() throws Exception {
        String session = loggedInSession();

        int sessionInfo = get("auth/session", "Cookie", session).statusCode();
        String idToken = provider.lastIdToken();
        String accessToken = provider.lastAccessToken();
        assertAll(
                () -> assertNotNull(idToken, "the login redeemed its code"),
                () -> assertNotNull(accessToken, "the login redeemed its code"));
        int idTokenAsBearer = get("bearer/any", "Authorization", "Bearer " + idToken).statusCode();
        int accessTokenAsBearer = get("bearer/any", "Authorization", "Bearer " + accessToken).statusCode();

        assertAll(
                () -> assertEquals(200, sessionInfo, "the user is logged in"),
                () -> assertEquals(401, idTokenAsBearer, "the ID token of the login is no bearer token"),
                () -> assertEquals(200, accessTokenAsBearer, "an access token for the API is one"));
    }

    /** An endpoint that takes a bearer token and asks for no scope, role or group. */
    @Path("/bearer")
    @Produces(MediaType.APPLICATION_JSON)
    public static class BearerResource {

        /** @return a JSON string only a request with a valid bearer token gets */
        @GET
        @Path("/any")
        @BearerAuth
        public String any() {
            return "\"bearer\"";
        }
    }

    /**
     * The identity provider: it answers discovery and redeems every code with an access token for the API and
     * an ID token for the client, whose nonce is the code.
     */
    @ApplicationScoped
    static class Provider {

        private final AtomicReference<String> idToken = new AtomicReference<>();
        private final AtomicReference<String> accessToken = new AtomicReference<>();

        @ConfigProperty(name = ClientRuntimeConfig.ISSUER)
        String issuer;

        @ConfigProperty(name = ClientRuntimeConfig.CLIENT_ID)
        String clientId;

        @ConfigProperty(name = SIGNING_KEY)
        String signingKey;

        void register(@Observes Router router) {
            router.get("/idp/.well-known/openid-configuration").handler(this::discover);
            router.post("/idp/token").handler(BodyHandler.create(false)).handler(this::redeem);
        }

        /** Read through a method: a field of the injected client proxy is not the bean's. */
        String lastIdToken() {
            return idToken.get();
        }

        String lastAccessToken() {
            return accessToken.get();
        }

        private void discover(RoutingContext context) {
            context.response().putHeader("Content-Type", "application/json").end(new JsonObject()
                    .put("issuer", issuer)
                    .put("authorization_endpoint", issuer + "/authorize")
                    .put("token_endpoint", issuer + "/token")
                    .put("jwks_uri", issuer + "/jwks")
                    .put("code_challenge_methods_supported", List.of("S256"))
                    .put("token_endpoint_auth_methods_supported", List.of("client_secret_basic")).encode());
        }

        private void redeem(RoutingContext context) {
            long now = Instant.now().getEpochSecond();
            JsonObject common = new JsonObject().put("iss", issuer).put("sub", "sub-alice").put("iat", now)
                    .put("exp", now + 300);
            accessToken.set(signed(common.copy().put("aud", API).put("scope", "openid")));
            idToken.set(signed(common.copy().put("aud", clientId)
                    .put("nonce", context.request().getFormAttribute("code"))));
            context.response().putHeader("Content-Type", "application/json").end(new JsonObject()
                    .put("access_token", accessToken.get()).put("id_token", idToken.get())
                    .put("token_type", "Bearer").put("expires_in", 300).encode());
        }

        private String signed(JsonObject claims) {
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            String content = encoder.encodeToString(new JsonObject().put("alg", "RS256").put("kid", KEY_ID)
                    .put("typ", "JWT").encode().getBytes(StandardCharsets.UTF_8)) + "."
                    + encoder.encodeToString(claims.encode().getBytes(StandardCharsets.UTF_8));
            try {
                PrivateKey key = KeyFactory.getInstance("RSA")
                        .generatePrivate(new PKCS8EncodedKeySpec(Base64.getDecoder().decode(signingKey)));
                Signature signature = Signature.getInstance("SHA256withRSA");
                signature.initSign(key);
                signature.update(content.getBytes(StandardCharsets.US_ASCII));
                return content + "." + encoder.encodeToString(signature.sign());
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("the token cannot be signed", e);
            }
        }
    }
}
