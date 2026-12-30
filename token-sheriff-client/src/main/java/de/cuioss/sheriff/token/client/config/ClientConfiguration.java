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
package de.cuioss.sheriff.token.client.config;

import de.cuioss.sheriff.token.commons.transport.EgressHostValidator;
import de.cuioss.sheriff.token.commons.transport.EgressPolicy;
import de.cuioss.sheriff.token.commons.transport.EgressPolicy.HostResolver;
import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.NonNull;
import lombok.Singular;
import lombok.ToString;
import lombok.Value;
import org.jspecify.annotations.Nullable;

import javax.net.ssl.SSLContext;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable configuration describing how this confidential client talks to a single
 * OpenID Connect / OAuth 2.0 authorization server (AS).
 * <p>
 * A {@code ClientConfiguration} is a value object: it is created once (typically at
 * application start) and then shared, read-only, across all concurrent flows for that
 * issuer. Immutability makes it inherently thread-safe (satisfying {@code CLIENT-29}) — no
 * flow can mutate shared client state, so there is no cross-flow interference over the
 * configuration.
 * <p>
 * Only the fields needed to bootstrap discovery and client authentication are modelled here;
 * the parameters of one login (PKCE, {@code state}, {@code nonce}) are created per login, and the DPoP
 * proof key belongs to the {@code SenderConstraint} a flow is built with, which signs the proofs of all
 * its logins; neither is part of the shared configuration.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@Value
@Builder
public class ClientConfiguration {

    /** Default TCP connect timeout, in seconds, when the caller does not override it. */
    public static final int DEFAULT_CONNECT_TIMEOUT_SECONDS = 5;

    /**
     * Default read timeout, in seconds, when the caller does not override it; see
     * {@link #readTimeoutSeconds} for the phase it bounds.
     */
    public static final int DEFAULT_READ_TIMEOUT_SECONDS = 10;

    /**
     * Default byte ceiling for the OIDC discovery document, when the caller does not override it:
     * 64&nbsp;KiB. Sized for what a discovery document actually is — a stock Keycloak realm already
     * publishes upwards of 8&nbsp;KiB, and a document that enumerates a large
     * {@code claims_supported} / {@code scopes_supported} set grows well past that — while still
     * bounding the read so an unbounded response cannot be buffered.
     */
    public static final int DEFAULT_DISCOVERY_DOCUMENT_MAX_SIZE = 64 * 1024;

    /**
     * Default byte ceiling for one token, pushed authorization, userinfo or revocation answer, when the
     * caller does not override it: 128&nbsp;KiB. A token answer holds up to three tokens, each of which
     * may reach {@link #DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH}.
     */
    public static final int DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE = 128 * 1024;

    /**
     * Default ceiling, in characters, for one JSON string of such an answer, when the caller does not
     * override it: 32&nbsp;KiB, the size of the largest token the validation module reads, an encrypted
     * one.
     */
    public static final int DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH = 32 * 1024;

    /** The prefix of every scope-token rejection message {@link #validateScopes(List)} raises. */
    private static final String SCOPE_TOKEN_MESSAGE_PREFIX =
            "scopes must hold one scope-token per entry (RFC 6749 section 3.3)";

    /**
     * The authorization server's issuer identifier URL (for example
     * {@code https://issuer.example.com/realms/demo}). Discovery is performed against
     * {@code {issuer}/.well-known/openid-configuration}. Must not be {@code null}.
     * <p>
     * It must be an absolute {@code http(s)} URL with a host and without a query, a fragment or user
     * information (RFC 8414 section 2). A refusal is an {@link IllegalArgumentException} whose message
     * does not repeat the value.
     */
    String issuer;

    /**
     * The OAuth 2.0 {@code client_id} registered for this client at the AS. Must not be {@code null}.
     */
    String clientId;

    /**
     * The client secret, used by the shared-secret authentication methods
     * ({@link ClientAuthMethod#CLIENT_SECRET_BASIC} / {@link ClientAuthMethod#CLIENT_SECRET_POST}).
     * {@code null} for the key-based methods ({@link ClientAuthMethod#PRIVATE_KEY_JWT} /
     * {@link ClientAuthMethod#TLS_CLIENT_AUTH}), where no shared secret exists. A shared-secret method
     * without a secret is refused at construction with an {@link IllegalArgumentException}. The secret is
     * never placed in a URL and never logged — excluded from the Lombok-generated
     * {@code toString()} so an incidental {@code toString()} of the whole configuration (a debug
     * log, an assertion failure message) can never leak it.
     */
    @Nullable
    @ToString.Exclude
    String clientSecret;

    /**
     * The client authentication method this client presents to the AS token endpoint. Must not
     * be {@code null}.
     */
    ClientAuthMethod authMethod;

    /**
     * The OAuth 2.0 scopes this client requests, in request order. May be empty. The stored list
     * is immutable.
     */
    @Singular
    List<String> scopes;

