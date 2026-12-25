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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.client.flow.RefreshFailureClassification;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import mockwebserver3.MockWebServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what a refresh owes the grant a session holds: it names the resource list the session was authorized
 * for ({@code CLIENT-36}), it leaves a grant alone that is not the one the caller expects, and storing a new
 * grant hands back the one it replaced ({@code CLIENT-22}).
 *
 * @since 1.0
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: the grant a session holds")
class RefreshGrantContractTest extends RefreshTestSupport {

    private static final String CONFIGURED = "https://api-a.example/v1";
    private static final String RECORDED = "https://api-b.example/orders";

    private String session;
    private String presented;

    @BeforeEach
    void setUp() {
        initRefreshFixture();
        session = Generators.letterStrings(10, 20).next();
        presented = Generators.letterStrings(20, 40).next();
    }

    private static ClientConfiguration configWith(List<String> resources, String... scopes) {
        ClientConfiguration.ClientConfigurationBuilder builder = ClientConfiguration.builder()
                .issuer("https://" + Generators.letterStrings(3, 10).next() + ".example.com")
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .resources(resources)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true);
        for (String scope : scopes) {
            builder.scope(scope);
        }
        return builder.build();
    }

    private static String token() {
        return Generators.letterStrings(41, 60).next();
    }

    private StoredToken bundle(@Nullable List<String> resources) {
        return new StoredToken(token(), presented, null, null, null, null, resources);
    }

    private void respondRotating(String successor) {
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), successor, null, 300));
    }

    /** The values of one parameter of the one request the server received, in wire order. */
    private static List<String> sent(MockWebServer server, String parameter) throws InterruptedException {
        return Stream.of(server.takeRequest().getBody().utf8().split("&"))
                .map(pair -> pair.split("=", 2))
                .filter(pair -> parameter.equals(pair[0]))
                .map(pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8))
                .toList();
    }

    static Stream<Arguments> recordedLists() {
        return Stream.of(
                Arguments.of("another list than the configured one", List.of(RECORDED), List.of(RECORDED)),
                Arguments.of("no resource", List.of(), List.of()),
                Arguments.of("nothing recorded", null, List.of(CONFIGURED)));
    }

    @ParameterizedTest(name = "authorized for {0}")
    @MethodSource("recordedLists")
    @DisplayName("Should name the resources the session was authorized for, and keep them with the session")
    void shouldRefreshWithTheRecordedResources(String description, @Nullable List<String> recorded,
            List<String> expected, URIBuilder uriBuilder, MockWebServer server) throws Exception {
        ClientConfiguration config = configWith(List.of(CONFIGURED), "openid");
        TokenLifecycleManager manager = manager();
        manager.store(session, bundle(recorded));
        respondRotating(token());

        StoredToken refreshed = manager.refresh(session, metadata(uriBuilder), refreshFlow(config),
                new RecordingRevocationClient(config), idBridge, clientAuth(config)).orElseThrow();

        assertAll(description,
                () -> assertEquals(expected, sent(server, "resource"), "the resources of the token request"),
                () -> assertEquals(recorded, refreshed.resources(), "the refreshed session keeps the list"));
    }

    @Test
    @DisplayName("Should call the overridable refresh when the session was authorized for the configured list")
    void shouldKeepTheOverridableEntryPoint(URIBuilder uriBuilder) {
        ClientConfiguration config = configWith(List.of(CONFIGURED), "openid");
        AtomicInteger calls = new AtomicInteger();
        RefreshFlow flow = new RefreshFlow(config, new TokenEndpointClient(config), accessBridge,
                clientAuth(config)) {
            @Override
            public RotationResult refresh(ProviderMetadata metadata, String refreshToken) {
                calls.incrementAndGet();
                return super.refresh(metadata, refreshToken);
            }
        };
        TokenLifecycleManager manager = manager();
        manager.store(session, bundle(List.of(CONFIGURED)));
        respondRotating(token());

        manager.refresh(session, metadata(uriBuilder), flow, new RecordingRevocationClient(config), idBridge,
                clientAuth(config));

        assertEquals(1, calls.get(), "an override of the two-argument refresh still governs the session");
    }

    @Test
    @DisplayName("Should name resources without a scope for a client that configures none")
    void shouldRefreshForResourcesWithoutScopes(URIBuilder uriBuilder, MockWebServer server) throws Exception {
        ClientConfiguration config = configWith(List.of());
        respondRotating(token());

        refreshFlow(config).refreshForResources(metadata(uriBuilder), presented, List.of(RECORDED));

        String body = server.takeRequest().getBody().utf8();
        assertAll(
                () -> assertTrue(body.contains("resource="), "the resource is named: " + body),
                () -> assertFalse(body.contains("scope="), "no scope is invented: " + body));
    }

    @Test
    @DisplayName("Should send nothing when the session holds another grant than the expected one")
    void shouldLeaveANewerGrantAlone(URIBuilder uriBuilder) {
        ClientConfiguration config = configWith(List.of());
        var revocationClient = new RecordingRevocationClient(config);
        TokenLifecycleManager manager = manager();
        StoredToken newer = bundle(null);
        manager.store(session, newer);
        respondRotating(token());

        Optional<StoredToken> refreshed = manager.refreshBearer(session, metadata(uriBuilder), refreshFlow(config),
                revocationClient, idBridge, clientAuth(config), token());

        assertAll(
                () -> assertTrue(refreshed.isEmpty(), "nothing was refreshed"),
                () -> assertEquals(0, getModuleDispatcher().getCallCounter(), "the newer grant is not presented"),
                () -> assertEquals(Optional.of(newer), manager.get(session), "the newer grant is held unchanged"),
                () -> assertFalse(revocationClient.revokedAny(), "nothing is revoked"));
    }

    @Test
    @DisplayName("Should refresh the grant the caller expects")
    void shouldRefreshTheExpectedGrant(URIBuilder uriBuilder) {
        ClientConfiguration config = configWith(List.of());
        TokenLifecycleManager manager = manager();
        manager.store(session, bundle(null));
        String successor = token();
        respondRotating(successor);

        Optional<StoredToken> refreshed = manager.refreshBearer(session, metadata(uriBuilder), refreshFlow(config),
                new RecordingRevocationClient(config), idBridge, clientAuth(config), presented);

        assertEquals(Optional.of(successor), refreshed.map(StoredToken::refreshToken));
    }

    @Test
    @DisplayName("Should hand back the grant a new one replaces, and nothing for the first or the same grant")
    void shouldHandBackTheReplacedGrant() {
        TokenLifecycleManager manager = manager();
        StoredToken first = bundle(null);
        StoredToken sameGrant = bundle(null);
        StoredToken withoutRefreshToken = new StoredToken(token(), null, null, null, null, null);
        StoredToken last = new StoredToken(token(), token(), null, null, null, null);

        assertAll(
                () -> assertEquals(Optional.empty(), manager.store(session, first), "nothing was held"),
                () -> assertEquals(Optional.empty(), manager.store(session, sameGrant),
                        "a bundle with the same refresh token is the same grant: revoking it would end the new one"),
                () -> assertEquals(Optional.of(sameGrant), manager.store(session, withoutRefreshToken)),
                () -> assertEquals(Optional.empty(), manager.store(session, withoutRefreshToken),
                        "without a refresh token, the access token tells the grant"),
                () -> assertEquals(Optional.of(withoutRefreshToken), manager.store(session, last)));
    }

    @Test
    @DisplayName("Should classify a joined failure as the failure it carries")
    void shouldClassifyAJoinedFailureByItsCause() {
        var rejected = new JoinedRefreshException(new RefreshTokenFamilyRevokedExceptionSource().raise());

        assertNotEquals(RefreshFailureClassification.Kind.PRE_REDEMPTION, RefreshFlow.classify(rejected).kind(),
                "a caller that joined owes the session what the leading caller owes it");
    }

    /** Produces the family refusal the way production does: a replayed token. */
    private static final class RefreshTokenFamilyRevokedExceptionSource {

        RefreshTokenFamilyRevokedException raise() {
            String first = token();
            RefreshTokenFamily family = new RefreshTokenFamily(first);
            family.rotate(first, token());
            String replacement = token();
            return assertThrows(RefreshTokenFamilyRevokedException.class, () -> family.rotate(first, replacement));
        }
    }
}
