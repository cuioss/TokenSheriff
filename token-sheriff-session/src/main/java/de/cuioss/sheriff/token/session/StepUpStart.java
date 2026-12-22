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

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * The answer of {@link SessionStepUp#begin} ({@code SESSION-8}): whether a step-up is owed, and where the
 * browser goes for it.
 *
 * @param kind             what the start found, never {@code null}
 * @param verified         the pending action and the session's values, for {@link Kind#SATISFIED};
 *                         {@code null} otherwise
 * @param authorizationUrl the address the browser is redirected to, for {@link Kind#REDIRECT};
 *                         {@code null} otherwise
 * @since 1.0
 */
public record StepUpStart(Kind kind, @Nullable VerifiedStepUp verified, @Nullable String authorizationUrl) {

    /**
     * @throws NullPointerException     if {@code kind} is {@code null}
     * @throws IllegalArgumentException if a component is absent that the kind carries, or present for a
     *                                  kind that carries none
     */
    public StepUpStart {
        Objects.requireNonNull(kind, "kind must not be null");
        if ((verified != null) != (kind == Kind.SATISFIED)
                || (authorizationUrl != null) != (kind == Kind.REDIRECT)) {
            throw new IllegalArgumentException("the components do not match the kind " + kind);
        }
    }

    static StepUpStart of(Kind kind) {
        return new StepUpStart(kind, null, null);
    }

    static StepUpStart satisfied(VerifiedStepUp verified) {
        return new StepUpStart(Kind.SATISFIED, verified, null);
    }

    static StepUpStart redirect(String authorizationUrl) {
        return new StepUpStart(Kind.REDIRECT, null, authorizationUrl);
    }

    /**
     * Names the kind only: the authorization address carries the request's {@code state}, and the verified
     * values the consumer's pending action.
     *
     * @return a representation that carries neither
     */
    @Override
    public String toString() {
        return "StepUpStart[kind=" + kind + "]";
    }

    /**
     * What {@link SessionStepUp#begin} found.
     *
     * @since 1.0
     */
    public enum Kind {

        /** The request carries no live session. Nothing was stored, and no step-up is started. */
        NO_SESSION,

        /**
         * The session was established at another issuer than the one this step-up is driven at. Nothing was
         * stored, and no request was made.
         */
        OTHER_ISSUER,

        /**
         * The session already satisfies the challenge: no redirect is owed, nothing was stored, and the
         * pending action comes back at once with the session's values.
         */
        SATISFIED,

        /**
         * A step-up transaction was stored for the session, and the browser is redirected to the
         * authorization address.
         */
        REDIRECT
    }
}
