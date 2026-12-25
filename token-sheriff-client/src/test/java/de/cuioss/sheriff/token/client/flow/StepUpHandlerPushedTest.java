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
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static de.cuioss.sheriff.token.client.flow.AuthorizationRequestBuilderParametersTest.wireParameters;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies {@link StepUpHandler#initiatePushed} against a MockWebServer PAR endpoint (RFC 9126,
 * {@code CLIENT-34}): the step-up constraints are pushed together with the fresh flow context, the
 * front-channel redirect carries only {@code client_id} and the issued {@code request_uri}, and every
 * refusal happens before any request reaches the authorization server.
 * <p>
 * The tests are deliberately not grouped into {@code @Nested} classes: {@code @EnableMockWebServer}
 * resolves the dispatcher through {@link #getModuleDispatcher()} on the test instance, which a nested
 * instance does not expose.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("StepUpHandler pushed step-up authorization request (RFC 9126, CLIENT-34)")
class StepUpHandlerPushedTest {

    private static final String ISSUER = "https://issuer.example.com";
    private static final String REDIRECT_URI = "https://rp.example.com/callback";
    private static final String AUTH_ENDPOINT = "https://issuer.example.com/authorize";
    private static final String REQUEST_URI = "urn:ietf:params:oauth:request_uri:step-up-reference";
    private static final String ACR_VALUES = "urn:mace:incommon:iap:silver";

    @Getter
    private final PushedStepUpDispatcher moduleDispatcher = new PushedStepUpDispatcher();

    private final StepUpHandler handler = new StepUpHandler();

    private int maxAge;

    @BeforeEach
    void setUp() {
        moduleDispatcher.reset();
        maxAge = Generators.integers(60, 3600).next();
    }

    private static ClientConfiguration config(String redirectUri) {
        var builder = ClientConfiguration.builder()
                .issuer(ISSUER)
                .clientId(Generators.letterStrings(4, 16).next())
                .clientSecret(Generators.letterStrings(8, 24).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true);
        if (redirectUri != null) {
            builder.redirectUri(redirectUri);
        }
        return builder.build();
    }

    private static ClientConfiguration config() {
        return config(REDIRECT_URI);
    }

    private static ProviderMetadata metadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.issuer = ISSUER;
        metadata.authorizationEndpoint = AUTH_ENDPOINT;
        metadata.pushedAuthorizationRequestEndpoint = uriBuilder.addPathSegments("oidc", "par").buildAsString();
        metadata.codeChallengeMethodsSupported = List.of("S256");
        return metadata;
    }

    private static ClientSecretBasicAuth auth(ClientConfiguration configuration) {
        return new ClientSecretBasicAuth(configuration.getClientId(), configuration.getClientSecret());
    }

    private StepUpChallenge challenge() {
        return new StepUpChallenge(ACR_VALUES, maxAge);
    }

    /** Decodes an {@code application/x-www-form-urlencoded} body into its parameters. */
    private static Map<String, String> formParameters(String body) {
        Map<String, String> parameters = new HashMap<>();
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            parameters.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return parameters;
    }

    @Test
    @DisplayName("Should push the challenge constraints together with PKCE, state and nonce")
    void shouldPushChallengeAndContext(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config();

        var request = handler.initiatePushed(configuration, metadata(uriBuilder), challenge(), new ParClient(configuration),
                auth(configuration),
                AuthorizationRequestOptions.DEFAULTS);

        RecordedRequest recorded = server.takeRequest();
        Map<String, String> pushed = formParameters(recorded.getBody().utf8());
        FlowContext context = request.context();
        assertAll("pushed step-up request",
                () -> assertEquals(ACR_VALUES, pushed.get("acr_values"), "the challenge acr_values was pushed"),
                () -> assertEquals(Integer.toString(maxAge), pushed.get("max_age"),
                        "the challenge max_age was pushed"),
                () -> assertEquals(context.state(), pushed.get("state"), "the returned state was pushed"),
                () -> assertEquals(context.nonce(), pushed.get("nonce"), "the returned nonce was pushed"),
                () -> assertEquals(context.pkceChallenge().codeChallenge(), pushed.get("code_challenge"),
                        "the returned PKCE challenge was pushed"),
                () -> assertEquals("S256", pushed.get("code_challenge_method"), "the push uses PKCE S256"),
                () -> assertEquals(1, moduleDispatcher.getCallCount(), "exactly one push was sent"));
    }

    @Test
    @DisplayName("Should push each per-call resource and record the list on the context (CLIENT-36)")
    void shouldPushResourcesAndRecordThem(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config();
        var resources = List.of("https://api-a.example.com", "https://api-b.example.com");
        var options = AuthorizationRequestOptions.builder().resources(resources).build();

        var request = handler.initiatePushed(configuration, metadata(uriBuilder), challenge(), new ParClient(configuration),
                auth(configuration),
                options);

        var pushed = ResourceIndicatorWireFormatTest.formPairs(server.takeRequest());
        assertAll("pushed step-up resources",
                () -> assertEquals(resources, ResourceIndicatorWireFormatTest.resourceValues(pushed),
                        "each resource was pushed as its own parameter, in order"),
                () -> assertEquals(Optional.of(resources), request.context().resources(),
                        "the context records them for the elevated code exchange"));
    }

    @Test
    @DisplayName("Should redirect with exactly client_id and request_uri, form-encoded")
    void shouldRedirectWithReferenceOnly(URIBuilder uriBuilder) {
        var configuration = config();
        var options = AuthorizationRequestOptions.builder().prompt(Prompt.LOGIN).build();

        var request = handler.initiatePushed(configuration, metadata(uriBuilder), challenge(), new ParClient(configuration),
                auth(configuration),
                options);

        assertAll("front-channel redirect",
                () -> assertTrue(request.authorizationUrl().startsWith(AUTH_ENDPOINT + "?"),
                        "the redirect targets the advertised authorization endpoint"),
                () -> assertEquals(List.of(Map.entry("client_id", configuration.getClientId()),
                                Map.entry("request_uri", REQUEST_URI)),
                        wireParameters(request.authorizationUrl()),
                        "no acr_values, max_age, state, nonce, PKCE or prompt reaches the front channel"),
                () -> assertTrue(request.authorizationUrl().contains(
                                "request_uri=" + URLEncoder.encode(REQUEST_URI, StandardCharsets.UTF_8)),
                        "the request_uri is form-encoded on the redirect"));
    }

    @Test
    @DisplayName("Should keep the query an authorization endpoint already has")
    void shouldKeepTheQueryOfTheEndpoint(URIBuilder uriBuilder) {
        var configuration = config();
        var metadata = metadata(uriBuilder);
        metadata.authorizationEndpoint = AUTH_ENDPOINT + "?tenant=a";

        var pushed = handler.initiatePushed(configuration, metadata, challenge(), new ParClient(configuration),
                auth(configuration), AuthorizationRequestOptions.DEFAULTS);
        var direct = handler.initiate(configuration, metadata, challenge());

        assertAll("the endpoint's query comes first",
                () -> assertTrue(pushed.authorizationUrl().startsWith(AUTH_ENDPOINT + "?tenant=a&client_id="),
                        pushed.authorizationUrl()),
                () -> assertEquals(pushed.authorizationUrl().indexOf('?'), pushed.authorizationUrl().lastIndexOf('?')),
                () -> assertTrue(direct.authorizationUrl().startsWith(AUTH_ENDPOINT + "?tenant=a&"),
                        direct.authorizationUrl()));
    }

    @Test
    @DisplayName("Should push every step-up of one client over the same connection")
    void shouldReuseConnection(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config();
        var metadata = metadata(uriBuilder);
        var clientAuthentication = auth(configuration);
        var parClient = new ParClient(configuration);

        for (int i = 0; i < 3; i++) {
            handler.initiatePushed(configuration, metadata, challenge(), parClient, clientAuthentication,
                    AuthorizationRequestOptions.DEFAULTS);
        }

        int connection = server.takeRequest().getConnectionIndex();
        assertEquals(connection, server.takeRequest().getConnectionIndex());
        assertEquals(connection, server.takeRequest().getConnectionIndex());
    }

    @Test
    @DisplayName("Should return a fresh context carrying the challenge constraints")
    void shouldReturnFreshContextWithConstraints(URIBuilder uriBuilder) {
        var configuration = config();
        var metadata = metadata(uriBuilder);
        var clientAuthentication = auth(configuration);
        var parClient = new ParClient(configuration);
        var challenge = challenge();

        var first = handler.initiatePushed(configuration, metadata, challenge, parClient, clientAuthentication,
                AuthorizationRequestOptions.DEFAULTS);
        var second = handler.initiatePushed(configuration, metadata, challenge, parClient, clientAuthentication,
                AuthorizationRequestOptions.DEFAULTS);

        assertAll("fresh step-up context",
                () -> assertEquals(Optional.of(ACR_VALUES), first.context().acrValues(),
                        "the context carries the challenge acr_values"),
                () -> assertEquals(Optional.of(maxAge), first.context().maxAge(),
                        "the context carries the challenge max_age"),
                () -> assertEquals(REDIRECT_URI, first.context().redirectUri(),
                        "the context is bound to the configured redirect URI"),
                () -> assertNotEquals(first.context().state(), second.context().state(),
                        "every step-up mints a new state"),
                () -> assertNotEquals(first.context().nonce(), second.context().nonce(),
                        "every step-up mints a new nonce"));
    }

    @Test
    @DisplayName("Should refuse metadata without a PAR endpoint before any request")
    void shouldRefuseWithoutParEndpoint(MockWebServer server) {
        var configuration = config();
        var metadata = new ProviderMetadata();
        metadata.issuer = ISSUER;
        metadata.authorizationEndpoint = AUTH_ENDPOINT;
        metadata.codeChallengeMethodsSupported = List.of("S256");
        var challenge = challenge();
        var clientAuthentication = auth(configuration);
        var parClient = new ParClient(configuration);

        var thrown = assertThrows(PushedAuthorizationEndpointMissingException.class,
                () -> handler.initiatePushed(configuration, metadata, challenge, parClient, clientAuthentication,
                        AuthorizationRequestOptions.DEFAULTS));

        assertAll("no PAR endpoint",
                () -> assertEquals("provider metadata is missing the pushed authorization request endpoint",
                        thrown.getMessage(), "the refusal names the missing endpoint"),
                () -> assertInstanceOf(ClientProtocolException.class, thrown,
                        "the dedicated type is still a ClientProtocolException"),
                () -> assertEquals(0, server.getRequestCount(), "the server records zero requests"));
    }

    @Test
    @DisplayName("Should refuse a client without a redirect URI before any request")
    void shouldRefuseMissingRedirectUri(URIBuilder uriBuilder, MockWebServer server) {
        var configuration = config(null);
        var metadata = metadata(uriBuilder);
        var challenge = challenge();
        var clientAuthentication = auth(configuration);
        var parClient = new ParClient(configuration);

        assertThrows(IllegalArgumentException.class,
                () -> handler.initiatePushed(configuration, metadata, challenge, parClient, clientAuthentication,
                        AuthorizationRequestOptions.DEFAULTS));
        assertEquals(0, server.getRequestCount(), "nothing was pushed");
    }

    @Test
    @DisplayName("Should reject null arguments before any push")
    void shouldRejectNullArguments(URIBuilder uriBuilder) {
        var configuration = config();
        var metadata = metadata(uriBuilder);
        var challenge = challenge();
        var clientAuthentication = auth(configuration);
        var parClient = new ParClient(configuration);
        var options = AuthorizationRequestOptions.DEFAULTS;

        assertAll("null guards",
                () -> assertThrows(NullPointerException.class,
                        () -> handler.initiatePushed(null, metadata, challenge, parClient, clientAuthentication, options)),
                () -> assertThrows(NullPointerException.class,
                        () -> handler.initiatePushed(configuration, null, challenge, parClient, clientAuthentication,
                                options)),
                () -> assertThrows(NullPointerException.class,
                        () -> handler.initiatePushed(configuration, metadata, null, parClient, clientAuthentication,
                                options)),
                () -> assertThrows(NullPointerException.class,
                        () -> handler.initiatePushed(configuration, metadata, challenge, parClient, null, options)),
                () -> assertThrows(NullPointerException.class,
                        () -> handler.initiatePushed(configuration, metadata, challenge, null, clientAuthentication,
                                options)),
                () -> assertThrows(NullPointerException.class,
                        () -> handler.initiatePushed(configuration, metadata, challenge, parClient, clientAuthentication,
                                null)),
                () -> assertEquals(0, moduleDispatcher.getCallCount(), "nothing was pushed"));
    }

    /**
     * PAR endpoint double: answers an RFC 9126 §2.2 success carrying a fixed {@code request_uri} and
     * counts the pushes it received.
     */
    static final class PushedStepUpDispatcher implements ModuleDispatcherElement {

        private static final String SUCCESS_BODY = "{\"request_uri\":\"" + REQUEST_URI + "\",\"expires_in\":90}";

        @Getter
        private int callCount;

        void reset() {
            callCount = 0;
        }

        @Override
        public String getBaseUrl() {
            return "/oidc/par";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.POST);
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            callCount++;
            return Optional.of(new MockResponse(201, Headers.of("Content-Type", "application/json"),
                    SUCCESS_BODY));
        }
    }
}
