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
import de.cuioss.sheriff.token.client.config.ResourceIndicatorValidator;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.client.flow.AuthorizationRequestBuilderParametersTest.wireParameters;
import static de.cuioss.sheriff.token.client.flow.ResourceIndicatorWireFormatTest.formPairs;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives parameter-smuggling and header-injection payloads through every entry point that accepts an
 * RFC 8707 resource indicator — the {@link ClientConfiguration} builder, the per-call
 * {@link AuthorizationRequestOptions} and the per-call refresh overload
 * {@link RefreshFlow#refresh(ProviderMetadata, String, List, List)} — and asserts that a payload is
 * either refused before any request, with a message that does not echo it, or reaches the wire only as
 * one percent-encoded {@code resource} parameter that adds, duplicates or splits no other parameter.
 * <p>
 * The tests are not grouped into {@code @Nested} classes: {@code @EnableMockWebServer} resolves the
 * dispatcher through {@link #getModuleDispatcher()} on the test instance.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Resource indicators fail-closed against parameter and header injection")
class ResourceIndicatorInjectionAttackDatabaseTest {

    /** A distinctive host part, so an echo of a refused payload in a message is detectable. */
    private static final String MARKER = "rs-marker-5c2e.example";
    private static final String REDIRECT_URI = "https://rp.example.com/callback";
    private static final String AUTH_ENDPOINT = "https://issuer.example.com/authorize";
    private static final String RESOURCE = "resource";
    private static final List<String> REQUEST_PARAMETERS = List.of("scope", "response_type", "redirect_uri",
            "state", "code_challenge_method", "nonce", "client_id", "code_challenge", "response_mode", RESOURCE);

    @Getter
    private final TokenDispatcher moduleDispatcher = new TokenDispatcher();

    private TestTokenHolder holder;
    private TokenValidator validator;
    private TokenValidationBridge bridge;

    @BeforeEach
    void setUp() {
        holder = TestTokenGenerators.accessTokens().next();
        validator = TokenValidator.builder().issuerConfig(holder.getIssuerConfig()).build();
        bridge = new TokenValidationBridge(validator);
        moduleDispatcher.reset();
        moduleDispatcher.respondWith(TokenDispatcher.tokenResponse(holder.getRawToken(),
                Generators.letterStrings(20, 40).next(), null, 300));
    }

    @AfterEach
    void tearDown() {
        validator.close();
    }

    /**
     * Payloads every entry point must refuse: raw and control-character header injection, whitespace,
     * non-http schemes, fragments, and values that are not absolute URIs with a host. Each carries
     * {@link #MARKER}, so an echo is detectable.
     */
    static Stream<String> refusedPayloads() {
        return Stream.of(
                "https://" + MARKER + "/a\r\nX-Injected: y",
                "https://" + MARKER + "/a\r\nresource=https://evil.example",
                "https://" + MARKER + "/a\nAuthorization: Bearer stolen",
                "https://" + MARKER + "/a\rb",
                "https://" + MARKER + "/nul\u0000byte",
                "https://" + MARKER + "/a b",
                "https://" + MARKER + "/a\tb",
                " https://" + MARKER + "/lead",
                "https://" + MARKER + "/trail ",
                "https://" + MARKER + "/a\u000Bb",
                "https://" + MARKER + "/a\u0085b",
                "javascript://" + MARKER + "/%0aalert(1)",
                "javascript:alert('" + MARKER + "')",
                "data:text/html," + MARKER,
                "data://" + MARKER + "/x",
                "https://" + MARKER + "/api#fragment",
                "https://" + MARKER + "/api#&resource=https://evil.example",
                "https://" + MARKER + "/api?x=1#",
                "https://" + MARKER + "/%zz",
                "//" + MARKER + "/scheme-relative",
                "&resource=https://" + MARKER,
                "=https://" + MARKER,
                MARKER + "/no-scheme");
    }

    /**
     * Payloads that are valid absolute https URIs but carry form delimiters or already percent-encoded
     * control characters: accepted, and encoded so they stay one {@code resource} value.
     */
    static Stream<String> encodedPayloads() {
        return Stream.of(
                "https://" + MARKER + "/a&resource=https://evil.example",
                "https://" + MARKER + "/a?x=1&scope=admin&client_id=attacker",
                "https://" + MARKER + "/api?redirect_uri=https://evil.example/cb&state=forged",
                "https://" + MARKER + "/a%0d%0aX-Injected:%20y",
                "https://" + MARKER + "/a%0D%0Aresource=https://evil.example",
                "https://" + MARKER + "/nul%00byte",
                "https://" + MARKER + "/a%23fragment",
                "https://" + MARKER + "/=&=",
                "https://" + MARKER + "/&&==");
    }

    private static ClientConfiguration.ClientConfigurationBuilder configBuilder() {
        return ClientConfiguration.builder()
                .issuer("https://issuer.example.com")
                .clientId(Generators.letterStrings(4, 16).next())
                .clientSecret(Generators.letterStrings(8, 24).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI);
    }

    /** A configuration for the MockWebServer token endpoint, which needs cleartext loopback egress. */
    private static ClientConfiguration loopbackConfig() {
        return configBuilder().allowInsecureHttp(true).allowLoopbackEgress(true).build();
    }

    private static ProviderMetadata frontChannelMetadata() {
        var metadata = new ProviderMetadata();
        metadata.issuer = "https://issuer.example.com";
        metadata.authorizationEndpoint = AUTH_ENDPOINT;
        metadata.codeChallengeMethodsSupported = List.of("S256");
        return metadata;
    }

    private static ProviderMetadata tokenMetadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.tokenEndpoint = uriBuilder.addPathSegments("oidc", "token").buildAsString();
        return metadata;
    }

    private RefreshFlow refreshFlow(ClientConfiguration configuration) {
        return new RefreshFlow(configuration, new TokenEndpointClient(configuration), bridge,
                new ClientSecretBasicAuth(configuration.getClientId(), configuration.getClientSecret()));
    }

    private static Map<String, Long> nameCounts(List<Map.Entry<String, String>> pairs) {
        return pairs.stream().collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.counting()));
    }

    private static void assertRefusedWithoutEcho(IllegalArgumentException thrown, String payload) {
        String message = thrown.getMessage();
        assertAll("refused by index, without echo",
                () -> assertTrue(message.startsWith("resources entry 1 is refused: "),
                        "the refusal must name the entry index: " + message),
                () -> assertFalse(message.contains(MARKER), "the refusal must not echo the payload: " + message),
                () -> assertFalse(message.contains(payload), "the refusal must not contain the payload"),
                () -> assertFalse(message.contains("\r") || message.contains("\n") || message.contains("\u0000"),
                        "the refusal must carry no control character"));
    }

    // The display names carry the index only: the payloads hold control characters that must not reach
    // a test report.
    @ParameterizedTest(name = "refuses payload #{index}")
    @MethodSource("refusedPayloads")
    @DisplayName("Should refuse a payload as a configured resource without echoing it")
    void refusesPayloadInConfiguration(String payload) {
        var builder = configBuilder().resource("https://api.example").resource(payload);

        var thrown = assertThrows(IllegalArgumentException.class, builder::build,
                "the configuration never accepts an injection payload as a resource");
        assertRefusedWithoutEcho(thrown, payload);
    }

    @ParameterizedTest(name = "refuses payload #{index}")
    @MethodSource("refusedPayloads")
    @DisplayName("Should refuse a payload as a per-call authorization resource without echoing it")
    void refusesPayloadInOptions(String payload) {
        var builder = AuthorizationRequestOptions.builder().resources(List.of("https://api.example", payload));

        var thrown = assertThrows(IllegalArgumentException.class, builder::build,
                "the per-call options never accept an injection payload as a resource");
        assertRefusedWithoutEcho(thrown, payload);
    }

    @ParameterizedTest(name = "refuses payload #{index}")
    @MethodSource("refusedPayloads")
    @DisplayName("Should refuse a payload as a per-call refresh resource before any request, without echo")
    void refusesPayloadInRefreshOverload(String payload, URIBuilder uriBuilder, MockWebServer server) {
        var flow = refreshFlow(loopbackConfig());
        var metadata = tokenMetadata(uriBuilder);
        String presented = Generators.letterStrings(20, 40).next();
        List<String> resources = List.of("https://api.example", payload);
        List<String> scopes = List.of("openid");

        var thrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, scopes, resources),
                "the refresh overload never accepts an injection payload as a resource");
        assertRefusedWithoutEcho(thrown, payload);
        assertEquals(0, server.getRequestCount(), "nothing was sent");
    }

    @ParameterizedTest(name = "encodes payload #{index}")
    @MethodSource("encodedPayloads")
    @DisplayName("Should carry a delimiter payload on the authorization URL as exactly one resource value")
    void encodesPayloadOnAuthorizationUrl(String payload) {
        var configuration = configBuilder().resource(payload).build();

        String url = new AuthorizationCodeFlow(configuration, new TokenEndpointClient(configuration), bridge,
                new IdTokenValidationBridge(validator))
                .authorize(frontChannelMetadata()).authorizationUrl();
        var pairs = wireParameters(url);

        assertAll("payload stays inside one resource value",
                () -> assertEquals(REQUEST_PARAMETERS.stream().collect(Collectors.toMap(n -> n, n -> 1L)),
                        nameCounts(pairs), "every parameter appears exactly once and no parameter is added"),
                () -> assertEquals(payload, pairs.getLast().getValue(),
                        "the resource value decodes back to the payload verbatim"),
                () -> assertEquals(RESOURCE, pairs.getLast().getKey(), "the resource parameter comes last"),
                () -> assertFalse(url.contains("#"), "no fragment delimiter reaches the URL raw"),
                () -> assertFalse(url.substring(url.indexOf('?')).contains("://"),
                        "the payload's own delimiters are percent-encoded"));
    }

    @ParameterizedTest(name = "encodes payload #{index}")
    @MethodSource("encodedPayloads")
    @DisplayName("Should carry a delimiter payload in the refresh body as exactly one resource value")
    void encodesPayloadInRefreshBody(String payload, URIBuilder uriBuilder, MockWebServer server)
            throws Exception {
        refreshFlow(loopbackConfig()).refresh(tokenMetadata(uriBuilder), Generators.letterStrings(20, 40).next(),
                List.of("openid"), List.of(payload));

        RecordedRequest request = server.takeRequest();
        var pairs = formPairs(request);
        assertAll("payload stays inside one resource value",
                () -> assertEquals(Map.of("grant_type", 1L, "refresh_token", 1L, "scope", 1L, RESOURCE, 1L),
                        nameCounts(pairs), "every parameter appears exactly once and no parameter is added"),
                () -> assertEquals(payload, pairs.getLast().getValue(),
                        "the resource value decodes back to the payload verbatim"),
                () -> assertNull(request.getHeaders().get("X-Injected"), "no header is injected"));
    }

    @Test
    @DisplayName("Should refuse an over-long resource list at every entry point before any request")
    void refusesOverLongListEverywhere(URIBuilder uriBuilder, MockWebServer server) {
        List<String> overLong = IntStream.rangeClosed(0, ResourceIndicatorValidator.MAX_RESOURCES)
                .mapToObj(index -> "https://rs" + index + ".example").toList();
        var configBuilder = configBuilder().resources(overLong);
        var optionsBuilder = AuthorizationRequestOptions.builder().resources(overLong);
        var flow = refreshFlow(loopbackConfig());
        var metadata = tokenMetadata(uriBuilder);
        String presented = Generators.letterStrings(20, 40).next();
        List<String> scopes = List.of("openid");
        String expected = "resources must hold at most 16 entries, but held 17";

        assertAll("over-long list refused",
                () -> assertEquals(expected, assertThrows(IllegalArgumentException.class, configBuilder::build)
                        .getMessage(), "the configuration refuses it"),
                () -> assertEquals(expected, assertThrows(IllegalArgumentException.class, optionsBuilder::build)
                        .getMessage(), "the per-call options refuse it"),
                () -> assertEquals(expected, assertThrows(IllegalArgumentException.class,
                                () -> flow.refresh(metadata, presented, scopes, overLong)).getMessage(),
                        "the refresh overload refuses it"),
                () -> assertEquals(0, server.getRequestCount(), "nothing was sent"));
    }

    @Test
    @DisplayName("Should encode a full-size resource list completely, one parameter per entry")
    void encodesFullSizeListCompletely() {
        List<String> full = IntStream.range(0, ResourceIndicatorValidator.MAX_RESOURCES)
                .mapToObj(index -> "https://rs" + index + ".example/a&b=" + index).toList();
        var configuration = configBuilder().resources(full).build();
        var context = FlowContext.create(REDIRECT_URI);
        var builder = new AuthorizationRequestBuilder();

        var pairs = wireParameters(builder.build(configuration, frontChannelMetadata(), context));

        assertEquals(full, pairs.stream().filter(pair -> RESOURCE.equals(pair.getKey())).map(Map.Entry::getValue)
                .toList(), "every entry is carried as its own resource parameter, none truncated or split");
    }
}
