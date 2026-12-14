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
 * Bounded, browser-bound store for unfinished logins ({@code CLIENT-37}).
 * <p>
 * The store keeps the {@link de.cuioss.sheriff.token.client.flow.FlowContext} of an authorization
 * request that has been started but not yet completed, under a random opaque reference, and hands it
 * out exactly once to the browser that started the login. It is bounded per source and in total, with
 * the defaults of ADR-0033 Q3 inside the floors and ceilings that
 * {@link de.cuioss.sheriff.token.client.pending.PendingAuthorizationLimits} enforces.
 * <p>
 * The package is an engine seam: it handles no cookie, HTTP or session type. The source key and the
 * binding value are opaque inputs that the application derives, typically at a BFF edge, and the
 * binding of a pending login to the starting browser (ADR-0033 Q8) is what makes the authorization
 * callback safe to accept without an {@code Origin} / {@code Sec-Fetch-Site} check.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.client.pending;

import org.jspecify.annotations.NullMarked;
