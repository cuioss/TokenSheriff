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
import de.cuioss.sheriff.token.client.config.ResourceIndicatorValidator;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.internal.LogSanitizer;
import de.cuioss.sheriff.token.client.internal.ProviderBinding;
import de.cuioss.sheriff.token.client.internal.ScopeTokens;
import de.cuioss.sheriff.token.client.token.RefreshTokenFamilyRevokedException;
import de.cuioss.sheriff.token.client.token.RotationResult;
import de.cuioss.sheriff.token.client.token.RotationResult.ScopeDelta;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Drives the OAuth 2.0 {@code refresh_token} grant (RFC 6749 §6) with refresh-token rotation.
 * <p>
 * The flow builds the {@code grant_type=refresh_token} request, applies the configured
 * {@link ClientAuthentication} strategy (deliverable 3), exchanges it at the token endpoint through
 * {@link TokenEndpointClient}, and validates the returned access token through the
 * {@link TokenValidationBridge} ({@code CLIENT-20}). It returns only a validated token — a
 * successful HTTP exchange alone is never trusted.
 * <p>
 * When the authorization server issues a new refresh token (rotation, per the OAuth 2.0 Security
 * BCP), the {@link RotationResult} reports the rotated token and flags the rotation; the caller
 * feeds that transition into its {@link de.cuioss.sheriff.token.client.token.RefreshTokenFamily} so
 * a later replay of a superseded token is detected and the family revoked ({@code CLIENT-22}).
 * The family refuses such a replay, and every call on an already-revoked family, with
 * {@link RefreshTokenFamilyRevokedException}. That refusal is <strong>session-ending</strong>: the
 * caller owes it a revocation at the authorization server (RFC 7009, best-effort) and a clear of both
 * its stored token bundle and the family, forcing re-authentication — what
 * {@link de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager} does. A caller that runs
 * {@code refresh} and {@code rotate} in one {@code try} may route the refusal through
 * {@link #classify(Throwable)}, which never reads it as pre-redemption.
 * <p>
 * The flow also reconciles the scope the authorization server granted against the scope this client
 * requested, and reports the outcome on the {@link RotationResult}
 * ({@link RotationResult.ScopeDelta}). This is <strong>anomaly reporting, not compliance
 * enforcement</strong>: RFC 6749 §3.3 permits the server to grant a scope other than the one
 * requested provided it discloses the result, and the resource server remains the enforcement point
 * for an over-broad claim. A broadened grant is therefore accepted and {@code WARN}-logged by
 * default; it is refused with {@link ClientProtocolException} only when the deployment opts in via
 * {@code ClientConfiguration.strictScopeReconciliation}.
 * <p>
 * Both the validation refusal and the strict-posture scope refusal are raised <em>after</em> the token
 * endpoint has answered, and therefore after the authorization server has redeemed and possibly
 * rotated the presented refresh token — as is an unparseable success response, where rotation cannot
 * be determined at all. A caller holding a session cannot tell from the exception type alone whether
 * the token it still has stored is alive or dead, so each of those refusals <em>carries</em> the
 * {@link RefreshRedemption} it was raised under ({@link RedeemedRefreshFailure}), and
 * {@link #classify(Throwable)} reads it back. The validation refusal is caught by type, and that catch
 * is sufficient by construction: every request-path guard in the validation pipeline raises the
 * declared {@code TokenValidationException}, enforced by that module's {@code UncheckedThrowBoundaryTest},
 * so no pipeline failure can bypass this arm and be read as pre-redemption. The checks a caller runs on
 * the returned {@link RotationResult} before storing it — the refreshed ID token and the subject
 * binding, published as {@link RefreshResultVerifier} — are raised after redemption too, and carry the
 * same state ({@link RedeemedValidationRefusalException}, {@link RedeemedIdentityRefusalException}), so
 * {@code classify} reads them back exactly like the flow's own refusals.
 * <p>
 * A failure raised before that point carries no redemption, and {@code classify} splits that region in
 * two rather than collapsing it. Most of it is
 * {@link RefreshFailureClassification.Kind#PRE_REDEMPTION} — a connection failure, a DNS failure, an
 * SSRF-blocked target, a {@code 5xx} — where the client has no evidence the server judged the grant and
 * keeps the presented token locally, which is what keeps a transient network fault from being mistaken
 * for a burned credential. Keeping it is not server-side validity: a token request is a non-idempotent
 * {@code POST}, so after a connection failure or a {@code 5xx} the server may already have rotated the
 * token while the client never saw the response. The exception is a {@code 4xx}
 * the authorization server attributed to the credential itself (RFC 6749 §5.2 {@code invalid_grant}),
 * raised as {@link CredentialRejectedException} and classified
 * {@link RefreshFailureClassification.Kind#CREDENTIAL_REJECTED}: nothing was redeemed and there is no
 * successor, but the credential is dead and no retry will revive it. A {@code 4xx} refusing the
 * requested scope (RFC 6749 §5.2 {@code invalid_scope}) is raised as {@link InvalidScopeException} and
 * classified {@link RefreshFailureClassification.Kind#SCOPE_REFUSED}: no new token was issued and the
 * client has no evidence that the presented token was rotated, but repeating the request will not change
 * the answer. A {@code 4xx} refusing a requested RFC 8707 resource indicator ({@code invalid_target}) is
 * raised as {@link InvalidTargetException} and classified {@link RefreshFailureClassification.Kind#SCOPE_REFUSED}
 * as well: the server judged the request, not the credential, so the session is kept and no retry is
 * owed.
 * <p>
 * The signal rides on the exception rather than on a separate observer argument deliberately:
 * {@link #refresh(ProviderMetadata, String)} stays the one overridable entry point on this
 * subclassable type, so a subclass that intercepts, instruments or stubs a refresh stays on the
 * production path instead of silently becoming dead code.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-6">RFC 6749 §6 - Refreshing an Access Token</a>
 * @see <a href="https://datatracker.ietf.org/doc/html/draft-ietf-oauth-security-topics">OAuth 2.0 Security BCP</a>
 */
public class RefreshFlow {

    private static final CuiLogger LOGGER = new CuiLogger(RefreshFlow.class);

    private static final String PARAM_GRANT_TYPE = "grant_type";
    private static final String GRANT_REFRESH_TOKEN = "refresh_token";
    private static final String PARAM_REFRESH_TOKEN = "refresh_token";
    private static final String PARAM_SCOPE = "scope";

    /** The {@code scope} parameter is a space-delimited list (RFC 6749 §3.3); used to render one. */
    private static final String SCOPE_DELIMITER = " ";

    private final ClientConfiguration configuration;
    private final TokenEndpointClient tokenEndpointClient;
    private final TokenValidationBridge validationBridge;
    private final ClientAuthentication clientAuthentication;
    @Nullable
    private final SenderConstraint senderConstraint;

    /**
     * Creates an unconstrained refresh flow (plain bearer token, no DPoP/mTLS).
     *
     * @param configuration        the client configuration; must not be {@code null}
     * @param tokenEndpointClient  the token-endpoint transport; must not be {@code null}
     * @param validationBridge     the validation bridge; must not be {@code null}
     * @param clientAuthentication the client authentication strategy to present; must not be
     *                             {@code null}
     */
    public RefreshFlow(ClientConfiguration configuration,
            TokenEndpointClient tokenEndpointClient,
            TokenValidationBridge validationBridge,
            ClientAuthentication clientAuthentication) {
        this(configuration, tokenEndpointClient, validationBridge, clientAuthentication, null);
    }

    /**
     * Creates a refresh flow that, when a sender-constraint is supplied, attaches a DPoP proof to the
     * refresh request so the rotated access token is issued bound to the proof key ({@code CLIENT-11}).
     *
     * @param configuration        the client configuration; must not be {@code null}
     * @param tokenEndpointClient  the token-endpoint transport; must not be {@code null}
     * @param validationBridge     the validation bridge; must not be {@code null}
     * @param clientAuthentication the client authentication strategy to present; must not be
     *                             {@code null}
     * @param senderConstraint     the DPoP/mTLS sender-constraint to attach, or {@code null} for a
     *                             plain bearer refresh
     */
    public RefreshFlow(ClientConfiguration configuration,
            TokenEndpointClient tokenEndpointClient,
            TokenValidationBridge validationBridge,
            ClientAuthentication clientAuthentication,
            @Nullable SenderConstraint senderConstraint) {
        this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
        this.tokenEndpointClient = Objects.requireNonNull(tokenEndpointClient, "tokenEndpointClient must not be null");
        this.validationBridge = Objects.requireNonNull(validationBridge, "validationBridge must not be null");
        this.clientAuthentication = Objects.requireNonNull(clientAuthentication,
                "clientAuthentication must not be null");
        this.senderConstraint = senderConstraint;
    }

    /**
     * Exchanges a refresh token for a freshly validated access token, reporting any rotation and any
     * granted-scope delta.
     * <p>
     * The request carries the configured {@link ClientConfiguration#getScopes() scopes}, and they are
     * the baseline the granted scope is reconciled against. It names the configured
     * {@link ClientConfiguration#getResources() resources} (RFC 8707), one {@code resource} parameter
     * per entry; with none configured it sends none. This is the one entry point
     * {@link de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager} calls and the overridable
     * entry point of this type. It does not route through
     * {@link #refresh(ProviderMetadata, String, List)}, so a subclass that overrides only that overload
     * does not change what the lifecycle does.
     *
     * @param metadata     the resolved provider metadata carrying the token endpoint; must not be
     *                     {@code null}
     * @param refreshToken the refresh token to redeem; must not be {@code null} or blank
     * @return the rotation result carrying the validated access token, the refresh token to use
     *         next, the raw refreshed ID token (when the AS issued one) for the lifecycle
     *         consistency check (OIDC Core §12.2), and the granted scope with its reconciliation
     *         outcome
     * @throws de.cuioss.sheriff.token.commons.error.TransportException if the token request fails —
     *         thrown as the {@link CredentialRejectedException} subtype when the authorization server
     *         declared the presented refresh token invalid (RFC 6749 §5.2 {@code invalid_grant} on a
     *         {@code 4xx}), as the {@link InvalidScopeException} subtype when it refused the requested
     *         scope ({@code invalid_scope} on a {@code 4xx}), and as the {@link InvalidTargetException}
     *         subtype when it refused a requested resource indicator (RFC 8707 {@code invalid_target} on
     *         a {@code 4xx})
     * @throws de.cuioss.sheriff.token.validation.exception.TokenValidationException if the returned
     *         token fails validation or names another issuer than the configured one
     *         ({@code ISSUER_MISMATCH}), also when the validator trusts that issuer — thrown as the
     *         {@link RedeemedValidationRefusalException} subtype, because the grant was redeemed
     * @throws ClientProtocolException if {@code metadata} names another issuer than the configuration,
     *         raised before any request and classified
     *         {@link RefreshFailureClassification.Kind#PRE_REDEMPTION}; or if the granted scope is
     *         broader than the requested scope and
     *         {@code ClientConfiguration.strictScopeReconciliation} is enabled; never in the default
     *         lenient posture — thrown as the {@link RedeemedScopeRefusalException} subtype
     * @throws IllegalStateException if {@code metadata} carries no token endpoint: a document the caller
     *         built without one, since discovery refuses such a document; raised before any request
     */
    public RotationResult refresh(ProviderMetadata metadata, String refreshToken) {
        return redeem(metadata, refreshToken, configuration.getScopes(), configuration.getResources());
    }

    /**
     * Exchanges a refresh token for a freshly validated access token, requesting the given scopes
     * instead of the configured ones for this call only.
     * <p>
     * This overload is for callers that vary the requested scope per call. The given scopes are sent
     * as the {@code scope} parameter and are the baseline the granted scope is reconciled against, so
     * a grant that equals them is {@link ScopeDelta#EQUAL} even when it differs from the configured
     * scopes. The scopes are validated by the same scope-token rule as the configured scopes
     * ({@link ClientConfiguration#validateScopes(List)}); the shared {@link ClientConfiguration} is not
     * changed. The configured resources are named as by {@link #refresh(ProviderMetadata, String)}.
     * Every other behaviour — rotation, validation, sanitisation and the strict-posture refusal — is
     * that of {@link #refresh(ProviderMetadata, String)}.
     *
     * @param metadata     the resolved provider metadata carrying the token endpoint; must not be
     *                     {@code null}
     * @param refreshToken the refresh token to redeem; must not be {@code null} or blank
     * @param scopes       the scopes to request for this call, in request order; must not be
     *                     {@code null} or empty and must hold one scope-token per entry
     * @return the rotation result, as for {@link #refresh(ProviderMetadata, String)}, with the
     *         reconciliation outcome computed against {@code scopes}
     * @throws IllegalArgumentException if {@code scopes} is empty or holds a {@code null}, blank or
     *         multi-token entry
     * @throws de.cuioss.sheriff.token.commons.error.TransportException as for
     *         {@link #refresh(ProviderMetadata, String)}
     * @throws de.cuioss.sheriff.token.validation.exception.TokenValidationException if the returned
     *         token fails validation
     * @throws ClientProtocolException if the granted scope is broader than {@code scopes} and
     *         {@code ClientConfiguration.strictScopeReconciliation} is enabled — thrown as the
     *         {@link RedeemedScopeRefusalException} subtype
     * @throws IllegalStateException if {@code metadata} carries no token endpoint: a document the caller
     *         built without one, since discovery refuses such a document; raised before any request
     * @since 1.0
     */
    public RotationResult refresh(ProviderMetadata metadata, String refreshToken, List<String> scopes) {
        return redeem(metadata, refreshToken, perCallScopes(scopes), configuration.getResources());
    }

    /**
     * Exchanges a refresh token for a freshly validated access token, requesting the given scopes and
     * naming the given RFC 8707 resource indicators instead of the configured ones for this call only.
     * <p>
     * This overload lets one refresh token obtain access tokens for several audiences, one call per
     * resource set: each call sends one {@code resource} parameter per entry, in list order, and the
     * given list replaces the configured {@link ClientConfiguration#getResources() resources}; it is not
     * merged with them. The scopes are handled exactly as by
     * {@link #refresh(ProviderMetadata, String, List)}. Rotation still applies to the presented token:
     * when the authorization server rotates it, the result carries the successor, and the next call —
     * for whichever audience — must present that successor.
     * <p>
     * The engine adds no client-side audience check of the issued token and caches no token per
     * resource; the resource server remains the enforcement point for the audience.
     *
     * @param metadata     the resolved provider metadata carrying the token endpoint; must not be
     *                     {@code null}
     * @param refreshToken the refresh token to redeem; must not be {@code null} or blank
     * @param scopes       the scopes to request for this call, in request order; must not be
     *                     {@code null} or empty and must hold one scope-token per entry
     * @param resources    the resource indicators to name for this call, in request order; must not be
     *                     {@code null} or empty, at most {@value ResourceIndicatorValidator#MAX_RESOURCES}
     *                     entries, each an absolute {@code https} URI without user-info or fragment ({@code http} only
     *                     when the configuration allows insecure http), without repeats
     * @return the rotation result, as for {@link #refresh(ProviderMetadata, String, List)}
     * @throws IllegalArgumentException if {@code scopes} is invalid as for
     *         {@link #refresh(ProviderMetadata, String, List)}, or {@code resources} is empty or holds an
     *         invalid entry; the message never holds a refused value, and names the entry index when one
     *         entry is at fault
     * @throws de.cuioss.sheriff.token.commons.error.TransportException as for
     *         {@link #refresh(ProviderMetadata, String)}
     * @throws de.cuioss.sheriff.token.validation.exception.TokenValidationException if the returned
     *         token fails validation
     * @throws ClientProtocolException if the granted scope is broader than {@code scopes} and
     *         {@code ClientConfiguration.strictScopeReconciliation} is enabled — thrown as the
     *         {@link RedeemedScopeRefusalException} subtype
     * @throws IllegalStateException if {@code metadata} carries no token endpoint: a document the caller
     *         built without one, since discovery refuses such a document; raised before any request
     * @since 1.0
     */
    public RotationResult refresh(ProviderMetadata metadata, String refreshToken, List<String> scopes,
            List<String> resources) {
        List<String> requestedScopes = perCallScopes(scopes);
        List<String> requestedResources = ResourceIndicatorValidator.validateResources(resources,
                configuration.isAllowInsecureHttp());
        if (requestedResources.isEmpty()) {
            throw new IllegalArgumentException("per-call resources must not be empty; "
                    + "use refresh(metadata, refreshToken, scopes) to name the configured resources");
        }
        return redeem(metadata, refreshToken, requestedScopes, requestedResources);
    }

    /**
     * Exchanges a refresh token for a freshly validated access token, requesting the configured scopes and
     * naming the given RFC 8707 resource indicators.
     * <p>
     * This is the refresh of a session that was authorized for a resource list of its own, and the way to
     * name resources without naming scopes: a client that configures no scope sends none here either. The
     * list is the whole answer to which resources are named: an empty one names none, also when the client
     * configures some. When it equals the configured list, the call goes through the overridable
     * {@link #refresh(ProviderMetadata, String)}, so an override of that method governs every session that was
     * authorized with the configured resources.
     *
     * @param metadata     the resolved provider metadata carrying the token endpoint; must not be
     *                     {@code null}
     * @param refreshToken the refresh token to redeem; must not be {@code null} or blank
     * @param resources    the resource indicators to name, in request order, checked as by
     *                     {@link #refresh(ProviderMetadata, String, List, List)} but allowed to be empty; must
     *                     not be {@code null}
     * @return the rotation result, as for {@link #refresh(ProviderMetadata, String)}
     * @throws IllegalArgumentException if {@code resources} holds an invalid entry; the message never holds a
     *         refused value
     * @throws de.cuioss.sheriff.token.commons.error.TransportException as for
     *         {@link #refresh(ProviderMetadata, String)}
     * @throws de.cuioss.sheriff.token.validation.exception.TokenValidationException if the returned
     *         token fails validation
     * @throws ClientProtocolException as for {@link #refresh(ProviderMetadata, String)}
     * @throws IllegalStateException if {@code metadata} carries no token endpoint: a document the caller
     *         built without one, since discovery refuses such a document; raised before any request
     * @since 1.0
     */
    public RotationResult refreshForResources(ProviderMetadata metadata, String refreshToken,
            List<String> resources) {
        List<String> requestedResources = ResourceIndicatorValidator.validateResources(resources,
                configuration.isAllowInsecureHttp());
        return requestedResources.equals(configuration.getResources())
                ? refresh(metadata, refreshToken)
                : redeem(metadata, refreshToken, configuration.getScopes(), requestedResources);
    }

    private static List<String> perCallScopes(List<String> scopes) {
        List<String> requestedScopes = ClientConfiguration.validateScopes(scopes);
        if (requestedScopes.isEmpty()) {
            throw new IllegalArgumentException("per-call scopes must not be empty; "
                    + "use refresh(metadata, refreshToken) to request the configured scopes");
        }
        return requestedScopes;
    }

    /**
     * Performs the refresh exchange for the given requested scopes, which are both the {@code scope}
     * request parameter and the reconciliation baseline, naming the given resource indicators. An empty
     * scope list sends no {@code scope} parameter and reconciles to {@link ScopeDelta#UNDECLARED}; an
     * empty resource list sends no {@code resource} parameter and takes the
     * {@link TokenEndpointClient#requestToken(String, Map, Map, ClientAuthentication, SenderConstraint)} call.
     */
    private RotationResult redeem(ProviderMetadata metadata, String refreshToken, List<String> requestedScopes,
            List<String> requestedResources) {
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(refreshToken, "refreshToken must not be null");
        if (refreshToken.isBlank()) {
            throw new IllegalArgumentException("refreshToken must not be blank");
        }
        // Before anything is sent: the refresh token and the client credential go to the configured
        // provider only (CLIENT-16). The refusal carries no redemption, so it classifies as pre-redemption.
        ProviderBinding.requireDocumentOf(configuration, metadata.issuer);
        String tokenEndpoint = metadata.getTokenEndpoint()
                .orElseThrow(() -> new IllegalStateException("provider metadata is missing the token endpoint"));

        Map<String, String> form = new HashMap<>(Map.of(
                PARAM_GRANT_TYPE, GRANT_REFRESH_TOKEN,
                PARAM_REFRESH_TOKEN, refreshToken));
        if (!requestedScopes.isEmpty()) {
            form.put(PARAM_SCOPE, String.join(SCOPE_DELIMITER, requestedScopes));
        }

        // The token endpoint client applies the client authentication to each request it sends, so a
        // request sent again after a DPoP nonce challenge carries a credential of its own.
        Map<String, String> headers = Map.of();

        // A failure raised here that is NOT a RedeemedResponseException happened BEFORE the server
        // processed the request (connection failure, DNS failure, SSRF-blocked target, non-2xx), so it
        // carries no redemption state and the presented token is left in use — except for the one
        // non-2xx shape the server attributed to the credential itself, raised as
        // CredentialRejectedException. It is deliberately not caught: classify sorts both by type alone.
        TokenResponse tokenResponse = requestedResources.isEmpty()
                ? tokenEndpointClient.requestToken(tokenEndpoint, form, headers, clientAuthentication,
                senderConstraint)
                : tokenEndpointClient.requestToken(tokenEndpoint, form, requestedResources, headers,
                clientAuthentication, senderConstraint);

        // Rotation is resolved BEFORE the client-side checks below, because each of them can refuse the
        // exchange after the server has already burned the presented token — and each therefore throws
        // a RedeemedRefreshFailure carrying this state.
        String rotatedRefreshToken = resolveRefreshToken(refreshToken, tokenResponse.refreshToken);
        boolean rotated = !rotatedRefreshToken.equals(refreshToken);
        RefreshRedemption redemption = rotated
                ? RefreshRedemption.rotated(rotatedRefreshToken)
                : RefreshRedemption.notRotated();

        AccessTokenContent accessToken;
        try {
            accessToken = validationBridge.validateAccessToken(tokenResponse.accessToken);
            // The validator may trust several issuers; the refreshed token must name the configured one.
            ProviderBinding.requireIssuedByConfiguredIssuer(configuration, accessToken, "refreshed access token");
        } catch (TokenValidationException refused) {
            throw new RedeemedValidationRefusalException(refused, redemption);
        }
        LOGGER.debug("Refreshed access token for client '%s' (rotated=%s)", configuration.getClientId(), rotated);

        String grantedScope = tokenResponse.getScope().orElse(null);
        ScopeDelta scopeDelta = classifyScopeDelta(grantedScope, requestedScopes);
        reportScopeDelta(scopeDelta, grantedScope, requestedScopes, redemption);

        // The plausibility-capped lifetime, never the raw field: an absent, non-positive or absurd
        // expires_in maps to 0 ("no known expiry") instead of an overflowing or immortal expiry.
        return new RotationResult(accessToken, rotatedRefreshToken, tokenResponse.idToken,
                tokenResponse.getExpiresInSeconds().orElse(0L), rotated, grantedScope, scopeDelta);
    }

    /**
     * Classifies a refresh failure into the four situations a caller owes a different disposition —
     * see {@link RefreshFailureClassification}.
     * <p>
     * <strong>What it covers, and nothing else:</strong> a failure raised by
     * {@link #refresh(ProviderMetadata, String)}, {@link #refresh(ProviderMetadata, String, List)} or
     * {@link #refresh(ProviderMetadata, String, List, List)}, a
     * refusal raised by {@link RefreshResultVerifier} over the returned result — a
     * {@link RedeemedValidationRefusalException} or a {@link RedeemedIdentityRefusalException}, each
     * classified {@link RefreshFailureClassification.Kind#REDEEMED} by the redemption it carries — and a
     * {@link RefreshTokenFamilyRevokedException} raised by the
     * {@link de.cuioss.sheriff.token.client.token.RefreshTokenFamily} the caller feeds the rotation into.
     * Any other throwable — one raised by the caller's own store or sender-constraint checks, or by an
     * ID-token or subject check the caller runs itself instead of through
     * {@link RefreshResultVerifier}, for example — is outside its domain: it answers
     * {@link RefreshFailureClassification.Kind#PRE_REDEMPTION} for it, which is a statement about the
     * token exchange and says nothing about that other failure.
     * <p>
     * This is the single place the distinction is decided, and callers must use it rather than
     * enumerate exception types. It folds in the four cases that carry no redemption of their own:
     * {@link RedeemedResponseException}, a success status whose response was not accepted — where the
     * body could not be read, no {@link de.cuioss.sheriff.token.client.token.TokenResponse} is ever
     * constructed and rotation is therefore not computable even in principle, so it is mapped to
     * {@link RefreshRedemption#rotationUnknown()} and the presented token is presumed burned with no
     * successor to revoke; where the body was parsed and then refused (an unsupported or missing
     * {@code token_type}, a missing access token, a token not bound to the DPoP proof key) and names a
     * refresh token, it is mapped to {@link RefreshRedemption#rotated(String)} with that token, which
     * the server issued and the caller revokes, also when the server returned the presented token
     * again; and
     * {@link CredentialRejectedException}, a {@code 4xx} the authorization server attributed to the
     * presented credential itself, which redeemed nothing but leaves the credential dead;
     * {@link InvalidScopeException}, a {@code 4xx} refusal of the requested scope raised before any grant
     * was applied, and {@link InvalidTargetException}, a {@code 4xx} refusal of a requested RFC 8707
     * resource indicator raised at the same point, both mapped to
     * {@link RefreshFailureClassification.Kind#SCOPE_REFUSED} ahead of the {@code TransportException}
     * fallback so neither is ever read as a transient pre-redemption fault; and
     * {@link RefreshTokenFamilyRevokedException}, the family's reuse or already-revoked refusal.
     * <p>
     * The family refusal never classifies as pre-redemption, and which session-ending kind it gets
     * follows what the authorization server has already done. Raised by
     * {@link de.cuioss.sheriff.token.client.token.RefreshTokenFamily#rotate(String, String)}, it comes
     * after the server redeemed the presented token and issued the successor the refusal names, so it is
     * {@link RefreshFailureClassification.Kind#REDEEMED} with {@link RefreshRedemption#rotated(String)} —
     * the successor is a live credential to revoke — or with {@link RefreshRedemption#rotationUnknown()}
     * on a deserialized instance that lost it. Raised by
     * {@link de.cuioss.sheriff.token.client.token.RefreshTokenFamily#currentToken()}, no exchange took
     * place and there is no successor, so it is
     * {@link RefreshFailureClassification.Kind#CREDENTIAL_REJECTED}: nothing to revoke, but the session
     * must be cleared.
     * <p>
     * {@link RefreshFailureClassification.Kind#PRE_REDEMPTION} means the client has no evidence that the
     * server processed the grant, so it keeps the presented refresh token locally. That is what the
     * client knows, not what the server holds: after a connection failure or a {@code 5xx} the server
     * may already have rotated the token, and the next refresh is then refused. Treating the state as a
     * redemption would destroy a working session over a transient network fault in the common case;
     * treating it as a rejected credential would do the same.
     * <p>
     * A {@link JoinedRefreshException} is classified by the failure it carries: the caller that joined a
     * refresh owes the session what the caller that led it owes it.
     * <p>
     * {@link RedeemedRefreshFailure} is tested first because it is an interface: a future refusal type
     * that both implements it and extends one of the named classes must be classified by the state it
     * carries, not by its class.
     *
     * @param failure the failure {@code refresh}, {@link RefreshResultVerifier} or the refresh-token
     *                family raised; must not be {@code null}
     * @return the classification; never {@code null}
     */
    public static RefreshFailureClassification classify(Throwable failure) {
        Objects.requireNonNull(failure, "failure must not be null");
        if (failure instanceof JoinedRefreshException && failure.getCause() != null) {
            return classify(failure.getCause());
        }
        if (failure instanceof RedeemedRefreshFailure redeemed) {
            return RefreshFailureClassification.redeemed(redeemed.redemption());
        }
        if (failure instanceof RedeemedResponseException refusedResponse) {
            // A response that was parsed and then refused names its refresh token: the server issued it,
            // so it is the one to revoke. A body that could not be read names none.
            return RefreshFailureClassification.redeemed(refusedResponse.issuedRefreshToken()
                    .map(RefreshRedemption::rotated)
                    .orElseGet(RefreshRedemption::rotationUnknown));
        }
        if (failure instanceof CredentialRejectedException) {
            return RefreshFailureClassification.credentialRejected();
        }
        if (failure instanceof InvalidScopeException || failure instanceof InvalidTargetException) {
            return RefreshFailureClassification.scopeRefused();
        }
        if (failure instanceof RefreshTokenFamilyRevokedException revokedFamily) {
            return classifyRevokedFamily(revokedFamily);
        }
        return RefreshFailureClassification.preRedemption();
    }

    /**
     * Maps the family refusal onto the session-ending kind that matches what the authorization server
     * has already done — see {@link #classify(Throwable)}.
     */
    private static RefreshFailureClassification classifyRevokedFamily(
            RefreshTokenFamilyRevokedException revokedFamily) {
        if (!revokedFamily.isRaisedOnRotation()) {
            return RefreshFailureClassification.credentialRejected();
        }
        return RefreshFailureClassification.redeemed(revokedFamily.getRotatedRefreshToken()
                .map(RefreshRedemption::rotated)
                .orElseGet(RefreshRedemption::rotationUnknown));
    }

    /**
     * Classifies the scope the authorization server granted against the scope this client requested.
     * <p>
     * A pure query — it neither logs nor throws;
     * {@link #reportScopeDelta(ScopeDelta, String, List, RefreshRedemption)} owns those effects.
     * Reconciliation is skipped (yielding {@link ScopeDelta#UNDECLARED}) when this call requested no
     * scope, since there is then no baseline to compare against, and when the AS omitted the
     * {@code scope} parameter, which RFC 6749 §5.1 defines as identical to the requested scope.
     * <p>
     * A granted set that both adds an unrequested scope and drops a requested one is classified
     * {@link ScopeDelta#BROADENED}: the unrequested member is the signal that matters, and folding the
     * mixed case into the broader classification keeps the opt-in strict posture from silently
     * accepting a grant it was enabled to refuse.
     *
     * @param grantedScope    the raw granted {@code scope} value, or {@code null} when the AS omitted it
     * @param requestedScopes the scopes this call requested — the reconciliation baseline
     * @return the reconciliation outcome; never {@code null}
     */
    private static ScopeDelta classifyScopeDelta(@Nullable String grantedScope, List<String> requestedScopes) {
        if (requestedScopes.isEmpty() || grantedScope == null || grantedScope.isBlank()) {
            return ScopeDelta.UNDECLARED;
        }
        Set<String> granted = ScopeTokens.split(grantedScope);
        Set<String> requested = new HashSet<>(requestedScopes);
        if (granted.equals(requested)) {
            return ScopeDelta.EQUAL;
        }
        if (requested.containsAll(granted)) {
            return ScopeDelta.NARROWED;
        }
        return ScopeDelta.BROADENED;
    }

    /**
     * Applies the configured disposition for a reconciliation outcome.
     * <p>
     * A broadened grant is refused with {@link ClientProtocolException} only under the opt-in strict
     * posture ({@code ClientConfiguration.strictScopeReconciliation}); by default it is accepted and
     * reported at {@code WARN} so the delta is observable rather than invisible. A narrowed grant is
     * accepted and reported in both postures. {@link ScopeDelta#EQUAL} and
     * {@link ScopeDelta#UNDECLARED} are accepted silently.
     * <p>
     * The granted value crossed a trust boundary, so it is sanitized before interpolation into the log
     * template and the exception message (CWE-117 log forging).
     *
     * @param scopeDelta      the reconciliation outcome
     * @param grantedScope    the raw granted {@code scope} value, or {@code null} when the AS omitted it
     * @param requestedScopes the scopes this call requested — the reconciliation baseline
     * @param redemption      what the authorization server did to the presented refresh token, carried
     *                        on the refusal so the caller can fail the session closed
     * @throws RedeemedScopeRefusalException when the grant is broadened and strict reconciliation is
     *         enabled — a {@link ClientProtocolException} subtype, so the documented contract is
     *         unchanged
     */
    private void reportScopeDelta(ScopeDelta scopeDelta, @Nullable String grantedScope,
            List<String> requestedScopes, RefreshRedemption redemption) {
        if (scopeDelta == ScopeDelta.EQUAL || scopeDelta == ScopeDelta.UNDECLARED) {
            return;
        }
        String safeGranted = LogSanitizer.sanitize(grantedScope);
        String requested = String.join(SCOPE_DELIMITER, requestedScopes);
        if (scopeDelta == ScopeDelta.NARROWED) {
            LOGGER.warn(ClientLogMessages.WARN.SCOPE_NARROWED, safeGranted, requested);
            return;
        }
        if (configuration.isStrictScopeReconciliation()) {
            throw new RedeemedScopeRefusalException(
                    "Authorization server granted a broader scope than requested on refresh; granted '"
                            + safeGranted + "', requested '" + requested
                            + "'. Refused because strictScopeReconciliation is enabled.",
                    redemption);
        }
        LOGGER.warn(ClientLogMessages.WARN.SCOPE_BROADENED, safeGranted, requested);
    }

    /**
     * Resolves the refresh token to use for the next refresh: the rotated token the AS returned, or
     * the presented token when the AS chose not to rotate (RFC 6749 §6 permits omitting it).
     *
     * @param presented the refresh token presented in the request
     * @param issued    the refresh token the AS returned; {@code null} or blank when it did not rotate
     * @return the refresh token to use for the next refresh
     */
    private static String resolveRefreshToken(String presented, @Nullable String issued) {
        if (issued != null && !issued.isBlank()) {
            return issued;
        }
        return presented;
    }
}