    /**
     * The RFC 8707 resource indicators this client names on its requests, in request order. Empty by
     * default; the stored list is immutable.
     * <p>
     * Each entry is sent as its own {@code resource} parameter, in this order, on the authorization
     * request, the pushed authorization request, the authorization-code token request, the refresh
     * request and the client-credentials request. A per-call resource list replaces this list for that
     * call and is never merged with it. An empty list means no configured {@code resource} parameter is
     * sent; a call that passes a per-call resource list still sends that list.
     * <p>
     * Every entry is validated at construction by {@link ResourceIndicatorValidator} against this
     * configuration's own {@link #allowInsecureHttp}: an absolute {@code https} URI with a host, no
     * user-info and no fragment ({@code http} only with {@link #allowInsecureHttp}), printable ASCII without whitespace or
     * control characters, at most {@value ResourceIndicatorValidator#MAX_RESOURCES} entries and no
     * duplicate. A refusal is an {@link IllegalArgumentException} that never holds an entry; it names
     * the entry index when one entry is at fault.
     */
    @Singular
    List<String> resources;

    /**
     * The single, exact {@code redirect_uri} registered for the interactive
     * {@code authorization_code} flow, or {@code null} for non-interactive clients (for example a
     * pure {@code client_credentials} client). When present it is matched exactly — never by
     * prefix or pattern.
     * <p>
     * A value that is given must be an absolute URL with a host, without a fragment (RFC 6749 section
     * 3.1.2), without user information and without a control character, and {@code https} unless
     * {@link #allowInsecureHttp} is set, which allows {@code http} to any host. A refusal is an
     * {@link IllegalArgumentException} whose message starts with {@code redirectUri} and does not
     * repeat the value. The host is read as {@link java.net.URI} reads it, so a host name with an
     * underscore counts as no host; the same holds for the {@link #issuer}.
     */
    @Nullable
    String redirectUri;

    /**
     * Whether plaintext {@code http://} endpoints are permitted for discovery and back-channel
     * calls. Defaults to {@code false}, so a non-TLS issuer is rejected. Set to {@code true} only
     * for local test setups against a cleartext authorization server.
     * <p>
     * The flag does <strong>not</strong> relax the scheme check inside a discovery document: an
     * {@code https} issuer whose document advertises a non-{@code https} value for any endpoint the
     * client models and uses is refused regardless of this setting.
     */
    boolean allowInsecureHttp;

    /**
     * Whether TLS hostname verification is performed for every outbound discovery and back-channel
     * call. Defaults to {@code true}, so the certificate presented must match the host contacted.
     * <p>
     * Setting this to {@code false} relaxes <strong>hostname matching only</strong>: certificate chain
     * trust, expiry, and algorithm constraints all remain fully enforced, so an untrusted or expired
     * certificate is still rejected.
     * <p>
     * This field is mutually exclusive with {@link #sslContext}. The relaxation applies only to the
     * default-trust-store context the underlying HTTP handler derives, so a caller-supplied context
     * leaves nothing to relax; the constructor rejects the combination with an
     * {@link IllegalArgumentException}. When verification is disabled, trust material must therefore be
     * supplied through the JVM default trust store rather than per-client.
     * <p>
     * It is independent of {@link #allowInsecureHttp}, which governs the URL <em>scheme</em> rather than
     * certificate matching; the two axes may be set in any combination that does not also set
     * {@link #sslContext}.
     * <p>
     * <strong>Never set this to {@code false} in production.</strong> Disabling hostname verification
     * removes the guarantee that the certificate presented belongs to the host actually contacted, which
     * re-opens the man-in-the-middle vector that chain validation alone does not close. It exists for
     * local development and test topologies serving SAN-mismatched certificates.
     */
    @Builder.Default
    boolean verifyHostname = true;

    /**
     * The TCP connect timeout, in seconds, applied to every outbound discovery and back-channel call.
     * Defaults to {@value #DEFAULT_CONNECT_TIMEOUT_SECONDS} seconds. Configurable so deployments behind
     * slow networks or in latency-sensitive paths can tune the transport rather than relying on a
     * hardcoded default (L15).
     */
    @Builder.Default
    int connectTimeoutSeconds = DEFAULT_CONNECT_TIMEOUT_SECONDS;

    /**
     * The read timeout, in seconds, applied to every outbound discovery and back-channel call as the
     * request timeout: cui-http 3.4's {@code HttpHandler.requestBuilder()} sets it through
     * {@code HttpRequest.Builder.timeout(Duration)}, and the JDK client fails the exchange with an
     * {@code HttpTimeoutException} when the response headers have not arrived within it. It bounds the
     * wait until the response headers arrive on JDK 21, 25 and 27. On JDK 21 and 25 the request timeout
     * was observed not to bound a body that stalls after the response headers; on JDK 27 it was observed
     * to, so such a call ends with the request-timeout failure or with the JDK's own {@code IOException}
     * for the body it cut short. The code therefore does not rely on the JDK for the body read: a whole
     * call, headers and body, is ended and cancelled after twice this timeout, and the body has a size bound,
     * the ceiling of the endpoint called — {@link #backChannelResponseMaxSize} for the token, PAR,
     * userinfo and revocation calls, {@link #discoveryDocumentMaxSize} for discovery. Defaults to
     * {@value #DEFAULT_READ_TIMEOUT_SECONDS} seconds. Configurable for the same reason as
     * {@link #connectTimeoutSeconds} (L15).
     */
    @Builder.Default
    int readTimeoutSeconds = DEFAULT_READ_TIMEOUT_SECONDS;

