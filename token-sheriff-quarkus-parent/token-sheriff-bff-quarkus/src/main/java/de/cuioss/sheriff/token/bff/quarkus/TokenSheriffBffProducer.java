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

import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.WARN;
import de.cuioss.sheriff.token.bff.quarkus.config.BearerEndpointsWithoutScope;
import de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.PemKeyPairLoader;
import de.cuioss.sheriff.token.client.auth.PrivateKeyJwtAuth;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.CachingDiscoveryResolver;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow;
import de.cuioss.sheriff.token.client.flow.IssValidator;
import de.cuioss.sheriff.token.client.flow.RefreshFlow;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.BackChannelLogoutHandler;
import de.cuioss.sheriff.token.client.logout.EndSessionFlow;
import de.cuioss.sheriff.token.client.logout.LogoutStep;
import de.cuioss.sheriff.token.client.logout.PostLogoutRedirectValidator;
import de.cuioss.sheriff.token.client.pending.InMemoryPendingAuthorizationStore;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore;
import de.cuioss.sheriff.token.client.quarkus.config.ClientConfigMapper;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionEndedListener;
import de.cuioss.sheriff.token.session.SessionInfoClaimSource;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionLogout;
import de.cuioss.sheriff.token.session.SessionRefreshCoordinator;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator;
import de.cuioss.tools.logging.CuiLogger;
import io.quarkus.runtime.StartupEvent;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Any;
import jakarta.enterprise.inject.Instance;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Reserve;
import jakarta.inject.Singleton;
import org.eclipse.microprofile.config.Config;

