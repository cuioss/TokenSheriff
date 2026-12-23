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
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.flow.IssValidator;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import de.cuioss.sheriff.token.client.quarkus.config.ClientConfigMapper;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionEndedEvent;
import de.cuioss.sheriff.token.session.SessionEndedListener;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import org.eclipse.microprofile.config.Config;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The beans of {@link TokenSheriffBffProducer}, wired by hand as the container wires them: every bean comes
 * from the producer method the container would call, over the client engine's own beans.
 */
final class ProducedBff {

    final List<SessionEndedEvent> endedSessions = new ArrayList<>();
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

    /**
     * @param issuer     the issuer identifier of the provider
     * @param properties the properties added to those of a switched-on extension over a shared-secret client
     */
    ProducedBff(String issuer, Map<String, String> properties) {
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
        IdTokenValidationBridge idTokenBridge = new IdTokenValidationBridge(tokenValidator);
        SessionEndedListener listener = endedSessions::add;
        sessionBinding = producer.serverSessionBinding(settings,
                new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()),
                new FixedInstance<>(listener));
        sessions = producer.serverSessionCookieBinding(settings, sessionBinding);
        pendingLogins = producer.pendingAuthorizationStore(settings);
        SessionInfoView sessionInfo = producer.sessionInfoView(settings, sessions, tokenValidator, idTokenBridge);
        TokenSheriffBffProducer.Exchange exchange = producer.exchange(new TokenEndpointClient(client),
                new TokenValidationBridge(tokenValidator), idTokenBridge, new IssValidator());
        // The client extension's own authentication bean: a shared secret, as its producer builds it.
        ClientAuthentication sharedSecret = new ClientSecretBasicAuth(client.getClientId(),
                client.getClientSecret() == null ? "unused" : client.getClientSecret());
        flow = producer.engineFlow(settings, client, exchange, new FixedInstance<>(sharedSecret));
        ClientEngine.Logout logout = producer.engineLogout(settings, client, sessionBinding, sessions,
                new RevocationClient(client));
        engine = producer.bffEngine(settings, client, new DiscoveryResolver(client), flow, logout, tokenValidator);
        endpoints = producer.bffEndpoints(settings, client, engine,
                producer.stores(pendingLogins, sessions, sessionInfo), tokenValidator);
    }

    /** The properties that switch every optional endpoint on. */
    static Map<String, String> everythingOn() {
        return Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true", BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true");
    }
}
