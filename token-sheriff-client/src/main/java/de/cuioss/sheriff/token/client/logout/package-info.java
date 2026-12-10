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
/**
 * Logout — the RP-initiated OpenID Connect {@code end_session_endpoint} flow ({@code CLIENT-13}) and
 * the handling of OpenID Connect Back-Channel Logout tokens ({@code CLIENT-35}).
 * <p>
 * {@link de.cuioss.sheriff.token.client.logout.EndSessionFlow} builds the front-channel logout
 * redirect, refusing to build without an {@code id_token_hint} or {@code state} and validating the
 * {@code post_logout_redirect_uri} through
 * {@link de.cuioss.sheriff.token.client.logout.PostLogoutRedirectValidator}, which matches only by
 * exact, whole-string equality against a registered allow-list (open-redirect defence). Revoking the
 * session's held tokens is done via the {@code lifecycle} package before redirecting.
 * <p>
 * {@link de.cuioss.sheriff.token.client.logout.BackChannelLogoutHandler} validates a back-channel
 * {@code logout_token} through a caller-built
 * {@link de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator} and maps an accepted token to a
 * {@link de.cuioss.sheriff.token.client.logout.LogoutSessionSelector} — the one session named by
 * {@code sid}, or every session of the issuer and {@code sub} when no {@code sid} is present. A refused
 * token passes the validator's {@link de.cuioss.sheriff.token.validation.logout.LogoutTokenCheck} through
 * unchanged in a {@link de.cuioss.sheriff.token.client.logout.BackChannelLogoutResult}. The validator owns
 * the replay guard ({@code VALIDATION-10.5}); the handler keeps no {@code jti} memory of its own. The HTTP
 * receiver of the back-channel request and the lookup and ending of the selected sessions stay with the
 * caller.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.client.logout;

import org.jspecify.annotations.NullMarked;
