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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.sheriff.token.session.SessionEndCause;

/**
 * Told when the {@link InMemorySessionStore} has ended a session, with the cause of the end — the session
 * was ended explicitly or by a logout selector, it expired and was evicted or swept, or it was ended to
 * make room under the per-subject bound. A write that replaces a session's record or re-issues its handle
 * is <em>not</em> an end of that session: it lives on under the same internal id and no call is made for
 * it.
 * <p>
 * This is the single seam the session layer learns of ended sessions through: the binding clears the
 * ended session's tokens from it and feeds the public session-ended event from it.
 * <p>
 * <strong>Calling contract.</strong> The store calls the listener after it has left its monitor, on the
 * thread whose operation ended the session, exactly once per ended session — also when that operation
 * then fails, such as a re-issue that evicted an expired session and then found its new handle already
 * held by another session. An implementation may therefore take locks of its own, call the client engine
 * and call back into the store: the store holds no lock while it reports, and a call back is an operation
 * of its own, which reports the sessions it ends itself before it returns. The binding's implementation
 * does so when a session-ended listener it publishes to calls back into the binding. An implementation must
 * not throw: the store reports the remaining sessions of the operation after this one, and a throw would
 * leave them unreported. The thread is the one whose operation ended the session: a login
 * ({@link InMemorySessionStore#create} and its bounds), a logout or a refresh that ends the session
 * ({@link InMemorySessionStore#end}), a back-channel logout ({@link InMemorySessionStore#endAll}), a sweep,
 * and every lookup or write that finds the session expired — {@link InMemorySessionStore#resolve},
 * {@link InMemorySessionStore#recordAccess}, {@link InMemorySessionStore#replaceIfCurrent} and
 * {@link InMemorySessionStore#reissue} — which run on ordinary request threads. Blocking work in an
 * implementation therefore delays every request that finds an expired session.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface SessionEndListener {

    /**
     * Reports one ended session.
     *
     * @param ended the entry the session held when it ended; its internal id is the key of the session's
     *              tokens in the client engine
     * @param cause why the session ended, never {@code null}
     */
    void sessionEnded(SessionEntry ended, SessionEndCause cause);
}