    /**
     * The maximum size, in bytes, of the authorization server's
     * {@code .well-known/openid-configuration} response, enforced during the read. Defaults to
     * {@value #DEFAULT_DISCOVERY_DOCUMENT_MAX_SIZE} bytes.
     * <p>
     * A discovery document is an unrelated artifact to a JWT payload and has its own size profile, so
     * it carries its own ceiling rather than borrowing the one of a JWT payload (8&nbsp;KiB), a bound an
     * ordinary Keycloak realm already exceeds. Exposing it here also gives an embedder facing
     * an unusually large document a deployment-side route that does not require a release.
     * <p>
     * Must be positive. Raising it widens how much of an authorization-server response is buffered;
     * keep it as tight as the deployment's actual documents allow.
     */
    @Builder.Default
    int discoveryDocumentMaxSize = DEFAULT_DISCOVERY_DOCUMENT_MAX_SIZE;

    /**
     * The per-client outbound TLS trust material, applied to every discovery and back-channel call this
     * client issues, or {@code null} to use the cui-http / JVM default truststore (the behaviour when the
     * field is not configured).
     * <p>
     * This is the client-side analogue of {@code HttpJwksLoaderConfig.sslContext()} on the validation
     * side, and it is the supported way to trust a private-CA or self-signed authorization server: the
     * trust is scoped to this one client instead of being forced onto the whole JVM through a
     * process-global {@code javax.net.ssl.trustStore} override.
     * <p>
     * Excluded from {@code toString()} and from the generated {@code equals}/{@code hashCode} — an
     * {@link SSLContext} has identity semantics and no useful string form, mirroring how
     * {@code HttpJwksLoaderConfig} excludes its {@code HttpHandler}. Two configurations that differ only
     * in their {@code sslContext} therefore remain equal.
     * <p>
     * <strong>Reload consequence of that exclusion:</strong> a configuration diff cannot see a trust
     * rotation. Rebuilding this configuration with a new {@code SSLContext} and otherwise identical
     * values compares {@code equal} to the previous one, so the common
     * {@code if (!newConfig.equals(current)) rebuild()} reload idiom will not rebuild and the engine
     * keeps validating against the retired trust anchor until the process restarts. Trigger the rebuild
     * on the rotation event itself rather than on a configuration diff.
     * <p>
     * <strong>The supplied context MUST perform full certificate-chain validation.</strong> It is
     * applied verbatim — a trust-all {@code TrustManager} silently disables server authentication for
     * every credential-bearing back-channel request. This field narrows trust to a known CA; it is not
     * a mechanism for skipping verification.
     * <p>
     * <strong>Scope:</strong> this covers the calls the client engine issues (discovery, token,
     * userinfo, revocation, PAR). JWKS retrieval for token validation runs through
     * {@code HttpJwksLoaderConfig} and carries its own independent {@code sslContext()}, which must be
     * configured alongside this one against a private-CA authorization server.
     */
    @Nullable
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    SSLContext sslContext;

    /**
     * Whether a refresh whose granted scope is <em>broader</em> than the requested scope is refused.
     * Defaults to {@code false}.
     * <p>
     * <strong>Default (lenient, {@code false}):</strong> a broadened grant is accepted, logged at
     * {@code WARN}, and surfaced on {@code RotationResult} as {@code scopeDelta=BROADENED} with the
     * raw {@code grantedScope}, so the calling application can act on the delta. This is the correct
     * default: RFC 6749 §3.3 permits an authorization server to grant a scope other than the one
     * requested provided it discloses the result, several major authorization servers canonicalise or
     * expand scope sets as a matter of course, and the resource server remains the enforcement point
     * for a claim that was never actually granted. Refusing by default would convert a benign server
     * quirk into a total authentication outage with no attacker in the loop.
     * <p>
     * <strong>Strict ({@code true}):</strong> a broadened grant raises
     * {@code ClientProtocolException} and no result is produced. Enable this <em>only</em> against an
     * authorization server known not to canonicalise or expand scope sets — the outage risk above is
     * real and falls entirely on the deployment that opts in. Its only profile precedent is FAPI 1.0
     * Part 1 §5.2.3(10), an authorization-code-response rule that FAPI 2.0 dropped.
     * <p>
     * The flag changes nothing else: a <em>narrowed</em> grant is accepted and {@code WARN}-logged in
     * both postures, and an equal or absent granted scope is accepted silently in both. Reconciliation
     * is skipped entirely when {@link #getScopes()} is empty, since no scope was requested and there is
     * no baseline to compare against.
     *
     * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-3.3">RFC 6749 §3.3 - Access Token Scope</a>
     */
    @Builder.Default
    boolean strictScopeReconciliation = false;

