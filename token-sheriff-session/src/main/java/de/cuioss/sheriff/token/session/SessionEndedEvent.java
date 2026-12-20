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

import java.util.Objects;

/**
 * One ended session, as a {@link SessionEndedListener} is told of it ({@code SESSION-7}).
 * <p>
 * <strong>Which session.</strong> {@link #sessionReference()} tells apart the sessions of one
 * {@link ServerSessionBinding}: it is the same value {@link ResolvedSession#sessionReference()} returned for
 * the session while it lived, so a listener can match the event to whatever it attached to that snapshot —
 * such as the open connections of that one session — also when two sessions of one subject carry equal
 * records and the issuer sent no {@code sid}. It is unique within one binding only: each binding numbers its
 * sessions from 0, so a listener registered with several bindings can receive the same reference for
 * sessions of different bindings and must not key what it holds by the reference alone.
 * The reference is stable for the session's life, a {@link SessionBinding#reissue(ResolvedSession,
 * SessionRecord) reissue} keeps it, and it is not secret: it is neither the session's handle nor its
 * internal id, and no internal id is reachable from an event.
 * <p>
 * {@link #toString()} names the cause and the reference only, never a claim value.
 *
 * @param sessionRecord    the record the session held when it ended, never {@code null}
 * @param sessionReference the stable, non-secret reference of the session that ended
 * @param cause            why the session ended, never {@code null}
 * @since 1.0
 */
public record SessionEndedEvent(SessionRecord sessionRecord, long sessionReference, SessionEndCause cause) {

    /**
     * Rejects absent components.
     *
     * @throws NullPointerException if {@code sessionRecord} or {@code cause} is {@code null}
     */
    public SessionEndedEvent {
        Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        Objects.requireNonNull(cause, "cause must not be null");
    }

    /**
     * Overridden so that no claim value reaches a log line, an exception message or a debugger view.
     *
     * @return a representation naming the cause and the reference only
     */
    @Override
    public String toString() {
        return "SessionEndedEvent[sessionReference=" + sessionReference + ", cause=" + cause + "]";
    }
}
