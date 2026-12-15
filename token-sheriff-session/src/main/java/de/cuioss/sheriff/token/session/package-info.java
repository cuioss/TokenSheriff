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
 * requirements SESSION-1 to SESSION-3 decided in
 * {@code doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc}:
 * <ul>
 *   <li>SESSION-1 — an immutable session record that holds no raw token, a re-issuable random
 *       browser-facing handle, and a per-process store bounded in total and per subject;</li>
 *   <li>SESSION-2 — an absolute and an idle deadline per session, evaluated against an injectable
 *       {@link java.time.Clock};</li>
 *   <li>SESSION-3 — {@code bind} versus {@code persist} semantics behind the server-mode binding seam,
 *       so that ending a session always wins over an in-flight write.</li>
 * </ul>
 * <p>
 * Token custody stays in the client engine: tokens are held by its {@code TokenLifecycleManager} over a
 * {@code TokenStore}, keyed by the internal session id, and every way a session ends clears them through
 * {@code TokenLifecycleManager.revokeAndClear}. The module is pure Java with no framework dependency. See
 * {@code doc/session/architecture.adoc} for the module map.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.session;

import org.jspecify.annotations.NullMarked;