    /**
     * The origin ({@code scheme://host[:port]}) the client uses to <em>reach</em> the authorization
     * server on the back channel, or {@code null} to contact every endpoint at the URL the
     * authorization server advertised (the behaviour when the field is not configured).
     * <p>
     * It exists for split-horizon deployments, where the issuer identity is a public URL (for example
     * {@code https://idp.example.com/realms/demo}) but this client can only reach the authorization
     * server under an internal address (for example {@code http://keycloak:8080}).
     * <p>
     * <strong>Mapping rule:</strong> every back-channel call — discovery, token, PAR, userinfo and
     * revocation — whose advertised endpoint URL has the same origin as {@link #issuer} (compared on
     * lower-cased scheme, lower-cased host and effective port, so {@code https://idp} and
     * {@code https://idp:443} are equal) is sent to this origin instead, with the raw path and raw query
     * kept verbatim. An endpoint advertised on any other origin is contacted unchanged. The target is
     * derived from configuration alone — neither the request nor the authorization server's discovery
     * data can steer a call to a third origin.
     * <p>
     * <strong>Identity is unaffected:</strong> {@link #issuer} stays the issuer identifier, and every
     * exact-match check against it (the discovery document {@code issuer}, the token {@code iss}), the
     * published provider metadata and the front-channel authorization and end-session URLs keep the
     * advertised public values.
     * <p>
     * <strong>DPoP proofs name the URL actually contacted:</strong> a DPoP proof's {@code htu} is the
     * target URI of the request it is attached to (RFC 9449 §4.2), so on a mapped call it carries this
     * back-channel origin with the advertised path, not the advertised public URL.
     * <p>
     * <strong>Transport policy follows the contacted host:</strong> the host-address
     * {@link #getEgressPolicy() egress policy}, {@link #allowInsecureHttp},
     * {@link #verifyHostname} and {@link #sslContext} are evaluated against the back-channel origin. A
     * back-channel origin on an internal address (a container service name resolving to a private
     * network, for example) is therefore refused unless its host is listed in
     * {@link #allowedEgressHosts} — or, for a loopback origin, {@link #allowLoopbackEgress} is set. Likewise
     * an {@code http://} back-channel origin requires {@link #allowInsecureHttp}, and the certificate the
     * back-channel host presents must match that host and be trusted. The issuer-scheme check at
     * discovery is the one exception: it still applies to the configured {@link #issuer}, so an
     * {@code http://} issuer requires {@link #allowInsecureHttp} even when the back-channel origin is
     * {@code https://}.
     * <p>
     * <strong>Scope:</strong> the validation-side JWKS URL ({@code HttpJwksLoaderConfig}) is configured
     * separately and is not rewritten by this setting.
     * <p>
     * When present it must be a well-formed absolute {@code http}/{@code https} URL with a host and
     * nothing beyond the origin — no user-info, no path, no query and no fragment. A single trailing
     * {@code /} is accepted and normalised away, so the stored value never ends with {@code /}.
     */
    @Nullable
    String backChannelOrigin;

    /**
     * Whether the host-address egress policy permits a back-channel endpoint whose host resolves to a
     * loopback address. Defaults to {@code false}.
     * <p>
     * Every discovery and back-channel call passes the client's own {@link #getEgressPolicy() egress
     * policy} on the URL actually contacted, which by default refuses loopback, link-local (including the
     * cloud-metadata range), site-local, unique-local, carrier-grade NAT, wildcard, broadcast and
     * multicast addresses. Setting this to {@code true} lifts the loopback refusal only — every other
     * range stays refused. It exists for local development and tests against an authorization server on
     * {@code localhost}; it is a named input, never an implicit test mode, and it mirrors the
     * {@code allowLoopbackEgress} input on the validation side.
     */
    boolean allowLoopbackEgress;

