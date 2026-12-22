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
 * Root package of the opt-in, framework-neutral Token-Sheriff <em>session</em> layer.
 * <p>
 * The module sits above the client engine ({@code token-sheriff-client}) and implements the session
 * requirements SESSION-1 to SESSION-10, which {@code doc/session/requirements.adoc} defines; the design
 * they follow was decided in
 * {@code doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc}:
 * <ul>
 *   <li>SESSION-1 — an immutable session record that holds no raw token and whose {@code iss} and
 *       {@code sub} are fixed for the session's life, a re-issuable random browser-facing handle, and a
 *       per-process store bounded in total and per subject;</li>
 *   <li>SESSION-2 — an absolute and an idle deadline per session, evaluated against an injectable
 *       {@link java.time.Clock};</li>
 *   <li>SESSION-3 — {@code bind} versus the compare-and-set writes {@code persist} and {@code reissue}
 *       behind the server-mode binding seam, so that ending a session always wins over an in-flight
 *       write;</li>
 *   <li>SESSION-4 — {@link de.cuioss.sheriff.token.session.SessionBinding#bindReplacing bindReplacing}:
 *       a login ends the session the browser presented before it binds the new one;</li>
 *   <li>SESSION-5 — {@link de.cuioss.sheriff.token.session.SessionRefreshCoordinator}: a refresh near
 *       expiry through {@code TokenLifecycleManager.refreshBearer}, with a bounded back-off;</li>
 *   <li>SESSION-6 — {@link de.cuioss.sheriff.token.session.SessionLogout}: RP-initiated logout that ends
 *       the session before the engine's {@code LogoutStep} revokes its tokens, beside the back-channel
 *       {@code endAll}, which revokes nothing;</li>
 *   <li>SESSION-7 — {@link de.cuioss.sheriff.token.session.SessionEndedListener}: one event per ended
 *       session, with its {@link de.cuioss.sheriff.token.session.SessionEndCause cause} and a stable,
 *       non-secret reference;</li>
 *   <li>SESSION-8 — {@link de.cuioss.sheriff.token.session.SessionStepUp}: a step-up of the session's own
 *       user is merged into the live session through a single-use, bounded transaction that carries the
 *       consumer's opaque pending action; a result for another {@code iss} or {@code sub} is refused, and
 *       a logout during the step-up wins;</li>
 *   <li>SESSION-9 — {@link de.cuioss.sheriff.token.session.SessionCookieBinding}: the cookie-level seam,
 *       the raw {@code Cookie} header in and {@code Set-Cookie} values out, with the server-mode
 *       {@link de.cuioss.sheriff.token.session.ServerSessionCookieBinding} layered over the handle-level
 *       {@link de.cuioss.sheriff.token.session.SessionBinding}; a sealed-cookie binding stays with the
 *       consumer that needs it and implements the same interface;</li>
 *   <li>SESSION-10 — {@link de.cuioss.sheriff.token.session.SessionInfoView}: the session-info view and
 *       logged-in sentinel, capped by the operator's claim allowlist, in native JSON types, answered
 *       without renewing the session.</li>
 * </ul>
 * <p>
 * Token custody stays in the client engine: tokens are held by its {@code TokenLifecycleManager} over a
 * {@code TokenStore}, keyed by the internal session id, and every way a session ends clears them through
 * {@code TokenLifecycleManager.revokeAndClear}. The module is pure Java with no framework dependency: it
 * reads no request and writes no response, and a consumer's edge passes it header values and renders what
 * it answers. See
 * {@code doc/session/architecture.adoc} for the module map.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.session;

import org.jspecify.annotations.NullMarked;
