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

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.internal.FormEncoder;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.client.flow.AuthorizationRequestBuilderParametersTest.wireParameters;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Verifies the RFC 8707 {@code resource} parameters on the wire for all five request kinds: the
 * front-channel authorization URL, the pushed authorization request body, the authorization-code token
 * body, the refresh body and the client-credentials body. A configured single value is sent as one
 * {@code resource} parameter, several values in configured order, a per-call list replaces the
 * configured one (on the authorization URL, the PAR body and the code exchange, including the step-up
 * path), and a client without resources sends none.
 * <p>
 * The tests are not grouped into {@code @Nested} classes: {@code @EnableMockWebServer} resolves the
 * dispatcher through {@link #getModuleDispatcher()} on the test instance. Every back-channel request
 * goes to the one token-endpoint double; the PAR endpoint is pointed at the same path and answered with
 * a PAR body.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("RFC 8707 resource parameters on the wire")
class ResourceIndicatorWireFormatTest {

    private static final String ISSUER = "https://issuer.example.com";
    private static final String REDIRECT_URI = "https://rp.example.com/callback";
    private static final String AUTH_ENDPOINT = "https://issuer.example.com/authorize";
    private static final String RESOURCE = "resource";
    private static final String API_A = "https://api-a.example/v1";
    private static final String API_B = "https://api-b.example/orders?tenant=7";
    private static final String API_C = "https://api-c.example";
    private static final String PER_CALL = "https://per-call.example/reports";
    private static final String PAR_BODY =
            "{\"request_uri\":\"urn:ietf:params:oauth:request_uri:pushed-reference\",\"expires_in\":90}";
    private static final String ACR = "urn:mace:incommon:iap:silver";

    @Getter
    private final TokenDispatcher moduleDispatcher = new TokenDispatcher();

    private TestTokenHolder accessHolder;
    private TestTokenHolder idHolder;
    private TokenValidator validator;
    private TokenValidationBridge accessBridge;
    private IdTokenValidationBridge idBridge;

    @BeforeEach
    void setUp() {
        accessHolder = ClientFixtures.accessToken();
        idHolder = ClientFixtures.idToken();
        validator = TokenValidator.builder().issuerConfig(accessHolder.getIssuerConfig()).build();
        accessBridge = new TokenValidationBridge(validator);
        idBridge = new IdTokenValidationBridge(validator);
        moduleDispatcher.reset();
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    private static ClientConfiguration config(List<String> resources) {
        return ClientConfiguration.builder()
                .issuer(ISSUER)
                .clientId(Generators.letterStrings(4, 16).next())
                .clientSecret(Generators.letterStrings(8, 24).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI)
                .resources(resources)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }

    private static ProviderMetadata metadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.issuer = ISSUER;
        metadata.authorizationEndpoint = AUTH_ENDPOINT;
        metadata.codeChallengeMethodsSupported = List.of("S256");
        String tokenPath = uriBuilder.addPathSegments("oidc", "token").buildAsString();
        metadata.tokenEndpoint = tokenPath;
        metadata.pushedAuthorizationRequestEndpoint = tokenPath;
        return metadata;
    }

    private static ProviderMetadata frontChannelMetadata() {
        var metadata = new ProviderMetadata();
        metadata.issuer = ISSUER;
        metadata.authorizationEndpoint = AUTH_ENDPOINT;
        metadata.codeChallengeMethodsSupported = List.of("S256");
        return metadata;
    }

    private AuthorizationCodeFlow codeFlow(ClientConfiguration configuration) {
        return new AuthorizationCodeFlow(configuration, new TokenEndpointClient(configuration), accessBridge,
                idBridge);
    }

    private static ClientSecretBasicAuth auth(ClientConfiguration configuration) {
        return new ClientSecretBasicAuth(configuration.getClientId(), configuration.getClientSecret());
    }

    private static AuthorizationRequestOptions perCall(List<String> resources) {
        return AuthorizationRequestOptions.builder().resources(resources).build();
    }

    /** Decodes a form body into its parameters, in wire order, keeping duplicates. */
    static List<Map.Entry<String, String>> formPairs(RecordedRequest request) {
        String body = request.getBody() == null ? "" : request.getBody().utf8();
        List<Map.Entry<String, String>> pairs = new ArrayList<>();
        if (body.isEmpty()) {
            return pairs;
        }
        for (String pair : body.split("&")) {
            int eq = pair.indexOf('=');
            pairs.add(Map.entry(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)));
        }
        return pairs;
    }

    /** The values of every {@code resource} parameter, in wire order. */
    static List<String> resourceValues(List<Map.Entry<String, String>> pairs) {
        return pairs.stream().filter(entry -> RESOURCE.equals(entry.getKey())).map(Map.Entry::getValue).toList();
    }

    /** The parameter names after the last non-resource parameter must all be {@code resource}. */
    private static void assertResourcesTrail(List<Map.Entry<String, String>> pairs, int expectedCount) {
        List<String> names = pairs.stream().map(Map.Entry::getKey).toList();
        List<String> tail = names.subList(names.size() - expectedCount, names.size());
        assertAll("the resource parameters follow every other parameter",
                () -> assertTrue(tail.stream().allMatch(RESOURCE::equals),
                        "the last " + expectedCount + " parameters must be resource, but were: " + names),
                () -> assertEquals(expectedCount, names.stream().filter(RESOURCE::equals).count(),
                        "exactly " + expectedCount + " resource parameter(s) must be sent: " + names));
    }

    private CallbackParameters callbackFor(FlowContext context) {
        idHolder.withClaim("nonce", ClaimValue.forPlainString(context.nonce()));
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(accessHolder.getRawToken(), null,
                idHolder.getRawToken(), 300));
        return new CallbackParameters(Generators.letterStrings(20, 40).next(), context.state(), null, null, null);
    }

    private String accessTokenResponse() {
        return TokenDispatcher.tokenResponse(accessHolder.getRawToken(), Generators.letterStrings(20, 40).next(),
                null, 300);
    }

    // --- authorization URL ---

    @Test
    @DisplayName("Authorization URL: one resource parameter for a single configured value")
    void authorizationUrlSingleConfigured() {
        var redirect = codeFlow(config(List.of(API_A))).authorize(frontChannelMetadata());

        var pairs = wireParameters(redirect.authorizationUrl());
        assertEquals(List.of(API_A), resourceValues(pairs), "the configured resource must be sent once");
        assertResourcesTrail(pairs, 1);
    }

    @Test
    @DisplayName("Authorization URL: several configured values in configured order")
    void authorizationUrlSeveralConfiguredInOrder() {
        var redirect = codeFlow(config(List.of(API_B, API_A, API_C))).authorize(frontChannelMetadata());

        var pairs = wireParameters(redirect.authorizationUrl());
        assertEquals(List.of(API_B, API_A, API_C), resourceValues(pairs),
                "the configured resources must be sent in configured order");
        assertResourcesTrail(pairs, 3);
    }

    @Test
    @DisplayName("Authorization URL: a per-call list replaces the configured list")
    void authorizationUrlPerCallReplaces() {
        var redirect = codeFlow(config(List.of(API_A, API_B))).authorize(frontChannelMetadata(),
                perCall(List.of(PER_CALL)));

        assertEquals(List.of(PER_CALL), resourceValues(wireParameters(redirect.authorizationUrl())),
                "the per-call list must replace, not merge with, the configured list");
    }

    @Test
    @DisplayName("Authorization URL: no resource parameter when none is configured")
    void authorizationUrlNoneConfigured() {
        var configuration = config(List.of());
        var redirect = codeFlow(configuration).authorize(frontChannelMetadata());

        assertAll("no resource",
                () -> assertEquals(List.of(), resourceValues(wireParameters(redirect.authorizationUrl())),
                        "a client without resources must send no resource parameter"),
                () -> assertEquals(new AuthorizationRequestBuilder().build(configuration, frontChannelMetadata(),
                        redirect.context()), redirect.authorizationUrl(),
                        "the URL must equal the one the builder emits for the same context"));
    }

    // --- existing overridable entry points ---

    @Test
    @DisplayName("Without resources, every token request calls the requestToken without a resource list")
    void tokenRequestsWithoutResourcesKeepExistingEntryPoint(URIBuilder uriBuilder) {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of());
        var calls = new AtomicInteger();
        var transport = new TokenEndpointClient(configuration) {
            @Override
            public TokenResponse requestToken(String tokenEndpoint, Map<String, String> form,
                    Map<String, String> headers, ClientAuthentication clientAuthentication,
                    SenderConstraint senderConstraint) {
                calls.incrementAndGet();
                return super.requestToken(tokenEndpoint, form, headers, clientAuthentication, senderConstraint);
            }
        };

        new ClientCredentialsFlow(configuration, transport, accessBridge, auth(configuration))
                .obtainToken(metadata(uriBuilder));
        new RefreshFlow(configuration, transport, accessBridge, auth(configuration))
                .refresh(metadata(uriBuilder), Generators.letterStrings(20, 40).next());
        var context = FlowContext.create(REDIRECT_URI);
        new AuthorizationCodeFlow(configuration, transport, accessBridge, idBridge)
                .exchange(metadata(uriBuilder), context, callbackFor(context), auth(configuration));

        assertEquals(3, calls.get(), "an override of the four-argument requestToken must still govern all three");
    }

    // --- pushed authorization request ---

    @Test
    @DisplayName("PAR body: several configured values in configured order after the pushed parameters")
    void parBodySeveralConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(PAR_BODY);
        var configuration = config(List.of(API_C, API_A));

        var redirect = codeFlow(configuration).authorizePushed(metadata(uriBuilder), auth(configuration),
                AuthorizationRequestOptions.DEFAULTS);

        var pairs = formPairs(server.takeRequest());
        assertAll("pushed resources",
                () -> assertEquals(List.of(API_C, API_A), resourceValues(pairs),
                        "the configured resources must be pushed in configured order"),
                () -> assertEquals(List.of("client_id", "request_uri"),
                        wireParameters(redirect.authorizationUrl()).stream().map(Map.Entry::getKey).toList(),
                        "no resource reaches the front channel of a pushed request"));
        assertResourcesTrail(pairs, 2);
    }

    @Test
    @DisplayName("PAR body: one resource parameter for a single configured value")
    void parBodySingleConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(PAR_BODY);
        var configuration = config(List.of(API_B));

        codeFlow(configuration).authorizePushed(metadata(uriBuilder), auth(configuration),
                AuthorizationRequestOptions.DEFAULTS);

        assertEquals(List.of(API_B), resourceValues(formPairs(server.takeRequest())),
                "the configured resource must be pushed once");
    }

    @Test
    @DisplayName("PAR body: a per-call list replaces the configured list")
    void parBodyPerCallReplaces(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(PAR_BODY);
        var configuration = config(List.of(API_A, API_B));

        codeFlow(configuration).authorizePushed(metadata(uriBuilder), auth(configuration),
                perCall(List.of(PER_CALL, API_C)));

        assertEquals(List.of(PER_CALL, API_C), resourceValues(formPairs(server.takeRequest())),
                "the per-call list must replace, not merge with, the configured list");
    }

    @Test
    @DisplayName("PAR body: no resource parameter when none is configured")
    void parBodyNoneConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(PAR_BODY);
        var configuration = config(List.of());

        var redirect = codeFlow(configuration).authorizePushed(metadata(uriBuilder), auth(configuration),
                AuthorizationRequestOptions.DEFAULTS);

        assertEquals(FormEncoder.encode(new AuthorizationRequestBuilder().parameters(configuration,
                        frontChannelMetadata(), redirect.context(), AuthorizationRequestOptions.DEFAULTS)),
                server.takeRequest().getBody().utf8(),
                "a client without resources must push the request parameters and nothing else, byte for byte");
    }

    // --- authorization-code token request ---

    @Test
    @DisplayName("Code exchange: sends the configured resources the authorization request named")
    void codeExchangeConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config(List.of(API_A, API_C));
        var flow = codeFlow(configuration);
        var metadata = metadata(uriBuilder);
        var redirect = flow.authorize(metadata);

        flow.exchange(metadata, redirect.context(), callbackFor(redirect.context()), auth(configuration));

        var pairs = formPairs(server.takeRequest());
        assertEquals(List.of(API_A, API_C), resourceValues(pairs),
                "the code exchange must name the configured resources in configured order");
        assertResourcesTrail(pairs, 2);
    }

    @Test
    @DisplayName("Code exchange: sends the per-call list the authorization request was built with")
    void codeExchangePerCallReplaces(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config(List.of(API_A, API_B));
        var flow = codeFlow(configuration);
        var metadata = metadata(uriBuilder);
        var redirect = flow.authorize(metadata, perCall(List.of(PER_CALL)));

        flow.exchange(metadata, redirect.context(), callbackFor(redirect.context()), auth(configuration));

        assertEquals(List.of(PER_CALL), resourceValues(formPairs(server.takeRequest())),
                "the code exchange must name the resources of its authorization request, not the configured ones");
    }

    @Test
    @DisplayName("Code exchange: a pushed request's per-call list reaches the code exchange")
    void codeExchangeAfterPushedPerCall(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(PAR_BODY);
        var configuration = config(List.of(API_A));
        var flow = codeFlow(configuration);
        var metadata = metadata(uriBuilder);
        var redirect = flow.authorizePushed(metadata, auth(configuration), perCall(List.of(PER_CALL, API_C)));
        server.takeRequest();

        flow.exchange(metadata, redirect.context(), callbackFor(redirect.context()), auth(configuration));

        assertEquals(List.of(PER_CALL, API_C), resourceValues(formPairs(server.takeRequest())),
                "the code exchange must name the pushed per-call resources");
    }

    @Test
    @DisplayName("Code exchange: a context created outside the flow sends the configured resources")
    void codeExchangeForeignContextUsesConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config(List.of(API_B));
        var context = FlowContext.create(REDIRECT_URI);

        codeFlow(configuration).exchange(metadata(uriBuilder), context, callbackFor(context), auth(configuration));

        assertEquals(List.of(API_B), resourceValues(formPairs(server.takeRequest())),
                "a context that recorded no resources must fall back to the configured list");
    }

    @Test
    @DisplayName("Code exchange: no resource parameter when none is configured")
    void codeExchangeNoneConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var configuration = config(List.of());
        var flow = codeFlow(configuration);
        var metadata = metadata(uriBuilder);
        var redirect = flow.authorize(metadata);

        var callback = callbackFor(redirect.context());

        flow.exchange(metadata, redirect.context(), callback, auth(configuration));

        assertEquals(FormEncoder.encode(new HashMap<>(Map.of(
                        "grant_type", "authorization_code",
                        "code", callback.code(),
                        "redirect_uri", REDIRECT_URI,
                        "code_verifier", redirect.context().pkceChallenge().codeVerifier()))),
                server.takeRequest().getBody().utf8(),
                "a client without resources must send the RFC 6749 and PKCE parameters and nothing else");
    }

    // --- step-up ---

    @Test
    @DisplayName("Step-up: the per-call list replaces the configured list on the URL and on the code exchange")
    void stepUpPerCallReplaces(URIBuilder uriBuilder, MockWebServer server) {
        var configuration = config(List.of(API_A, API_B));
        var metadata = metadata(uriBuilder);
        var request = new StepUpHandler().initiate(configuration, metadata, new StepUpChallenge(ACR, null),
                perCall(List.of(PER_CALL)));

        codeFlow(configuration).exchange(metadata, request.context(), callbackFor(request.context()),
                auth(configuration));

        assertAll("step-up resources",
                () -> assertEquals(List.of(PER_CALL), resourceValues(wireParameters(request.authorizationUrl())),
                        "the elevated authorization URL must carry the per-call list only"),
                () -> assertEquals(List.of(PER_CALL), resourceValues(formPairs(server.takeRequest())),
                        "the elevated code exchange must name the same per-call list"));
    }

    @Test
    @DisplayName("Step-up: the three-argument initiate names the configured list on the URL and the exchange")
    void stepUpConfigured(URIBuilder uriBuilder, MockWebServer server) {
        var configuration = config(List.of(API_C));
        var metadata = metadata(uriBuilder);
        var request = new StepUpHandler().initiate(configuration, metadata, new StepUpChallenge(ACR, null));

        codeFlow(configuration).exchange(metadata, request.context(), callbackFor(request.context()),
                auth(configuration));

        assertAll("step-up resources",
                () -> assertEquals(List.of(API_C), resourceValues(wireParameters(request.authorizationUrl())),
                        "the elevated authorization URL must carry the configured list"),
                () -> assertEquals(List.of(API_C), resourceValues(formPairs(server.takeRequest())),
                        "the elevated code exchange must name the configured list"));
    }

    // --- refresh ---

    @Test
    @DisplayName("Refresh: several configured values in configured order")
    void refreshSeveralConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of(API_B, API_C));

        new RefreshFlow(configuration, new TokenEndpointClient(configuration), accessBridge, auth(configuration))
                .refresh(metadata(uriBuilder), Generators.letterStrings(20, 40).next());

        var pairs = formPairs(server.takeRequest());
        assertEquals(List.of(API_B, API_C), resourceValues(pairs),
                "the refresh must name the configured resources in configured order");
        assertResourcesTrail(pairs, 2);
    }

    @Test
    @DisplayName("Refresh: one resource parameter for a single configured value")
    void refreshSingleConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of(API_A));

        new RefreshFlow(configuration, new TokenEndpointClient(configuration), accessBridge, auth(configuration))
                .refresh(metadata(uriBuilder), Generators.letterStrings(20, 40).next());

        assertEquals(List.of(API_A), resourceValues(formPairs(server.takeRequest())),
                "the refresh must name the configured resource once");
    }

    @Test
    @DisplayName("Refresh: no resource parameter when none is configured")
    void refreshNoneConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of());

        new RefreshFlow(configuration, new TokenEndpointClient(configuration), accessBridge, auth(configuration))
                .refresh(metadata(uriBuilder), Generators.letterStrings(20, 40).next());

        assertEquals(List.of(), resourceValues(formPairs(server.takeRequest())),
                "a client without resources must send no resource parameter on refresh");
    }

    // --- client credentials ---

    @Test
    @DisplayName("Client credentials: several configured values in configured order")
    void clientCredentialsSeveralConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of(API_C, API_B, API_A));

        new ClientCredentialsFlow(configuration, new TokenEndpointClient(configuration), accessBridge,
                auth(configuration)).obtainToken(metadata(uriBuilder));

        var pairs = formPairs(server.takeRequest());
        assertEquals(List.of(API_C, API_B, API_A), resourceValues(pairs),
                "client credentials must name the configured resources in configured order");
        assertResourcesTrail(pairs, 3);
    }

    @Test
    @DisplayName("Client credentials: one resource parameter for a single configured value")
    void clientCredentialsSingleConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of(API_B));

        new ClientCredentialsFlow(configuration, new TokenEndpointClient(configuration), accessBridge,
                auth(configuration)).obtainToken(metadata(uriBuilder));

        assertEquals(List.of(API_B), resourceValues(formPairs(server.takeRequest())),
                "client credentials must name the configured resource once");
    }

    @Test
    @DisplayName("Client credentials: no resource parameter when none is configured")
    void clientCredentialsNoneConfigured(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        moduleDispatcher.respondWith(accessTokenResponse());
        var configuration = config(List.of());

        new ClientCredentialsFlow(configuration, new TokenEndpointClient(configuration), accessBridge,
                auth(configuration)).obtainToken(metadata(uriBuilder));

        assertEquals(List.of("grant_type", "scope"),
                formPairs(server.takeRequest()).stream().map(Map.Entry::getKey).toList(),
                "a client without resources must send exactly the grant type and scope");
    }
}