    /**
     * Host names the host-address egress policy lets through without any address-range check, matched
     * case-insensitively. Empty by default. The stored list is immutable.
     * <p>
     * An entry bypasses the range check entirely, so it is how a deployment reaches an authorization
     * server it deliberately runs on an internal address — for example a container service name used as
     * {@link #backChannelOrigin}. Scope it narrowly: an entry is trusted wherever it appears, including
     * in an endpoint the authorization server advertised. It mirrors the {@code allowedEgressHost} input
     * on the validation side.
     * <p>
     * Every entry must be a bare host exactly as {@link URI#getHost()} reports it — an ASCII host name, a
     * dotted IPv4 literal, or an IPv6 literal, bare ({@code ::1}) or bracketed ({@code [::1]}); a bare
     * IPv6 entry matches the bracketed host of a contacted URL. A {@code null}, blank or port-carrying
     * entry ({@code host:8080}, {@code [::1]:443}), and any entry carrying whitespace, control or
     * non-ASCII characters or URL syntax, is refused at construction with an
     * {@link IllegalArgumentException} that names the entry index but never the entry. Entries are not
     * trimmed. An admitted entry is stored in the canonical form
     * {@link EgressHostValidator#requireBareHost(String)} returns — lower-case, a bare IPv6 literal in
     * brackets — so {@code Keycloak} is stored as {@code keycloak} and {@code ::1} as {@code [::1]}.
     */
    @Singular
    List<String> allowedEgressHosts;

    /**
     * The host resolver the host-address egress policy uses to resolve a contacted host, or
     * {@code null} for the default {@link java.net.InetAddress#getAllByName(String)}.
     * <p>
     * It decides only what the egress check <em>sees</em>; the HTTP client still resolves the host on its
     * own when it connects. It exists so the policy can be exercised deterministically (a test maps a
     * reachable host onto a disallowed address) and for deployments that route resolution through a
     * custom resolver. Excluded from {@code toString()} and from the generated
     * {@code equals}/{@code hashCode}, like {@link #sslContext}: a resolver has identity semantics.
     */
    @Nullable
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    HostResolver egressHostResolver;

    /**
     * Whether an authorization response without the RFC 9207 {@code iss} parameter is refused, also when
     * the provider's metadata does not announce {@code authorization_response_iss_parameter_supported}
     * ({@code CLIENT-40}). Defaults to {@code false}.
     * <p>
     * Without it, whether a missing {@code iss} is refused is decided by the document of the provider that
     * is asked, which in a mix-up attack is the hostile one. An application that offers several providers,
     * all of which send {@code iss}, sets this on each of its configurations. Set against a provider that
     * does not send {@code iss}, it refuses every login.
     */
    boolean requireIssuerInCallback;

    /**
     * The maximum size, in bytes, of one answer of the token, pushed authorization, userinfo or
     * revocation endpoint, enforced during the read ({@code CLIENT-41}). Defaults to
     * {@value #DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE} bytes. An answer above it is refused with this
     * limit in the message; a token answer refused this way was already redeemed.
     * <p>
     * Must be positive. The value is the amount of memory one answer may take, so keep it as low as the
     * tokens of the deployment allow.
     */
    @Builder.Default
    int backChannelResponseMaxSize = DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE;

    /**
     * The maximum length, in characters, of one JSON string of such an answer: of one token, above all
     * ({@code CLIENT-41}). Defaults to {@value #DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH} characters. Raise
     * it for an authorization server whose access or ID tokens are longer, as with many roles or groups.
     * <p>
     * Must be positive. A value above {@link #backChannelResponseMaxSize} has no effect, since the body
     * limit applies first.
     */
    @Builder.Default
    int backChannelStringMaxLength = DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH;

