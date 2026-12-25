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
package de.cuioss.sheriff.token.client.logout;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.lifecycle.RevocationClient;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The engine's logout step: revokes a session's tokens at the authorization server after the session
 * was destroyed locally, and builds the RP-initiated logout redirect when one can be built (ADR-0033
 * Q2).
 * <p>
 * <strong>Destroy locally first.</strong> {@link #logout} takes the {@link StoredToken} the caller has
 * already removed from its store. The local session is therefore gone before any network call is made,
 * and nothing this step does — or fails to do — can keep it alive.
 * <p>
 * <strong>Best-effort revocation, refresh token first.</strong> The refresh token is revoked first (when
 * the bundle carries one, with the RFC 7009 hint {@code refresh_token}), because it is the long-lived
 * credential; the access token follows (hint {@code access_token}). Both go through
 * {@link RevocationClient#revokeIfSupported}, so nothing is sent when the provider advertises no
 * {@code revocation_endpoint}. The two revocations are independent: a failure of the first does not
 * skip the second.
 * <p>
 * <strong>Never throws on a revocation failure.</strong> A failed revocation cannot undo the local
 * logout, so it is reported, not raised. The step deliberately catches every unchecked exception from
 * the revocation call — the documented {@link de.cuioss.sheriff.token.commons.error.TransportException}
 * as well as anything an overriding {@code RevocationClient#revoke} may throw. The first failure of a
 * step instance logs {@code WARN} {@code TokenSheriffClient-119}; later failures of the same instance log at
 * {@code DEBUG} only, until a logout has revoked every token it held, so an authorization server whose
 * revocation endpoint is down does not flood the log and its next outage is reported again.
 * <p>
 * <strong>Redirect or none.</strong> The end-session redirect is built only when the provider advertises
 * an {@code end_session_endpoint}, the bundle carries an ID token, and a post-logout redirect URI is
 * given. It carries the supplied {@code state}, or one from {@link EndSessionFlow#generateState()} when
 * none is supplied, and {@link LogoutResult#state()} reports the state used so the caller can bind it to
 * the session and check it with {@link EndSessionFlow#verifyPostLogoutState} on the way back. A redirect
 * that cannot be built — an unregistered redirect URI, a non-TLS endpoint, a blank value — yields no
 * redirect and a {@code DEBUG} line, never an exception.
 * <p>
 * No log record or message of this step carries a token value: revocation failures name the token type
 * hint and the exception class only.
 * <p>
 * The class is thread-safe; the only mutable state is the failure latch.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7009">RFC 7009 - OAuth 2.0 Token Revocation</a>
 * @see <a href="https://openid.net/specs/openid-connect-rpinitiated-1_0.html">OpenID Connect RP-Initiated Logout 1.0</a>
 */
public class LogoutStep {

    private static final CuiLogger LOGGER = new CuiLogger(LogoutStep.class);

    static final String HINT_REFRESH_TOKEN = "refresh_token";
    static final String HINT_ACCESS_TOKEN = "access_token";

    private final RevocationClient revocationClient;
    private final EndSessionFlow endSessionFlow;

    /**
     * Set by the first revocation failure; later failures log at DEBUG only, until a logout whose
     * revocations all succeeded clears it: the next failure is a new outage.
     */
    private final AtomicBoolean revocationFailureReported = new AtomicBoolean(false);

    /**
     * @param revocationClient the RFC 7009 revocation client; must not be {@code null}
     * @param endSessionFlow   the RP-initiated logout flow building the redirect; must not be
     *                         {@code null}
     */
    public LogoutStep(RevocationClient revocationClient, EndSessionFlow endSessionFlow) {
        this.revocationClient = Objects.requireNonNull(revocationClient, "revocationClient must not be null");
        this.endSessionFlow = Objects.requireNonNull(endSessionFlow, "endSessionFlow must not be null");
    }

    /**
     * Revokes the removed session's tokens best effort and builds the end-session redirect when possible.
     *
     * @param removed               the token bundle the caller has already removed from its store; must
     *                              not be {@code null}
     * @param metadata              the resolved provider metadata; must not be {@code null}
     * @param auth                  the client authentication presented on the revocation requests; must
     *                              not be {@code null}
     * @param postLogoutRedirectUri the post-logout redirect URI, or {@code null} when no redirect is
     *                              wanted
     * @param state                 the session-bound logout state, or {@code null} to have one generated
     * @return the redirect, when one was built, and the state it carries; never {@code null}
     * @throws NullPointerException if {@code removed}, {@code metadata} or {@code auth} is {@code null}
     */
    public LogoutResult logout(StoredToken removed, ProviderMetadata metadata, ClientAuthentication auth,
            @Nullable String postLogoutRedirectUri, @Nullable String state) {
        Objects.requireNonNull(removed, "removed must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(auth, "auth must not be null");

        String refreshToken = removed.refreshToken();
        boolean revoked = refreshToken == null || refreshToken.isBlank()
                || revokeBestEffort(metadata, refreshToken, HINT_REFRESH_TOKEN, auth);
        revoked &= revokeBestEffort(metadata, removed.accessToken(), HINT_ACCESS_TOKEN, auth);
        if (revoked) {
            revocationFailureReported.set(false);
        }

        return buildRedirect(metadata, removed.idToken(), postLogoutRedirectUri, state);
    }

    /**
     * Revokes one token and reports, never raises, a failure. The catch is deliberately broad: besides
     * the documented {@code TransportException}, an overriding {@code RevocationClient#revoke} may throw
     * any unchecked exception, and none of them may abort a logout whose local part is already done.
     * The catch names {@link RuntimeException}, not {@code Throwable} or {@code Error}, so no Sonar rule
     * needs suppressing; like the module's other deliberate broad catches it is marked for the rewrite
     * tool only.
     *
     * @return whether the token was revoked; {@code false} also when the provider advertises no endpoint,
     *         where nothing was sent and nothing is known about the authorization server
     */
    private boolean revokeBestEffort(ProviderMetadata metadata, String token, String tokenTypeHint,
            ClientAuthentication auth) {
        try {
            return revocationClient.revokeIfSupported(metadata, token, tokenTypeHint, auth);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            if (revocationFailureReported.compareAndSet(false, true)) {
                LOGGER.warn(ClientLogMessages.WARN.LOGOUT_REVOCATION_FAILED, tokenTypeHint, e.getClass().getName());
            } else {
                LOGGER.debug("Logout revocation of the %s failed again: %s", tokenTypeHint,
                        e.getClass().getName());
            }
            return false;
        }
    }

    private LogoutResult buildRedirect(ProviderMetadata metadata, @Nullable String idToken,
            @Nullable String postLogoutRedirectUri, @Nullable String state) {
        Optional<String> endSessionEndpoint = metadata.getEndSessionEndpoint();
        if (endSessionEndpoint.isEmpty() || idToken == null || postLogoutRedirectUri == null) {
            LOGGER.debug("No end-session redirect: endpoint advertised=%s, ID token present=%s, redirect URI given=%s",
                    endSessionEndpoint.isPresent(), idToken != null, postLogoutRedirectUri != null);
            return LogoutResult.none();
        }
        String effectiveState = state != null ? state : endSessionFlow.generateState();
        try {
            String redirect = endSessionFlow.buildLogoutRedirect(endSessionEndpoint.get(), idToken,
                    postLogoutRedirectUri, effectiveState);
            return new LogoutResult(redirect, effectiveState);
        } catch (ClientProtocolException | IllegalArgumentException e) {
            LOGGER.debug("End-session redirect could not be built: %s", e.getClass().getName());
            return LogoutResult.none();
        }
    }

    /**
     * The outcome of a {@link LogoutStep#logout} call.
     * <p>
     * Both components are optional and, following ADR-0014, typed {@link Nullable} and carry
     * {@code null} when absent; no {@link Optional} is stored. A result either carries both values or
     * neither: the state is reported exactly when a redirect was built.
     *
     * @param redirect the end-session redirect URL, or {@code null} when none was built
     * @param state    the logout {@code state} the redirect carries — the supplied or the generated one —
     *                 or {@code null} when no redirect was built
     * @since 1.0
     */
    public record LogoutResult(@Nullable String redirect, @Nullable String state) {

        private static LogoutResult none() {
            return new LogoutResult(null, null);
        }

        /**
         * Renders the result without its values: the redirect URL carries the ID token as
         * {@code id_token_hint} and the session-bound {@code state}, so only their presence is shown.
         *
         * @return a redacted string representation carrying no token or state value
         */
        @Override
        public String toString() {
            return "LogoutResult[redirect=" + (redirect != null ? "<redacted>" : "empty")
                    + ", state=" + (state != null ? "<redacted>" : "empty") + "]";
        }
    }
}
