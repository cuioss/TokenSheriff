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
import de.cuioss.sheriff.token.client.token.RotationResult;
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
import java.util.Optional;
import java.util.stream.IntStream;

import static de.cuioss.sheriff.token.client.flow.ResourceIndicatorWireFormatTest.formPairs;
import static de.cuioss.sheriff.token.client.flow.ResourceIndicatorWireFormatTest.resourceValues;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the per-call resource overload
 * {@link RefreshFlow#refresh(ProviderMetadata, String, List, List)}: it sends exactly the per-call
 * resources, one refresh token can be redeemed for different audiences one call at a time, the
 * two-argument and the scope-only overloads keep sending the configured list, and an empty or invalid
 * per-call list is refused before any request without echoing the refused value.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("RefreshFlow per-call resource override (RFC 8707)")
class RefreshFlowResourceOverrideTest {

    private static final List<String> SCOPES = List.of("openid", "profile");
    private static final String CONFIGURED = "https://configured.example/api";
    private static final String ORDERS = "https://orders.example/v1";
    private static final String BILLING = "https://billing.example/v2";
    private static final String EMPTY_OVERRIDE =
            "per-call resources must not be empty; use refresh(metadata, refreshToken, scopes) to name the configured resources";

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

    private static ClientConfiguration config(boolean allowInsecureHttp) {
        return ClientConfiguration.builder()
                .issuer("https://" + Generators.letterStrings(3, 10).next() + ".example.com")
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(allowInsecureHttp)
                .allowLoopbackEgress(true)
                .scopes(SCOPES)
                .resource(CONFIGURED)
                .build();
    }

    private static ClientConfiguration config() {
        return config(true);
    }

    private static ProviderMetadata metadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.tokenEndpoint = uriBuilder.addPathSegments("oidc", "token").buildAsString();
        return metadata;
    }

    private RefreshFlow flow(ClientConfiguration config) {
        return new RefreshFlow(config, new TokenEndpointClient(config), bridge,
                new ClientSecretBasicAuth(config.getClientId(), config.getClientSecret()));
    }

    private static String presentedToken() {
        return Generators.letterStrings(20, 40).next();
    }

    private static List<String> resourcesOf(RecordedRequest request) {
        return resourceValues(formPairs(request));
    }

    private static Optional<String> refreshTokenOf(RecordedRequest request) {
        return formPairs(request).stream().filter(pair -> "refresh_token".equals(pair.getKey()))
                .map(Map.Entry::getValue).findFirst();
    }

    @Test
    @DisplayName("Should send exactly the per-call resources and not the configured ones")
    void shouldSendPerCallResources(URIBuilder uriBuilder, MockWebServer server) {
        RotationResult result = flow(config()).refresh(metadata(uriBuilder), presentedToken(), SCOPES,
                List.of(ORDERS, BILLING));

        assertAll("per-call resources on the wire",
                () -> assertNotNull(result.accessToken(), "the refreshed token must be validated and returned"),
                () -> assertEquals(List.of(ORDERS, BILLING), resourcesOf(server.takeRequest()),
                        "the request must name exactly the per-call resources, in order"));
    }

    @Test
    @DisplayName("Should redeem one refresh token twice, each request naming its own per-call resource")
    void shouldRedeemOneTokenForTwoAudiences(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);
        String presented = presentedToken();

        flow.refresh(metadata, presented, SCOPES, List.of(ORDERS));
        flow.refresh(metadata, presented, SCOPES, List.of(BILLING));

        RecordedRequest first = server.takeRequest();
        RecordedRequest second = server.takeRequest();
        assertAll("one refresh token, two audiences",
                () -> assertEquals(List.of(ORDERS), resourcesOf(first), "the first call names the first audience"),
                () -> assertEquals(List.of(BILLING), resourcesOf(second),
                        "the second call names the second audience and nothing of the first"),
                () -> assertEquals(Optional.of(presented), refreshTokenOf(first),
                        "the first call presents the refresh token"),
                () -> assertEquals(Optional.of(presented), refreshTokenOf(second),
                        "the second call presents the same refresh token"));
    }

    @Test
    @DisplayName("Should send the configured list from the two-argument refresh")
    void shouldSendConfiguredFromTwoArgumentRefresh(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);

        flow.refresh(metadata, presentedToken(), SCOPES, List.of(ORDERS));
        flow.refresh(metadata, presentedToken());

        server.takeRequest();
        assertEquals(List.of(CONFIGURED), resourcesOf(server.takeRequest()),
                "a following two-argument refresh must name the configured list, untouched by the override");
    }

    @Test
    @DisplayName("Should send the configured list from the scope-only overload")
    void shouldSendConfiguredFromScopeOverload(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        flow(config()).refresh(metadata(uriBuilder), presentedToken(), List.of("openid"));

        assertEquals(List.of(CONFIGURED), resourcesOf(server.takeRequest()),
                "the scope-only overload must name the configured list");
    }

    @Test
    @DisplayName("Should refuse an empty per-call list before any request")
    void shouldRefuseEmptyOverride(URIBuilder uriBuilder) {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);
        String presented = presentedToken();
        List<String> empty = List.of();

        var thrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, SCOPES, empty));

        assertEquals(EMPTY_OVERRIDE, thrown.getMessage(), "the refusal names the entry point for the configured list");
        moduleDispatcher.assertCallsAnswered(0);
    }

    @Test
    @DisplayName("Should refuse a null per-call list before any request")
    void shouldRefuseNullOverride(URIBuilder uriBuilder) {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);
        String presented = presentedToken();

        assertThrows(NullPointerException.class, () -> flow.refresh(metadata, presented, SCOPES, null));
        moduleDispatcher.assertCallsAnswered(0);
    }

    // The display name carries the index only: the variants hold control characters that must not
    // reach a test report.
    @ParameterizedTest(name = "refuses variant #{index}")
    @MethodSource("de.cuioss.sheriff.token.client.config.ResourceIndicatorValidatorTest#structurallyInvalidValues")
    @DisplayName("Should refuse an invalid per-call resource before any request without echoing it")
    void shouldRefuseInvalidOverride(String value, String expectedReason, URIBuilder uriBuilder) {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);
        String presented = presentedToken();
        List<String> resources = List.of(ORDERS, value);

        var thrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, SCOPES, resources));

        assertAll("refused by index, without echo",
                () -> assertEquals("resources entry 1 is refused: " + expectedReason, thrown.getMessage(),
                        "the refusal names the entry index and the fixed reason"),
                () -> assertFalse(!value.isBlank() && thrown.getMessage().contains(value),
                        "the refusal must not echo the refused value"));
        moduleDispatcher.assertCallsAnswered(0);
    }

    @Test
    @DisplayName("Should refuse a duplicate and an over-long per-call list before any request")
    void shouldRefuseDuplicateAndOverLong(URIBuilder uriBuilder) {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);
        String presented = presentedToken();
        List<String> duplicate = List.of(ORDERS, BILLING, ORDERS);
        List<String> overLong = IntStream.rangeClosed(0, ResourceIndicatorValidator.MAX_RESOURCES)
                .mapToObj(index -> "https://rs" + index + ".example").toList();

        var duplicateThrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, SCOPES, duplicate));
        var overLongThrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, SCOPES, overLong));

        assertAll("list rules",
                () -> assertEquals("resources entry 2 is refused: a resource indicator must not repeat an earlier entry",
                        duplicateThrown.getMessage(), "a repeat is refused by index"),
                () -> assertEquals("resources must hold at most 16 entries, but held 17", overLongThrown.getMessage(),
                        "a list past the bound is refused"));
        moduleDispatcher.assertCallsAnswered(0);
    }

    @Test
    @DisplayName("Should refuse an http per-call resource unless the configuration allows insecure http")
    void shouldRefuseHttpWithoutOptIn(MockWebServer server) {
        var flow = flow(config(false));
        var metadata = new ProviderMetadata();
        metadata.tokenEndpoint = "https://issuer.example.com/token";
        String presented = presentedToken();
        List<String> resources = List.of("http://orders.example/v1");

        var thrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, SCOPES, resources));

        assertAll("http refused",
                () -> assertEquals("resources entry 0 is refused: "
                        + "a resource indicator must be a TLS (https) URI unless insecure http is allowed",
                        thrown.getMessage(), "an http value needs the insecure-http opt-in"),
                () -> assertEquals(0, server.getRequestCount(), "nothing was sent"));
    }

    @Test
    @DisplayName("Should accept an http per-call resource when the configuration allows insecure http")
    void shouldAcceptHttpWithOptIn(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        String httpResource = "http://orders.example/v1";

        flow(config(true)).refresh(metadata(uriBuilder), presentedToken(), SCOPES, List.of(httpResource));

        assertEquals(List.of(httpResource), resourcesOf(server.takeRequest()),
                "with the opt-in an http resource is sent");
    }

    @Test
    @DisplayName("Should refuse invalid scopes before validating the resources")
    void shouldRefuseInvalidScopesFirst(URIBuilder uriBuilder) {
        var flow = flow(config());
        var metadata = metadata(uriBuilder);
        String presented = presentedToken();
        List<String> noScopes = List.of();
        List<String> resources = List.of(ORDERS);

        var thrown = assertThrows(IllegalArgumentException.class,
                () -> flow.refresh(metadata, presented, noScopes, resources));

        assertEquals("per-call scopes must not be empty; use refresh(metadata, refreshToken) to request the configured scopes",
                thrown.getMessage(), "the scopes are handled exactly as by the scope-only overload");
        moduleDispatcher.assertCallsAnswered(0);
    }
}
