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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutStep;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * RP-initiated logout of a session ({@code SESSION-6}): ends the session locally first and only then hands
 * its tokens to the client engine's {@link LogoutStep}, which revokes them at the authorization server and
 * builds the end-session redirect (ADR-0033 Q2).
 * <p>
 * <strong>End first.</strong> {@link #logout} ends the session through {@link SessionBinding#end}, with cause
 * {@link SessionEndCause#LOGOUT}, before any network call is made: no handle resolves the session and its
 * tokens are cleared from the token store by the time {@link LogoutStep#logout} runs, so nothing the
 * revocation does — or fails to do — can keep the session alive.
 * <p>
 * <strong>Revocation is the engine's.</strong> The class has no revocation path of its own: the
 * {@link LogoutStep} revokes the refresh token first and then the access token, best effort, and never
 * throws on a revocation failure. A handle one of a session's last re-issues retired ends that session
 * like its current handle, so a logout that crosses a step-up still ends the session and revokes its
 * tokens. A handle that names no live session — unknown, retired longer ago than the session remembers, already ended or
 * expired — or a session that held no tokens leaves nothing to revoke: {@link LogoutStep} is not called, and
 * the result carries neither a redirect nor a state.
 * <p>
 * A back-channel logout needs no instance of this class: the provider has already ended the session, so
 * {@link SessionBinding#endAll} clears the tokens locally and revokes nothing.
 * <p>
 * The class holds no mutable state and is thread-safe when its collaborators are.
 *
 * @since 1.0
 */
public final class SessionLogout {

    private final SessionBinding sessionBinding;
    private final LogoutStep logoutStep;

    /**
     * @param sessionBinding the binding whose sessions are logged out, never {@code null}
     * @param logoutStep     the engine's logout step that revokes the ended session's tokens, never
     *                       {@code null}
     */
    public SessionLogout(SessionBinding sessionBinding, LogoutStep logoutStep) {
        this.sessionBinding = Objects.requireNonNull(sessionBinding, "sessionBinding must not be null");
        this.logoutStep = Objects.requireNonNull(logoutStep, "logoutStep must not be null");
    }

    /**
     * Logs out the session a handle names: ends it, and then revokes its tokens and builds the end-session
     * redirect through the {@link LogoutStep}.
     *
     * @param handle                the handle the logout request presented, never {@code null}
     * @param metadata              the resolved provider metadata, never {@code null}
     * @param auth                  the client authentication presented on the revocation requests, never
     *                              {@code null}
     * @param postLogoutRedirectUri the post-logout redirect URI, or {@code null} when no redirect is wanted
     * @param state                 the logout state to bind the redirect to, or {@code null} to have one
     *                              generated
     * @return the redirect and the state it carries, when one was built; a result with neither when the
     *         handle named no live session or the session held no tokens; never {@code null}
     * @throws NullPointerException  if {@code handle}, {@code metadata} or {@code auth} is {@code null}
     * @throws IllegalStateException if the session ended but clearing its tokens failed, as
     *                               {@link SessionBinding#end} reports it; the session has ended then, and
     *                               nothing is revoked
     */
    public LogoutStep.LogoutResult logout(SessionHandle handle, ProviderMetadata metadata, ClientAuthentication auth,
            @Nullable String postLogoutRedirectUri, @Nullable String state) {
        Objects.requireNonNull(handle, "handle must not be null");
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(auth, "auth must not be null");
        Optional<StoredToken> removed = sessionBinding.end(handle);
        if (removed.isEmpty()) {
            return new LogoutStep.LogoutResult(null, null);
        }
        return logoutStep.logout(removed.get(), metadata, auth, postLogoutRedirectUri, state);
    }
}
