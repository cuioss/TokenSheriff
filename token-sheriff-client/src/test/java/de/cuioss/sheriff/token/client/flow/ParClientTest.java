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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase.HeaderLineBreakAttack;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.test.dispatcher.ParDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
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
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("ParClient pushed-authorization-request transport (RFC 9126)")
class ParClientTest {

    @Getter
    private final ParTestDispatcher moduleDispatcher = new ParTestDispatcher();

    @BeforeEach
    void resetDispatcher() {
        moduleDispatcher.setCallCounter(0);
        moduleDispatcher.returnDefault();
    }

    private static ClientConfiguration config() {
        return ClientConfiguration.builder()
                .issuer("https://" + Generators.letterStrings(3, 10).next() + ".example.com")
                .clientId(Generators.nonBlankStrings().next())
                .clientSecret(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }

    private static Map<String, String> authorizationParameters() {
        return new HashMap<>(Map.of(
                "response_type", "code",
                "redirect_uri", "https://rp.example.com/callback",
                "scope", "openid",
                "state", opaqueParameterValue(),
                "nonce", opaqueParameterValue(),
                "code_challenge", opaqueParameterValue(),
                "code_challenge_method", "S256"));
    }

    private static String opaqueParameterValue() {
        return Generators.letterStrings(24, 40).next();
    }

    private static String parEndpoint(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegments("oidc", "par").buildAsString();
    }

    private ParClient parClient() {
        return new ParClient(config());
    }

    @Test
    @DisplayName("Should push the request and return the request_uri and lifetime the server sent (RFC 9126 section 2.2)")
    void shouldReturnRequestUri(URIBuilder uriBuilder) {
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        String sentRequestUri = "urn:ietf:params:oauth:request_uri:" + Generators.letterStrings(16, 32).next();
        moduleDispatcher.returnAnswer(201, "{\"request_uri\":\"" + sentRequestUri + "\",\"expires_in\":90}");

        ParResponse response = parClient().pushAuthorizationRequest(
                parEndpoint(uriBuilder), authorizationParameters(), auth);

        assertAll("PAR response",
                () -> assertEquals(sentRequestUri, response.getRequestUri().orElseThrow(),
                        "the request_uri is the one the server sent"),
                () -> assertEquals(90, response.getExpiresIn(), "the request_uri lifetime is captured"));
    }

    @ParameterizedTest(name = "HTTP {0}")
    @ValueSource(ints = {302, 400, 401, 500, 503})
    @DisplayName("Should refuse a status outside 2xx, also when the body holds a valid request_uri (RFC 9126 section 2.3)")
    void shouldRefuseOtherStatusWithValidBody(int status, URIBuilder uriBuilder) {
        moduleDispatcher.returnAnswer(status, ParTestDispatcher.SUCCESS_BODY);
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth),
                "the status decides, not the body: a request_uri of a refused push is not used");