    /**
     * All-args constructor invoked by the Lombok-generated builder. It validates the configuration at
     * construction so a malformed client can never be built and later fail obscurely on the wire:
     * {@code issuer} and {@code clientId} must be non-blank, {@code issuer} must be a well-formed
     * absolute {@code http}/{@code https} URL with a host and without a query, a fragment or user
     * information, a shared-secret {@code authMethod} must come with a {@code clientSecret}, a
     * {@code redirectUri} that is given must be an absolute {@code https} URL with a host and without
     * a fragment, user information or a control character ({@code http} only with
     * {@link #allowInsecureHttp}), the size limits must be positive, every {@code scope} must be a single
     * RFC 6749 §3.3 scope-token (see {@link #validateScopes(List)}; a {@code null} scope would otherwise
     * serialise as the literal {@code "null"} in the {@code scope} request parameter), every
     * {@code resources} entry must be an RFC 8707 resource indicator accepted by
     * {@link ResourceIndicatorValidator} against this configuration's {@code allowInsecureHttp}, a
     * provided {@code backChannelOrigin} must be a bare
     * absolute {@code http}/{@code https} origin, and every {@code allowedEgressHosts} entry must be a
     * bare host without a port (see {@link EgressHostValidator}). This mirrors {@code PostLogoutRedirectValidator}, which validates every entry
     * it accepts (L14).
     *
     * @throws IllegalArgumentException if any field is blank, malformed, or otherwise invalid
     */
    // S107 (too many parameters) is unavoidable here: Lombok's @Builder generates a call to this
    // all-args constructor with one argument per field, so its arity is fixed by the field count.
    // Collapsing the fields into a parameter object would break that generated call; this constructor
    // exists solely to add construction-time validation (L14) to the builder path.
    @SuppressWarnings("java:S107")
    ClientConfiguration(@NonNull String issuer, @NonNull String clientId, @Nullable String clientSecret,
            @NonNull ClientAuthMethod authMethod, List<String> scopes, List<String> resources,
            @Nullable String redirectUri,
            boolean allowInsecureHttp, boolean verifyHostname, int connectTimeoutSeconds, int readTimeoutSeconds,
            int discoveryDocumentMaxSize, @Nullable SSLContext sslContext,
            boolean strictScopeReconciliation, @Nullable String backChannelOrigin, boolean allowLoopbackEgress,
            List<String> allowedEgressHosts, @Nullable HostResolver egressHostResolver,
            boolean requireIssuerInCallback, int backChannelResponseMaxSize, int backChannelStringMaxLength) {
        this.issuer = requireNonBlank(issuer, "issuer");
        validateIssuerUrl(this.issuer);
        this.clientId = requireNonBlank(clientId, "clientId");
        this.authMethod = Objects.requireNonNull(authMethod, "authMethod must not be null");
        this.clientSecret = validateClientSecret(clientSecret, this.authMethod);
        this.scopes = validateScopes(scopes);
        this.resources = ResourceIndicatorValidator.validateResources(resources, allowInsecureHttp);
        this.redirectUri = validateRedirectUri(redirectUri, allowInsecureHttp);
        this.allowInsecureHttp = allowInsecureHttp;
        this.connectTimeoutSeconds = requirePositive(connectTimeoutSeconds, "connectTimeoutSeconds");
        this.readTimeoutSeconds = requirePositive(readTimeoutSeconds, "readTimeoutSeconds");
        this.discoveryDocumentMaxSize = requirePositive(discoveryDocumentMaxSize, "discoveryDocumentMaxSize");
        // Fail fast here rather than at the first token exchange. BackChannelHttp's validatedHandler
        // applies a caller-supplied sslContext inside an exception handler that rewraps the failure
        // as a TransportException, so without this guard an incompatible configuration would build
        // cleanly and only surface later as a transport failure rather than the configuration error
        // it actually is.
        if (sslContext != null && !verifyHostname) {
            throw new IllegalArgumentException(
                    "verifyHostname(false) cannot be combined with sslContext(...). The hostname relaxation applies "
                            + "only to the default-trust-store context the HTTP handler derives, so a caller-supplied "
                            + "context leaves nothing to relax. Either drop sslContext(...) and supply trust through "
                            + "the JVM default trust store, or keep verifyHostname(true).");
        }
        this.verifyHostname = verifyHostname;
        // No validation: null means "use the cui-http / JVM default truststore", the unconfigured default.
        this.sslContext = sslContext;
        // No validation: a boolean has no invalid value.
        this.strictScopeReconciliation = strictScopeReconciliation;
        this.backChannelOrigin = validateBackChannelOrigin(backChannelOrigin);
        // No validation: a boolean has no invalid value.
        this.allowLoopbackEgress = allowLoopbackEgress;
        this.allowedEgressHosts = validateAllowedEgressHosts(allowedEgressHosts);
        // No validation: null selects the default resolver.
        this.egressHostResolver = egressHostResolver;
        // No validation: a boolean has no invalid value.
        this.requireIssuerInCallback = requireIssuerInCallback;
        this.backChannelResponseMaxSize = requirePositive(backChannelResponseMaxSize, "backChannelResponseMaxSize");
        this.backChannelStringMaxLength = requirePositive(backChannelStringMaxLength, "backChannelStringMaxLength");
    }

    /**
     * Builds the host-address egress policy every discovery and back-channel call of this client passes
     * on the URL actually contacted: the commons {@link EgressPolicy}, secure by default, relaxed only by
     * {@link #allowLoopbackEgress} and {@link #getAllowedEgressHosts()}. Each call returns a fresh
     * instance owned by this client, never the validation transport's.
     *
     * @return the egress policy derived from this configuration; never {@code null}
     */
    public EgressPolicy getEgressPolicy() {
        EgressPolicy.EgressPolicyBuilder builder = EgressPolicy.builder().allowLoopback(allowLoopbackEgress);
        allowedEgressHosts.forEach(builder::allowedHost);
        if (egressHostResolver != null) {
            builder.resolver(egressHostResolver);
        }
        return builder.build();
    }

