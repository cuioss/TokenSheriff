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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.tools.logging.CuiLogger;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Asks the application's {@link SessionAugmentor}s at a login and keeps what they answer with the session
 * ({@code BFF-6}).
 * <p>
 * Without an augmentor nothing is asked and nothing is kept. With one, an entry is kept for every login,
 * also when the augmentors answered no value: {@link SessionGate} admits a session only while its entry is
 * held, so the entry is what tells a session of this process from one whose values were lost.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
final class LoginAugmentation {

    private static final CuiLogger LOGGER = new CuiLogger(LoginAugmentation.class);

    private final List<SessionAugmentor> augmentors;
    private final SessionSideTable sideTable;

    /**
     * @param augmentors the application's augmentors, in the order they are asked; copied
     * @param sideTable  where the values are kept
     */
    LoginAugmentation(List<SessionAugmentor> augmentors, SessionSideTable sideTable) {
        this.augmentors = List.copyOf(augmentors);
        this.sideTable = Objects.requireNonNull(sideTable, "sideTable must not be null");
    }

    /** @return whether the application has an augmentor */
    boolean isActive() {
        return !augmentors.isEmpty();
    }

    /**
     * Asks every augmentor. When two answer the same name, the value of the first one asked is kept.
     *
     * @param sessionRecord the identity the login established
     * @return the values by name, possibly empty
     * @throws RuntimeException whatever an augmentor throws; the login then fails
     * @throws NullPointerException if an augmentor returns no map, or a {@code null} name or value; the login
     *                              fails as well, before a session exists
     */
    Map<String, Object> valuesOf(SessionRecord sessionRecord) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (SessionAugmentor augmentor : augmentors) {
            Objects.requireNonNull(augmentor.augment(sessionRecord), "a SessionAugmentor must not return null")
                    .forEach((name, value) -> values.putIfAbsent(
                            Objects.requireNonNull(name, "a SessionAugmentor must not return a null name"),
                            Objects.requireNonNull(value, "a SessionAugmentor must not return a null value")));
        }
        return values;
    }

    /**
     * Keeps the values with the session a login bound. A session that ended between its binding and this
     * call was announced before there was anything to drop, so the values are dropped here. They are dropped
     * too when the token store does not answer whether the session lives: the login goes on, so that the
     * browser receives the session's cookie, and the session is not admitted without its values.
     *
     * @param session  the session as bound
     * @param values   what {@link #valuesOf} answered for its record
     * @param sessions the binding that bound it
     */
    void remember(ResolvedSession session, Map<String, Object> values, SessionCookieBinding sessions) {
        if (!isActive()) {
            return;
        }
        sideTable.remember(session.sessionReference(), values);
        if (!holdsTokens(session, sessions)) {
            sideTable.forget(session.sessionReference());
        }
    }

    /** A session of a login always holds tokens, so none means that it has ended. */
    private static boolean holdsTokens(ResolvedSession session, SessionCookieBinding sessions) {
        try {
            return sessions.tokens(session).isPresent();
        } catch (IllegalStateException e) {
            LOGGER.debug("The tokens of a session just bound cannot be read: %s", e.getClass().getSimpleName());
            return false;
        }
    }

    /**
     * @param session a live session
     * @return whether {@link SessionGate} admits it as far as the augmentors are concerned: there is none, or
     *         this process holds the values of the session's login
     */
    boolean admits(ResolvedSession session) {
        return !isActive() || sideTable.valuesOf(session.sessionReference()) != null;
    }
}
