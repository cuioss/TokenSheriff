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
package de.cuioss.sheriff.token.client.quarkus.config;

/**
 * MicroProfile Config property keys for the Token-Sheriff OIDC/OAuth confidential client
 * ({@code CLIENT-28}). All keys share the {@value #PREFIX} prefix.
 * <p>
 * Configuration is read directly through MicroProfile {@code Config} (see {@link ClientConfigMapper})
 * rather than a {@code @ConfigMapping} interface — matching the {@code token-sheriff-validation-quarkus}
 * extension's deliberate choice to keep the configuration surface native-image-safe and to avoid
 * eager {@code @ConfigMapping} validation failing when the extension is on the classpath but the
 * application does not use the client. Every key is optional; a client is considered configured only
 * when both {@link #ISSUER} and {@link #CLIENT_ID} are present.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public final class ClientRuntimeConfig {

    private ClientRuntimeConfig() {
        // constants holder — never instantiated
    }

    /** The common prefix for all client properties. */
    public static final String PREFIX = "sheriff.client";

    /**
     * The authorization server's issuer identifier URL. Property: {@code sheriff.client.issuer}.
     * Required to enable the client.
     */
    public static final String ISSUER = PREFIX + ".issuer";

    /**
     * The OAuth 2.0 {@code client_id}. Property: {@code sheriff.client.client-id}. Required to enable
     * the client.
     */
    public static final String CLIENT_ID = PREFIX + ".client-id";

    /**
     * The client secret for the shared-secret authentication methods. Property:
     * {@code sheriff.client.client-secret}. Absent for the key-based methods. Never logged.
     */
    public static final String CLIENT_SECRET = PREFIX + ".client-secret";

    /**
     * The client authentication method, as the RFC 8414 {@code token_endpoint_auth_methods_supported}
     * value (for example {@code client_secret_basic}). Property: {@code sheriff.client.auth-method}.
     * Defaults to {@code client_secret_basic}.
     */
    public static final String AUTH_METHOD = PREFIX + ".auth-method";

    /**
     * The OAuth 2.0 scopes to request, as a comma-separated list. Property:
     * {@code sheriff.client.scopes}. May be empty.
     */
    public static final String SCOPES = PREFIX + ".scopes";

    /**
     * The RFC 8707 resource indicators this client names on its authorization and token requests, as a
     * comma-separated list. Property: {@code sheriff.client.resources}. Optional; empty by default. A
     * per-call list passed through the Java API replaces this one for that request, so with an empty
     * property a {@code resource} parameter is sent only where a call passes its own list.
     * <p>
     * The values are sent in the configured order, one {@code resource} parameter per entry. Each entry
     * must be an absolute {@code https} URI without user-info or fragment ({@code http} only when
     * {@link #ALLOW_INSECURE_HTTP} is {@code true}), the list may hold at most
     * {@value de.cuioss.sheriff.token.client.config.ResourceIndicatorValidator#MAX_RESOURCES} entries,
     * and no entry may repeat an earlier one. These rules are checked at application startup: a value
     * the engine would refuse fails the start with an {@link IllegalStateException} that names this
     * property (and the zero-based entry index when one entry is at fault), never the refused value.
     *
     * @see de.cuioss.sheriff.token.client.config.ClientConfiguration#getResources()
     */
    public static final String RESOURCES = PREFIX + ".resources";

    /**
     * The single exact {@code redirect_uri} for the interactive {@code authorization_code} flow.
     * Property: {@code sheriff.client.redirect-uri}. Absent for non-interactive clients.
     */
    public static final String REDIRECT_URI = PREFIX + ".redirect-uri";

    /**
     * Whether plaintext {@code http://} endpoints are permitted for discovery and back-channel calls.
     * Property: {@code sheriff.client.allow-insecure-http}. Defaults to {@code false}.
     * <p>
     * It does not relax the scheme check inside a discovery document: an {@code https} issuer whose
     * document advertises a non-{@code https} value for any endpoint the client models and uses is
     * refused regardless of this setting.
     */
    public static final String ALLOW_INSECURE_HTTP = PREFIX + ".allow-insecure-http";

    /**
     * Whether TLS hostname verification is enforced for this client's outbound calls. Property:
     * {@code sheriff.client.verify-hostname}. Defaults to {@code true}.
     * <p>
     * Client-wide — applies to every outbound discovery and back-channel call this client makes.
     * Setting it to {@code false} relaxes <strong>hostname matching only</strong>; certificate chain
     * trust, expiry, and algorithm constraints remain fully enforced. Never set it to {@code false}
     * in production. See {@link de.cuioss.sheriff.token.client.config.ClientConfiguration#isVerifyHostname()}
     * for the {@code SSLContext} mutual-exclusion constraint.
     *
     * @see de.cuioss.sheriff.token.client.config.ClientConfiguration#isVerifyHostname()
     * @see <a href=
     *      "https://github.com/cuioss/TokenSheriff/blob/main/doc/adr/0008-Adopt_the_upstream_cui-http_verifyHostname_knob_rather_than_a_local_trust_manager.adoc">ADR-0008
     *      - Adopt the upstream cui-http verifyHostname knob rather than a local trust manager</a>
     */
    public static final String VERIFY_HOSTNAME = PREFIX + ".verify-hostname";

    /**
     * The maximum size, in bytes, of the authorization server's discovery document. Property:
     * {@code sheriff.client.discovery-document-max-size}. Defaults to
     * {@link de.cuioss.sheriff.token.client.config.ClientConfiguration#DEFAULT_DISCOVERY_DOCUMENT_MAX_SIZE}.
     * Raise it only for an authorization server whose {@code .well-known/openid-configuration} exceeds
     * that ceiling.
     */
    public static final String DISCOVERY_DOCUMENT_MAX_SIZE = PREFIX + ".discovery-document-max-size";

    /**
     * The maximum size, in bytes, of one answer of the token, pushed authorization, userinfo or
     * revocation endpoint. Property: {@code sheriff.client.back-channel-response-max-size}. Defaults to
     * {@link de.cuioss.sheriff.token.client.config.ClientConfiguration#DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE}.
     */
    public static final String BACK_CHANNEL_RESPONSE_MAX_SIZE = PREFIX + ".back-channel-response-max-size";

    /**
     * The maximum length, in characters, of one JSON string of such an answer, which bounds the length of
     * one token. Property: {@code sheriff.client.back-channel-string-max-length}. Defaults to
     * {@link de.cuioss.sheriff.token.client.config.ClientConfiguration#DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH}.
     * Raise it for an authorization server whose tokens are longer.
     */
    public static final String BACK_CHANNEL_STRING_MAX_LENGTH = PREFIX + ".back-channel-string-max-length";

    /**
     * Whether a refresh whose granted scope is <em>broader</em> than the requested scope is refused.
     * Property: {@code sheriff.client.strict-scope-reconciliation}. Defaults to {@code false}.
     * <p>
     * At the default a broadened grant is accepted, {@code WARN}-logged and surfaced on
     * {@code RotationResult}; enabling this refuses it with a {@code ClientProtocolException}. Enable
     * it only against an authorization server known not to canonicalise or expand scope sets — see
     * {@link de.cuioss.sheriff.token.client.config.ClientConfiguration} for the outage trade-off this
     * opt-in carries.
     */
    public static final String STRICT_SCOPE_RECONCILIATION = PREFIX + ".strict-scope-reconciliation";

    /**
     * Whether an authorization response without the RFC 9207 {@code iss} parameter is refused, also when
     * the provider's metadata does not announce it ({@code CLIENT-40}). Property:
     * {@code sheriff.client.require-issuer-in-callback}. Defaults to {@code false}.
     * <p>
     * An application that offers several providers, all of which send {@code iss}, sets it for each.
     * Against a provider that does not send {@code iss} it refuses every login.
     */
    public static final String REQUIRE_ISSUER_IN_CALLBACK = PREFIX + ".require-issuer-in-callback";

    /**
     * The origin ({@code scheme://host[:port]}) under which this client reaches the authorization server
     * on the back channel, for split-horizon deployments where the issuer is a public URL the
     * application cannot reach. Property: {@code sheriff.client.back-channel-origin}. Optional; absent
     * by default, in which case every endpoint is contacted at its advertised URL.
     * <p>
     * Every back-channel call (discovery, token, PAR, userinfo, revocation) whose advertised endpoint
     * shares the issuer's origin is sent to this origin with its path and query kept, while the issuer,
     * the {@code iss} checks, the published metadata and the front-channel URLs stay unchanged.
     *
     * @see de.cuioss.sheriff.token.client.config.ClientConfiguration#getBackChannelOrigin()
     */
    public static final String BACK_CHANNEL_ORIGIN = PREFIX + ".back-channel-origin";

    /**
     * Whether the host-address egress policy permits a discovery or back-channel endpoint whose host
     * resolves to a loopback address. Property: {@code sheriff.client.allow-loopback-egress}. Defaults to
     * {@code false}.
     * <p>
     * Every call this client makes is checked on the URL actually contacted, and by default an endpoint
     * resolving to a loopback, link-local (cloud-metadata), site-local, unique-local, carrier-grade NAT,
     * wildcard, broadcast or multicast address is refused. Setting this to {@code true} lifts the
     * loopback refusal only; it is meant for local development, never production.
     *
     * @see de.cuioss.sheriff.token.client.config.ClientConfiguration#isAllowLoopbackEgress()
     */
    public static final String ALLOW_LOOPBACK_EGRESS = PREFIX + ".allow-loopback-egress";

    /**
     * Host names the host-address egress policy lets through without any address-range check, as a
     * comma-separated list. Property: {@code sheriff.client.allowed-egress-hosts}. Empty by default.
     * <p>
     * List the host of an authorization server the deployment deliberately reaches on an internal
     * address — typically the host of {@link #BACK_CHANNEL_ORIGIN}, which the egress policy otherwise
     * refuses when it resolves to a private network. Scope it narrowly: a listed host is trusted wherever
     * it appears, including in an endpoint the authorization server advertised.
     * <p>
     * Each entry is a bare host name exactly as the URL host reads — an ASCII host name, a dotted IPv4
     * literal, or an IPv6 literal, bare ({@code ::1}) or bracketed ({@code [::1]}) — never with a port. An
     * entry carrying a port ({@code keycloak:8080}, {@code [::1]:443}) or surrounding whitespace is refused
     * when the client configuration is built, with an {@link IllegalArgumentException} that names the entry
     * index but not the entry. Entries are not trimmed, and empty CSV elements are dropped by the
     * configuration reader before the rule runs.
     *
     * @see de.cuioss.sheriff.token.client.config.ClientConfiguration#getAllowedEgressHosts()
     */
    public static final String ALLOWED_EGRESS_HOSTS = PREFIX + ".allowed-egress-hosts";

    /**
     * The common prefix for the opt-in discovery cache properties.
     * <p>
     * Every value rule stated on the discovery cache properties below is checked at application
     * startup, before the first resolution: a value that does not parse as a {@code Duration}, or that
     * breaks its rule, fails the start with an {@link IllegalStateException} naming the property. The
     * rules are those of
     * {@link de.cuioss.sheriff.token.client.discovery.CachingDiscoveryResolver#checkSettings}.
     */
    public static final String DISCOVERY_CACHE_PREFIX = PREFIX + ".discovery-cache";

    /**
     * Whether the opt-in discovery cache is enabled. Property:
     * {@code sheriff.client.discovery-cache.enabled}. Defaults to {@code false}.
     * <p>
     * When {@code true}, a {@link de.cuioss.sheriff.token.client.discovery.CachingDiscoveryResolver}
     * bean is available and {@link #DISCOVERY_CACHE_TTL} is required. It must be {@code true} for an
     * application that injects {@code CachingDiscoveryResolver} (directly or through {@code Instance},
     * {@code Provider} or {@code InjectableInstance}); otherwise the deployment fails at startup. When
     * it is not {@code true}, every other {@code sheriff.client.discovery-cache.*} property is an
     * orphan and fails application startup rather than being silently ignored. The plain
     * {@link de.cuioss.sheriff.token.client.discovery.DiscoveryResolver} bean is unchanged either way.
     */
    public static final String DISCOVERY_CACHE_ENABLED = DISCOVERY_CACHE_PREFIX + ".enabled";

    /**
     * How long a resolved discovery document is served without a refresh, as a {@code Duration}.
     * Property: {@code sheriff.client.discovery-cache.ttl}. No default: required when
     * {@link #DISCOVERY_CACHE_ENABLED} is {@code true}, and an orphan that fails startup when it is
     * not. Must be positive and at most 365 days; checked at startup.
     */
    public static final String DISCOVERY_CACHE_TTL = DISCOVERY_CACHE_PREFIX + ".ttl";

    /**
     * How long past its time to live the last resolved document is still served while refreshes fail,
     * as a {@code Duration}. Property: {@code sheriff.client.discovery-cache.grace-period}. Defaults to
     * {@code PT0S} (fail closed at TTL expiry). An orphan that fails startup unless
     * {@link #DISCOVERY_CACHE_ENABLED} is {@code true}. Must not be negative and at most 365 days;
     * checked at startup.
     */
    public static final String DISCOVERY_CACHE_GRACE_PERIOD = DISCOVERY_CACHE_PREFIX + ".grace-period";

    /**
     * The minimum time between a failed refresh and the next refresh attempt, as a {@code Duration}.
     * Property: {@code sheriff.client.discovery-cache.min-refresh-interval}. Defaults to {@code PT0S}
     * (retry on the next call). An orphan that fails startup unless {@link #DISCOVERY_CACHE_ENABLED}
     * is {@code true}. Must not be negative and at most 365 days; checked at startup.
     */
    public static final String DISCOVERY_CACHE_MIN_REFRESH_INTERVAL = DISCOVERY_CACHE_PREFIX + ".min-refresh-interval";

    /**
     * The upper bound of the random amount by which each freshness window is shortened, as a
     * {@code Duration}. Property: {@code sheriff.client.discovery-cache.jitter}. Defaults to
     * {@code PT0S} (no jitter). An orphan that fails startup unless {@link #DISCOVERY_CACHE_ENABLED} is
     * {@code true}. Must not be negative and must be smaller than {@link #DISCOVERY_CACHE_TTL}; checked
     * at startup.
     */
    public static final String DISCOVERY_CACHE_JITTER = DISCOVERY_CACHE_PREFIX + ".jitter";
}
