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

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.config.EndpointSchemePolicy;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.internal.EndpointQuery;
import de.cuioss.sheriff.token.client.internal.FormEncoder;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.tools.logging.CuiLogger;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Builds the front-channel {@code authorization_code} request URL (RFC 6749 §4.1.1) with PKCE
 * {@code S256} (RFC 7636) and optional RFC 9470 step-up parameters.
 * <p>
 * The URL always carries {@code response_type=code}, the {@code client_id}, the exact
 * {@code redirect_uri}, the requested {@code scope}, the anti-CSRF {@code state}, the {@code nonce},
 * the PKCE {@code code_challenge} / {@code code_challenge_method=S256}, and a {@code response_mode}.
 * <p>
 * <strong>{@code response_mode=form_post} is the default.</strong> With it (OAuth 2.0 Form Post
 * Response Mode) the authorization response — {@code code}, {@code state}, and the RFC 9207
 * {@code iss} — is delivered in the body of a POST to the redirect URI rather than as query parameters
 * on a redirect URL, where it would leak into browser history, server logs, and the {@code Referer}
 * header ({@code CLIENT-1} / {@code CLIENT-14}, {@code T-URL-LEAK}). {@link #build(ClientConfiguration,
 * ProviderMetadata, FlowContext)} always requests it. Two opt-ins are available per call through
 * {@link AuthorizationRequestOptions} and {@link #build(ClientConfiguration, ProviderMetadata,
 * FlowContext, AuthorizationRequestOptions)}: {@link ResponseMode#QUERY} (which re-opens
 * {@code T-URL-LEAK} and leaves the mitigation to the caller) and an OpenID Connect {@link Prompt}. The
 * options may also replace the configured scopes for the call.
 * <p>
 * When the flow context requests {@code acr_values} and/or a {@code max_age} freshness constraint
 * (RFC 9470 step-up), they are appended. The parameters are inserted before any {@code #fragment} of the
 * authorization endpoint, so they always reach the authorization server and the fragment is kept
 * unchanged (see {@link EndpointQuery}). The builder fails closed when the authorization server does not
 * advertise PKCE {@code S256}, so a downgrade to a non-PKCE (or {@code plain}) request can never be
 * issued ({@code CLIENT-2}).
 * <p>
 * {@link #parameters(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)}
 * exposes the validated parameter set as an ordered, unmodifiable map, for example for a pushed
 * authorization request (RFC 9126).
 * <p>
 * <strong>Overriding:</strong> the four-argument
 * {@link #build(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)} is the
 * one overridable entry point for the front-channel URL — the three-argument
 * {@link #build(ClientConfiguration, ProviderMetadata, FlowContext)} delegates to it with
 * {@link AuthorizationRequestOptions#DEFAULTS}, so a subclass that overrides the four-argument form
 * reaches every front-channel caller. A pushed authorization request does not go through {@code build}:
 * {@link AuthorizationCodeFlow#authorizePushed(ProviderMetadata,
 * de.cuioss.sheriff.token.client.auth.ClientAuthentication, AuthorizationRequestOptions)} reads
 * {@link #parameters(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)}
 * and {@link #resources(ClientConfiguration, AuthorizationRequestOptions)}, so a subclass that customises
 * the pushed request overrides {@code parameters}.
 * <p>
 * <strong>Resource indicators (RFC 8707):</strong> the URL carries one {@code resource} parameter per
 * effective resource after every other parameter, in configured order; a per-call list replaces the
 * configured one. With no resource configured or passed the URL is unchanged.
 * {@link #resources(ClientConfiguration, AuthorizationRequestOptions)} is {@code final}: it is the one
 * source of the list for the URL, the pushed request and the code exchange, so every value they carry
 * has passed {@link de.cuioss.sheriff.token.client.config.ResourceIndicatorValidator}. A caller changes
 * the list through the configuration or the per-call options.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-4.1.1">RFC 6749 §4.1.1 - Authorization Request</a>
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9470">RFC 9470 - OAuth 2.0 Step Up Authentication Challenge</a>
 */
public class AuthorizationRequestBuilder {

    private static final CuiLogger LOGGER = new CuiLogger(AuthorizationRequestBuilder.class);

    private static final String PARAM_RESPONSE_TYPE = "response_type";
    private static final String RESPONSE_TYPE_CODE = "code";
    private static final String PARAM_CLIENT_ID = "client_id";
    private static final String PARAM_REDIRECT_URI = "redirect_uri";
    private static final String PARAM_SCOPE = "scope";
    private static final String PARAM_STATE = "state";
    private static final String PARAM_NONCE = "nonce";
    private static final String PARAM_CODE_CHALLENGE = "code_challenge";
    private static final String PARAM_CODE_CHALLENGE_METHOD = "code_challenge_method";
    private static final String PARAM_ACR_VALUES = "acr_values";
    private static final String PARAM_MAX_AGE = "max_age";
    private static final String PARAM_RESPONSE_MODE = "response_mode";
    private static final String PARAM_PROMPT = "prompt";
    private static final String PARAM_RESOURCE = "resource";

    private static final String OPTIONS_NOT_NULL = "options must not be null";

    /**
     * Builds the authorization request URL for the given flow context, with the configured scopes and
     * {@code response_mode=form_post}.
     * <p>
     * Delegates to {@link #build(ClientConfiguration, ProviderMetadata, FlowContext,
     * AuthorizationRequestOptions)} with {@link AuthorizationRequestOptions#DEFAULTS}, so an override of
     * the four-argument form also governs this one. An override of the four-argument form must therefore
     * not call this three-argument form: the delegation would call the override again and recurse until
     * the stack overflows. No guard prevents it.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param metadata      the resolved provider metadata carrying the authorization endpoint; must
     *                      not be {@code null}
     * @param context       the flow context carrying {@code state}, {@code nonce}, PKCE, and the
     *                      redirect URI; must not be {@code null}
     * @return the fully-formed authorization request URL
     * @throws ClientProtocolException if the AS advertises no authorization endpoint, the endpoint is
     *                               not a TLS URL (see {@link EndpointSchemePolicy}), or the AS does not
     *                               advertise PKCE {@code S256}
     */
    public String build(ClientConfiguration configuration, ProviderMetadata metadata, FlowContext context) {
        return build(configuration, metadata, context, AuthorizationRequestOptions.DEFAULTS);
    }

    /**
     * Builds the authorization request URL for the given flow context with per-call options.
     * <p>
     * With {@link AuthorizationRequestOptions#DEFAULTS} the URL is identical to the one
     * {@link #build(ClientConfiguration, ProviderMetadata, FlowContext)} returns.
     * <p>
     * After the parameters of
     * {@link #parameters(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)}
     * the URL carries one RFC 8707 {@code resource} parameter per entry of
     * {@link #resources(ClientConfiguration, AuthorizationRequestOptions)}, in that order; with no
     * resource configured or passed the URL carries none.
     * <p>
     * The three-argument form delegates to this one, so an override of this method must not call the
     * three-argument form — that call would come back to the override and recurse until the stack
     * overflows. Call {@code super.build(...)} with the four arguments, or
     * {@link #parameters(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)},
     * instead. No guard prevents the recursion.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param metadata      the resolved provider metadata carrying the authorization endpoint; must
     *                      not be {@code null}
     * @param context       the flow context carrying {@code state}, {@code nonce}, PKCE, and the
     *                      redirect URI; must not be {@code null}
     * @param options       the per-call options; must not be {@code null}
     * @return the fully-formed authorization request URL
     * @throws ClientProtocolException  if the AS advertises no authorization endpoint, the endpoint is
     *                                  not a TLS URL (see {@link EndpointSchemePolicy}), or the AS does
     *                                  not advertise PKCE {@code S256}
     * @throws IllegalArgumentException if a per-call resource is {@code http} and the configuration does
     *                                  not allow insecure http
     * @since 1.0
     */
    public String build(ClientConfiguration configuration, ProviderMetadata metadata, FlowContext context,
            AuthorizationRequestOptions options) {
        Objects.requireNonNull(options, OPTIONS_NOT_NULL);
        String authorizationEndpoint = validatedEndpoint(configuration, metadata, context);
        List<String> resources = resources(configuration, options);
        // The query goes in front of any #fragment, or state, nonce and PKCE would never reach the AS.
        return EndpointQuery.append(authorizationEndpoint,
                FormEncoder.encode(assemble(configuration, context, options), PARAM_RESOURCE, resources));
    }

    /**
     * Returns the RFC 8707 resource indicators the authorization request names: the per-call
     * {@link AuthorizationRequestOptions#getResources() resources} when present, which replace the
     * configured ones, otherwise the configured {@link ClientConfiguration#getResources() resources}.
     * <p>
     * {@link #build(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)}
     * appends one {@code resource} parameter per entry, in this order, after the parameters of
     * {@link #parameters(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)};
     * a pushed authorization request sends the same list beside that parameter map, because a repeated
     * parameter cannot be carried by a single-valued map.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param options       the per-call options; must not be {@code null}
     * @return the effective resource list, immutable and in request order; empty when none is named
     * @throws IllegalArgumentException if a per-call value is {@code http} and the configuration does not
     *                                  allow insecure http; the message never contains the value
     * @since 1.0
     */
    public final List<String> resources(ClientConfiguration configuration, AuthorizationRequestOptions options) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(options, OPTIONS_NOT_NULL);
        return options.effectiveResources(configuration);
    }

    /**
     * Returns the validated single-valued parameters of the authorization request: exactly the names and
     * values the matching
     * {@link #build(ClientConfiguration, ProviderMetadata, FlowContext, AuthorizationRequestOptions)} call
     * emits, in the same order, except the repeated RFC 8707 {@code resource} parameters, which
     * {@link #resources(ClientConfiguration, AuthorizationRequestOptions)} returns.
     * <p>
     * It performs the null guards and the endpoint checks {@code build} performs, with the same exception
     * types and messages: the authorization endpoint must be advertised and a TLS URL, and the AS must
     * advertise PKCE {@code S256}. It does not read the resource list, so it does not perform the one
     * further check {@code build} makes — the refusal of a per-call {@code http} resource when the
     * configuration does not allow insecure http; {@link #resources(ClientConfiguration,
     * AuthorizationRequestOptions)} performs that check. An absent optional parameter ({@code scope}
     * with no scopes, {@code prompt}, {@code acr_values}, {@code max_age}) is omitted, never present
     * with an empty value.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param metadata      the resolved provider metadata carrying the authorization endpoint; must
     *                      not be {@code null}
     * @param context       the flow context carrying {@code state}, {@code nonce}, PKCE, and the
     *                      redirect URI; must not be {@code null}
     * @param options       the per-call options; must not be {@code null}
     * @return an unmodifiable, insertion-ordered map of the request parameters
     * @throws ClientProtocolException if the AS advertises no authorization endpoint, the endpoint is
     *                               not a TLS URL (see {@link EndpointSchemePolicy}), or the AS does not
     *                               advertise PKCE {@code S256}
     * @since 1.0
     */
    public Map<String, String> parameters(ClientConfiguration configuration, ProviderMetadata metadata,
            FlowContext context, AuthorizationRequestOptions options) {
        Objects.requireNonNull(options, OPTIONS_NOT_NULL);
        validatedEndpoint(configuration, metadata, context);
        return assemble(configuration, context, options);
    }

    /**
     * Applies the null guards and the endpoint checks shared by every public entry point.
     *
     * @return the advertised authorization endpoint
     */
    private static String validatedEndpoint(ClientConfiguration configuration, ProviderMetadata metadata,
            FlowContext context) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(context, "context must not be null");

        String authorizationEndpoint = metadata.getAuthorizationEndpoint()
                .orElseThrow(() -> new ClientProtocolException(
                        "provider metadata is missing the authorization endpoint"));
        // A non-TLS authorization endpoint would expose state/nonce/PKCE and the resulting code to a
        // network observer (L5); cleartext http is tolerated only for an explicit local test setup.
        EndpointSchemePolicy.requireTls(authorizationEndpoint, "authorization endpoint",
                configuration.isAllowInsecureHttp());
        if (!metadata.supportsS256()) {
            LOGGER.warn(ClientLogMessages.WARN.S256_NOT_ADVERTISED, metadata.getIssuer().orElse(authorizationEndpoint));
            throw new ClientProtocolException(
                    "authorization server does not advertise PKCE 'S256'; refusing to start the authorization_code"
                            + " flow");
        }
        return authorizationEndpoint;
    }

    /**
     * Assembles the ordered parameter map.
     * <p>
     * The parameters are inserted in this order: {@code max_age}, {@code scope}, {@code acr_values},
     * {@code response_type}, {@code redirect_uri}, {@code state}, {@code code_challenge_method},
     * {@code nonce}, {@code client_id}, {@code code_challenge}, {@code response_mode}, followed by the
     * opt-in {@code prompt}. A request with {@link AuthorizationRequestOptions#DEFAULTS} carries no
     * {@code prompt}.
     */
    private static Map<String, String> assemble(ClientConfiguration configuration, FlowContext context,
            AuthorizationRequestOptions options) {
        List<String> overriddenScopes = options.getScopes();
        List<String> scopes = overriddenScopes != null ? overriddenScopes : configuration.getScopes();

        Map<String, String> params = new LinkedHashMap<>();
        context.maxAge().ifPresent(maxAge -> params.put(PARAM_MAX_AGE, Integer.toString(maxAge)));
        if (!scopes.isEmpty()) {
            params.put(PARAM_SCOPE, String.join(" ", scopes));
        }
        context.acrValues().ifPresent(acr -> params.put(PARAM_ACR_VALUES, acr));
        params.put(PARAM_RESPONSE_TYPE, RESPONSE_TYPE_CODE);
        params.put(PARAM_REDIRECT_URI, context.redirectUri());
        params.put(PARAM_STATE, context.state());
        params.put(PARAM_CODE_CHALLENGE_METHOD, context.pkceChallenge().method());
        params.put(PARAM_NONCE, context.nonce());
        params.put(PARAM_CLIENT_ID, configuration.getClientId());
        params.put(PARAM_CODE_CHALLENGE, context.pkceChallenge().codeChallenge());
        params.put(PARAM_RESPONSE_MODE, options.getResponseMode().wireValue());
        Prompt prompt = options.getPrompt();
        if (prompt != null) {
            params.put(PARAM_PROMPT, prompt.wireValue());
        }
        return Collections.unmodifiableMap(params);
    }
}