    /**
     * Every allow-listed host must be a bare host as decided by {@link EgressHostValidator#refusal(String)}:
     * a {@code null}, blank or port-carrying entry would match no contacted host and only hide a
     * misconfiguration.
     * <p>
     * A refusal names the zero-based entry index and the validator's fixed reason, never the entry itself,
     * so an untrusted or control-character-bearing value can never reach an exception message and from
     * there a log. Each admitted entry is stored in the canonical form
     * {@link EgressHostValidator#requireBareHost(String)} returns — lower-case, a bare IPv6 literal in
     * brackets — the form {@link EgressPolicy}, {@code WellKnownConfig} and {@code HttpJwksLoaderConfig}
     * store, so {@link #getAllowedEgressHosts()}, {@code equals} and {@code toString} show that form and two
     * configurations whose entries differ only in letter case or in the optional brackets of a bare IPv6
     * literal are equal; other spellings of one IPv6 address stay distinct.
     *
     * @param allowedEgressHosts the configured allow-list; must not be {@code null}
     * @return an immutable list of the canonical forms, in the configured order
     * @throws NullPointerException     if {@code allowedEgressHosts} is {@code null}
     * @throws IllegalArgumentException if an entry is not a bare host
     */
    private static List<String> validateAllowedEgressHosts(List<String> allowedEgressHosts) {
        Objects.requireNonNull(allowedEgressHosts, "allowedEgressHosts must not be null");
        List<String> canonical = new ArrayList<>(allowedEgressHosts.size());
        int index = 0;
        for (String host : allowedEgressHosts) {
            Optional<String> refusal = EgressHostValidator.refusal(host);
            if (refusal.isPresent()) {
                throw new IllegalArgumentException(
                        "allowedEgressHosts entry %d is refused: %s".formatted(index, refusal.get()));
            }
            canonical.add(EgressHostValidator.requireBareHost(host));
            index++;
        }
        return List.copyOf(canonical);
    }

    /**
     * A client secret is optional (it is {@code null} for the key-based methods), but a
     * <em>provided</em> secret must carry an actual value: a blank/whitespace-only secret is a
     * misconfiguration that would otherwise be wired through the shared-secret auth strategies and
     * fail only later at the token endpoint. A blank secret is rejected; an absent ({@code null})
     * secret is preserved.
     */
    private static @Nullable String validateClientSecret(@Nullable String clientSecret, ClientAuthMethod authMethod) {
        if (clientSecret != null && clientSecret.isBlank()) {
            throw new IllegalArgumentException("clientSecret must not be blank when provided");
        }
        if (clientSecret == null && authMethod.isSecretBased()) {
            throw new IllegalArgumentException("clientSecret must be set for the authentication method "
                    + authMethod.getMetadataValue());
        }
        return clientSecret;
    }

    private static int requirePositive(int value, String field) {
        if (value <= 0) {
            throw new IllegalArgumentException(field + " must be positive, but was: " + value);
        }
        return value;
    }