import java.security.InvalidAlgorithmParameterException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.ECGenParameterSpec;
import java.time.Clock;
import java.time.Duration;
import java.time.InstantSource;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Assembles the BFF layer from the configuration and the beans of the client extension, and checks the
 * {@code sheriff.bff.*} configuration when the application starts ({@code BFF-8}).
 * <p>
 * <strong>The check.</strong> {@link #validateConfigurationOnStartup} runs {@link BffConfigMapper#validate}
 * on every start, whether the extension is switched on or not: an unknown key, a key whose feature is off
 * and a limit out of range fail the start instead of being ignored. It reads the configuration only. A
 * switched-on extension also refuses the client id in the audience list of access tokens of the login's
 * issuer, and warns where the integrator accepts it ({@code BFF-12});
 * {@link de.cuioss.sheriff.token.bff.quarkus.config.LoginIssuerAudienceDefault} gives that issuer the client
 * id as the audience of its ID tokens.
 * <p>
 * <strong>The beans.</strong> They are created only when {@code sheriff.bff.enabled} is {@code true}, when
 * {@link BffRouteRegistrar} asks for them while the HTTP server is set up; their constructors run the
 * remaining checks — the key file of {@code private_key_jwt} is read, for one — so those fail the start as
 * well. All are {@link Singleton}: most of the types are final and have no client proxy, and a proxy
 * would move the creation of the others from the start to the first request.
 * <ul>
 *   <li>{@link ServerSessionBinding} and {@link ServerSessionCookieBinding}: the session store of this
 *       process and its cookie-level seam ({@code SESSION-9}). The extension ships server mode only
 *       (ADR-0033 Q6). Every {@link SessionEndedListener} bean of the application is told of each session
 *       that ends ({@code SESSION-7}).</li>
 *   <li>{@link PendingAuthorizationStore}: the in-memory store of {@code CLIENT-37}, as a
 *       {@link Reserve} bean: an application's own bean of the type takes its place.</li>
 *   <li>{@link SessionInfoView}: the session module's view, given the configured allowlist and default view
 *       ({@code BFF-9}).</li>
 *   <li>{@link BffEndpoints}: the endpoints.</li>
 * </ul>
 * <p>
 * <strong>The opt-ins of ADR-0033 Q9.</strong> With {@code sheriff.bff.dpop.enabled} the flow is given a
 * DPoP sender constraint over an EC P-256 key generated for this process; the key lives as long as the
 * sessions do, which are held in this process as well. With {@code sheriff.client.auth-method=private_key_jwt}
 * the client authenticates with an assertion signed by the key of
 * {@code sheriff.bff.private-key-jwt.key-file}; the client extension's own {@link ClientAuthentication} bean
 * does not offer that method and is not asked for it then.
 * <p>
 * <strong>Discovery.</strong> The provider's metadata is read through a {@link CachingDiscoveryResolver}: a
 * login start is an unauthenticated request and must not cost the identity provider a discovery call each
 * time. The cache takes the client extension's {@code sheriff.client.discovery-cache.*} settings when that
 * cache is enabled, and a time to live of {@link #DEFAULT_DISCOVERY_TTL} otherwise.
 *
 * @since 1.0
 */
@ApplicationScoped
public class TokenSheriffBffProducer {

    /** How long the provider's metadata is reused when the client's discovery cache is not configured. */
    static final Duration DEFAULT_DISCOVERY_TTL = Duration.ofMinutes(5);

    /** The shortest time between a failed discovery and the next attempt, with the default cache. */
    static final Duration DEFAULT_DISCOVERY_RETRY = Duration.ofSeconds(5);

    private static final String HTTP_ROOT_PATH = "quarkus.http.root-path";

    /** The one ES algorithm of a key on P-256. */
    private static final String P256_ALGORITHM = "ES256";
    private static final String DPOP_ALGORITHM = P256_ALGORITHM;
    private static final String DPOP_CURVE = "secp256r1";

    private static final CuiLogger LOGGER = new CuiLogger(TokenSheriffBffProducer.class);

    private final Config config;

    /**
     * @param config the application's configuration
     */
    public TokenSheriffBffProducer(Config config) {
        this.config = config;
    }

    /**
     * Checks the {@code sheriff.bff.*} configuration when the application starts, and warns of every issuer
     * entry of the login that accepts the ID token of a login as a bearer token ({@code BFF-12}): one that
     * accepts the client id as an audience of access tokens, and one that separates the kinds of token by
     * nothing while the application takes a bearer token without a required scope.
     *
     * @param event     the startup event
     * @param endpoints the places that take a bearer token without a required scope, as the build recorded
     *                  them
     * @throws IllegalStateException as {@link BffConfigMapper#validate} and
     *                               {@link BffConfigMapper#entriesAcceptingIdTokenAsBearerToken} document
     */
    void validateConfigurationOnStartup(@Observes StartupEvent event, BearerEndpointsWithoutScope endpoints) {
        BffConfigMapper.validate(config);
        for (String entry : BffConfigMapper.entriesAcceptingClientIdOfBearerTokens(config)) {
            LOGGER.warn(WARN.CLIENT_ID_ACCEPTED_AS_BEARER_AUDIENCE, entry,
                    JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(entry));
        }
        for (String entry : BffConfigMapper.entriesAcceptingIdTokenAsBearerToken(config, endpoints)) {
            LOGGER.warn(WARN.ID_TOKEN_ACCEPTED_AS_BEARER_TOKEN, entry,
                    JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(entry),
                    endpoints.endpoints().size(), endpoints.endpoints().getFirst(),
                    BffConfigMapper.waysOutOfInjectedTokens(endpoints));
        }
    }

    /**
     * @return the checked settings
     * @throws IllegalStateException if the extension is not switched on, or its configuration is invalid
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy; an invalid configuration fails the start.
    @Singleton
    public BffSettings bffSettings() {
        if (!BffConfigMapper.isEnabled(config)) {
            throw new IllegalStateException("The Token-Sheriff BFF extension is on the classpath but is not"
                    + " switched on. Set '" + BffRuntimeConfig.ENABLED + "=true' to use it.");
        }
        return BffConfigMapper.map(config);
    }

    /**
     * @param settings              the extension's settings
     * @param tokenLifecycleManager the client engine's token custody
     * @param listeners             the application's listeners for ended sessions
     * @return the session store of this process
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy; it is created when the routes are set up.
    @Singleton
    public ServerSessionBinding serverSessionBinding(BffSettings settings, TokenLifecycleManager tokenLifecycleManager,
            @Any Instance<SessionEndedListener> listeners) {
        return new ServerSessionBinding(settings.limits().session(), tokenLifecycleManager, Clock.systemUTC(),
                listeners.stream().toList());
    }

    /**
     * @param settings       the extension's settings
     * @param sessionBinding the session store
     * @return the cookie-level seam over the session store, with the configured cookie name and
     *         {@code SameSite} attribute
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy; it is created when the routes are set up.
    @Singleton
    public ServerSessionCookieBinding serverSessionCookieBinding(BffSettings settings,
            ServerSessionBinding sessionBinding) {
        return new ServerSessionCookieBinding(sessionBinding, settings.sessionCookie().name(),
                settings.sessionCookie().sameSite(), Clock.systemUTC());
    }

    /**
     * @param settings the extension's settings
     * @return the in-memory pending-login store with the configured limits; replaced by an application's
     *         own bean of the type
     */
    @Produces
    // Singleton: created with the endpoints at start, and reached without a client proxy at every login.
    @Singleton
    @Reserve
    @Priority(0)
    public PendingAuthorizationStore pendingAuthorizationStore(BffSettings settings) {
        return new InMemoryPendingAuthorizationStore(settings.limits().pendingLogin(), Clock.systemUTC());
    }

    /**
     * @param settings                the extension's settings
     * @param sessions                the cookie-level seam
     * @param tokenValidator          the validator of the validation extension
     * @param idTokenValidationBridge the client engine's ID-token bridge
     * @param csrfTokens              the sessions' anti-CSRF tokens, delivered by the view when that token
     *                                is enabled ({@code BFF-4})
     * @param contributors            the application's contributors of domain members ({@code BFF-6})
     * @return the session module's identity and session view over the configured allowlist and default view
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy; it is created when the routes are set up.
    @Singleton
    public SessionInfoView sessionInfoView(BffSettings settings, ServerSessionCookieBinding sessions,
            TokenValidator tokenValidator, IdTokenValidationBridge idTokenValidationBridge, CsrfTokens csrfTokens,
            @Any Instance<SessionViewContributor> contributors) {
        return new SessionInfoView(sessions, settings.sessionInfoClaims(),
                SessionInfoClaimSource.validated(tokenValidator, idTokenValidationBridge),
                List.copyOf(contributors.stream().toList()), settings.csrf().token() ? csrfTokens : null);
    }

    /**
     * Produces the source of the sessions' anti-CSRF tokens ({@code BFF-4}); it is asked only when
     * {@code sheriff.bff.csrf.token.enabled} is {@code true}.
     *
     * @return the tokens, under a key drawn now
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy.
    @Singleton
    CsrfTokens csrfTokens() {
        return new CsrfTokens(new SecureRandom());
    }

    /**
     * Produces what the extension keeps per session beside the session module's record. It is a
     * {@link SessionEndedListener}, so the session binding tells it of every session that ends.
     *
     * @param settings the extension's settings
     * @return the table, empty
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy.
    @Singleton
    SessionSideTable sessionSideTable(BffSettings settings) {
        return new SessionSideTable(InstantSource.system(), settings.limits().session().getMaxSessions());
    }

    /**
     * Produces the default {@link ReturnAddressPolicy} ({@code BFF-6}): a path of this origin, else
     * {@code /}. A bean of the application replaces it.
     *
     * @return the default policy
     */
    @Produces
    @ApplicationScoped
    @Reserve
    @Priority(0)
    public ReturnAddressPolicy returnAddressPolicy() {
        String home = mountPoint() + "/";
        return requested -> ReturnAddresses.checked(requested, home);
    }

    /**
     * Produces the default {@link StepUpRequirement} ({@code BFF-6}): the address of the extension's step-up
     * endpoint, under the path the application's routes are mounted at, with the challenge and the pending
     * action as its query. A bean of the application replaces it.
     *
     * @param settings the extension's settings
     * @return the default requirement
     */
    @Produces
    @ApplicationScoped
    @Reserve
    @Priority(0)
    public StepUpRequirement stepUpRequirement(BffSettings settings) {
        return new StepUpAddresses(mountPoint() + settings.paths().stepUp(),
                settings.limits().stepUpSettings().isPresent());
    }

    /** The path the application's routes are mounted under, without a trailing slash; empty for the root. */
    private String mountPoint() {
        return StepUpAddresses.mountPointOf(config.getOptionalValue(HTTP_ROOT_PATH, String.class).orElse("/"));
    }

    /**
     * Produces the gate of the identity filter ({@code BFF-5}, {@code BFF-10}).
     *
     * @param sessions   the cookie-level seam of the session module
     * @param refresher  refreshes a session's tokens when they are due
     * @param sideTable  what the extension keeps per session
     * @param augmentors the application's augmentors; with one, a session without stored values is not
     *                   admitted
     * @return the gate
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy.
    @Singleton
    SessionGate sessionGate(ServerSessionCookieBinding sessions, SessionRefresher refresher,
            SessionSideTable sideTable, @Any Instance<SessionAugmentor> augmentors) {
        return new SessionGate(sessions, refresher, sideTable, augmentors.stream().findAny().isPresent());
    }

    /**
     * Produces the refresher of the sessions' tokens ({@code BFF-10}): one coordinator of the session module
     * per version of the metadata the discovery returns, on the client authentication the logins use. The
     * refresh-token exchange is built here and not injected: the client extension's one runs on that
     * extension's authentication, which is a shared secret or none, so with {@code private_key_jwt} it could
     * refresh no session.
     *
     * @param discovery      resolves the identity provider's metadata
     * @param sessionBinding the binding whose sessions are refreshed
     * @param configuration  the client's configuration
     * @param exchange       the engine's parts of a token exchange
     * @param flow           the flow of the logins, for its client authentication
     * @param revocation     revokes what a refused refresh owes
     * @return the refresher
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy.
    @Singleton
    SessionRefresher sessionRefresher(Discovery discovery, ServerSessionBinding sessionBinding,
            ClientConfiguration configuration, Exchange exchange, ClientEngine.Flow flow,
            RevocationClient revocation) {
        RefreshFlow refreshFlow = new RefreshFlow(configuration, exchange.tokenEndpointClient(),
                exchange.tokenValidationBridge(), flow.clientAuthentication());
        return new SessionRefresher(discovery.metadata(), metadata -> new SessionRefreshCoordinator(sessionBinding,
                metadata, refreshFlow, revocation, exchange.idTokenValidationBridge(), flow.clientAuthentication()));
    }

    /**
     * Produces the cached discovery of the identity provider's metadata: one cache for the endpoints and
     * the refresh.
     *
     * @param discoveryResolver the resolver of the client extension
     * @return the discovery
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy.
    @Singleton
    Discovery discovery(DiscoveryResolver discoveryResolver) {
        return new Discovery(cachingResolver(discoveryResolver)::resolve);
    }

    /**
     * @param settings              the extension's settings
     * @param configuration         the client's configuration
     * @param exchange              what the code exchange runs on
     * @param clientAuthentication  the client extension's client authentication; asked for only when the
     *                              client authenticates with a shared secret
     * @return the authorization-code flow with the opt-ins of ADR-0033 Q9 applied
     * @throws IllegalStateException if the key file of {@code private_key_jwt} is refused or does not fit
     *                               the configured algorithm; the message names the keys, never the file's
     *                               content
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy; its key checks fail the start.
    @Singleton
    ClientEngine.Flow engineFlow(BffSettings settings, ClientConfiguration configuration, Exchange exchange,
            Instance<ClientAuthentication> clientAuthentication) {
        SenderConstraint constraint = settings.flow().dpop() ? SenderConstraint.dpop(
                new DpopProofGenerator(newProofKey(), DPOP_ALGORITHM)) : null;
        AuthorizationCodeFlow codeFlow = new AuthorizationCodeFlow(configuration, exchange.tokenEndpointClient(),
                exchange.tokenValidationBridge(), exchange.idTokenValidationBridge(), exchange.issValidator(),
                constraint);
        ClientAuthentication authentication = settings.flow().privateKeyJwtSettings()
                .map(key -> privateKeyJwt(configuration, key))
                .orElseGet(clientAuthentication::get);
        return new ClientEngine.Flow(codeFlow, authentication, constraint == null ? null : constraint.binding());
    }

    /**
     * @param tokenEndpointClient     the token-endpoint transport
     * @param tokenValidationBridge   the access-token bridge
     * @param idTokenValidationBridge the ID-token bridge
     * @param issValidator            the RFC 9207 {@code iss} check
     * @return what the code exchange runs on
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy.
    @Singleton
    Exchange exchange(TokenEndpointClient tokenEndpointClient, TokenValidationBridge tokenValidationBridge,
            IdTokenValidationBridge idTokenValidationBridge, IssValidator issValidator) {
        return new Exchange(tokenEndpointClient, tokenValidationBridge, idTokenValidationBridge, issValidator);
    }

    /**
     * @param settings         the extension's settings
     * @param configuration    the client's configuration
     * @param sessionBinding   the session store
     * @param sessions         the cookie-level seam
     * @param revocationClient the revocation transport
     * @return what an RP-initiated logout runs on ({@code SESSION-6})
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy.
    @Singleton
    ClientEngine.Logout engineLogout(BffSettings settings, ClientConfiguration configuration,
            ServerSessionBinding sessionBinding, ServerSessionCookieBinding sessions,
            RevocationClient revocationClient) {
        String postLogoutRedirectUri = settings.logout().postLogoutRedirectUri();
        // The validator wants one registered URI. Without a post-logout redirect URI no redirect is built
        // and the validator is never asked, so it is given the client's redirect URI to hold.
        String registered = postLogoutRedirectUri != null ? postLogoutRedirectUri
                : Objects.requireNonNull(configuration.getRedirectUri(), "the redirect URI is checked at the start");
        EndSessionFlow endSessionFlow = new EndSessionFlow(new PostLogoutRedirectValidator(Set.of(registered)),
                configuration.isAllowInsecureHttp());
        return new ClientEngine.Logout(sessions,
                new SessionLogout(sessionBinding, new LogoutStep(revocationClient, endSessionFlow)),
                postLogoutRedirectUri);
    }

    /**
     * @param settings          the extension's settings
     * @param configuration     the client's configuration
     * @param discovery         the cached discovery of the identity provider's metadata
     * @param flow              the authorization-code flow
     * @param logout            what a logout runs on
     * @param revocationClient  the revocation transport
     * @param tokenValidator    the validator of the validation extension
     * @return the engine the endpoints ask the identity provider through
     */
    @Produces
    // Singleton: a client proxy would create the engine at the first request, not at start.
    @Singleton
    BffEngine bffEngine(BffSettings settings, ClientConfiguration configuration, Discovery discovery,
            ClientEngine.Flow flow, ClientEngine.Logout logout, RevocationClient revocationClient,
            TokenValidator tokenValidator) {
        return new ClientEngine(configuration, discovery.metadata(), flow, logout, revocationClient,
                tokenValidator::getRawClaims, settings);
    }

    /**
     * @param settings       the extension's settings
     * @param configuration  the client's configuration
     * @param engine         the engine
     * @param stores         the stores the endpoints run on
     * @param tokenValidator the validator of the validation extension
     * @param hooks          the anti-CSRF check and the application's hooks
     * @return the endpoints
     */
    @Produces
    // Singleton: the type is final, so it has no client proxy; it is created when the routes are set up.
    @Singleton
    public BffEndpoints bffEndpoints(BffSettings settings, ClientConfiguration configuration, BffEngine engine,
            Stores stores, TokenValidator tokenValidator, BffEndpoints.Hooks hooks) {
        // The verifier is given the configured clock-skew allowance, none by default.
        SessionStepUp stepUp = settings.limits().stepUpSettings()
                .map(stepUpSettings -> new SessionStepUp(stores.sessions(), configuration.getIssuer(),
                        engine::initiateStepUp,
                        new StepUpResultVerifier(InstantSource.system(), stepUpSettings.allowedClockSkew()),
                        stepUpSettings.limits(), Clock.systemUTC()))
                .orElse(null);
        BackChannelLogoutHandler backChannelLogout = settings.logout().backChannelSettings()
                .map(backChannel -> new BackChannelLogoutHandler(LogoutTokenValidator.builder()
                        .tokenValidator(tokenValidator)
                        .expectedIssuer(configuration.getIssuer())
                        .expectedAudience(configuration.getClientId())
                        .freshnessWindow(backChannel.freshnessWindow())
                        .replayGuardCapacity(backChannel.replayCapacity())
                        .clock(Clock.systemUTC())
                        .build()))
                .orElse(null);
        return new BffEndpoints(settings, new BffEndpoints.Parts(engine, stores.pendingLogins(), stores.sessions(),
                stores.sessionInfo(), stepUp, backChannelLogout, hooks));
    }

    /**
     * Produces the anti-CSRF check and the application's hooks, as the endpoints use them.
     *
     * @param settings        the extension's settings
     * @param sessions        the cookie-level seam of the session module
     * @param csrfTokens      the sessions' anti-CSRF tokens
     * @param returnAddresses the application's {@link ReturnAddressPolicy}, or the default
     * @param augmentors      the application's augmentors
     * @param sideTable       where the augmentors' values are kept
     * @return the hooks
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy.
    @Singleton
    BffEndpoints.Hooks hooks(BffSettings settings, ServerSessionCookieBinding sessions, CsrfTokens csrfTokens,
            ReturnAddressPolicy returnAddresses, @Any Instance<SessionAugmentor> augmentors,
            SessionSideTable sideTable) {
        return new BffEndpoints.Hooks(new CsrfDefence(settings.csrf(), sessions, csrfTokens), returnAddresses,
                new LoginAugmentation(augmentors.stream().toList(), sideTable));
    }

    /**
     * @param pendingLogins the pending-login store
     * @param sessions      the cookie-level seam
     * @param sessionInfo   the session-info view
     * @return the stores the endpoints run on
     */
    @Produces
    // Singleton: a record is final, so it has no client proxy.
    @Singleton
    Stores stores(PendingAuthorizationStore pendingLogins, ServerSessionCookieBinding sessions,
            SessionInfoView sessionInfo) {
        return new Stores(pendingLogins, sessions, sessionInfo);
    }

    private CachingDiscoveryResolver cachingResolver(DiscoveryResolver discoveryResolver) {
        return ClientConfigMapper.mapDiscoveryCache(config)
                .map(cache -> cache.create(discoveryResolver, InstantSource.system()))
                .orElseGet(() -> new CachingDiscoveryResolver(discoveryResolver, DEFAULT_DISCOVERY_TTL, Duration.ZERO,
                        DEFAULT_DISCOVERY_RETRY, Duration.ZERO, InstantSource.system()));
    }

    private static ClientAuthentication privateKeyJwt(ClientConfiguration configuration,
            BffSettings.PrivateKeyJwt key) {
        try {
            KeyPair keyPair = PemKeyPairLoader.load(key.keyFile());
            // The audience is the issuer identifier, the one value every authorization server accepts.
            requireLoadableKeyFor(key.algorithm());
            return new PrivateKeyJwtAuth(configuration.getClientId(), configuration.getIssuer(),
                    keyPair.getPrivate(), key.keyId(), key.algorithm());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("The key of private_key_jwt client authentication is not usable: "
                    + e.getMessage() + ". Check '" + BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE + "' and '"
                    + BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM + "'.", e);
        }
    }

    /**
     * {@link PemKeyPairLoader} admits an EC key on P-256 only, which signs one algorithm. {@link PrivateKeyJwtAuth}
     * would refuse the key as well, but name a curve this configuration cannot load a key of.
     */
    private static void requireLoadableKeyFor(String algorithm) {
        if (algorithm.startsWith("ES") && !P256_ALGORITHM.equals(algorithm)) {
            throw new IllegalArgumentException("an EC key on P-256 signs " + P256_ALGORITHM + " only, not "
                    + algorithm);
        }
    }

    private static KeyPair newProofKey() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec(DPOP_CURVE));
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException | InvalidAlgorithmParameterException e) {
            throw new IllegalStateException("EC P-256 key generation is not available", e);
        }
    }

    /**
     * What the code exchange runs on.
     *
     * @param tokenEndpointClient     the token-endpoint transport
     * @param tokenValidationBridge   the access-token bridge
     * @param idTokenValidationBridge the ID-token bridge
     * @param issValidator            the RFC 9207 {@code iss} check
     */
    record Exchange(TokenEndpointClient tokenEndpointClient, TokenValidationBridge tokenValidationBridge,
    IdTokenValidationBridge idTokenValidationBridge, IssValidator issValidator) {
    }

    /**
     * The cached discovery of the identity provider's metadata.
     *
     * @param metadata resolves the metadata, from the cache while it is fresh; may fail
     */
    record Discovery(Supplier<ProviderMetadata> metadata) {
    }

    /**
     * The stores the endpoints run on.
     *
     * @param pendingLogins the pending-login store
     * @param sessions      the cookie-level seam
     * @param sessionInfo   the session-info view
     */
    record Stores(PendingAuthorizationStore pendingLogins, ServerSessionCookieBinding sessions,
    SessionInfoView sessionInfo) {
    }
}
