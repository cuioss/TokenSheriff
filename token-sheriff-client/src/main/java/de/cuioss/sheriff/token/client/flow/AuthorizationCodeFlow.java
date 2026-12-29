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

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.internal.EndpointQuery;
import de.cuioss.sheriff.token.client.internal.FormEncoder;
import de.cuioss.sheriff.token.client.internal.ProviderBinding;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Drives the interactive OpenID Connect {@code authorization_code} flow with PKCE {@code S256}
 * (RFC 6749 §4.1 / RFC 7636 / OIDC Core).
 * <p>
 * The flow has two halves bridged by the relying party's session:
 * <ol>
 *   <li>{@link #authorize(ProviderMetadata)} mints a {@link FlowContext} (fresh {@code state},
 *       {@code nonce}, PKCE) and returns the authorization URL to redirect the user to;</li>
 *   <li>{@link #exchange(ProviderMetadata, FlowContext, CallbackParameters, ClientAuthentication)}
 *       validates the callback, redeems the code at the token endpoint with the PKCE verifier and
 *       client authentication, and validates the returned access token and ID token (binding the ID
 *       token's {@code nonce} to the flow and, per OIDC Core §3.1.3.6, its {@code at_hash} to the
 *       returned access token).</li>
 * </ol>
 * Two further entry points start the flow with per-call {@link AuthorizationRequestOptions}:
 * <ul>
 *   <li>{@link #authorize(ProviderMetadata, AuthorizationRequestOptions)} builds the front-channel URL
 *       with the options applied;</li>
 *   <li>{@link #authorizePushed(ProviderMetadata, ClientAuthentication, AuthorizationRequestOptions)}
 *       pushes the parameters to the RFC 9126 PAR endpoint and returns a URL that carries only
 *       {@code client_id} and the issued {@code request_uri}. It is refused with a
 *       {@link PushedAuthorizationEndpointMissingException} when the AS advertises no PAR endpoint; there
 *       is no fallback to a front-channel request.</li>
 * </ul>
 * {@code response_mode=form_post} stays the default on every entry point. {@link ResponseMode#QUERY}
 * is an explicit opt-in that re-opens {@code T-URL-LEAK} and leaves the mitigation to the caller.
 * <p>
 * <strong>Resource indicators (RFC 8707):</strong> every entry point names the effective resources —
 * the per-call {@link AuthorizationRequestOptions#getResources() resources}, else the configured ones —
 * as {@code resource} parameters on the authorization URL or the pushed request, and records them on the
 * minted {@link FlowContext}; {@link #exchange} sends the recorded list on the authorization-code token
 * request (the configured list for a context that records none, as one a caller built itself does; a
 * {@link StepUpHandler} context records its own). With no resource the flow calls the existing entry
 * points unchanged.
 * <p>
 * Only validated tokens are returned — a successful HTTP exchange alone is never trusted
 * ({@code CLIENT-20}).
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-4.1">RFC 6749 §4.1 - Authorization Code Grant</a>
 */
public class AuthorizationCodeFlow {

    private static final CuiLogger LOGGER = new CuiLogger(AuthorizationCodeFlow.class);

    private static final String PARAM_GRANT_TYPE = "grant_type";
    private static final String GRANT_AUTHORIZATION_CODE = "authorization_code";
    private static final String PARAM_CODE = "code";
    private static final String PARAM_REDIRECT_URI = "redirect_uri";
    private static final String PARAM_CODE_VERIFIER = "code_verifier";
    private static final String PARAM_CLIENT_ID = "client_id";
    private static final String PARAM_REQUEST_URI = "request_uri";
    private static final String MSG_METADATA_NULL = "metadata must not be null";
    private static final String SCOPE_OPENID = "openid";

    private final ClientConfiguration configuration;
    private final TokenEndpointClient tokenEndpointClient;
    private final TokenValidationBridge accessTokenBridge;
    private final IdTokenValidationBridge idTokenBridge;
    private final IssValidator issValidator;
    private final AuthorizationRequestBuilder authorizationRequestBuilder;
    private final CallbackHandler callbackHandler;
    @Nullable
    private final SenderConstraint senderConstraint;
    private final ParClient parClient;

    /**
     * Creates a flow with a default {@link IssValidator}, {@link AuthorizationRequestBuilder}, and
     * {@link CallbackHandler}.
     *
     * @param configuration       the client configuration; must not be {@code null}
     * @param tokenEndpointClient the token-endpoint transport; must not be {@code null}
     * @param accessTokenBridge   the access-token validation bridge; must not be {@code null}
     * @param idTokenBridge       the ID-token validation bridge; must not be {@code null}
     */
    public AuthorizationCodeFlow(ClientConfiguration configuration, TokenEndpointClient tokenEndpointClient,
            TokenValidationBridge accessTokenBridge, IdTokenValidationBridge idTokenBridge) {
        this(configuration, tokenEndpointClient, accessTokenBridge, idTokenBridge, new IssValidator(),
                new AuthorizationRequestBuilder(), new CallbackHandler(), null);
    }

    /**
     * Creates a flow with an explicit {@link IssValidator} and default {@link AuthorizationRequestBuilder}
     * / {@link CallbackHandler}.
     * <p>
     * When {@code senderConstraint} is supplied, the initial code redemption is DPoP/mTLS-bound so the
     * issued access token is confirmed to the proof key ({@code CLIENT-11}); {@code null} preserves the
     * plain-bearer redemption.
     *
     * @param configuration       the client configuration; must not be {@code null}
     * @param tokenEndpointClient the token-endpoint transport; must not be {@code null}
     * @param accessTokenBridge   the access-token validation bridge; must not be {@code null}
     * @param idTokenBridge       the ID-token validation bridge; must not be {@code null}
     * @param issValidator        the RFC 9207 issuer mix-up validator; must not be {@code null}
     * @param senderConstraint    the DPoP/mTLS sender-constraint to attach to the code exchange, or
     *                            {@code null} for a plain bearer redemption
     */
    public AuthorizationCodeFlow(ClientConfiguration configuration, TokenEndpointClient tokenEndpointClient,
            TokenValidationBridge accessTokenBridge, IdTokenValidationBridge idTokenBridge,
            IssValidator issValidator, @Nullable SenderConstraint senderConstraint) {
        this(configuration, tokenEndpointClient, accessTokenBridge, idTokenBridge, issValidator,
                new AuthorizationRequestBuilder(),
                new CallbackHandler(Objects.requireNonNull(issValidator, "issValidator must not be null")),
                senderConstraint);
    }

    /**
     * Creates a flow with explicit collaborators.
     *
     * @param configuration               the client configuration; must not be {@code null}
     * @param tokenEndpointClient         the token-endpoint transport; must not be {@code null}
     * @param accessTokenBridge           the access-token validation bridge; must not be {@code null}
     * @param idTokenBridge               the ID-token validation bridge; must not be {@code null}
     * @param issValidator                the RFC 9207 issuer mix-up validator; must not be {@code null}
     * @param authorizationRequestBuilder the authorization-request builder; must not be {@code null}
     * @param callbackHandler             the callback handler; must not be {@code null}
     * @param senderConstraint            the DPoP/mTLS sender-constraint to attach to the code exchange,
     *                                    or {@code null} for a plain bearer redemption
     */
    // S107 (too many parameters) is unavoidable here: this is the explicit-collaborators constructor
    // that exposes every dependency for DI/testing; the two shorter overloads above delegate to it.
    // Collapsing the parameters into a parameter object would obscure, not reduce, the collaborators.
    @SuppressWarnings("java:S107")
    public AuthorizationCodeFlow(ClientConfiguration configuration, TokenEndpointClient tokenEndpointClient,
            TokenValidationBridge accessTokenBridge, IdTokenValidationBridge idTokenBridge,
            IssValidator issValidator, AuthorizationRequestBuilder authorizationRequestBuilder,
            CallbackHandler callbackHandler, @Nullable SenderConstraint senderConstraint) {
        this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
        this.tokenEndpointClient = Objects.requireNonNull(tokenEndpointClient, "tokenEndpointClient must not be null");
        this.accessTokenBridge = Objects.requireNonNull(accessTokenBridge, "accessTokenBridge must not be null");
        this.idTokenBridge = Objects.requireNonNull(idTokenBridge, "idTokenBridge must not be null");
        this.issValidator = Objects.requireNonNull(issValidator, "issValidator must not be null");
        this.authorizationRequestBuilder = Objects.requireNonNull(authorizationRequestBuilder,
                "authorizationRequestBuilder must not be null");
        this.callbackHandler = Objects.requireNonNull(callbackHandler, "callbackHandler must not be null");
        this.senderConstraint = senderConstraint;
        this.parClient = new ParClient(this.configuration);
    }

    /**
     * Starts the flow: mints a flow context and builds the authorization URL to redirect to.
     *
     * @param metadata the resolved provider metadata; must not be {@code null}
     * @return the authorization redirect (URL + flow context to persist)
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}
     * @throws de.cuioss.sheriff.token.commons.error.ClientProtocolException if the AS advertises no
     *         authorization endpoint or no PKCE {@code S256}
     */
    public AuthorizationRedirect authorize(ProviderMetadata metadata) {
        Objects.requireNonNull(metadata, MSG_METADATA_NULL);
        FlowContext context = mintContext(metadata, AuthorizationRequestOptions.DEFAULTS);
        String url = authorizationRequestBuilder.build(configuration, metadata, context);
        return new AuthorizationRedirect(url, context);
    }

    /**
     * Starts the flow with per-call options: mints a flow context and builds the authorization URL to
     * redirect to.
     * <p>
     * With {@link AuthorizationRequestOptions#DEFAULTS} the URL is the one
     * {@link #authorize(ProviderMetadata)} builds. {@link ResponseMode#QUERY} is an explicit opt-in: it
     * places {@code code}, {@code state} and {@code iss} in the redirect URL and re-opens
     * {@code T-URL-LEAK}, leaving the mitigation to the caller.
     *
     * @param metadata the resolved provider metadata; must not be {@code null}
     * @param options  the per-call options; must not be {@code null}
     * @return the authorization redirect (URL + flow context to persist)
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}, or a per-call resource is
     *                                  {@code http} and the configuration does not allow insecure http
     * @throws ClientProtocolException  if the AS advertises no authorization endpoint, the endpoint is
     *                                  not a TLS URL, or the AS advertises no PKCE {@code S256}
     * @since 1.0
     */
    public AuthorizationRedirect authorize(ProviderMetadata metadata, AuthorizationRequestOptions options) {
        Objects.requireNonNull(metadata, MSG_METADATA_NULL);
        Objects.requireNonNull(options, "options must not be null");
        FlowContext context = mintContext(metadata, options);
        String url = authorizationRequestBuilder.build(configuration, metadata, context, options);
        return new AuthorizationRedirect(url, context);
    }

    /**
     * Starts the flow through a pushed authorization request (RFC 9126): mints a flow context, pushes
     * the authorization parameters to the AS over the authenticated back channel, and returns a redirect
     * URL that carries only {@code client_id} and the issued {@code request_uri}.
     * <p>
     * The pushed parameters are the ones
     * {@link AuthorizationRequestBuilder#parameters(ClientConfiguration, ProviderMetadata, FlowContext,
     * AuthorizationRequestOptions)} returns, so the same TLS and PKCE {@code S256} checks apply to the
     * authorization endpoint, followed by one {@code resource} parameter per effective resource indicator.
     * When the AS advertises no PAR endpoint the call is refused before any HTTP request; it never falls
     * back to a front-channel request.
     *
     * @param metadata             the resolved provider metadata; must not be {@code null}
     * @param clientAuthentication the client authentication to present at the PAR endpoint; must not be
     *                             {@code null}
     * @param options              the per-call options; must not be {@code null}
     * @return the authorization redirect (URL carrying {@code client_id} and {@code request_uri} + flow
     *         context to persist)
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}, or a per-call resource is
     *                                  {@code http} and the configuration does not allow insecure http
     * @throws PushedAuthorizationEndpointMissingException if the AS advertises no PAR endpoint; raised
     *                                  before any HTTP request
     * @throws ClientProtocolException  if the AS advertises no authorization endpoint, a non-TLS
     *                                  authorization endpoint, or no PKCE {@code S256}
     * @throws IllegalStateException    if a subclass of {@link AuthorizationRequestBuilder} overrides
     *                                  {@code parameters(...)} and skips its authorization-endpoint check,
     *                                  so the metadata carries no authorization endpoint after
     *                                  {@code parameters(...)} returned; a broken invariant, not a protocol
     *                                  refusal
     * @throws de.cuioss.sheriff.token.commons.error.TransportException if the PAR request fails or its
     *         response carries no {@code request_uri}
     * @since 1.0
     */
    public AuthorizationRedirect authorizePushed(ProviderMetadata metadata, ClientAuthentication clientAuthentication,
            AuthorizationRequestOptions options) {
        return authorizePushed(metadata, clientAuthentication, options, Push.NO_HOOK);
    }

    /**
     * Starts the flow as {@link #authorizePushed(ProviderMetadata, ClientAuthentication,
     * AuthorizationRequestOptions)} does, and hands the minted flow context to the caller before the
     * authenticated request is sent.
     * <p>
     * A caller that keeps the context in a bounded store takes its place there first: whatever
     * {@code beforePush} throws reaches the caller unchanged and nothing is sent, so a login the store refuses
     * costs the AS no authenticated request. When the push fails afterwards, the caller gives the place back,
     * for example with
     * {@link de.cuioss.sheriff.token.client.pending.PendingAuthorizationStore#release(String)}.
     *
     * @param metadata             the resolved provider metadata; must not be {@code null}
     * @param clientAuthentication the client authentication to present at the PAR endpoint; must not be
     *                             {@code null}
     * @param options              the per-call options; must not be {@code null}
     * @param beforePush           receives the flow context once, after the checks named below as raised before
     *                             it and before the request is sent. The PAR endpoint's own address is checked
     *                             when the request is sent; must not be {@code null}
     * @return the authorization redirect, whose flow context is the one {@code beforePush} received
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}, or a per-call resource is
     *                                  {@code http} and the configuration does not allow insecure http
     * @throws PushedAuthorizationEndpointMissingException if the AS advertises no PAR endpoint; raised
     *                                  before {@code beforePush} is called
     * @throws ClientProtocolException  if the AS advertises no authorization endpoint, a non-TLS
     *                                  authorization endpoint, or no PKCE {@code S256}; raised before
     *                                  {@code beforePush} is called
     * @throws IllegalStateException    if the metadata carries no authorization endpoint although the
     *                                  {@link AuthorizationRequestBuilder} accepted it
     * @throws RuntimeException         whatever {@code beforePush} throws; no request is sent then
     * @throws de.cuioss.sheriff.token.commons.error.TransportException if the PAR request fails or its
     *         response carries no {@code request_uri}
     * @since 1.0
     */
    public AuthorizationRedirect authorizePushed(ProviderMetadata metadata, ClientAuthentication clientAuthentication,
            AuthorizationRequestOptions options, Consumer<FlowContext> beforePush) {
        Objects.requireNonNull(metadata, MSG_METADATA_NULL);
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");
        Objects.requireNonNull(options, "options must not be null");
        Objects.requireNonNull(beforePush, "beforePush must not be null");
        return pushAuthorizationRequest(configuration, metadata, () -> mintContext(metadata, options),
                authorizationRequestBuilder, new Push(parClient, clientAuthentication, beforePush), options);
    }

    /**
     * The one push-and-compose implementation of a pushed authorization request (RFC 9126), shared by
     * {@link #authorizePushed(ProviderMetadata, ClientAuthentication, AuthorizationRequestOptions)} and
     * {@link StepUpHandler#initiatePushed}.
     * <p>
     * The PAR endpoint is looked up first, so a missing endpoint is refused before the flow context is
     * minted and before any HTTP request; there is no fallback to a front-channel request. The context
     * is then minted, the parameters are built, the context is handed to the caller's hook, and the
     * parameters are pushed together with one {@code resource} parameter
     * per resource indicator the context records, and the returned URL carries only {@code client_id}
     * and the issued {@code request_uri}.
     *
     * @param configuration               the client configuration; must not be {@code null}
     * @param metadata                    the resolved provider metadata; must not be {@code null}
     * @param contextFactory              mints the flow context once the PAR endpoint is known to exist,
     *                                    recording the effective resource indicators on it; must not be
     *                                    {@code null}
     * @param authorizationRequestBuilder the builder producing the pushed parameters; must not be
     *                                    {@code null}
     * @param push                        what the request is sent with, and the hook called before it;
     *                                    must not be {@code null}
     * @param options                     the per-call options; must not be {@code null}
     * @return the authorization redirect (URL carrying {@code client_id} and {@code request_uri} + the
     *         minted flow context)
     * @throws PushedAuthorizationEndpointMissingException if the AS advertises no PAR endpoint; raised
     *                               before the context is minted and before any HTTP request
     * @throws IllegalArgumentException whatever {@code contextFactory} raises — for example when the
     *                               client declares no redirect URI
     * @throws ClientProtocolException if {@code parameters(...)} refuses the metadata: no authorization
     *                               endpoint, a non-TLS authorization endpoint, or no PKCE {@code S256}
     * @throws IllegalStateException if the metadata carries no authorization endpoint after
     *                               {@code parameters(...)} returned
     * @throws de.cuioss.sheriff.token.commons.error.TransportException if
     *         {@link ParClient#pushAuthorizationRequest} fails: the PAR request fails, the response is not
     *         successful or not JSON, its body cannot be parsed, or it carries no {@code request_uri}
     */
    static AuthorizationRedirect pushAuthorizationRequest(ClientConfiguration configuration,
            ProviderMetadata metadata, Supplier<FlowContext> contextFactory,
            AuthorizationRequestBuilder authorizationRequestBuilder, Push push, AuthorizationRequestOptions options) {
        ProviderBinding.requireDocumentOf(configuration, metadata.issuer);
        String parEndpoint = metadata.getPushedAuthorizationRequestEndpoint()
                .orElseThrow(() -> new PushedAuthorizationEndpointMissingException(
                        "provider metadata is missing the pushed authorization request endpoint"));
        FlowContext context = contextFactory.get();
        Map<String, String> parameters = authorizationRequestBuilder.parameters(configuration, metadata, context,
                options);
        List<String> resources = context.resources().orElseThrow();
        // parameters(...) has already refused metadata without an authorization endpoint (or with a
        // non-TLS one) with a ClientProtocolException, so the endpoint is present here. The guard below
        // names a broken invariant — an override of parameters(...) that skipped that check — and is
        // not a protocol refusal.
        String authorizationEndpoint = metadata.getAuthorizationEndpoint()
                .orElseThrow(() -> new IllegalStateException(
                        "parameters(...) returned without verifying the authorization endpoint"));
        push.beforePush().accept(context);
        // With no resource the existing three-argument push is the one called, so the default request
        // is byte-identical; the repeated resource parameters need the list-bearing overload.
        ParResponse parResponse = resources.isEmpty()
                ? push.parClient().pushAuthorizationRequest(parEndpoint, parameters, push.clientAuthentication())
                : push.parClient().pushAuthorizationRequest(parEndpoint, parameters, resources,
                push.clientAuthentication());
        Map<String, String> redirectParameters = new LinkedHashMap<>();
        redirectParameters.put(PARAM_CLIENT_ID, configuration.getClientId());
        redirectParameters.put(PARAM_REQUEST_URI, parResponse.requestUri);
        String url = EndpointQuery.append(authorizationEndpoint, FormEncoder.encode(redirectParameters));
        return new AuthorizationRedirect(url, context);
    }

    /**
     * What a pushed authorization request is sent with.
     *
     * @param parClient            the PAR transport
     * @param clientAuthentication the client authentication to present at the PAR endpoint
     * @param beforePush           receives the minted flow context right before the request is sent; what it
     *                             throws ends the call with nothing sent
     */
    record Push(ParClient parClient, ClientAuthentication clientAuthentication, Consumer<FlowContext> beforePush) {

        /** For a caller that has nothing to do before the request is sent. */
        static final Consumer<FlowContext> NO_HOOK = _ -> {
        };
    }

    /**
     * Mints the flow context of an authorization request and records on it the resource indicators the
     * request names, so the code exchange later names the same resources.
     *
     * It also records the provider the login is started at, so that {@link #exchange} refuses a context
     * of another provider (RFC 9700 section 4.4.2).
     *
     * @param metadata the provider document the request is built from
     * @param options  the per-call options of the request
     * @return the new flow context
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}, or a per-call resource is
     *                                  {@code http} and the configuration does not allow insecure http
     * @throws ClientProtocolException  if {@code metadata} names another issuer than the configuration
     */
    private FlowContext mintContext(ProviderMetadata metadata, AuthorizationRequestOptions options) {
        ProviderBinding.requireDocumentOf(configuration, metadata.issuer);
        String redirectUri = requireRedirectUri(configuration);
        requireOpenidScope(configuration, options);
        List<String> resources = authorizationRequestBuilder.resources(configuration, options);
        return FlowContext.create(redirectUri).withResources(resources)
                .boundTo(configuration.getIssuer(), requiresIssuerInCallback(configuration, metadata));
    }

    /**
     * Whether a callback without {@code iss} is refused (RFC 9207): the provider announces the parameter,
     * or the configuration demands it whatever the provider announces.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param metadata      the provider document; must not be {@code null}
     * @return {@code true} when {@code iss} must be present
     */
    static boolean requiresIssuerInCallback(ClientConfiguration configuration, ProviderMetadata metadata) {
        return metadata.supportsAuthorizationResponseIssParameter() || configuration.isRequireIssuerInCallback();
    }

    /**
     * The one redirect-URI guard of the interactive flow, shared by every entry point that mints a
     * {@link FlowContext} — this flow's and {@link StepUpHandler}'s.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @return the configured redirect URI; never {@code null} or blank
     * @throws IllegalArgumentException if the client declares no redirect URI
     */
    static String requireRedirectUri(ClientConfiguration configuration) {
        String redirectUri = configuration.getRedirectUri();
        // A value that is set was checked when the configuration was built, so only its absence is left.
        if (redirectUri == null) {
            throw new IllegalArgumentException("client declares no redirect URI");
        }
        return redirectUri;
    }

    /**
     * Refuses an interactive login that does not request the scope {@code openid}: without it the
     * authorization server issues no ID token (OpenID Connect Core 1.0 section 3.1.2.1), so the user would
     * log in, the code would be redeemed, and {@link #exchange} would then fail. The scopes checked are the
     * ones the request sends: the per-call override when the options carry one, else the configured ones.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param options       the per-call options; must not be {@code null}
     * @throws IllegalArgumentException if the scopes of the request do not hold {@code openid}
     */
    static void requireOpenidScope(ClientConfiguration configuration, AuthorizationRequestOptions options) {
        List<String> override = options.getScopes();
        List<String> scopes = override != null ? override : configuration.getScopes();
        if (!scopes.contains(SCOPE_OPENID)) {
            throw new IllegalArgumentException(
                    "an interactive login must request the scope 'openid': without it no ID token is issued");
        }
    }

    /**
     * Completes the flow: validates the callback, redeems the code, and validates the tokens.
     *
     * @param metadata             the resolved provider metadata carrying the token endpoint; must
     *                             not be {@code null}
     * @param context              the flow context that started this flow; must not be {@code null}
     * @param callback             the parsed callback parameters; must not be {@code null}
     * @param clientAuthentication the client authentication strategy to present; must not be
     *                             {@code null}
     * @return the validated access token and ID token, together with the refresh token the
     *         authorization server issued alongside them (or {@code null} when it issued none)
     * @throws de.cuioss.sheriff.token.commons.error.TransportException if the token request fails
     * @throws de.cuioss.sheriff.token.validation.exception.TokenValidationException if a token fails
     *         validation, or the access token or the ID token names another issuer than the configured
     *         one ({@code ISSUER_MISMATCH}), also when the validator trusts that issuer
     * @throws de.cuioss.sheriff.token.commons.error.ClientProtocolException if {@code metadata} names
     *         another issuer than the configuration or {@code context} belongs to a login that was
     *         started at another provider (both before the callback is looked at and before any
     *         request, and without using up the context), if the callback is
     *         invalid (checked in this order: missing or mismatched {@code state}, an RFC 9207
     *         {@code iss} that detects a mix-up or is absent although required, an error response,
     *         a missing code), if the token response carries no ID token, or the ID token's
     *         {@code nonce} or {@code at_hash} does not bind this flow
     * @throws IllegalStateException if the provider metadata carries no token endpoint: a document the
     *         caller built without one, since discovery refuses such a document; raised after the
     *         callback checks, which have used up the context by then, and before any request
     */
    public AuthenticationResult exchange(ProviderMetadata metadata, FlowContext context,
            CallbackParameters callback, ClientAuthentication clientAuthentication) {
        Objects.requireNonNull(metadata, MSG_METADATA_NULL);
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(callback, "callback must not be null");
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");

        // Nothing is sent to a provider document of another issuer (CLIENT-16), and a login that was
        // started at another provider is not completed here (RFC 9700 section 4.4.2). Both refusals come
        // before the callback is looked at, so the context is not used up by them.
        ProviderBinding.requireDocumentOf(configuration, metadata.issuer);
        requireLoginOfThisProvider(context);

        // RFC 9207 mix-up defence (CLIENT-8). The handler checks 'state', then 'iss', then 'error'
        // (RFC 9207 section 2.4), against the issuer the context names. A context a caller created itself
        // names none, so it is bound to the configured issuer here. An absent 'iss' is refused when the
        // provider announces the parameter, now or when the login started, or the configuration demands it.
        FlowContext bound = context.boundTo(configuration.getIssuer(),
                requiresIssuerInCallback(configuration, metadata));
        String code = callbackHandler.handle(bound, callback);
        // The injected validator has the last word, also beside a handler that was replaced.
        issValidator.validate(configuration.getIssuer(), callback, bound.issuerRequired());

        String tokenEndpoint = metadata.getTokenEndpoint()
                .orElseThrow(() -> new IllegalStateException("provider metadata is missing the token endpoint"));

        Map<String, String> form = new HashMap<>(Map.of(
                PARAM_GRANT_TYPE, GRANT_AUTHORIZATION_CODE,
                PARAM_CODE, code,
                PARAM_REDIRECT_URI, context.redirectUri(),
                PARAM_CODE_VERIFIER, context.pkceChallenge().codeVerifier()));

        // The token endpoint client applies the client authentication to each request it sends.
        Map<String, String> headers = Map.of();

        // The code exchange names the resources the authorization request was built with (RFC 8707
        // §2.2), or the configured ones for a context no flow of this engine minted.
        List<String> resources = context.resources().orElseGet(configuration::getResources);

        // Route through the constraint-bearing overload so a DPoP/mTLS-requiring AS can bind the
        // initial code redemption; a null senderConstraint preserves the plain-bearer exchange.
        // The one-shot use_dpop_nonce retry that overload implements applies only when a DPoP
        // senderConstraint is supplied — it never fires for the null-senderConstraint plain-bearer path.
        // With no resource the overload without a resource list is the one called, so the default request is
        // byte-identical and an override of it still governs it.
        TokenResponse tokenResponse = resources.isEmpty()
                ? tokenEndpointClient.requestToken(tokenEndpoint, form, headers, clientAuthentication,
                senderConstraint)
                : tokenEndpointClient.requestToken(tokenEndpoint, form, resources, headers, clientAuthentication,
                senderConstraint);
        AccessTokenContent accessToken = accessTokenBridge.validateAccessToken(tokenResponse.accessToken);
        // The validator behind the bridges may trust several issuers: both tokens must name the
        // configured one, whichever bridge constructor was used (OIDC Core section 3.1.3.7, CLIENT-16).
        ProviderBinding.requireIssuedByConfiguredIssuer(configuration, accessToken, "access token");

        if (tokenResponse.idToken == null || tokenResponse.idToken.isBlank()) {
            throw new ClientProtocolException("authorization_code response is missing the ID token");
        }
        // Bind the ID token to the access token issued in the same response via 'at_hash' (OIDC Core
        // §3.1.3.6, M4): both tokens were requested and validated together here, so this is the call
        // site where the at_hash check the validation bridge exposes must actually be exercised;
        // the two-arg overload (nonce only) would silently skip it.
        IdTokenContent idToken = idTokenBridge.validateIdToken(tokenResponse.idToken, context.nonce(),
                tokenResponse.accessToken);
        ProviderBinding.requireIssuedByConfiguredIssuer(configuration, idToken, "ID token");
        LOGGER.debug("Completed authorization_code exchange for client '%s'", configuration.getClientId());

        // The refresh token is opaque to this client and is carried through verbatim: it is a
        // pass-through of whatever the AS returned, never validated or normalized here.
        return new AuthenticationResult(accessToken, idToken, tokenResponse.refreshToken, resources);
    }

    private void requireLoginOfThisProvider(FlowContext context) {
        String started = context.issuer().orElse(null);
        if (started != null && !started.equals(configuration.getIssuer())) {
            LOGGER.debug("Refusing the code exchange: the flow context belongs to a login of another provider");
            throw new ClientProtocolException(
                    "the flow context belongs to a login that was started at another provider; nothing was sent");
        }
    }

    /**
     * The authorization redirect produced by {@link #authorize(ProviderMetadata)} and the other
     * entry points that start the flow.
     *
     * @param authorizationUrl the authorization request URL to redirect the user to
     * @param context          the flow context to persist until the callback returns
     */
    public record AuthorizationRedirect(String authorizationUrl, FlowContext context) {

        /**
         * @param authorizationUrl the authorization request URL; must not be {@code null}
         * @param context          the flow context; must not be {@code null}
         */
        public AuthorizationRedirect {
            Objects.requireNonNull(authorizationUrl, "authorizationUrl must not be null");
            Objects.requireNonNull(context, "context must not be null");
        }

        /**
         * Renders the redirect without its secrets: the query of the URL carries {@code state},
         * {@code nonce} and the code challenge, or the {@code request_uri} of a pushed request, and the
         * context carries them and the code verifier. Only the endpoint is shown.
         *
         * @return the authorization endpoint, with the query and the context left out
         */
        @Override
        public String toString() {
            return "AuthorizationRedirect[authorizationUrl=" + EndpointQuery.withoutQuery(authorizationUrl)
                    + ", context=<redacted>]";
        }
    }

    /**
     * The validated tokens produced by a successful {@code authorization_code} exchange, together
     * with the refresh token the authorization server issued alongside them (when it issued one).
     *
     * @param accessToken  the validated access token content
     * @param idToken      the validated, nonce-bound ID token content
     * @param refreshToken the raw {@code refresh_token} the authorization server returned, or
     *                     {@code null} when it issued none. The asymmetry with the other two
     *                     components is deliberate: {@code accessToken} and {@code idToken} are
     *                     validated products the exchange cannot succeed without, so they are
     *                     null-checked, whereas an authorization server legitimately grants no
     *                     refresh token at all — {@code null} here is a normal outcome, not an
     *                     error. The value is a pass-through of whatever the AS returned rather
     *                     than a revocation target, so it is carried unmodified and is not
     *                     blank-rejected either
     * @param resources    the RFC 8707 resource indicators the code exchange named, empty when it named
     *                     none; never {@code null}; copied. A caller that keeps the tokens records the list
     *                     with them ({@link de.cuioss.sheriff.token.client.lifecycle.StoredToken#resources()}),
     *                     so that a later refresh names the same resources
     */
    public record AuthenticationResult(AccessTokenContent accessToken, IdTokenContent idToken,
    @Nullable String refreshToken, List<String> resources) {

        /**
         * @param accessToken  the validated access token content; must not be {@code null}
         * @param idToken      the validated ID token content; must not be {@code null}
         * @param refreshToken the raw refresh token, or {@code null} when the AS issued none;
         *                     deliberately unvalidated (see the component documentation)
         * @param resources    the resource indicators of the exchange; must not be {@code null}
         */
        public AuthenticationResult {
            Objects.requireNonNull(accessToken, "accessToken must not be null");
            Objects.requireNonNull(idToken, "idToken must not be null");
            resources = List.copyOf(Objects.requireNonNull(resources, "resources must not be null"));
        }

        /**
         * Renders the result without exposing live refresh-token material: the refresh token is a
         * usable credential, so a stray {@code toString()} in a log statement, exception message or
         * debugger dump must not leak it (H8, matching
         * {@link RefreshRedemption#toString()} and
         * {@link de.cuioss.sheriff.token.client.token.RotationResult#toString()}). Only its
         * presence is shown; {@code accessToken} and {@code idToken} render by their own
         * {@code toString()}, exactly as the generated record accessor would.
         *
         * @return a string representation carrying no live refresh-token material
         */
        @Override
        public String toString() {
            return "AuthenticationResult[accessToken=" + accessToken
                    + ", idToken=" + idToken
                    + ", refreshToken=" + (refreshToken == null ? "null" : "<redacted>") + "]";
        }
    }
}