    private static String requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, field + " must not be null");
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value;
    }

    private static void validateIssuerUrl(String issuer) {
        // No message repeats the value, and no URISyntaxException is attached: an issuer can hold a
        // password in its user information, and the exception repeats its input.
        final URI uri;
        try {
            uri = new URI(issuer);
        } catch (URISyntaxException _) {
            throw new IllegalArgumentException("issuer must be a valid absolute URL");
        }
        String scheme = uri.getScheme();
        if (!uri.isAbsolute() || uri.getHost() == null
                || !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme))) {
            throw new IllegalArgumentException("issuer must be an absolute http(s) URL with a host");
        }
        // RFC 8414 section 2: an issuer has no query and no fragment. The well-known suffix is appended
        // to it, so either would end up in front of the suffix. User information would be sent along.
        if (uri.getRawQuery() != null || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException(
                    "issuer must not hold a query, a fragment or user information (RFC 8414 section 2)");
        }
    }

    /**
     * Checks a redirect URI that is given: an absolute URL with a host, without a fragment (RFC 6749
     * section 3.1.2), without user information and without a control character, and {@code https}
     * unless {@code allowInsecureHttp} is set. No message repeats the value.
     *
     * @return the value unchanged, or {@code null} when none is configured
     */
    private static @Nullable String validateRedirectUri(@Nullable String redirectUri, boolean allowInsecureHttp) {
        if (redirectUri == null) {
            return null;
        }
        if (redirectUri.isBlank() || redirectUri.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("redirectUri must not be blank or hold a control character");
        }
        final URI uri;
        try {
            uri = new URI(redirectUri);
        } catch (URISyntaxException _) {
            throw new IllegalArgumentException("redirectUri must be a valid absolute URL");
        }
        String scheme = uri.getScheme();
        boolean https = "https".equalsIgnoreCase(scheme);
        boolean allowedHttp = allowInsecureHttp && "http".equalsIgnoreCase(scheme);
        if (!uri.isAbsolute() || uri.getHost() == null || !(https || allowedHttp)) {
            throw new IllegalArgumentException("redirectUri must be an absolute https URL with a host"
                    + " (http only with allowInsecureHttp)");
        }
        if (uri.getRawFragment() != null) {
            throw new IllegalArgumentException("redirectUri must not hold a fragment (RFC 6749 section 3.1.2)");
        }
        // A password here would go to the provider, into the browser history and into toString().
        if (uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException("redirectUri must not hold user information");
        }
        return redirectUri;
    }

    /**
     * Validates a provided back-channel origin against {@link BackChannelOriginValidator} and
     * normalises it.
     * <p>
     * An absent ({@code null}) value is preserved. A provided value must be a bare absolute
     * {@code http}/{@code https} origin; a single trailing {@code /} is accepted and stripped.
     *
     * @param backChannelOrigin the configured back-channel origin, may be {@code null}
     * @return the normalised origin (without trailing {@code /}), or {@code null} when absent
     * @throws IllegalArgumentException with the validator's fixed refusal text if the value is not a
     *                                  bare http(s) origin
     */
    private static @Nullable String validateBackChannelOrigin(@Nullable String backChannelOrigin) {
        if (backChannelOrigin == null) {
            return null;
        }
        Optional<String> refusal = BackChannelOriginValidator.refusal(backChannelOrigin);
        if (refusal.isPresent()) {
            throw new IllegalArgumentException(refusal.get());
        }
        // An accepted origin carries no query or fragment and at most a single "/" as its path, so a
        // trailing "/" is exactly that path.
        if (backChannelOrigin.endsWith("/")) {
            return backChannelOrigin.substring(0, backChannelOrigin.length() - 1);
        }
        return backChannelOrigin;
    }

    /**
     * Validates that each configured entry is exactly one OAuth scope-token.
     * <p>
     * This is the shared scope-token rule of the client engine: it validates the configured
     * {@link #getScopes() scopes} and every per-call scope override (the authorization-request options
     * and the per-call refresh scopes), so a scope list is accepted or refused identically wherever it
     * enters.
     * <p>
     * Every entry must match the RFC 6749 §3.3 grammar
     * {@code scope-token = 1*( %x21 / %x23-5B / %x5D-7E )}: each character must be one of the code
     * points {@code 0x21}, {@code 0x23}–{@code 0x5B} or {@code 0x5D}–{@code 0x7E} — printable ASCII
     * except space, double quote ({@code "}) and backslash ({@code \}). Whitespace, every control
     * character (including {@code NUL} and {@code DEL}) and every non-ASCII character are therefore
     * refused, while {@code &}, {@code =}, {@code #}, {@code %}, {@code +} and {@code /} are accepted
     * and are percent-encoded when the scope parameter is serialised.
     * <p>
     * RFC 6749 §3.3 defines {@code scope} as a space-delimited list of individual scope-tokens, so a
     * request joins the configured entries with a single space. An entry carrying embedded whitespace
     * would go out as two or more scope-tokens while still counting as a single configured member,
     * which leaves the requested set and the wire representation disagreeing: granted-scope
     * reconciliation would then compare {@code {"read write"}} against the granted {@code {read,
     * write}} and misreport an exactly-as-requested grant as broadened. Rejecting the entry here keeps
     * the two in agreement, so no malformed scope list can reach the reconciliation logic at all.
     * <p>
     * A rejection message never echoes the rejected entry: it names the zero-based entry index, the
     * class of the offending character and its code point (for example {@code U+0022}), so a control
     * character such as {@code CR}, {@code LF} or {@code NUL} can never reach an exception message and
     * from there a log.
     *
     * @param scopes the scopes to validate; must not be {@code null} and must hold one scope-token per
     *               entry
     * @return an immutable copy of the validated scopes
     * @throws NullPointerException     if {@code scopes} is {@code null}
     * @throws IllegalArgumentException if an entry is {@code null} or blank, or holds a character outside
     *                                  the scope-token character set
     * @since 1.0
     * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-3.3">RFC 6749 §3.3</a>
     */
    public static List<String> validateScopes(List<String> scopes) {
        Objects.requireNonNull(scopes, "scopes must not be null");
        int index = 0;
        for (String scope : scopes) {
            if (scope == null || scope.isBlank()) {
                throw new IllegalArgumentException("scopes must not contain null or blank entries");
            }
            int offending = scope.codePoints()
                    .filter(codePoint -> !isScopeTokenCharacter(codePoint))
                    .findFirst()
                    .orElse(-1);
            if (offending != -1) {
                throw new IllegalArgumentException("%s, but entry %d holds a %s (U+%04X)".formatted(
                        SCOPE_TOKEN_MESSAGE_PREFIX, index, describeRejectedCharacter(offending), offending));
            }
            index++;
        }
        return List.copyOf(scopes);
    }

    /**
     * Whether a code point belongs to the RFC 6749 §3.3 scope-token character set
     * {@code %x21 / %x23-5B / %x5D-7E}.
     */
    private static boolean isScopeTokenCharacter(int codePoint) {
        return codePoint == 0x21 || (codePoint >= 0x23 && codePoint <= 0x5B)
                || (codePoint >= 0x5D && codePoint <= 0x7E);
    }

    /** Names the class of a code point outside the scope-token set, without rendering the character. */
    private static String describeRejectedCharacter(int codePoint) {
        if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
            return "whitespace character";
        }
        if (Character.isISOControl(codePoint)) {
            return "control character";
        }
        if (codePoint == '"') {
            return "double quote";
        }
        if (codePoint == '\\') {
            return "backslash";
        }
        return "non-ASCII character";
    }
}
