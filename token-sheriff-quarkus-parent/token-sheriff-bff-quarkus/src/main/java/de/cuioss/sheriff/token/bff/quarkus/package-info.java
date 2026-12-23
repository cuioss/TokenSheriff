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
 * Runtime module of the opt-in Quarkus extension for the backend-for-frontend layer (ADR-0033).
 * <p>
 * The extension binds the framework-neutral {@code token-sheriff-session} module and the client engine to
 * HTTP. Switched on with {@code sheriff.bff.enabled=true}, it serves, under a configurable root path:
 * <ul>
 *   <li>the login start, the callback, the RP-initiated logout, the back-channel logout and the step-up
 *       ({@code BFF-1});</li>
 *   <li>the session-info endpoint, a thin edge over the session module's view ({@code BFF-9}).</li>
 * </ul>
 * {@link de.cuioss.sheriff.token.bff.quarkus.BffEndpoints} holds what each endpoint does and knows no HTTP
 * framework: a {@link de.cuioss.sheriff.token.bff.quarkus.BffRequest} goes in and a
 * {@link de.cuioss.sheriff.token.bff.quarkus.BffResponse} comes out.
 * {@link de.cuioss.sheriff.token.bff.quarkus.BffRouteRegistrar} registers the endpoints as routes, and
 * {@link de.cuioss.sheriff.token.bff.quarkus.TokenSheriffBffProducer} assembles them from the
 * configuration and checks that configuration when the application starts ({@code BFF-8}).
 * <p>
 * Every cookie is {@code __Host-}, {@code HttpOnly} and {@code Secure} ({@code BFF-2}); every response is
 * {@code Cache-Control: no-store}. No token, session handle or cookie value is ever logged.
 * <p>
 * The build-time counterpart lives in {@code token-sheriff-bff-quarkus-deployment}.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.bff.quarkus;

import org.jspecify.annotations.NullMarked;
