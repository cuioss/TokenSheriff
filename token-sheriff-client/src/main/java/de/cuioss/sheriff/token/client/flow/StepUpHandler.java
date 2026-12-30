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
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.internal.EndpointQuery;
import de.cuioss.sheriff.token.client.internal.ProviderBinding;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * Drives an RFC 9470 step-up re-authentication in response to a resource server's step-up challenge.
 * <p>
 * Given a {@link StepUpChallenge} parsed from a {@code WWW-Authenticate} header — a challenge of the
 * {@code Bearer} or of the {@code DPoP} scheme, read alike — the handler starts a
 * fresh {@code authorization_code} request that carries the challenge's requested {@code acr_values},
 * yielding a new {@link FlowContext} (bound to a new {@code state}, {@code nonce}, and PKCE
 * verifier) and the authorization URL to redirect the user to. Because a step-up always mints a new
 * PKCE-protected context, the elevated re-authentication cannot be replayed onto the original flow.
 * <p>
 * The elevated request names the same RFC 8707 resource indicators as any other authorization request
 * — the per-call {@link AuthorizationRequestOptions#getResources() resources}, else the configured ones
 * — and the fresh context records them for the elevated code exchange.
 * <p>
 * The request can be started two ways:
 * <ul>
 *   <li>{@link #initiate(ClientConfiguration, ProviderMetadata, StepUpChallenge)} and its
 *       {@link AuthorizationRequestOptions} overload build a front-channel authorization URL carrying the
 *       parameters;</li>
 *   <li>{@link #initiatePushed(ClientConfiguration, ProviderMetadata, StepUpChallenge, ParClient,
 *       ClientAuthentication, AuthorizationRequestOptions)} pushes the parameters to the RFC 9126 PAR endpoint and returns a URL
 *       carrying only {@code client_id} and the issued {@code request_uri} ({@code CLIENT-34}). It is
 *       refused with a {@link PushedAuthorizationEndpointMissingException} when the AS advertises no PAR
 *       endpoint; there is no fallback to a front-channel request.</li>
 * </ul>
 * Once the elevated exchange completes, {@link #verifyResult(StepUpChallenge, IdTokenContent)} checks that
 * the step-up was actually satisfied; a caller that kept the instant it started the step-up at passes it to
 * {@link #verifyResult(StepUpChallenge, IdTokenContent, Instant)}, which a {@code max_age} of {@code 0}
 * needs. A session layer binds the result to its own subject and checks stored
 * session values through {@link StepUpResultVerifier} directly.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9470">RFC 9470 - OAuth 2.0 Step Up Authentication Challenge</a>
 */
public class StepUpHandler {

    private final AuthorizationRequestBuilder authorizationRequestBuilder;
    private final StepUpResultVerifier resultVerifier;

    /**
     * Creates a handler with a default {@link AuthorizationRequestBuilder} and
     * {@link StepUpResultVerifier}.
     */
    public StepUpHandler() {
        this(new AuthorizationRequestBuilder(), new StepUpResultVerifier());
    }

    /**
     * Creates a handler with an explicit {@link AuthorizationRequestBuilder} and a default
     * {@link StepUpResultVerifier}.
     *
     * @param authorizationRequestBuilder the builder used to compose the elevated authorization
     *                                    request; must not be {@code null}
     */
    public StepUpHandler(AuthorizationRequestBuilder authorizationRequestBuilder) {
        this(authorizationRequestBuilder, new StepUpResultVerifier());
    }

    /**
     * @param authorizationRequestBuilder the builder used to compose the elevated authorization
     *                                    request; must not be {@code null}
     * @param resultVerifier              the post-exchange {@code acr} / {@code auth_time} verifier;
     *                                    must not be {@code null}
     */
    public StepUpHandler(AuthorizationRequestBuilder authorizationRequestBuilder,
            StepUpResultVerifier resultVerifier) {
        this.authorizationRequestBuilder = Objects.requireNonNull(authorizationRequestBuilder,
                "authorizationRequestBuilder must not be null");
        this.resultVerifier = Objects.requireNonNull(resultVerifier, "resultVerifier must not be null");
    }

    /**
     * Starts a step-up re-authorization for the given challenge.
     * <p>
     * The request always carries {@code response_mode=form_post}. Use
     * {@link #initiate(ClientConfiguration, ProviderMetadata, StepUpChallenge, AuthorizationRequestOptions)}
     * to opt into {@code query}, a {@code prompt} or a per-call scope override.
     *
     * @param configuration the client configuration; must not be {@code null}, and must declare a
     *                      redirect URI for the interactive flow
     * @param metadata      the resolved provider metadata; must not be {@code null}
     * @param challenge     the parsed step-up challenge; must not be {@code null}
     * @return the elevated authorization request (URL + fresh flow context)
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}
     * @throws ClientProtocolException if the AS advertises no authorization endpoint or no PKCE
     *                                  {@code S256}
     */
    public StepUpRequest initiate(ClientConfiguration configuration, ProviderMetadata metadata,
            StepUpChallenge challenge) {
        FlowContext context = stepUpContext(configuration, metadata, challenge, AuthorizationRequestOptions.DEFAULTS);
        String authorizationUrl = authorizationRequestBuilder.build(configuration, metadata, context);
        return new StepUpRequest(authorizationUrl, context);
    }

    /**
     * Starts a step-up re-authorization for the given challenge with per-call options.
     * <p>
     * The options are the opt-in for {@code response_mode=query}, a {@code prompt}, a per-call
     * scope override and a per-call RFC 8707 resource list; the challenge's {@code acr_values} and {@code max_age} are carried exactly as by
     * {@link #initiate(ClientConfiguration, ProviderMetadata, StepUpChallenge)}. {@link ResponseMode#QUERY}
     * places {@code code}, {@code state} and {@code iss} in the step-up redirect URL and re-opens
     * {@code T-URL-LEAK} for that redirect too; the mitigation is left to the caller.
     *
     * @param configuration the client configuration; must not be {@code null}, and must declare a
     *                      redirect URI for the interactive flow
     * @param metadata      the resolved provider metadata; must not be {@code null}
     * @param challenge     the parsed step-up challenge; must not be {@code null}
     * @param options       the per-call options; must not be {@code null}
     * @return the elevated authorization request (URL + fresh flow context)
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}, or a per-call resource is
     *                                  {@code http} and the configuration does not allow insecure http
     * @throws ClientProtocolException if the AS advertises no authorization endpoint, the endpoint is
     *                                  not a TLS URL, or the AS advertises no PKCE {@code S256}
     * @since 1.0
     */
    public StepUpRequest initiate(ClientConfiguration configuration, ProviderMetadata metadata,
            StepUpChallenge challenge, AuthorizationRequestOptions options) {
        Objects.requireNonNull(options, "options must not be null");
        FlowContext context = stepUpContext(configuration, metadata, challenge, options);
        String authorizationUrl = authorizationRequestBuilder.build(configuration, metadata, context, options);
        return new StepUpRequest(authorizationUrl, context);
    }

    /**
     * Starts a step-up re-authorization for the given challenge through a pushed authorization request
     * (RFC 9126, {@code CLIENT-34}).
     * <p>
     * The fresh step-up context carries the challenge's {@code acr_values} and {@code max_age} exactly as
     * {@link #initiate(ClientConfiguration, ProviderMetadata, StepUpChallenge, AuthorizationRequestOptions)}
     * does, but the authorization parameters are pushed to the PAR endpoint over the authenticated back
     * channel instead of being placed on the front-channel URL: the returned URL carries only
     * {@code client_id} and the issued {@code request_uri}. The push is the same implementation
     * {@link AuthorizationCodeFlow#authorizePushed} uses. When the AS advertises no PAR endpoint the call
     * is refused before any HTTP request; it never falls back to
     * {@link #initiate(ClientConfiguration, ProviderMetadata, StepUpChallenge, AuthorizationRequestOptions)}.
     *
     * @param configuration        the client configuration; must not be {@code null}, and must declare a
     *                             redirect URI for the interactive flow
     * @param metadata             the resolved provider metadata; must not be {@code null}
     * @param challenge            the parsed step-up challenge; must not be {@code null}
     * @param parClient            the client the request is pushed with; must not be {@code null}. It holds the
     *                             connections to the authorization server, so a caller creates it once and
     *                             passes the same one for every step-up. Build it from {@code configuration}:
     *                             its trust material and egress policy decide where the request may go, and
     *                             the handler does not compare the two
     * @param clientAuthentication the client authentication to present at the PAR endpoint; must not be
     *                             {@code null}
     * @param options              the per-call options; must not be {@code null}
     * @return the elevated authorization request (URL carrying {@code client_id} and
     *         {@code request_uri} + fresh flow context)
     * @throws PushedAuthorizationEndpointMissingException if the AS advertises no PAR endpoint; raised
     *                                  before any HTTP request
     * @throws IllegalArgumentException if the client declares no redirect URI or the request does
     *                                  not ask for the scope {@code openid}, or a per-call resource is
     *                                  {@code http} and the configuration does not allow insecure http
     * @throws ClientProtocolException  if the AS advertises no authorization endpoint, a non-TLS
     *                                  authorization endpoint, or no PKCE {@code S256}
     * @throws IllegalStateException    if an {@link AuthorizationRequestBuilder} override of
     *                                  {@code parameters(...)} returns without verifying the authorization
     *                                  endpoint, so the metadata carries none; a broken invariant, not a
     *                                  protocol refusal
     * @throws de.cuioss.sheriff.token.commons.error.TransportException if the PAR request fails or its
     *         response carries no {@code request_uri}; the subtypes {@link ClientAuthenticationFailedException}
     *         and {@link InvalidTargetException} as {@link ParClient#pushAuthorizationRequest} raises them
     * @since 1.0
     */
    public StepUpRequest initiatePushed(ClientConfiguration configuration, ProviderMetadata metadata,
            StepUpChallenge challenge, ParClient parClient, ClientAuthentication clientAuthentication,
            AuthorizationRequestOptions options) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(challenge, "challenge must not be null");
        Objects.requireNonNull(parClient, "parClient must not be null");
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");
        Objects.requireNonNull(options, "options must not be null");
        AuthorizationCodeFlow.AuthorizationRedirect redirect = AuthorizationCodeFlow.pushAuthorizationRequest(
                configuration, metadata, () -> stepUpContext(configuration, metadata, challenge, options),
                authorizationRequestBuilder, new AuthorizationCodeFlow.Push(parClient, clientAuthentication,
                        AuthorizationCodeFlow.Push.NO_HOOK), options);
        return new StepUpRequest(redirect.authorizationUrl(), redirect.context());
    }

    /**
     * Applies the shared null guards and the redirect-URI check, and mints the fresh step-up context
     * carrying the challenge's {@code acr_values} and {@code max_age} and recording the effective
     * RFC 8707 resource indicators, so the elevated code exchange names the same resources, and the
     * provider the step-up is started at. A provider document of another issuer than the configuration is
     * refused first.
     */
    private FlowContext stepUpContext(ClientConfiguration configuration, ProviderMetadata metadata,
            StepUpChallenge challenge, AuthorizationRequestOptions options) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(challenge, "challenge must not be null");
        ProviderBinding.requireDocumentOf(configuration, metadata.issuer);
        String redirectUri = AuthorizationCodeFlow.requireRedirectUri(configuration);
        AuthorizationCodeFlow.requireOpenidScope(configuration, options);
        List<String> resources = authorizationRequestBuilder.resources(configuration, options);
        return FlowContext.create(redirectUri,
                challenge.getAcrValues().orElse(null), challenge.getMaxAge().orElse(null))
                .withResources(resources)
                .boundTo(configuration.getIssuer(),
                        AuthorizationCodeFlow.requiresIssuerInCallback(configuration, metadata));
    }

    /**
     * Verifies that a completed step-up actually satisfied the challenge: the returned ID token's
     * {@code acr} is one the challenge required and its {@code auth_time} is within the challenge's
     * {@code max_age}. Fails closed — a step-up the IdP silently ignored is rejected rather than
     * treated as success ({@code CLIENT-12}, {@code H1} / {@code H2}).
     *
     * @param challenge the step-up challenge that drove the re-authentication; must not be
     *                  {@code null}
     * @param idToken   the validated ID token returned by the elevated exchange; must not be
     *                  {@code null}
     * @throws ClientProtocolException if the challenge names neither {@code acr_values} nor
     *                                  {@code max_age}, the {@code acr} is not among the required values,
     *                                  the challenge's {@code max_age} is negative (rejected before any
     *                                  freshness arithmetic), or the authentication is older than
     *                                  {@code max_age}
     */
    public void verifyResult(StepUpChallenge challenge, IdTokenContent idToken) {
        resultVerifier.verify(challenge, idToken);
    }

    /**
     * Verifies that a completed step-up actually satisfied the challenge, for a caller that kept the
     * instant it started the step-up at. It is {@link #verifyResult(StepUpChallenge, IdTokenContent)} with
     * one difference: a {@code max_age} of {@code 0} is measured against {@code stepUpStartedAt} and not as
     * an age at this call, so a new authentication is not refused for the seconds the end-user took
     * ({@link StepUpResultVerifier#verify(StepUpChallenge, IdTokenContent, Instant)}, {@code CLIENT-12}).
     *
     * @param challenge       the step-up challenge that drove the re-authentication; must not be
     *                        {@code null}
     * @param idToken         the validated ID token returned by the elevated exchange; must not be
     *                        {@code null}
     * @param stepUpStartedAt the instant the caller read before it called {@code initiate} or
     *                        {@code initiatePushed}; must not be {@code null}
     * @throws ClientProtocolException if the challenge names neither {@code acr_values} nor
     *                                  {@code max_age}, the {@code acr} is not among the required values,
     *                                  the challenge's {@code max_age} is negative, the authentication is
     *                                  older than a {@code max_age} above {@code 0}, or — for a
     *                                  {@code max_age} of {@code 0} — its {@code auth_time} is older than
     *                                  {@code stepUpStartedAt} less the verifier's clock-skew allowance
     */
    public void verifyResult(StepUpChallenge challenge, IdTokenContent idToken, Instant stepUpStartedAt) {
        resultVerifier.verify(challenge, idToken, stepUpStartedAt);
    }

    /**
     * The elevated authorization request produced for a step-up: the URL to redirect to and the
     * fresh flow context to persist until the callback returns.
     *
     * @param authorizationUrl the authorization request URL: from {@code initiate} it carries the
     *                         authorization parameters, {@code acr_values} included when the challenge
     *                         asks for them; from {@code initiatePushed} it carries only
     *                         {@code client_id} and the issued {@code request_uri}
     * @param context          the fresh flow context bound to this step-up
     */
    public record StepUpRequest(String authorizationUrl, FlowContext context) {

        /**
         * @param authorizationUrl the authorization request URL; must not be {@code null}
         * @param context          the fresh flow context; must not be {@code null}
         */
        public StepUpRequest {
            Objects.requireNonNull(authorizationUrl, "authorizationUrl must not be null");
            Objects.requireNonNull(context, "context must not be null");
        }

        /**
         * Renders the request without its secrets, as
         * {@link AuthorizationCodeFlow.AuthorizationRedirect#toString()} does: only the endpoint is shown.
         *
         * @return the authorization endpoint, with the query and the context left out
         */
        @Override
        public String toString() {
            return "StepUpRequest[authorizationUrl=" + EndpointQuery.withoutQuery(authorizationUrl)
                    + ", context=<redacted>]";
        }
    }
}
