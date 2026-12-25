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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Objects;

/**
 * The answer of {@link SessionStepUp#complete} ({@code SESSION-8}): whether the step-up was merged into the
 * session, and what the browser is told.
 * <p>
 * Only {@link Kind#COMPLETED} wrote anything. A step-up whose result was refused — it does not satisfy the
 * challenge, or it names another issuer or subject than the session — is not an outcome: the refusal of
 * the client engine reaches the caller as its exception.
 *
 * @param kind             what the completion found, never {@code null}
 * @param verified         the pending action and the verified values, for {@link Kind#COMPLETED};
 *                         {@code null} otherwise
 * @param setCookieHeaders the {@code Set-Cookie} values that carry the re-issued session, for
 *                         {@link Kind#COMPLETED}; empty otherwise; never {@code null}; copied
 * @param replaced         the grant the step-up's grant replaced, for {@link Kind#COMPLETED} when the session
 *                         held one; {@code null} otherwise. The step-up revokes nothing: the caller decides
 * @since 1.0
 */
public record StepUpCompletion(Kind kind, @Nullable VerifiedStepUp verified, List<String> setCookieHeaders,
@Nullable ReplacedGrant replaced) {

    /**
     * @throws NullPointerException     if {@code kind} or {@code setCookieHeaders} is {@code null}
     * @throws IllegalArgumentException if the verified values are absent for {@link Kind#COMPLETED}, or
     *                                  present, or accompanied by a cookie or a replaced grant, for
     *                                  another kind
     */
    public StepUpCompletion {
        Objects.requireNonNull(kind, "kind must not be null");
        setCookieHeaders = List.copyOf(Objects.requireNonNull(setCookieHeaders,
                "setCookieHeaders must not be null"));
        boolean completed = kind == Kind.COMPLETED;
        if ((verified != null) != completed || (!completed && !(setCookieHeaders.isEmpty() && replaced == null))) {
            throw new IllegalArgumentException("the components do not match the kind " + kind);
        }
    }

    static StepUpCompletion of(Kind kind) {
        return new StepUpCompletion(kind, null, List.of(), null);
    }

    static StepUpCompletion completed(VerifiedStepUp verified, List<String> setCookieHeaders,
            @Nullable ReplacedGrant replaced) {
        return new StepUpCompletion(Kind.COMPLETED, verified, setCookieHeaders, replaced);
    }

    /**
     * Names the kind and the number of cookies only: a {@code Set-Cookie} value is the session's credential,
     * and the verified values carry the consumer's pending action.
     *
     * @return a representation that carries neither
     */
    @Override
    public String toString() {
        return "StepUpCompletion[kind=" + kind + ", setCookieHeaders=" + setCookieHeaders.size() + "]";
    }

    /**
     * The grant a completed step-up replaced. Its tokens are still valid at the authorization server, and no
     * session holds them any more.
     * <p>
     * <strong>What a caller may revoke.</strong> The access token, always. The refresh token only when
     * {@code sameProviderSession} is {@code false}: RFC 7009 §2.1 lets an authorization server end what
     * belongs to the same authorization with it, and some end the client's whole session at the provider —
     * Keycloak does. The step-up's own grant lives in that session, so it would end as well.
     *
     * @param tokens              the bundle the session held, never {@code null}
     * @param sameProviderSession whether the new grant may belong to the provider session of the replaced one.
     *                            {@code false} only when the new ID token names a {@code sid}, the session's
     *                            record named another one, and the ID token of {@code tokens} does not
     *                            contradict the record: it is absent, names no {@code sid}, or names one that
     *                            is not the new one either. An ID token that cannot be read contradicts it
     * @since 1.0
     */
    public record ReplacedGrant(StoredToken tokens, boolean sameProviderSession) {

        /**
         * @throws NullPointerException if {@code tokens} is {@code null}
         */
        public ReplacedGrant {
            Objects.requireNonNull(tokens, "tokens must not be null");
        }
    }

    /**
     * What {@link SessionStepUp#complete} found.
     *
     * @since 1.0
     */
    public enum Kind {

        /**
         * The request carries no live session — it was logged out, or expired, while the user was at the
         * identity provider. Nothing was taken, exchanged or written.
         */
        NO_SESSION,

        /**
         * No step-up transaction of this session answers to the callback's {@code state}: it is unknown, it
         * has expired, it was completed before, or another session started it. Nothing was exchanged or
         * written; a transaction of another session stays in place.
         */
        UNKNOWN_TRANSACTION,

        /**
         * The step-up was verified, but the request's cookie names no live session any more: the session
         * ended while the result was fetched, or another re-issue retired the cookie while it was — a second
         * step-up of the same session that completed during this one's exchange, for one, after which the
         * browser holds or is about to receive the session's current cookie. Nothing was written, and no
         * session was created. The answer carries no {@code Set-Cookie} value, and the caller adds no
         * clearing one on this answer alone. A callback that already arrives under the cookie the other
         * completion answered is not this case: it is completed.
         */
        SESSION_GONE,

        /**
         * The step-up was verified, but other writes kept replacing the session's record until the write
         * attempts were used up. Nothing was written; the session lives on as those writes left it.
         */
        SUPERSEDED,

        /**
         * The step-up was merged into the session: its record holds the new authentication, its tokens are
         * those of the step-up's grant, and the browser's cookie was re-issued.
         */
        COMPLETED
    }
}
