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

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The RFC 7009 revocations a wired refresh owes in two of the situations that lead to one: a detected reuse,
 * and a successor orphaned by a re-login that landed during the exchange ({@code CLIENT-22} /
 * {@code CLIENT-24}).
 * <p>
 * Each situation is run with a revocation endpoint, where every argument of every call is compared: a wrong
 * hint, endpoint or client authentication is invisible to a test that looks at the token only. It is also run
 * with provider metadata that names no revocation endpoint, which is optional; the outcome for the caller and
 * the session must stay the same. So it must when the revocation fails, which is tested here for the orphaned
 * successor and in {@link RefreshAdversarialTest#shouldFailClosedWhenRevocationThrows} for the reuse.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Wired refresh: the revocations of a reuse and of an orphaned successor")
class RefreshRevocationTest extends RefreshTestSupport {

    private static final String REFRESH_TOKEN_HINT = "refresh_token";

    private ClientConfiguration config;
    private ClientAuthentication clientAuth;
    private ProviderMetadata metadata;
    private TokenLifecycleManager manager;
    private String session;
    private String presented;
    private String successor;
    private String reLoginGrant;

    @BeforeEach
    void setUp(URIBuilder uriBuilder) {
        initRefreshFixture();
        config = config();
        clientAuth = clientAuth(config);
        metadata = metadata(uriBuilder);
        manager = manager();
        session = Generators.letterStrings(10, 20).next();
        presented = Generators.letterStrings(20, 25).next();
        successor = Generators.letterStrings(26, 30).next();
        reLoginGrant = Generators.letterStrings(31, 40).next();
        getModuleDispatcher().respondWith(
                TokenDispatcher.tokenResponse(accessHolder.getRawToken(), successor, null, 300));
    }

    @Test
    @DisplayName("Reuse: revokes the replayed token, then its successor, at the named endpoint with hint and authentication")
    void shouldRevokeInFullOnReuse() {
        var revocationClient = new RecordingRevocationClient(config);
        String endpoint = metadata.revocationEndpoint;

        assertReuseRefusedAndCleared(revocationClient);

        assertEquals(List.of(new Revocation(endpoint, presented, REFRESH_TOKEN_HINT, clientAuth),
                        new Revocation(endpoint, successor, REFRESH_TOKEN_HINT, clientAuth)),
                revocationClient.calls(), "both revocations carry all four arguments");
    }

    @Test
    @DisplayName("Reuse without a revocation endpoint: revokes nothing, still refuses and clears the session")
    void shouldRefuseReuseWithoutRevocationEndpoint() {
        var revocationClient = new RecordingRevocationClient(config);
        metadata.revocationEndpoint = null;

        assertReuseRefusedAndCleared(revocationClient);

        assertEquals(List.of(), revocationClient.calls(), "there is no endpoint to send a revocation to");
    }

    @Test
    @DisplayName("Orphaned successor: revokes it at the named endpoint with hint and authentication")
    void shouldRevokeOrphanedSuccessorInFull() {
        var revocationClient = new RecordingRevocationClient(config);
        String endpoint = metadata.revocationEndpoint;

        assertYieldsToReLogin(revocationClient);

        assertEquals(List.of(new Revocation(endpoint, successor, REFRESH_TOKEN_HINT, clientAuth)),
                revocationClient.calls(), "the one revocation carries all four arguments");
    }

    @Test
    @DisplayName("Orphaned successor whose revocation fails: the newer grant is returned and stays stored")
    void shouldKeepNewerGrantWhenOrphanRevocationFails() {
        var revocationClient = new ThrowingRevocationClient(config);

        assertYieldsToReLogin(revocationClient);

        assertTrue(revocationClient.revoked(successor), "the revocation was attempted before it failed");
    }

    @Test
    @DisplayName("Orphaned successor without a revocation endpoint: revokes nothing, the newer grant is returned")
    void shouldYieldToReLoginWithoutRevocationEndpoint() {
        var revocationClient = new RecordingRevocationClient(config);
        metadata.revocationEndpoint = null;

        assertYieldsToReLogin(revocationClient);

        assertEquals(List.of(), revocationClient.calls(), "there is no endpoint to send a revocation to");
    }

    /** Replays the superseded presented token and asserts the refusal and the fail-closed clear. */
    private void assertReuseRefusedAndCleared(RecordingRevocationClient revocationClient) {
        manager.store(session, bearerBundle(presented, null));
        String rotated = Generators.letterStrings(41, 50).next();
        manager.applyRefresh(session, presented, accessHolder.getRawToken(), rotated, null, null, null);
        manager.store(session, bearerBundle(presented, null));
        RefreshFlow flow = refreshFlow(config);

        assertThrows(RefreshTokenFamilyRevokedException.class,
                () -> manager.refresh(session, metadata, flow, revocationClient, idBridge, clientAuth),
                "the replay reaches the caller as the reuse refusal, whatever became of the revocation");
        assertTrue(manager.get(session).isEmpty(), "the session is cleared fail-closed");
    }

    /** Lets a re-login land during the exchange and asserts that the refresh yields to it. */
    private void assertYieldsToReLogin(RecordingRevocationClient revocationClient) {
        manager.store(session, bearerBundle(presented, null));
        RefreshFlow flow = new RefreshFlow(config, new TokenEndpointClient(config), accessBridge, clientAuth) {
            @Override
            public RotationResult refresh(ProviderMetadata providerMetadata, String refreshToken) {
                manager.store(session, bearerBundle(reLoginGrant, null));
                return super.refresh(providerMetadata, refreshToken);
            }
        };

        Optional<StoredToken> refreshed = manager.refresh(session, metadata, flow, revocationClient, idBridge,
                clientAuth);

        assertAll("the refresh yields to the newer grant",
                () -> assertEquals(Optional.of(reLoginGrant), refreshed.map(StoredToken::refreshToken),
                        "the newer grant is returned"),
                () -> assertEquals(Optional.of(reLoginGrant), manager.get(session).map(StoredToken::refreshToken),
                        "the newer grant stays stored"));
    }
}
