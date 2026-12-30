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
package de.cuioss.sheriff.token.commons.transport;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.RedirectPolicy;
import de.cuioss.http.client.handler.SecureSSLContextProvider;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.tools.base.Preconditions;
import de.cuioss.tools.logging.CuiLogger;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import javax.net.ssl.SSLContext;
import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ScheduledExecutorService;

/**
 * Configuration parameters for the {@code HttpJwksLoader} (the JWKS crypto orchestrator in the
 * {@code validation} layer, which depends down on this transport configuration).
 * <p>
 * This class encapsulates configuration options for the HttpJwksLoader,
 * including JWKS endpoint URL, refresh interval, SSL context, and
 * background refresh parameters. The JWKS endpoint URL can be configured
 * directly or discovered via a {@link WellKnownConfig}.
 * <p>
 * Complex caching parameters (maxCacheSize, adaptiveWindowSize) have been
 * removed for simplification while keeping essential refresh functionality.
 * <p>
 * For more detailed information about the HTTP-based JWKS loading, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#_jwksloader">Technical Components Specification</a>
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@ToString
@EqualsAndHashCode
public class HttpJwksLoaderConfig {

    private static final CuiLogger LOGGER = new CuiLogger(HttpJwksLoaderConfig.class);

    /**
     * A Default of 10 minutes (600 seconds).
     */
    private static final int DEFAULT_REFRESH_INTERVAL_IN_SECONDS = 60 * 10;

    /**
     * Default key rotation grace period of 5 minutes (as per Issue #110).
     */
    private static final Duration DEFAULT_KEY_ROTATION_GRACE_PERIOD = Duration.ofMinutes(5);

    /**
     * Default maximum number of retired key sets to keep.
     */
    private static final int DEFAULT_MAX_RETIRED_KEY_SETS = 3;

    /**
     * Default connect timeout in seconds (2) for the direct-JWKS transport, set explicitly to match
     * the discovery transport defaults in {@link WellKnownConfig} rather than silently inheriting the
     * laxer cui-http 10-second default. Keeping the JWKS and discovery timeouts consistent gives both
     * IdP-advertised fetches the same tight DoS bound (M8).
     */
    private static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 2;

    /**
     * Default read timeout in seconds (3) for the direct-JWKS transport, set explicitly to match the
     * discovery transport defaults in {@link WellKnownConfig}. See {@link #DEFAULT_CONNECT_TIMEOUT_SECONDS}.
     */
    private static final int DEFAULT_READ_TIMEOUT_SECONDS = 3;

    /**
     * The smallest accepted unknown-{@code kid} refresh window (5 seconds, inclusive).
     *
     * @see HttpJwksLoaderConfigBuilder#unknownKidRefreshWindow(Duration)
     * @since 0.9.10
     */
    public static final Duration MIN_UNKNOWN_KID_REFRESH_WINDOW = Duration.ofSeconds(5);

    /**
     * The largest accepted unknown-{@code kid} refresh window (3600 seconds, inclusive).
     *
     * @see HttpJwksLoaderConfigBuilder#unknownKidRefreshWindow(Duration)
     * @since 0.9.10
     */
    public static final Duration MAX_UNKNOWN_KID_REFRESH_WINDOW = Duration.ofSeconds(3600);

    /**
     * The delay before the first retry of a failed initial load (1 second), when
     * {@link HttpJwksLoaderConfigBuilder#initialLoadRetry(boolean) initialLoadRetry} is enabled.
     *
     * @see #INITIAL_LOAD_RETRY_BACKOFF_FACTOR
     * @see #INITIAL_LOAD_RETRY_MAX_DELAY
     * @since 0.9.10
     */
    public static final Duration INITIAL_LOAD_RETRY_INITIAL_DELAY = Duration.ofSeconds(1);

    /**
     * The factor (2) by which the delay grows from one retry of a failed initial load to the next.
     *
     * @see #INITIAL_LOAD_RETRY_INITIAL_DELAY
     * @see #INITIAL_LOAD_RETRY_MAX_DELAY
     * @since 0.9.10
     */
    public static final int INITIAL_LOAD_RETRY_BACKOFF_FACTOR = 2;

    /**
     * The upper bound (30 seconds) of the delay between two retries of a failed initial load. The delay
     * never exceeds the configured refresh interval either, whichever is smaller.
     *
     * @see #INITIAL_LOAD_RETRY_INITIAL_DELAY
     * @see #INITIAL_LOAD_RETRY_BACKOFF_FACTOR
     * @since 0.9.10
     */
    public static final Duration INITIAL_LOAD_RETRY_MAX_DELAY = Duration.ofSeconds(30);

    /**
     * The interval in seconds at which to refresh the keys.
     * If set to 0, no time-based caching will be used.
     * It defaults to 10 minutes (600 seconds).
     */
    @Getter
    private final int refreshIntervalSeconds;

    /**
     * The HttpHandler used for HTTP requests.
     * <p>
     * This field is guaranteed to be non-null when using direct JWKS URI configuration.
     * It will be null only when using WellKnownConfig for discovery.
     * <p>
     * The non-null contract for HTTP configurations is enforced by the {@link HttpJwksLoaderConfigBuilder#build()}
     * method, which validates that the HttpHandler was successfully created before constructing the config.
     */
    @EqualsAndHashCode.Exclude
    private final HttpHandler httpHandler;

    /**
     * The WellKnownConfig used for well-known endpoint discovery.
     * Will be null if using direct HttpHandler.
     * Contains all configuration needed to load well-known configuration.
     */
    @Getter
    @EqualsAndHashCode.Exclude
    private final WellKnownConfig wellKnownConfig;

    /**
     * The retry configuration for HTTP operations.
     */
    @Getter
    private final RetryConfig retryConfig;

    /**
     * The executor the caller supplied for background refresh operations, {@code null} if the caller
     * supplied none. The configuration creates no executor of its own: a loader built from a
     * configuration without one creates, owns and shuts down its own, so that closing one loader never
     * stops the refresh of another loader of the same configuration. A caller-supplied executor is
     * shared by every loader of this configuration and of its
     * {@linkplain #withIssuerIdentifier(String) copies}, and no loader shuts it down.
     */
    @Getter
    @EqualsAndHashCode.Exclude
    private final @Nullable ScheduledExecutorService scheduledExecutorService;

    /**
     * The issuer identifier for this JWKS configuration.
     * <p>
     * With well-known discovery the {@code issuer} advertised by the discovery document is checked against
     * it, and a mismatch or an absent advertised issuer is a hard failure: no keys are loaded and every
     * token for that issuer is rejected.
     * <p>
     * For direct JWKS configuration the identifier is mandatory, whether or not this configuration is
     * used through {@code IssuerConfig}; {@link HttpJwksLoaderConfigBuilder#build()} rejects a direct
     * JWKS configuration without it. Only well-known discovery relieves it: used through
     * {@code IssuerConfig}, the identifier comes from {@code IssuerConfig} and need not be repeated here,
     * because {@code IssuerConfig} propagates it into the loader configuration; used standalone, it may be
     * omitted, in which case the loader uses the discovered issuer internally and performs no comparison.
     * A value set here must be identical to the {@code IssuerConfig} identifier.
     */
    @Getter
    private final String issuerIdentifier;

    /**
     * The grace period for keeping retired key sets after rotation.
     */
    @Getter
    private final Duration keyRotationGracePeriod;

    /**
     * Maximum number of retired key sets to keep.
     */
    @Getter
    private final int maxRetiredKeySets;

    /**
     * The parser configuration for JSON parsing (DSL-JSON), shared by the JWKS content parsing and the
     * well-known discovery parsing.
     */
    @Getter
    private final ParserConfig parserConfig;

    /**
     * The SSRF egress policy applied to the advertised/configured JWKS URL immediately
     * before it is fetched. Defaults to {@link EgressPolicy#secureDefault()} (loopback and
     * all internal ranges rejected); relaxed only via the explicit
     * {@link HttpJwksLoaderConfigBuilder#allowLoopbackEgress(boolean)} knob.
     */
    @Getter
    private final EgressPolicy egressPolicy;

    /**
     * The configured TLS settings, re-applied to every handler derived for an advertised TLS {@code jwks_uri}
     * — also when the discovery endpoint itself is cleartext and its handler therefore carries no TLS settings
     * to inherit.
     */
    @ToString.Exclude
    private final CleartextEndpoints.TlsSettings tlsSettings;

    /**
     * The opt-in maximum key staleness, {@code null} when not configured. See
     * {@link HttpJwksLoaderConfigBuilder#maxStaleness(Duration)}.
     */
    private final @Nullable Duration maxStaleness;

    /**
     * The opt-in unknown-{@code kid} refresh window, {@code null} when not configured. See
     * {@link HttpJwksLoaderConfigBuilder#unknownKidRefreshWindow(Duration)}.
     */
    private final @Nullable Duration unknownKidRefreshWindow;

    /**
     * Whether a failed initial load is retried with backoff. See
     * {@link HttpJwksLoaderConfigBuilder#initialLoadRetry(boolean)}.
     */
    private final boolean initialLoadRetry;

    /**
     * The endpoint this configuration loads from, for {@code equals} and {@code hashCode}: the key
     * set endpoint of a direct configuration, the discovery endpoint otherwise. The handlers
     * themselves stay out of the comparison, as they hold the HTTP client.
     */
    @EqualsAndHashCode.Include
    private URI configuredEndpoint() {
        return httpHandler != null ? httpHandler.getUri() : wellKnownConfig.getHttpHandler().getUri();
    }

    /** Whether the endpoint is a discovery endpoint: the same URI as a key set endpoint is another configuration. */
    @EqualsAndHashCode.Include
    private boolean discovery() {
        return httpHandler == null;
    }

    @SuppressWarnings("java:S107") // ok for builder
    private HttpJwksLoaderConfig(int refreshIntervalSeconds,
            HttpHandler httpHandler,
            WellKnownConfig wellKnownConfig,
            RetryConfig retryConfig,
            @Nullable ScheduledExecutorService scheduledExecutorService,
            String issuerIdentifier,
            Duration keyRotationGracePeriod,
            int maxRetiredKeySets,
            ParserConfig parserConfig,
            EgressPolicy egressPolicy,
            CleartextEndpoints.TlsSettings tlsSettings,
            @Nullable Duration maxStaleness,
            @Nullable Duration unknownKidRefreshWindow,
            boolean initialLoadRetry) {
        this.refreshIntervalSeconds = refreshIntervalSeconds;
        this.httpHandler = httpHandler;
        this.wellKnownConfig = wellKnownConfig;
        this.retryConfig = retryConfig;
        this.scheduledExecutorService = scheduledExecutorService;
        this.issuerIdentifier = issuerIdentifier;
        this.keyRotationGracePeriod = keyRotationGracePeriod;
        this.maxRetiredKeySets = maxRetiredKeySets;
        this.parserConfig = parserConfig;
        this.egressPolicy = egressPolicy;
        this.tlsSettings = tlsSettings;
        this.maxStaleness = maxStaleness;
        this.unknownKidRefreshWindow = unknownKidRefreshWindow;
        this.initialLoadRetry = initialLoadRetry;
    }

    /**
     * Returns the opt-in maximum key staleness.
     * <p>
     * When present, a loader whose installed keys have not been refreshed successfully for longer than
     * this bound leaves {@link LoaderStatus#OK} until a refresh succeeds again. When absent (the default),
     * installed keys are served indefinitely while refreshes fail.
     *
     * @return the configured maximum staleness, empty when not configured
     */
    public Optional<Duration> getMaxStaleness() {
        return Optional.ofNullable(maxStaleness);
    }

    /**
     * Returns the opt-in unknown-{@code kid} refresh window.
     * <p>
     * When present, a key lookup that misses the installed and retired key sets schedules at most one
     * background JWKS fetch per window and per loader (that is, per issuer); the lookup itself performs no
     * I/O and does not wait for the fetch. When absent (the default), an unknown {@code kid} never causes
     * a fetch, and new keys are picked up only by the periodic refresh.
     *
     * @return the configured window, empty when not configured
     * @see HttpJwksLoaderConfigBuilder#unknownKidRefreshWindow(Duration)
     * @since 0.9.10
     */
    public Optional<Duration> getUnknownKidRefreshWindow() {
        return Optional.ofNullable(unknownKidRefreshWindow);
    }

    /**
     * Returns whether a failed initial load is retried with backoff.
     * <p>
     * When {@code true}, an initial load that ends without installed keys is retried after
     * {@link #INITIAL_LOAD_RETRY_INITIAL_DELAY}, the delay growing by
     * {@link #INITIAL_LOAD_RETRY_BACKOFF_FACTOR} up to {@link #INITIAL_LOAD_RETRY_MAX_DELAY} and never above
     * the refresh interval, until keys are installed. When {@code false} (the default), a failed initial
     * load is retried only by the periodic refresh.
     *
     * @return {@code true} if a failed initial load is retried with backoff, {@code false} otherwise
     * @see HttpJwksLoaderConfigBuilder#initialLoadRetry(boolean)
     * @since 0.9.10
     */
    public boolean isInitialLoadRetry() {
        return initialLoadRetry;
    }

    /**
     * Provides the HttpHandler for HTTP operations, implementing HttpHandlerProvider interface.
     * <p>
     * This method handles both configuration modes:
     * <ul>
     *   <li><strong>Direct HTTP mode</strong>: Returns the configured HttpHandler</li>
     *   <li><strong>WellKnown mode</strong>: Returns the HttpHandler from the WellKnownConfig</li>
     * </ul>
     *
     * @return the HttpHandler instance, never null
     * @throws IllegalStateException if no HttpHandler is available in either mode
     */
    public HttpHandler getHttpHandler() {
        if (httpHandler != null) {
            // Direct HTTP mode - return the configured HttpHandler
            return httpHandler;
        } else if (wellKnownConfig != null) {
            // WellKnown mode - get HttpHandler from the WellKnownConfig
            return wellKnownConfig.getHttpHandler();
        } else {
            throw new IllegalStateException("Neither HttpHandler nor WellKnownConfig is configured");
        }
    }


    /**
     * Creates a new HttpHandler for the given URL using configured values.
     * This overloaded method centralizes HttpHandler creation with consistent settings
     * based on the current configuration instance.
     *
     * @param url the URL to create a handler for
     * @return a new HttpHandler instance with configured settings
     */
   
    public HttpHandler getHttpHandler(String url) {
        // Reuse existing HttpHandler configuration as base
        HttpHandler baseHandler = getHttpHandler();

        // Create a new handler with the same configuration but different URL.
        // asBuilder() copies the base handler's settings (including allowInsecureHttp),
        // so the caller's security preference is preserved. The TLS settings are then fitted to the
        // advertised URL's scheme, which may differ from the base handler's.
        HttpHandler handler = CleartextEndpoints.applyTlsSettings(baseHandler.asBuilder().url(url), url,
                tlsSettings).build();

        // Emit the insecure-HTTP warning for JWKS URLs discovered via well-known lookup,
        // mirroring the direct-configuration path in build(). The URL is the advertised jwks_uri,
        // which is remote document content: only its host is written, sanitised, so neither its
        // path nor its query reaches the log (CWE-117, ADR-0022).
        if ("http".equalsIgnoreCase(handler.getUri().getScheme())) {
            LOGGER.warn(TransportLogMessages.WARN.INSECURE_HTTP_JWKS,
                    ErrorTextSanitizer.sanitize(String.valueOf(handler.getUri().getHost())));
        }
        return handler;
    }

    /**
     * Determines if background refresh is enabled based on configuration.
     * Background refresh is enabled when the refresh interval is greater than 0. The executor it runs
     * on is the {@linkplain #getScheduledExecutorService() caller-supplied} one, or one the loader
     * creates and owns.
     *
     * @return true if background refresh should be enabled, false otherwise
     */
    public boolean isBackgroundRefreshEnabled() {
        return refreshIntervalSeconds > 0;
    }

    /**
     * Gets the JWKS type based on configuration.
     * Returns WELL_KNOWN if using well-known discovery, HTTP if using direct endpoint.
     *
     * @return the JwksType for this configuration
     */
   
    public JwksType getJwksType() {
        return wellKnownConfig != null ? JwksType.WELL_KNOWN : JwksType.HTTP;
    }

    /**
     * Creates a copy of this configuration that carries the given issuer identifier.
     * <p>
     * Every other setting is copied unchanged: the copy shares the HTTP handler, the
     * {@link WellKnownConfig}, the retry configuration, a caller-supplied scheduled executor, the parser
     * configuration, the egress policy and the TLS settings of this
     * instance, as are the maximum staleness, the unknown-{@code kid} refresh window and the initial-load
     * retry setting. What a shared configuration means for its loaders: they share the HTTP handler and
     * a caller-supplied executor, and nothing else. Each loader keeps its own keys and status, and a
     * loader of a configuration without a caller-supplied executor refreshes on an executor of its own,
     * so closing one loader leaves the others refreshing. {@code IssuerConfig} uses this method to propagate its
     * identifier into the loader configuration, so that the issuer advertised by a discovery document is
     * always compared with it.
     *
     * @param issuerIdentifier the issuer identifier for the copy, must not be {@code null} or blank
     * @return a new configuration equal to this one except for the issuer identifier
     * @throws IllegalArgumentException if {@code issuerIdentifier} is {@code null} or blank
     */
    public HttpJwksLoaderConfig withIssuerIdentifier(String issuerIdentifier) {
        Preconditions.checkArgument(issuerIdentifier != null && !issuerIdentifier.isBlank(),
                "issuerIdentifier must not be null or blank");
        return new HttpJwksLoaderConfig(
                refreshIntervalSeconds,
                httpHandler,
                wellKnownConfig,
                retryConfig,
                scheduledExecutorService,
                issuerIdentifier,
                keyRotationGracePeriod,
                maxRetiredKeySets,
                parserConfig,
                egressPolicy,
                tlsSettings,
                maxStaleness,
                unknownKidRefreshWindow,
                initialLoadRetry);
    }

    /**
     * Creates a new builder for HttpJwksLoaderConfig.
     * <p>
     * This method provides a convenient way to create a new instance of
     * HttpJwksLoaderConfigBuilder, allowing for fluent configuration of the
     * HttpJwksLoaderConfig parameters.
     *
     * @return a new HttpJwksLoaderConfigBuilder instance
     */
    public static HttpJwksLoaderConfigBuilder builder() {
        return new HttpJwksLoaderConfigBuilder();
    }

    /**
     * Enum to track which endpoint configuration method was used.
     */
    private enum EndpointSource {
        JWKS_URI,
        JWKS_URL,
        WELL_KNOWN_URL,
        WELL_KNOWN_URI
    }

    /**
     * Builder for creating HttpJwksLoaderConfig instances with validation.
     */
    public static class HttpJwksLoaderConfigBuilder {
        private Integer refreshIntervalSeconds = DEFAULT_REFRESH_INTERVAL_IN_SECONDS;
        private final HttpHandler.HttpHandlerBuilder httpHandlerBuilder;
        private RetryConfig retryConfig;
        private ScheduledExecutorService scheduledExecutorService;
        private String issuerIdentifier;
        private Duration keyRotationGracePeriod = DEFAULT_KEY_ROTATION_GRACE_PERIOD;
        private int maxRetiredKeySets = DEFAULT_MAX_RETIRED_KEY_SETS;
        private ParserConfig parserConfig;
        private boolean allowInsecureHttp = false;
        private boolean allowLoopbackEgress = false;
        private boolean verifyHostname = true;
        /**
         * Tracks whether the caller supplied an {@link SSLContext} of their own. {@link #sslContext(SSLContext)}
         * is a pass-through to {@link #httpHandlerBuilder} and keeps no locally readable state, so this flag is
         * what lets {@link #build()} reject the {@code verifyHostname(false)} combination with a first-class
         * message instead of letting it surface as an "Invalid URL or HttpHandler configuration" error.
         */
        private boolean sslContextSupplied = false;
        // Retained, besides the pass-through, for the well-known branch and the derived jwks_uri handlers
        private SSLContext sslContext;
        private SecureSSLContextProvider tlsVersions;
        // Retained, besides the pass-through, so build() can forward them to the well-known branch
        private int connectTimeoutSeconds = DEFAULT_CONNECT_TIMEOUT_SECONDS;
        private int readTimeoutSeconds = DEFAULT_READ_TIMEOUT_SECONDS;
        private @Nullable Duration maxStaleness;
        private @Nullable Duration unknownKidRefreshWindow;
        private boolean initialLoadRetry = false;
        private final List<String> allowedEgressHosts = new ArrayList<>();

        // The directly configured JWKS endpoint, kept to fit the TLS settings to its scheme in build()
        private String directJwksEndpoint;

        // Pending well-known values — WellKnownConfig creation is deferred to build()
        private String pendingWellKnownUrl;
        private URI pendingWellKnownUri;

        // Track which endpoint configuration method was used to ensure mutual exclusivity
        private EndpointSource endpointSource = null;

        /**
         * Constructor initializing the HttpHandlerBuilder.
         */
        public HttpJwksLoaderConfigBuilder() {
            // Apply explicit, documented timeout defaults consistent with the discovery transport
            // (WellKnownConfig) so the JWKS fetch does not silently inherit cui-http's laxer 10s/10s
            // defaults (M8). A later connectTimeoutSeconds()/readTimeoutSeconds() call overrides these.
            this.httpHandlerBuilder = HttpHandler.builder()
                    // A redirect is followed within the origin of the configured endpoint only. That is
                    // the default of the HTTP library as well; it is set here so that the refusal of a
                    // redirect to another origin does not depend on that default (COMMONS-3)
                    .redirectPolicy(RedirectPolicy.sameOrigin())
                    .connectionTimeoutSeconds(DEFAULT_CONNECT_TIMEOUT_SECONDS)
                    .readTimeoutSeconds(DEFAULT_READ_TIMEOUT_SECONDS);
        }

        /**
         * Controls whether plaintext {@code http://} JWKS endpoints are permitted.
         * <p>
         * Defaults to {@code false} (secure by default): {@link #build()} rejects
         * {@code http://} JWKS endpoints so key material cannot be substituted via a
         * man-in-the-middle downgrade. Set to {@code true} to opt into cleartext HTTP —
         * accepted but with a {@code TokenSheriff-139} ({@code INSECURE_HTTP_JWKS})
         * warning — which should only be used for local development or trusted-network
         * scenarios, never in production.
         *
         * @param allowInsecureHttp {@code true} to opt into cleartext HTTP, {@code false} (default) to require HTTPS
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder allowInsecureHttp(boolean allowInsecureHttp) {
            this.allowInsecureHttp = allowInsecureHttp;
            return this;
        }

        /**
         * Controls whether TLS hostname verification is performed for the JWKS transport.
         * <p>
         * Defaults to {@code true} (secure by default). Setting this to {@code false} relaxes
         * <strong>hostname matching only</strong> — certificate chain trust, expiry, and algorithm
         * constraints all remain fully enforced, so an untrusted or expired certificate is still
         * rejected.
         * <p>
         * The value is forwarded on both configuration branches: to the JWKS {@code HttpHandler} for a
         * directly configured endpoint, and to the {@link WellKnownConfig} for a discovery-configured
         * one, so the knob is never silently inert for well-known issuers. It applies to TLS endpoints only
         * and is not applied to a cleartext {@code http://} endpoint, which performs no hostname verification.
         * <p>
         * This knob cannot be combined with {@link #sslContext(SSLContext)}. The relaxation applies only
         * to the default-trust-store context the underlying HTTP handler derives, so a caller-supplied
         * context leaves nothing to relax; {@link #build()} rejects the combination with an
         * {@link IllegalArgumentException}. When verification is disabled, trust material must therefore
         * be supplied through the JVM default trust store.
         * <p>
         * <strong>Never set this to {@code false} in production.</strong> Disabling hostname verification
         * removes the guarantee that the certificate presented belongs to the host actually contacted,
         * which re-opens the man-in-the-middle vector that chain validation alone does not close. It
         * exists for local development and test topologies serving SAN-mismatched certificates.
         *
         * @param verifyHostname {@code false} to relax hostname matching, {@code true} (default) to enforce it
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder verifyHostname(boolean verifyHostname) {
            this.verifyHostname = verifyHostname;
            return this;
        }

        /**
         * Permits the SSRF egress guard to resolve the JWKS URL to a loopback address.
         * <p>
         * Defaults to {@code false}: the secure-by-default {@link EgressPolicy} rejects
         * loopback, link-local, site-local, ULA, and cloud-metadata addresses so an
         * attacker-advertised {@code jwks_uri} cannot reach internal endpoints. Set to
         * {@code true} to fetch JWKS from {@code localhost} — required by MockWebServer-based
         * tests and local/dev callers, which must opt in deliberately. This is an explicit,
         * discoverable knob, never an implicit test-mode; all other blocked ranges still apply.
         *
         * @param allowLoopbackEgress {@code true} to allow loopback JWKS fetches, {@code false} (default) to reject them
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder allowLoopbackEgress(boolean allowLoopbackEgress) {
            this.allowLoopbackEgress = allowLoopbackEgress;
            return this;
        }

        /**
         * Adds a host to the SSRF egress guard's explicit allow-list for both the advertised
         * {@code jwks_uri} fetch and, in well-known mode, the discovery fetch.
         * <p>
         * Allow-listed hosts bypass the address-range checks entirely, so a JWKS or discovery
         * endpoint whose host resolves to a site-local, link-local, or ULA address (for example
         * a Docker service name such as {@code keycloak} on a container bridge network) can be
         * reached despite the secure-by-default {@link EgressPolicy}. Matching is case-insensitive.
         * This is an explicit, discoverable knob intended for integration tests and trusted
         * local/dev topologies; it must be scoped narrowly and never used to allow-list
         * attacker-influenceable hosts in production.
         *
         * <p>
         * The entry must be a bare host (see {@link EgressHostValidator}). It is checked here, at
         * the setter, so a malformed entry is refused before {@link #build()} and never travels in
         * the cause chain of its configuration exception.
         *
         * @param host the host to allow-list — a host name, a dotted IPv4 literal or an IPv6 literal,
         *             bare or bracketed
         * @return this builder instance
         * @throws IllegalArgumentException if {@code host} is {@code null}, blank or not a bare host;
         *                                  the message is a fixed text that does not echo the entry
         */
        public HttpJwksLoaderConfigBuilder allowedEgressHost(String host) {
            allowedEgressHosts.add(EgressHostValidator.requireBareHost(host));
            return this;
        }

        /**
         * Sets the issuer identifier for this JWKS configuration.
         * <p>
         * With well-known discovery the {@code issuer} advertised by the discovery document is checked
         * against it, and a mismatch or an absent advertised issuer is a hard failure: no keys are loaded
         * and every token for that issuer is rejected.
         * <p>
         * For direct JWKS configuration the identifier is mandatory, also when the configuration is used
         * through {@code IssuerConfig}: {@link #build()} rejects a direct JWKS configuration without it.
         * Only well-known discovery relieves it: used through {@code IssuerConfig}, the identifier comes
         * from {@code IssuerConfig} and need not be set here; used standalone, it may be omitted, in which
         * case the loader uses the discovered issuer internally and performs no comparison. A value set
         * here must be identical to the {@code IssuerConfig} identifier, otherwise building the
         * {@code IssuerConfig} fails.
         *
         * @param issuerIdentifier the issuer identifier
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder issuerIdentifier(String issuerIdentifier) {
            this.issuerIdentifier = issuerIdentifier;
            return this;
        }

        /**
         * Sets the key rotation grace period.
         * Defaults to 5 minutes if not specified.
         *
         * @param keyRotationGracePeriod the grace period duration
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder keyRotationGracePeriod(Duration keyRotationGracePeriod) {
            Preconditions.checkArgument(!keyRotationGracePeriod.isNegative(), "keyRotationGracePeriod must not be negative");
            this.keyRotationGracePeriod = keyRotationGracePeriod;
            return this;
        }

        /**
         * Sets the maximum number of retired key sets to keep.
         * Defaults to 3 if not specified.
         *
         * @param maxRetiredKeySets the maximum number of retired key sets
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder maxRetiredKeySets(int maxRetiredKeySets) {
            Preconditions.checkArgument(maxRetiredKeySets > 0, "maxRetiredKeySets must be positive");
            this.maxRetiredKeySets = maxRetiredKeySets;
            return this;
        }

        /**
         * Sets the ParserConfig for JSON parsing.
         * <p>
         * When set, this ParserConfig is shared by the JWKS content parsing and the well-known
         * discovery parsing.
         * </p>
         * <p>
         * If not set, a default ParserConfig will be created during {@link #build()}.
         * </p>
         *
         * @param parserConfig the parser configuration
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder parserConfig(ParserConfig parserConfig) {
            this.parserConfig = parserConfig;
            return this;
        }

        /**
         * Sets the JWKS URI directly.
         * <p>
         * This method is mutually exclusive with {@link #jwksUrl(String)}, {@link #wellKnownUrl(String)}, and {@link #wellKnownUri(URI)}.
         * Only one endpoint configuration method can be used per builder instance.
         * </p>
         *
         * @param jwksUri the URI of the JWKS endpoint. Must not be null.
         * @return this builder instance
         * @throws IllegalArgumentException if another endpoint configuration method was already used
         * @throws NullPointerException if {@code jwksUri} is null
         */
        public HttpJwksLoaderConfigBuilder jwksUri(URI jwksUri) {
            Objects.requireNonNull(jwksUri, "jwksUri must not be null");
            validateEndpointExclusivity(EndpointSource.JWKS_URI);
            this.endpointSource = EndpointSource.JWKS_URI;
            this.directJwksEndpoint = jwksUri.toString();
            httpHandlerBuilder.uri(jwksUri);
            return this;
        }

        /**
         * Sets the JWKS URL as a string, which will be converted to a URI.
         * <p>
         * This method is mutually exclusive with {@link #jwksUri(URI)}, {@link #wellKnownUrl(String)}, and {@link #wellKnownUri(URI)}.
         * Only one endpoint configuration method can be used per builder instance.
         * </p>
         *
         * @param jwksUrl the URL string of the JWKS endpoint. Must not be null.
         * @return this builder instance
         * @throws IllegalArgumentException if another endpoint configuration method was already used
         */
        public HttpJwksLoaderConfigBuilder jwksUrl(String jwksUrl) {
            validateEndpointExclusivity(EndpointSource.JWKS_URL);
            this.endpointSource = EndpointSource.JWKS_URL;
            this.directJwksEndpoint = jwksUrl;
            httpHandlerBuilder.url(jwksUrl);
            return this;
        }

        /**
         * Configures the JWKS loading using well-known endpoint discovery from a URL string.
         * <p>
         * This method creates a {@link WellKnownConfig} internally for dynamic JWKS URI resolution.
         * The JWKS URI will be extracted at runtime from the well-known discovery document.
         * </p>
         * <p>
         * This method is mutually exclusive with {@link #jwksUri(URI)}, {@link #jwksUrl(String)}, and {@link #wellKnownUri(URI)}.
         * Only one endpoint configuration method can be used per builder instance.
         * </p>
         *
         * @param wellKnownUrl The well-known discovery endpoint URL string. Must not be null.
         * @return this builder instance
         * @throws IllegalArgumentException if another endpoint configuration method was already used
         * @throws IllegalArgumentException if {@code wellKnownUrl} is null or invalid
         */
        public HttpJwksLoaderConfigBuilder wellKnownUrl(String wellKnownUrl) {
            validateEndpointExclusivity(EndpointSource.WELL_KNOWN_URL);
            this.endpointSource = EndpointSource.WELL_KNOWN_URL;
            this.pendingWellKnownUrl = wellKnownUrl;
            return this;
        }

        /**
         * Configures the JWKS loading using well-known endpoint discovery from a URI.
         * <p>
         * This method creates a {@link WellKnownConfig} internally for dynamic JWKS URI resolution.
         * The JWKS URI will be extracted at runtime from the well-known discovery document.
         * </p>
         * <p>
         * This method is mutually exclusive with {@link #jwksUri(URI)}, {@link #jwksUrl(String)}, and {@link #wellKnownUrl(String)}.
         * Only one endpoint configuration method can be used per builder instance.
         * </p>
         *
         * @param wellKnownUri The well-known discovery endpoint URI. Must not be null.
         * @return this builder instance
         * @throws IllegalArgumentException if another endpoint configuration method was already used
         * @throws NullPointerException if {@code wellKnownUri} is null
         */
        public HttpJwksLoaderConfigBuilder wellKnownUri(URI wellKnownUri) {
            Objects.requireNonNull(wellKnownUri, "wellKnownUri must not be null");
            validateEndpointExclusivity(EndpointSource.WELL_KNOWN_URI);
            this.endpointSource = EndpointSource.WELL_KNOWN_URI;
            this.pendingWellKnownUri = wellKnownUri;
            return this;
        }

        /**
         * Sets the TLS versions configuration.
         *
         * @param secureSSLContextProvider the TLS versions configuration to use
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder tlsVersions(SecureSSLContextProvider secureSSLContextProvider) {
            httpHandlerBuilder.tlsVersions(secureSSLContextProvider);
            this.tlsVersions = secureSSLContextProvider;
            return this;
        }

        /**
         * Sets the refresh interval in seconds.
         * <p>
         * It defaults to 10 minutes (600 seconds). A value of 0 switches the background refresh off for
         * good: the keys of the first load are used for as long as the loader lives and are never
         * fetched again, so a rotated key is not found and a withdrawn key stays trusted. A first load
         * that fails is not repeated either, and the loader ends in {@link LoaderStatus#ERROR}.
         * {@link #build()} logs {@code TokenSheriff-178} ({@code JWKS_REFRESH_SWITCHED_OFF}) for such a
         * configuration.
         * </p>
         *
         * @param refreshIntervalSeconds the refresh interval in seconds
         * @return this builder instance
         * @throws IllegalArgumentException if a refresh interval is negative
         */
        public HttpJwksLoaderConfigBuilder refreshIntervalSeconds(int refreshIntervalSeconds) {
            Preconditions.checkArgument(refreshIntervalSeconds > -1, "refreshIntervalSeconds must be zero or positive");
            this.refreshIntervalSeconds = refreshIntervalSeconds;
            return this;
        }


        /**
         * Sets the SSL context to use for HTTPS connections.
         * <p>
         * If not set, a default secure SSL context will be created.
         * </p>
         *
         * @param sslContext The SSL context to use.
         * @return This builder instance.
         */
        public HttpJwksLoaderConfigBuilder sslContext(SSLContext sslContext) {
            httpHandlerBuilder.sslContext(sslContext);
            this.sslContext = sslContext;
            this.sslContextSupplied = sslContext != null;
            return this;
        }

        /**
         * Sets the connection timeout in seconds.
         * <p>
         * Defaults to 2 seconds. The value applies on both configuration branches: to the JWKS fetch for a
         * directly configured endpoint, and, for a discovery-configured one, to the well-known discovery
         * fetch as well as to the handler derived for the advertised {@code jwks_uri} — it is forwarded to
         * the {@link WellKnownConfig} created in {@link #build()}.
         *
         * @param connectTimeoutSeconds the connection timeout in seconds
         * @return this builder instance
         * @throws IllegalArgumentException if connectTimeoutSeconds is not positive
         */
        public HttpJwksLoaderConfigBuilder connectTimeoutSeconds(int connectTimeoutSeconds) {
            Preconditions.checkArgument(connectTimeoutSeconds > 0, "connectTimeoutSeconds must be > 0, but was %s", connectTimeoutSeconds);
            this.connectTimeoutSeconds = connectTimeoutSeconds;
            httpHandlerBuilder.connectionTimeoutSeconds(connectTimeoutSeconds);
            return this;
        }

        /**
         * Sets the read timeout in seconds.
         * <p>
         * Defaults to 3 seconds. The value applies on both configuration branches: to the JWKS fetch for a
         * directly configured endpoint, and, for a discovery-configured one, to the well-known discovery
         * fetch as well as to the handler derived for the advertised {@code jwks_uri} — it is forwarded to
         * the {@link WellKnownConfig} created in {@link #build()}.
         *
         * @param readTimeoutSeconds the read timeout in seconds
         * @return this builder instance
         * @throws IllegalArgumentException if readTimeoutSeconds is not positive
         */
        public HttpJwksLoaderConfigBuilder readTimeoutSeconds(int readTimeoutSeconds) {
            Preconditions.checkArgument(readTimeoutSeconds > 0, "readTimeoutSeconds must be > 0, but was %s", readTimeoutSeconds);
            this.readTimeoutSeconds = readTimeoutSeconds;
            httpHandlerBuilder.readTimeoutSeconds(readTimeoutSeconds);
            return this;
        }

        /**
         * Sets the retry configuration for HTTP operations.
         * <p>
         * The setting applies on both configuration branches: to the JWKS fetches and, for a
         * discovery-configured endpoint, to the well-known discovery request as well — it is forwarded
         * to the {@link WellKnownConfig} created in {@link #build()}. If not set, or set to {@code null},
         * {@link RetryConfig#defaults()} is used for both.
         *
         * @param retryConfig the retry configuration to use for the JWKS and the well-known discovery
         *                    requests; {@code null} selects {@link RetryConfig#defaults()}
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder retryConfig(RetryConfig retryConfig) {
            this.retryConfig = retryConfig;
            return this;
        }

        /**
         * Sets the ScheduledExecutorService for background refresh operations.
         * <p>
         * Optional. Without it every loader creates one daemon thread of its own for its refresh and
         * releases it in {@code close()}. An executor set here is shared by every loader built from the
         * configuration and its copies; no loader shuts it down, its lifecycle is the caller's.
         * <p>
         * <strong>Requirement on a caller-supplied executor:</strong> it must run or reject every task it
         * accepts. The loader serialises its periodic refresh, the initial-load retries and the
         * {@linkplain #unknownKidRefreshWindow(Duration) unknown-{@code kid} fetch} through one in-flight
         * guard. The unknown-{@code kid} fetch takes that guard before it is handed to the executor and
         * releases it only when the task runs. A rejection, or any other failure of the hand-off, releases
         * the guard at once; a task the executor accepts and then silently discards leaves the guard held,
         * so every later periodic fetch is skipped and no unknown-{@code kid} fetch is scheduled again.
         *
         * @param scheduledExecutorService the executor service to use
         * @return this builder instance
         */
        public HttpJwksLoaderConfigBuilder scheduledExecutorService(ScheduledExecutorService scheduledExecutorService) {
            this.scheduledExecutorService = scheduledExecutorService;
            return this;
        }

        /**
         * Sets an opt-in upper bound on how long installed keys may go without a successful refresh.
         * <p>
         * Not set by default: the loader then serves its installed keys indefinitely while background
         * refreshes keep failing, and its status stays {@link LoaderStatus#OK}. When set, every background
         * refresh cycle that does not end with installed keys checks the time since the last successful
         * load; once it exceeds this bound, the loader leaves {@code OK} and logs {@code TokenSheriff-170}
         * ({@code JWKS_KEYS_STALE}) once. A later successful refresh restores {@code OK}.
         * <p>
         * <strong>Availability trade-off:</strong> past the bound the issuer stops resolving until a
         * refresh succeeds, and tokens for it are rejected, because only an {@code OK} loader is admitted.
         * No key is dropped by the degradation — installed and retired keys stay in place, so recovery is
         * immediate on the next successful refresh.
         * <p>
         * Staleness is evaluated per background refresh cycle, so {@link #build()} rejects this setting
         * combined with {@link #refreshIntervalSeconds(int) refreshIntervalSeconds(0)}. Choose a bound of
         * at least several refresh intervals, so a single failed cycle does not degrade the issuer.
         *
         * @param maxStaleness the maximum staleness, must be positive
         * @return this builder instance
         * @throws IllegalArgumentException if {@code maxStaleness} is {@code null}, zero or negative
         */
        public HttpJwksLoaderConfigBuilder maxStaleness(Duration maxStaleness) {
            Preconditions.checkArgument(maxStaleness != null, "maxStaleness must not be null");
            Preconditions.checkArgument(!maxStaleness.isZero() && !maxStaleness.isNegative(),
                    "maxStaleness must be positive, but was %s", maxStaleness);
            this.maxStaleness = maxStaleness;
            return this;
        }

        /**
         * Enables the opt-in refresh of the key set when a key lookup meets an unknown {@code kid}.
         * <p>
         * Not set by default: a lookup for a {@code kid} that is neither in the installed nor in a retired
         * key set then simply misses, and a rotated key is picked up only by the next periodic refresh.
         * When set, such a miss claims the window and schedules one background JWKS fetch; the lookup
         * itself performs no I/O, does not wait, and still misses, so the triggering token is refused. The
         * fetched key set is installed when it loaded, adds at least one key id the installed and the
         * retired key sets still within the grace period lack, and the installed key set is unchanged since
         * the window was claimed; the triggering {@code kid} plays no part in that decision (ADR-0032). A
         * failed or discarded fetch changes nothing and does not count as a failed refresh cycle.
         * <p>
         * <strong>Bound:</strong> at most one such fetch per window and per loader, that is per issuer,
         * whatever the request rate and the number of distinct {@code kid} values presented.
         * <p>
         * <strong>Trade-off:</strong> the lookup is reachable before any signature check, so an attacker
         * presenting invented {@code kid} values still consumes the window. A fetch it triggers installs a
         * rotation the issuer has already published when that rotation adds a new key id, so the attacker
         * does not defer the pickup of an already-published rotation. A rotation published after the
         * window's fetch waits for the next claimable window or the next periodic refresh. The window is a
         * rate limit on fetches, not a pickup deadline: no point in time is guaranteed by which a rotated
         * key is available.
         * <p>
         * The fetch runs on the loader's background refresh executor, so {@link #build()} rejects this
         * setting combined with {@link #refreshIntervalSeconds(int) refreshIntervalSeconds(0)}. A
         * {@linkplain #scheduledExecutorService(ScheduledExecutorService) caller-supplied executor} must run
         * or reject every task it accepts: the fetch holds the loader's in-flight guard until it runs, so a
         * task the executor silently discards leaves the guard held and no further unknown-{@code kid}
         * fetch is scheduled. A rejected hand-off, or one that fails with any other
         * {@link RuntimeException}, releases the guard and never throws on the lookup. A failed hand-off
         * burns the window: the window it claimed stays claimed, so the next on-demand fetch can be claimed
         * only in the next window. An {@link Error} thrown by the executor's {@code execute} releases the
         * guard as well, burns the window and propagates to the caller of the lookup.
         *
         * @param unknownKidRefreshWindow the window, from {@link #MIN_UNKNOWN_KID_REFRESH_WINDOW 5 seconds}
         *                                to {@link #MAX_UNKNOWN_KID_REFRESH_WINDOW 3600 seconds} inclusive
         * @return this builder instance
         * @throws IllegalArgumentException if {@code unknownKidRefreshWindow} is {@code null}, zero,
         *                                  negative, or outside the accepted range
         * @since 0.9.10
         */
        public HttpJwksLoaderConfigBuilder unknownKidRefreshWindow(Duration unknownKidRefreshWindow) {
            Preconditions.checkArgument(unknownKidRefreshWindow != null, "unknownKidRefreshWindow must not be null");
            Preconditions.checkArgument(!unknownKidRefreshWindow.isZero() && !unknownKidRefreshWindow.isNegative(),
                    "unknownKidRefreshWindow must be positive, but was %s", unknownKidRefreshWindow);
            Preconditions.checkArgument(unknownKidRefreshWindow.compareTo(MIN_UNKNOWN_KID_REFRESH_WINDOW) >= 0
                    && unknownKidRefreshWindow.compareTo(MAX_UNKNOWN_KID_REFRESH_WINDOW) <= 0,
                    "unknownKidRefreshWindow must be between %s and %s inclusive, but was %s",
                    MIN_UNKNOWN_KID_REFRESH_WINDOW, MAX_UNKNOWN_KID_REFRESH_WINDOW, unknownKidRefreshWindow);
            this.unknownKidRefreshWindow = unknownKidRefreshWindow;
            return this;
        }

        /**
         * Enables the opt-in, backed-off retry of a failed initial load.
         * <p>
         * Disabled by default: an initial load that ends without installed keys is then retried only by the
         * periodic refresh, one refresh interval later. When enabled, it is retried after
         * {@link #INITIAL_LOAD_RETRY_INITIAL_DELAY 1 second}, the delay doubling
         * ({@link #INITIAL_LOAD_RETRY_BACKOFF_FACTOR}) up to {@link #INITIAL_LOAD_RETRY_MAX_DELAY 30 seconds}
         * and never above the refresh interval. Retries are strictly sequential and stop at the first
         * installed key set, at a terminal error and when the loader is closed.
         * <p>
         * The retries run on the loader's background refresh executor, so {@link #build()} rejects enabling
         * this setting ({@code true}) combined with {@link #refreshIntervalSeconds(int) refreshIntervalSeconds(0)};
         * {@code false} is accepted with any refresh interval.
         *
         * @param initialLoadRetry {@code true} to retry a failed initial load with backoff, {@code false}
         *                         (default) to leave it to the periodic refresh
         * @return this builder instance
         * @since 0.9.10
         */
        public HttpJwksLoaderConfigBuilder initialLoadRetry(boolean initialLoadRetry) {
            this.initialLoadRetry = initialLoadRetry;
            return this;
        }

        /**
         * Validates that the proposed endpoint source doesn't conflict with an already configured one.
         * <p>
         * This validation ensures mutual exclusivity between direct JWKS endpoint configuration
         * and well-known discovery configuration. When using well-known discovery, the JWKS endpoint is
         * resolved from the discovery document.
         * </p>
         *
         * @param proposedSource the endpoint source that is being configured
         * @throws IllegalArgumentException if another endpoint configuration method was already used
         */
        private void validateEndpointExclusivity(EndpointSource proposedSource) {
            if (endpointSource != null && endpointSource != proposedSource) {
                throw new IllegalArgumentException(
                        """
                                Cannot use %s endpoint configuration when %s was already configured. \
                                Methods jwksUri(), jwksUrl(), wellKnownUrl(), and wellKnownUri() are mutually exclusive. \
                                When using well-known discovery, the JWKS endpoint is resolved from the discovery document."""
                                .formatted(proposedSource.name().toLowerCase().replace("_", ""), endpointSource.name().toLowerCase().replace("_", "")));
            }
        }

        /**
         * Builds a new HttpJwksLoaderConfig instance with the configured parameters.
         * Validates all parameters and applies default values where appropriate.
         *
         * @return a new HttpJwksLoaderConfig instance
         * @throws IllegalArgumentException if any parameter is invalid
         * @throws IllegalArgumentException if no endpoint was configured
         */
        @SuppressWarnings({"java:S3776", "java:S6541"}) // ok for builder — validation/defaulting inherent to a single build() entry point
        public HttpJwksLoaderConfig build() {
            // Fail fast ahead of the endpoint-source check so the guard fires uniformly on both the
            // direct-JWKS and the well-known branch. Raising it here also keeps the message first-class:
            // left to httpHandlerBuilder.build(), the same conflict would be caught below and rewrapped
            // as "Invalid URL or HttpHandler configuration" with an INVALID_JWKS_URI warning, presenting
            // a trust-material conflict as a malformed-URL problem.
            if (!verifyHostname && sslContextSupplied) {
                throw new IllegalArgumentException(
                        "HttpJwksLoaderConfigBuilder: verifyHostname(false) cannot be combined with sslContext(...). "
                                + "The hostname relaxation applies only to the default-trust-store context the HTTP handler derives, "
                                + "so a caller-supplied context leaves nothing to relax. Either drop sslContext(...) and supply trust "
                                + "through the JVM default trust store, or keep verifyHostname(true).");
            }

            // Staleness is evaluated per background refresh cycle; without a refresh it could never be
            // evaluated, so the bound would be silently inert.
            if (maxStaleness != null && refreshIntervalSeconds == 0) {
                throw new IllegalArgumentException(
                        "HttpJwksLoaderConfigBuilder: maxStaleness(...) cannot be combined with refreshIntervalSeconds(0). "
                                + "Staleness is evaluated on each background refresh cycle, which refreshIntervalSeconds(0) disables. "
                                + "Either configure a positive refresh interval or drop maxStaleness(...).");
            }

            // Both opt-ins run on the background refresh executor; without a refresh they could never
            // run, so the settings would be silently inert.
            if (unknownKidRefreshWindow != null && refreshIntervalSeconds == 0) {
                throw new IllegalArgumentException(
                        "HttpJwksLoaderConfigBuilder: unknownKidRefreshWindow(...) cannot be combined with refreshIntervalSeconds(0). "
                                + "The unknown-kid fetch runs on the background refresh executor, which refreshIntervalSeconds(0) disables. "
                                + "Either configure a positive refresh interval or drop unknownKidRefreshWindow(...).");
            }
            if (initialLoadRetry && refreshIntervalSeconds == 0) {
                throw new IllegalArgumentException(
                        "HttpJwksLoaderConfigBuilder: initialLoadRetry(true) cannot be combined with refreshIntervalSeconds(0). "
                                + "The retries run on the background refresh executor, which refreshIntervalSeconds(0) disables. "
                                + "Either configure a positive refresh interval or drop initialLoadRetry(true).");
            }

            // Ensure at least one endpoint configuration method was used
            if (endpointSource == null) {
                throw new IllegalArgumentException(
                        "No JWKS endpoint configured. Must call one of: jwksUri(), jwksUrl(), wellKnownUrl(), or wellKnownUri()");
            }

            // Ensure RetryConfig is configured
            if (retryConfig == null) {
                retryConfig = RetryConfig.defaults();
            }

            // Resolve ParserConfig — use provided or create default
            ParserConfig resolvedParserConfig = this.parserConfig != null
                    ? this.parserConfig : ParserConfig.builder().build();

            var tlsSettings = new CleartextEndpoints.TlsSettings(verifyHostname, sslContext, tlsVersions);
            HttpHandler jwksHttpHandler = null;
            WellKnownConfig configuredWellKnownConfig = null;
            if (endpointSource == EndpointSource.WELL_KNOWN_URL || endpointSource == EndpointSource.WELL_KNOWN_URI) {
                // Build WellKnownConfig with the resolved ParserConfig
                var wkBuilder = WellKnownConfig.builder()
                        .retryConfig(retryConfig)
                        .connectTimeoutSeconds(connectTimeoutSeconds)
                        .readTimeoutSeconds(readTimeoutSeconds)
                        .parserConfig(resolvedParserConfig)
                        .allowInsecureHttp(allowInsecureHttp)
                        .allowLoopbackEgress(allowLoopbackEgress)
                        .verifyHostname(verifyHostname);
                for (String allowedHost : allowedEgressHosts) {
                    wkBuilder.allowedEgressHost(allowedHost);
                }
                // WellKnownConfig keeps these off a cleartext discovery endpoint on its own
                if (sslContext != null) {
                    wkBuilder.sslContext(sslContext);
                }
                if (tlsVersions != null) {
                    wkBuilder.tlsVersions(tlsVersions);
                }
                if (pendingWellKnownUrl != null) {
                    wkBuilder.wellKnownUrl(pendingWellKnownUrl);
                } else {
                    wkBuilder.wellKnownUri(pendingWellKnownUri);
                }
                configuredWellKnownConfig = wkBuilder.build();
            } else {
                // Build the HttpHandler for direct URL/URI configuration
                try {
                    httpHandlerBuilder.allowInsecureHttp(allowInsecureHttp);
                    CleartextEndpoints.applyTlsSettings(httpHandlerBuilder, directJwksEndpoint, tlsSettings);
                    jwksHttpHandler = httpHandlerBuilder.build();

                    // Check for insecure HTTP protocol
                    URI uri = jwksHttpHandler.getUri();
                    if ("http".equalsIgnoreCase(uri.getScheme())) {
                        LOGGER.warn(TransportLogMessages.WARN.INSECURE_HTTP_JWKS, uri.toString());
                    }
                } catch (IllegalArgumentException | IllegalStateException e) {
                    LOGGER.warn(TransportLogMessages.WARN.INVALID_JWKS_URI);
                    throw new IllegalArgumentException("Invalid URL or HttpHandler configuration", e);
                }
            }

            if (refreshIntervalSeconds == 0) {
                // The host is configured, not received; it is escaped all the same, as every logged text is
                URI endpoint = jwksHttpHandler != null
                        ? jwksHttpHandler.getUri()
                        : configuredWellKnownConfig.getHttpHandler().getUri();
                LOGGER.warn(TransportLogMessages.WARN.JWKS_REFRESH_SWITCHED_OFF,
                        ErrorTextSanitizer.sanitize(String.valueOf(endpoint.getHost())));
            }

            // Validate issuer requirement
            if (configuredWellKnownConfig == null && jwksHttpHandler != null && issuerIdentifier == null) {
                throw new IllegalArgumentException("Issuer identifier is mandatory when using direct JWKS configuration");
            }

            // For well-known, a configured identifier is checked against the discovered one. An omitted
            // identifier is left to the caller: IssuerConfig propagates its own identifier via
            // withIssuerIdentifier(...), while standalone use falls back to the discovered issuer.

            EgressPolicy.EgressPolicyBuilder egressPolicyBuilder = EgressPolicy.builder()
                    .allowLoopback(allowLoopbackEgress);
            for (String allowedHost : allowedEgressHosts) {
                egressPolicyBuilder.allowedHost(allowedHost);
            }
            EgressPolicy resolvedEgressPolicy = egressPolicyBuilder.build();

            return new HttpJwksLoaderConfig(
                    refreshIntervalSeconds,
                    jwksHttpHandler,
                    configuredWellKnownConfig,
                    retryConfig,
                    scheduledExecutorService,
                    issuerIdentifier,
                    keyRotationGracePeriod,
                    maxRetiredKeySets,
                    resolvedParserConfig,
                    resolvedEgressPolicy,
                    tlsSettings,
                    maxStaleness,
                    unknownKidRefreshWindow,
                    initialLoadRetry);
        }

    }

}