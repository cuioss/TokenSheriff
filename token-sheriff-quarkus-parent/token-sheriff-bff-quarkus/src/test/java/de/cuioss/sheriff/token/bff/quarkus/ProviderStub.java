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

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An identity provider on the loopback interface: it serves a discovery document and, when asked to, a
 * pushed-authorization-request endpoint, and records what it was sent.
 */
final class ProviderStub implements AutoCloseable {

    /** The address the stub listens on, and the host of its issuer identifier. */
    private static final String LOOPBACK = "127.0.0.1";

    static final String REQUEST_URI = "urn:ietf:params:oauth:request_uri:bff-test";

    final AtomicInteger discoveryRequests = new AtomicInteger();

    /** The decoded form parameters of every pushed authorization request. */
    final List<Map<String, String>> pushedRequests = new CopyOnWriteArrayList<>();

    /** The {@code DPoP} header of every pushed authorization request that carried one. */
    final List<String> dpopProofs = new CopyOnWriteArrayList<>();

    /** The RFC 6749 error code the PAR endpoint refuses every request with as {@code 401}; {@code null} to accept. */
    volatile @Nullable String pushedError;

    /** The status the token endpoint refuses every request with. */
    volatile int tokenStatus = 400;

    /** The RFC 6749 error code of that refusal. */
    volatile String tokenError = "invalid_grant";

    /** The JSON the token endpoint answers every request with as {@code 200}; {@code null} to refuse each. */
    volatile @Nullable String tokenResponse;

    /** The decoded form parameters of every request to the token endpoint. */
    final List<Map<String, String>> tokenRequests = new CopyOnWriteArrayList<>();

    /** The status the revocation endpoint answers a request with whose hint is {@code refresh_token}. */
    volatile int refreshTokenRevocationStatus = 200;

    /** The {@code token} of every request to the revocation endpoint. */
    final List<@Nullable String> revokedTokens = new CopyOnWriteArrayList<>();

    /** The {@code DPoP} header of every request to the token endpoint that carried one. */
    final List<String> tokenProofs = new CopyOnWriteArrayList<>();

    private final HttpServer server;

    /**
     * @param pushedAuthorizationRequests whether the discovery document names a PAR endpoint
     */
    ProviderStub(boolean pushedAuthorizationRequests) {
        try {
            server = HttpServer.create(new InetSocketAddress(LOOPBACK, 0), 0);
        } catch (IOException e) {
            throw new AssertionError("the provider stub cannot be started", e);
        }
        server.createContext("/.well-known/openid-configuration", exchange -> {
            discoveryRequests.incrementAndGet();
            respond(exchange, 200, discoveryDocument(pushedAuthorizationRequests));
        });
        server.createContext("/par", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            pushedRequests.add(form(body));
            String proof = exchange.getRequestHeaders().getFirst("DPoP");
            if (proof != null) {
                dpopProofs.add(proof);
            }
            String refusal = pushedError;
            if (refusal != null) {
                respond(exchange, 401, "{\"error\":\"" + refusal + "\"}");
                return;
            }
            respond(exchange, 201, "{\"request_uri\":\"" + REQUEST_URI + "\",\"expires_in\":60}");
        });
        server.createContext("/token", exchange -> {
            tokenRequests.add(form(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            String proof = exchange.getRequestHeaders().getFirst("DPoP");
            if (proof != null) {
                tokenProofs.add(proof);
            }
            String success = tokenResponse;
            if (success != null) {
                respond(exchange, 200, success);
            } else {
                respond(exchange, tokenStatus, "{\"error\":\"" + tokenError + "\"}");
            }
        });
        server.createContext("/revoke", exchange -> {
            Map<String, String> request = form(
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            revokedTokens.add(request.get("token"));
            respond(exchange, "refresh_token".equals(request.get("token_type_hint")) ? refreshTokenRevocationStatus
                    : 200, "{}");
        });
        server.start();
    }

    /** The issuer identifier: the origin the stub listens on. */
    String issuer() {
        return "http://" + LOOPBACK + ":" + server.getAddress().getPort();
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private String discoveryDocument(boolean pushedAuthorizationRequests) {
        String issuer = issuer();
        return "{\"issuer\":\"" + issuer + "\",\"authorization_endpoint\":\"" + issuer + "/authorize\","
                + "\"token_endpoint\":\"" + issuer + "/token\",\"jwks_uri\":\"" + issuer + "/jwks\","
                + "\"revocation_endpoint\":\"" + issuer + "/revoke\","
                + "\"end_session_endpoint\":\"" + issuer + "/logout\","
                + (pushedAuthorizationRequests
                ? "\"pushed_authorization_request_endpoint\":\"" + issuer + "/par\","
                : "")
                + "\"code_challenge_methods_supported\":[\"S256\"],"
                + "\"dpop_signing_alg_values_supported\":[\"ES256\"],"
                + "\"token_endpoint_auth_methods_supported\":[\"client_secret_basic\",\"private_key_jwt\"]}";
    }

    private static Map<String, String> form(String body) {
        Map<String, String> parameters = new HashMap<>();
        for (String pair : body.split("&")) {
            int separator = pair.indexOf('=');
            if (separator > 0) {
                parameters.put(URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8));
            }
        }
        return parameters;
    }

    private static void respond(HttpExchange exchange, int status, String json) throws IOException {
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