        assertEquals("PAR endpoint returned unexpected HTTP status " + status, thrown.getMessage());
    }

    @Test
    @DisplayName("Should push the raw authorization parameters over the back channel, never the front channel (T-PARAM-INTEGRITY)")
    void shouldPushParametersOverBackChannel(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var params = authorizationParameters();
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());

        parClient().pushAuthorizationRequest(parEndpoint(uriBuilder), params, auth);

        RecordedRequest request = server.takeRequest();
        String body = request.getBody().utf8();
        assertAll("back-channel push integrity",
                () -> assertTrue(body.contains("response_type=code"), "the response_type is pushed on the back channel"),
                () -> assertTrue(body.contains("state="), "the state is pushed on the back channel"),
                () -> assertTrue(body.contains("code_challenge="), "the PKCE challenge is pushed on the back channel"),
                () -> assertTrue(body.contains("state=" + params.get("state")), "the state of this request is pushed"),
                () -> assertTrue(body.contains("code_challenge_method=S256"), "the PKCE method is pushed on the back channel"));
    }

    @Test
    @DisplayName("Should authenticate the back-channel push with the client authentication strategy")
    void shouldDecorateWithClientAuth(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());

        parClient().pushAuthorizationRequest(parEndpoint(uriBuilder), authorizationParameters(), auth);

        RecordedRequest request = server.takeRequest();
        String authorization = request.getHeaders().get("Authorization");
        assertTrue(authorization != null && authorization.startsWith("Basic "),
                "client_secret_basic must send an HTTP Basic Authorization header on the PAR request");
    }

    @Test
    @DisplayName("Should surface a TransportException on an RFC 9126 error response")
    void shouldRejectOAuthError(URIBuilder uriBuilder) {
        moduleDispatcher.returnOAuthError();
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth));
    }

    @ParameterizedTest(name = "{0} {1}: {2}")
    @CsvSource({
            "401, invalid_client, ClientAuthenticationFailedException",
            "400, invalid_client, ClientAuthenticationFailedException",
            "401, unauthorized_client, ClientAuthenticationFailedException",
            "400, invalid_target, InvalidTargetException",
            "403, unauthorized_client, TransportException",
            "400, invalid_request, TransportException",
            "400, invalid_scope, TransportException",
            "400, invalid_grant, TransportException",
            "503, invalid_client, TransportException",
            "503, invalid_target, TransportException"})
    @DisplayName("Should tell a refused client authentication and a refused resource from other failures")
    void shouldClassifyRefusal(int status, String error, String expectedType, URIBuilder uriBuilder) {
        moduleDispatcher.returnRefusal(status,
                "{\"error\":\"" + error + "\",\"error_description\":\"line\\nbreak\"}");
        var auth = new ClientSecretBasicAuth("client", "secret");
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        var refusal = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth));

        assertEquals(expectedType, refusal.getClass().getSimpleName());
        assertTrue(refusal.getMessage().contains("HTTP") && !refusal.getMessage().contains("line"),
                "the message holds the status and nothing the server wrote: " + refusal.getMessage());
        if (refusal instanceof InvalidTargetException target) {
            assertEquals("invalid_target", target.getErrorCode());
            assertFalse(target.getErrorDescription().orElseThrow().contains("\n"), "the description is sanitized");
        }
    }

    @Test
    @DisplayName("Should surface a TransportException on a server error")
    void shouldRejectServerError(URIBuilder uriBuilder) {
        moduleDispatcher.returnError();
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth));
    }

    @Test
    @DisplayName("Should reject an oversized response body (DoS guard)")
    void shouldRejectOversizedBody(URIBuilder uriBuilder) {
        // Served with 201, so the size and not the status is what refuses it.
        moduleDispatcher.returnAnswer(201, "{\"request_uri\":\"urn:x\",\"padding\":\""
                + "x".repeat(ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE) + "\"}");
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth));

        assertEquals("PAR request failed: Response body exceeds maximum allowed size of "
                + ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE + " bytes (" + ProviderAnswerLimits.BODY_ORIGIN + ")", thrown.getMessage(), "the refusal names the limit and its setting");
    }

    @Test
    @DisplayName("Should report a malformed body with a fixed text and quote no part of it (M8)")
    void shouldSanitizeParseErrorFragment(URIBuilder uriBuilder) {
        // The PAR response body is AS-controlled; a malformed value with an embedded CR/LF must not
        // forge a log line — the parse-error fragment must be routed through LogSanitizer before it is
        // exposed on the exception message or the log appender.
        moduleDispatcher.returnMalformedJson("{\"request_uri\":\"urn:x\",\"expires_in\":9\r\nINJECTED9}");
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth),
                "a malformed PAR response must surface as a TransportException");

        String message = thrown.getMessage();
        assertAll("fixed text, nothing quoted",
                () -> assertFalse(message.indexOf('\r') >= 0,
                        "a raw CR from the AS-controlled body must not reach the exception message"),
                () -> assertFalse(message.indexOf('\n') >= 0,
                        "a raw LF from the AS-controlled body must not reach the exception message"),
                () -> assertFalse(message.contains("INJECTED"),
                        "no part of the body is quoted: the parser's message holds the text around the error"),
                () -> assertTrue(message.contains("not valid JSON"), message),
                () -> assertNull(thrown.getCause(), "the parser's exception quotes the body and is not attached"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"request_uri\":\"urn:x\\",
            "{\"request_uri\":\"\\u12"
    })
    @DisplayName("Should reject a response body that ends inside a string escape as a TransportException")
    void shouldRejectTruncatedEscape(String truncatedBody, URIBuilder uriBuilder) {
        moduleDispatcher.returnMalformedJson(truncatedBody);
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth),
                "a truncated escape must be the declared TransportException, not an unchecked exception");

        assertAll("declared parse failure",
                () -> assertTrue(thrown.getMessage().startsWith("Failed to parse PAR endpoint response"),
                        thrown.getMessage()),
                () -> assertNull(thrown.getCause(), "the parser's exception quotes the body and is not attached"));
    }

    @ParameterizedTest(name = "expires_in = {0}")
    @ValueSource(strings = {"\"90\"", "\"0\""})
    @DisplayName("Should refuse a quoted numeric expires_in as a malformed PAR response (RFC 9126 §2.2)")
    void shouldRefuseQuotedNumericExpiresIn(String expiresIn, URIBuilder uriBuilder) {
        moduleDispatcher.returnMalformedJson(
                "{\"request_uri\":\"urn:ietf:params:oauth:request_uri:x\",\"expires_in\":" + expiresIn + "}");
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth),
                "a quoted expires_in must not be read as a number");

        assertTrue(thrown.getMessage().startsWith("Failed to parse PAR endpoint response"),
                "the refusal must take the existing parse-failure path, but was: " + thrown.getMessage());
    }

    @ParameterizedTest(name = "HTTP 201 Content-Type [{0}] -> TransportException")
    @CsvSource(delimiter = '|', value = {
            "''",
            "text/plain",
            "application/jrd+json",
            "application/json,text/html"})
    @DisplayName("Should refuse a 201 whose Content-Type is not application/json before parsing its body")
    void shouldRefuseResponseWithoutJsonContentType(String contentTypes, URIBuilder uriBuilder) {
        moduleDispatcher.returnSuccessWithContentTypes(
                contentTypes.isEmpty() ? new String[0] : contentTypes.split(","));
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth),
                "a PAR response not declared as JSON must not be parsed");

        assertTrue(thrown.getMessage().contains("Content-Type is not application/json"),
                "the refusal must name the media type, but was: " + thrown.getMessage());
    }

    @Test
    @DisplayName("Should accept a 201 whose application/json Content-Type carries a charset")
    void shouldAcceptJsonContentTypeWithCharset(URIBuilder uriBuilder) {
        moduleDispatcher.returnSuccessWithContentTypes("Application/JSON; charset=UTF-8");
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());

        ParResponse response = parClient().pushAuthorizationRequest(parEndpoint(uriBuilder),
                authorizationParameters(), auth);

        assertTrue(response.getRequestUri().isPresent(), "parameters on application/json are allowed");
    }

    /**
     * The line-break attack class against the PAR {@code Content-Type}: a 201 success body whose
     * {@code application/json} value carries a separator followed by a smuggled {@code text/html} field
     * line, put on the wire verbatim. Whichever layer refuses it — the client's HTTP stack as a malformed
     * response, or {@code JsonResponseMediaType} — the body must never be parsed into a
     * {@code request_uri}. The predicate's own verdict on every variant is pinned in
     * {@code JsonResponseMediaTypeTest}.
     */
    @ParameterizedTest(name = "Content-Type with {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should refuse a 201 whose Content-Type carries a line break")
    void shouldRefuseLineBreakInContentType(HeaderLineBreakAttack attack, URIBuilder uriBuilder) {
        moduleDispatcher.returnSuccessWithRawContentType(
                attack.inject("application/json", "Content-Type: text/html"));
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());
        var endpoint = parEndpoint(uriBuilder);
        var client = parClient();
        var params = authorizationParameters();

        assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, params, auth),
                () -> "a Content-Type carrying " + attack.description() + " must be refused");
    }

    @Test
    @DisplayName("Should accept a 201 whose plain application/json Content-Type is written on the raw path")
    void shouldAcceptRawPathPlainContentType(URIBuilder uriBuilder) {
        // Positive control for the raw header path above: the same response without a separator.
        moduleDispatcher.returnSuccessWithRawContentType("application/json");
        var auth = new ClientSecretBasicAuth(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());

        ParResponse response = parClient().pushAuthorizationRequest(parEndpoint(uriBuilder),
                authorizationParameters(), auth);

        assertTrue(response.getRequestUri().isPresent(), "a plain application/json on the raw path is accepted");
    }

    /**
     * Wraps the shared {@link ParDispatcher} strategies and adds a malformed-JSON strategy so the M8
     * parse-error sanitization path can be exercised with an AS-controlled CR/LF payload.
     */
    static final class ParTestDispatcher implements ModuleDispatcherElement {

        private static final String APPLICATION_JSON = "application/json";

        static final String SUCCESS_BODY =
                "{\"request_uri\":\"urn:ietf:params:oauth:request_uri:mock-par-reference\",\"expires_in\":90}";

        private final ParDispatcher delegate = new ParDispatcher();
        private boolean malformed;
        private String malformedBody = "";
        private List<String> successContentTypes;
        private @Nullable String rawContentType;
        private @Nullable MockResponse refusal;

        ParTestDispatcher returnDefault() {
            malformed = false;
            successContentTypes = null;
            rawContentType = null;
            refusal = null;
            delegate.returnDefault();
            return this;
        }

        /**
         * Serve a 201 success body with one {@code Content-Type} value written to the wire verbatim,
         * through the lenient header path, so it may carry control characters the strict path refuses.
         */
        ParTestDispatcher returnSuccessWithRawContentType(String value) {
            malformed = false;
            rawContentType = value;
            return this;
        }

        /**
         * Serve a 201 success body with exactly these {@code Content-Type} lines; no value serves no
         * {@code Content-Type} at all.
         */
        ParTestDispatcher returnSuccessWithContentTypes(String... values) {
            malformed = false;
            successContentTypes = List.of(values);
            return this;
        }

        ParTestDispatcher returnOAuthError() {
            malformed = false;
            delegate.returnOAuthError();
            return this;
        }

        ParTestDispatcher returnError() {
            malformed = false;
            delegate.returnError();
            return this;
        }

        ParTestDispatcher returnMalformedJson(String body) {
            malformed = true;
            malformedBody = body;
            return this;
        }

        /** Serve this status with this JSON body. */
        ParTestDispatcher returnAnswer(int status, String body) {
            return returnRefusal(status, body);
        }

        /** Serve this refusal status with this JSON body. */
        ParTestDispatcher returnRefusal(int status, String body) {
            returnDefault();
            refusal = new MockResponse(status, Headers.of("Content-Type", APPLICATION_JSON), body);
            return this;
        }

        void setCallCounter(int callCounter) {
            delegate.setCallCounter(callCounter);
        }

        @Override
        public String getBaseUrl() {
            return delegate.getBaseUrl();
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return delegate.supportedMethods();
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            if (refusal != null) {
                return Optional.of(refusal);
            }
            if (malformed) {
                return Optional.of(new MockResponse(200, Headers.of("Content-Type", APPLICATION_JSON), malformedBody));
            }
            String raw = rawContentType;
            if (raw != null) {
                return Optional.of(new MockResponse.Builder().code(201)
                        .addHeaderLenient("Content-Type", raw)
                        .body(SUCCESS_BODY)
                        .build());
            }
            List<String> contentTypes = successContentTypes;
            if (contentTypes != null) {
                Headers.Builder headers = new Headers.Builder();
                contentTypes.forEach(value -> headers.add("Content-Type", value));
                return Optional.of(new MockResponse(201, headers.build(), SUCCESS_BODY));
            }
            return delegate.handlePost(request);
        }
    }
}
