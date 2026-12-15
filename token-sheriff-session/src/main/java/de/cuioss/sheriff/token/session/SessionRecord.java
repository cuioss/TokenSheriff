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

import lombok.Builder;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * The identity of one authenticated session ({@code SESSION-1}): the claims a login established, and
 * nothing else.
 * <p>
 * <strong>No token material.</strong> The record holds no access, refresh or ID token. Tokens stay in the
 * client engine's {@code TokenLifecycleManager} over its {@code TokenStore}, keyed by the session's
 * internal id (ADR-0033 Q5). The internal id, the browser-facing {@link SessionHandle} and both deadlines
 * are store-side state beside the record, not components of it, so recording an access or re-issuing the
 * handle never rewrites the record.
 * <p>
 * <strong>Logout keys.</strong> {@link #iss()} with {@link #sid()} and {@link #iss()} with {@link #sub()}
 * are the two keys a back-channel logout names a session by — the {@code BySession} and {@code BySubject}
 * selectors of the client engine's {@code LogoutSessionSelector}.
 * <p>
 * <strong>Immutability.</strong> {@link #amr()} and {@link #groups()} are copied into unmodifiable lists
 * on construction. Two records are equal when every component is equal; {@code persist} relies on that
 * equality to detect a record replaced since it was resolved.
 * <p>
 * {@link #toString()} names no claim value, so a record never leaks an identity into a log line or an
 * exception message.
 *
 * @param iss      the issuer that authenticated the session, never {@code null}
 * @param sub      the subject the issuer authenticated, never {@code null}
 * @param sid      the issuer's session id ({@code sid} claim), {@code null} when the issuer sent none
 *                 (ADR-0014)
 * @param acr      the authentication context class reference, {@code null} when absent
 * @param amr      the authentication methods references, never {@code null}, may be empty
 * @param authTime the instant the issuer authenticated the subject, {@code null} when absent
 * @param groups   the group memberships the login established, never {@code null}, may be empty
 * @since 1.0
 */
@Builder
public record SessionRecord(
        String iss,
        String sub,
        @Nullable String sid,
        @Nullable String acr,
        List<String> amr,
        @Nullable Instant authTime,
        List<String> groups) {

    /**
     * Rejects absent mandatory components and copies both lists.
     *
     * @throws NullPointerException if {@code iss}, {@code sub}, {@code amr} or {@code groups} is
     *                              {@code null}, or if a list contains a {@code null} element
     */
    public SessionRecord {
        Objects.requireNonNull(iss, "iss must not be null");
        Objects.requireNonNull(sub, "sub must not be null");
        amr = List.copyOf(Objects.requireNonNull(amr, "amr must not be null"));
        groups = List.copyOf(Objects.requireNonNull(groups, "groups must not be null"));
    }

    /**
     * Overridden so that no claim value reaches a log line, an exception message or a debugger view.
     *
     * @return a representation that carries no claim value
     */
    @Override
    public String toString() {
        return "SessionRecord[claims redacted]";
    }
}
