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
package de.cuioss.sheriff.token.client.logout;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * Names the sessions an accepted back-channel logout token ends ({@code CLIENT-35}).
 * <p>
 * A logout token that carries a {@code sid} names exactly one session of its issuer:
 * {@link BySession}, with the {@code sub} when the token carries one. A logout token without a {@code sid} names every session of its issuer and
 * {@code sub}: {@link BySubject}. The consuming application looks the sessions up and ends them;
 * this type only names them.
 * <p>
 * {@link #toString()} of every implementation names only the selector kind, never a claim value.
 * Implementations are immutable and thread-safe.
 *
 * @since 1.0
 * @see BackChannelLogoutHandler
 */
public sealed interface LogoutSessionSelector permits LogoutSessionSelector.BySession,
        LogoutSessionSelector.BySubject {

    /**
     * @return the issuer whose session or sessions are selected, never {@code null}
     */
    String issuer();

    /**
     * Selects the one session the issuer names by its {@code sid}.
     * <p>
     * Some providers put a {@code sid} into their logout tokens but not into their ID tokens. A session of such
     * a provider holds no {@code sid} to be found by; {@code subject} lets the application find it then.
     *
     * @param issuer    the {@code iss} of the logout token, never {@code null}
     * @param sessionId the {@code sid} of the logout token, never {@code null}
     * @param subject   the {@code sub} of the logout token, {@code null} when it carries none
     */
    record BySession(String issuer, String sessionId, @Nullable String subject) implements LogoutSessionSelector {

        /**
         * @throws NullPointerException if {@code issuer} or {@code sessionId} is {@code null}
         */
        public BySession {
            Objects.requireNonNull(issuer, "issuer must not be null");
            Objects.requireNonNull(sessionId, "sessionId must not be null");
        }

        /**
         * The selector of a logout token that carries no {@code sub}.
         *
         * @param issuer    the {@code iss} of the logout token, never {@code null}
         * @param sessionId the {@code sid} of the logout token, never {@code null}
         * @throws NullPointerException if either argument is {@code null}
         */
        public BySession(String issuer, String sessionId) {
            this(issuer, sessionId, null);
        }

        @Override
        public String toString() {
            return "LogoutSessionSelector(bySession)";
        }
    }

    /**
     * Selects every session of the issuer that belongs to the {@code sub}.
     *
     * @param issuer  the {@code iss} of the logout token, never {@code null}
     * @param subject the {@code sub} of the logout token, never {@code null}
     */
    record BySubject(String issuer, String subject) implements LogoutSessionSelector {

        /**
         * @throws NullPointerException if either component is {@code null}
         */
        public BySubject {
            Objects.requireNonNull(issuer, "issuer must not be null");
            Objects.requireNonNull(subject, "subject must not be null");
        }

        @Override
        public String toString() {
            return "LogoutSessionSelector(bySubject)";
        }
    }
}
