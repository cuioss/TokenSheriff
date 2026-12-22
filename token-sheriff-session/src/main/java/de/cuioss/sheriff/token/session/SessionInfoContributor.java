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

import java.util.Map;

/**
 * The contributor SPI of the session-info view ({@code SESSION-10}; ADR-0033 Q11): how an application adds
 * its own domain members to the view — rights, a pseudonym, a first-login flag — without writing a view of
 * its own.
 * <p>
 * <strong>A contributor cannot widen the allowlist.</strong> What a contributor returns is a set of
 * candidates, not of disclosures. Each member passes the same operator allowlist and the same selection as a
 * claim of the ID token: a member whose name the operator has not allowed is dropped, whatever the
 * contributor intended. A member that carries the name of a claim the validated ID token holds is dropped
 * too, so a contributor cannot replace a validated claim with a value of its own.
 * <p>
 * <strong>Called on every view.</strong> The view is polled; a contributor runs on each answer for a live
 * session and should be cheap. It is given the session only, never a token. Whatever it throws leaves the
 * view unanswered and reaches the view's caller, which answers without disclosing anything.
 * <p>
 * Implementations are framework-agnostic and safe for concurrent use.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface SessionInfoContributor {

    /**
     * Returns the domain members the application offers for the session's view.
     *
     * @param session the live session the view is answered for, never {@code null}
     * @return the candidate members by name, never {@code null}, possibly empty; a {@code null} value is
     *         left out. Each value is rendered as JSON by the caller's edge and should be a
     *         {@link Map}, a {@link java.util.List}, a {@link Number}, a {@link Boolean} or a
     *         {@link String}
     */
    Map<String, Object> contribute(ResolvedSession session);
}
