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
package de.cuioss.sheriff.token.quarkus.deployment;

import io.quarkus.test.QuarkusDevModeTest;
import org.jboss.shrinkwrap.api.asset.StringAsset;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Boots the extension in development mode, the only mode in which the two Dev UI build steps of
 * {@link TokenSheriffProcessor} run, and reads what they register: the JSON-RPC service through one
 * call, and the two page components of the card through the path the Dev UI serves them at.
 * <p>
 * A test in test mode ({@code QuarkusExtensionTest}) never runs these build steps, so it passes with
 * either of them removed.
 */
@Tag("quarkus-boot")
@Timeout(180)
@DisplayName("The Dev UI build steps register the card and the JSON-RPC service in development mode")
class TokenSheriffDevUIDevModeTest {

    private static final int PORT = freePort();

    private static final String JWKS = """
            {"keys":[{"kty":"RSA","use":"sig","kid":"dev-mode-key","alg":"RS256",\
            "n":"0vx7agoebGcQSuuPiLJXZptN9nndrQmbXEps2aiAFbWhM78LhWx4cbbfAAtVT86zwu1RK7aPFFxuhDR1L6tSoc_BJECPebWKRXjBZCiFV4n3oknjhMstn64tZ_2W-5JsGY4Hc5n9yBXArwl93lqt7_RN5w6Cf0h4QyQ5v-65YGjQR0_FDW2QvzqY368QQMicAtaSqzs8KJZgnYb9c7d0zgdAZHzu6qMQvRL5hajrn1n91CbOpbISD08qNLyrdkt-bFTWhAI4vMQFh6WeZu0fM4lFd2NcRwr3XPksINHaQ-G_xBniIqbw0Ls1jF44-csFCur-kEgU8awapJzKnqDKgw",\
            "e":"AQAB"}]}""";

    private static final String APPLICATION_PROPERTIES = String.join("\n",
            "quarkus.http.port=" + PORT,
            "sheriff.token.issuers.dev.issuer-identifier=https://dev-mode.example.com",
            "sheriff.token.issuers.dev.enabled=true",
            "sheriff.token.issuers.dev.audience-validation-disabled=true",
            "sheriff.token.issuers.dev.jwks.content=" + JWKS,
            "");

    @RegisterExtension
    static final QuarkusDevModeTest devMode = new QuarkusDevModeTest()
            .withApplicationRoot(jar -> jar
                    .addAsResource(new StringAsset(APPLICATION_PROPERTIES), "application.properties"));

    private static int freePort() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Test
    @DisplayName("Should answer a JSON-RPC call of the status page with runtime data")
    void shouldAnswerJsonRpcCall() throws Exception {
        // The Dev UI addresses a method as <service>_<method>; the answer is formatted JSON
        String answer = callJsonRpc("TokenSheriffDevUI_getValidationStatus").replaceAll("\\s", "");

        assertAll(
                () -> assertFalse(answer.contains("\"error\""), "the call must not be answered with an error: " + answer),
                () -> assertTrue(answer.contains("\"status\":\"ACTIVE\""),
                        "the service must report the configured validator: " + answer),
                () -> assertTrue(answer.contains("\"validatorPresent\":true"),
                        "the service must report the validator as present: " + answer));
    }

    @Test
    @DisplayName("Should serve both page components of the card")
    void shouldServePageComponents() throws Exception {
        HttpResponse<String> statusPage = get("/q/dev-ui/token-sheriff-validation-quarkus/qwc-jwt-status-config.js");
        HttpResponse<String> debuggerPage = get("/q/dev-ui/token-sheriff-validation-quarkus/qwc-jwt-debugger.js");

        assertAll(
                () -> assertEquals(200, statusPage.statusCode(), "the status page component must be served"),
                () -> assertTrue(statusPage.body().contains("customElements.define('qwc-jwt-status-config'"),
                        "the status page component must be the shipped one"),
                () -> assertEquals(200, debuggerPage.statusCode(), "the debugger component must be served"),
                () -> assertTrue(debuggerPage.body().contains("customElements.define('qwc-jwt-debugger'"),
                        "the debugger component must be the shipped one"));
    }

    private static HttpResponse<String> get(String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + PORT + path))
                    .timeout(Duration.ofSeconds(30)).build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private static String callJsonRpc(String method) throws Exception {
        CompletableFuture<String> answer = new CompletableFuture<>();
        try (HttpClient client = HttpClient.newHttpClient()) {
            WebSocket webSocket = client.newWebSocketBuilder()
                    .buildAsync(URI.create("ws://localhost:" + PORT + "/q/dev-ui/json-rpc-ws"), new AnswerListener(answer))
                    .get(30, TimeUnit.SECONDS);
            try {
                webSocket.sendText("""
                        {"jsonrpc":"2.0","method":"%s","params":{},"id":1}""".formatted(method), true)
                        .get(30, TimeUnit.SECONDS);
                return answer.get(30, TimeUnit.SECONDS);
            } finally {
                // Closing the client waits for an open socket, so the socket ends here on every path
                webSocket.abort();
            }
        }
    }

    /** Collects the message that answers the call with the id 1; any other message the Dev UI pushes is skipped. */
    private static final class AnswerListener implements WebSocket.Listener {

        private final CompletableFuture<String> answer;
        private final StringBuilder text = new StringBuilder();

        private AnswerListener(CompletableFuture<String> answer) {
            this.answer = answer;
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            text.append(data);
            if (last) {
                String message = text.toString();
                text.setLength(0);
                if (message.replaceAll("\\s", "").contains("\"id\":1")) {
                    answer.complete(message);
                }
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            answer.completeExceptionally(error);
        }
    }
}
