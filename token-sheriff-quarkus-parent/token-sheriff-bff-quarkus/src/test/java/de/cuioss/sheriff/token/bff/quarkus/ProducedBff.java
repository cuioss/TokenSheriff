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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.IssValidator;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import de.cuioss.sheriff.token.client.quarkus.TokenSheriffClientProducer;
import de.cuioss.sheriff.token.client.quarkus.config.ClientConfigMapper;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionEndedEvent;
import de.cuioss.sheriff.token.session.SessionEndedListener;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionRefreshCoordinator;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import org.eclipse.microprofile.config.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * The beans of {@link TokenSheriffBffProducer}, wired by hand as the container wires them: every bean comes
 * from the producer method the container would call, over the client engine's own beans.
 */
final class ProducedBff {

    final List<SessionEndedEvent> endedSessions = new ArrayList<>();

    /** Builds a refresh coordinator over this fixture's session binding, for a metadata instance. */
    final Function<ProviderMetadata, SessionRefreshCoordinator> coordinators;
    final Config config;
    final TokenSheriffBffProducer producer;
    final BffSettings settings;
    final ClientConfiguration client;
    final ServerSessionBinding sessionBinding;
    final ServerSessionCookieBinding sessions;
    final PendingAuthorizationStore pendingLogins;
    final ClientEngine.Flow flow;
    final BffEngine engine;
    final BffEndpoints endpoints;
    final SessionSideTable sideTable;
    final SessionGate gate;

    /**
     * @param issuer     the issuer identifier of the provider
     * @param properties the properties added to those of a switched-on extension over a shared-secret client
     */
    ProducedBff(String issuer, Map<String, String> properties) {
        this(issuer, properties, new Bridges(IdTokenValidationBridge::new, TokenValidationBridge::new));
    }

    /**
     * @param issuer         the issuer identifier of the provider
     * @param properties     the properties added to those of a switched-on extension over a shared-secret
     *                       client
     * @param bridges    build the validation bridges over the validator; a test replaces the signature
     *                   check of refreshed tokens through them
     */
    ProducedBff(String issuer, Map<String, String> properties,
            Bridges bridges) {
        Map<String, String> all = new HashMap<>(BffFixture.baseProperties());
        all.put(ClientRuntimeConfig.ISSUER, issuer);
        all.put(ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true");
        all.put(ClientRuntimeConfig.ALLOW_LOOPBACK_EGRESS, "true");
        all.putAll(properties);
        all.values().removeIf(String::isEmpty);
        config = BffFixture.rawConfigOf(all);
        producer = new TokenSheriffBffProducer(config);
        settings = producer.bffSettings();
        client = ClientConfigMapper.map(config);
        TokenValidator tokenValidator = TokenValidator.builder()
                .issuerConfig(IssuerConfig.builder().issuerIdentifier(issuer).jwksContent("{\"keys\":[]}")
                        .audienceValidationDisabled(true).build())
                .build();
        IdTokenValidationBridge idTokenBridge = bridges.idToken().apply(tokenValidator);
        SessionEndedListener listener = endedSessions::add;
        sideTable = producer.sessionSideTable(settings);
        sessionBinding = producer.serverSessionBinding(settings,
                new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()),
                new FixedInstance<>(listener, sideTable));
        sessions = producer.serverSessionCookieBinding(settings, sessionBinding);
        pendingLogins = producer.pendingAuthorizationStore(settings);
        CsrfTokens csrfTokens = producer.csrfTokens();
        SessionInfoView sessionInfo = producer.sessionInfoView(settings, sessions, tokenValidator, idTokenBridge,
                csrfTokens, new FixedInstance<>());
        TokenEndpointClient tokenEndpointClient = new TokenEndpointClient(client);
        TokenValidationBridge tokenBridge = bridges.accessToken().apply(tokenValidator);
        TokenSheriffBffProducer.Exchange exchange = producer.exchange(tokenEndpointClient, tokenBridge, idTokenBridge,
                new IssValidator());
        ClientAuthentication sharedSecret = clientExtensionAuthentication(config, client);
        flow = producer.engineFlow(settings, client, exchange, new FixedInstance<>(sharedSecret));
        RevocationClient revocation = new RevocationClient(client);
        ClientEngine.Logout logout = producer.engineLogout(settings, client, sessionBinding, sessions, revocation);
        TokenSheriffBffProducer.Discovery discovery = producer.discovery(new DiscoveryResolver(client));
        engine = producer.bffEngine(settings, client, discovery, flow, logout, revocation, tokenValidator);
        endpoints = producer.bffEndpoints(settings, client, engine,
                producer.stores(pendingLogins, sessions, sessionInfo), tokenValidator,
                producer.hooks(settings, sessions, csrfTokens, producer.returnAddressPolicy(), new FixedInstance<>(),
                        sideTable));
        RefreshFlow refreshFlow = new RefreshFlow(client, tokenEndpointClient, tokenBridge,
                flow.clientAuthentication());
        coordinators = metadata -> new SessionRefreshCoordinator(sessionBinding, metadata, refreshFlow, revocation,
                idTokenBridge, flow.clientAuthentication());
        gate = producer.sessionGate(sessions, producer.sessionRefresher(discovery, sessionBinding,
                        client, exchange, flow, revocation),
                sideTable, new FixedInstance<>());
    }

    /**
     * The authentication bean of the client extension, as a container hands it out: a proxy, whose producer
     * runs at the first use and refuses every method but a shared secret.
     */
    private static ClientAuthentication clientExtensionAuthentication(Config config, ClientConfiguration client) {
        return new ClientAuthentication() {

            private ClientAuthentication produced() {
                return new TokenSheriffClientProducer(config).clientAuthentication(client);
            }

            @Override
            public ClientAuthMethod method() {
                return produced().method();
            }

            @Override
            public void decorate(Map<String, String> formParameters, Map<String, String> requestHeaders) {
                produced().decorate(formParameters, requestHeaders);
            }
        };
    }

    /**
     * What builds the validation bridges of the client engine.
     *
     * @param idToken     builds the ID-token bridge
     * @param accessToken builds the access-token bridge
     */
    record Bridges(Function<TokenValidator, IdTokenValidationBridge> idToken,
    Function<TokenValidator, TokenValidationBridge> accessToken) {
    }

    /** The properties that switch every optional endpoint on. */
    static Map<String, String> everythingOn() {
        return Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true", BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true");
    }
}
