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

/**
 * Told of every session a {@link ServerSessionBinding} ends ({@code SESSION-7}), whatever ended it — see
 * {@link SessionEndCause} for the paths.
 * <p>
 * <strong>Calling contract.</strong> The binding calls {@link #sessionEnded} exactly once per ended session
 * and listener, in the order the listeners were given to the binding:
 * <ul>
 * <li>on the thread whose operation ended the session — a login, a refresh, a logout, a back-channel
 * logout, a sweep or any other call that found the session expired; a listener must not assume a
 * particular thread;</li>
 * <li>after the session's tokens were cleared from the client engine, or clearing them failed;</li>
 * <li>outside the session store's monitor and after that thread has released every session lock, so a
 * listener may call back into the binding.</li>
 * </ul>
 * <p>
 * <strong>Isolation.</strong> Whatever a listener throws — a {@link RuntimeException}, an {@link Error}
 * or a checked exception thrown undeclared — is logged as {@code TokenSheriffSession-102} with the
 * listener's and the failure's class names only; the next listener is still called, every other session
 * the operation ended is still cleared and announced, and the result of the operation that ended the
 * session is unaffected.
 * <p>
 * <strong>Return quickly.</strong> The listener runs on the ending thread, so a slow listener delays that
 * caller. When one call ends several sessions — a back-channel logout, a sweep, the bounds of a login — each
 * session's tokens are cleared and its event published before the tokens of the next session are cleared.
 * A slow listener therefore also delays clearing the tokens of the other sessions the same call ended: they
 * are already removed from the session store and no handle resolves them, but their tokens stay in the
 * token store until the listener returns. A listener should return quickly and hand slow work, such as a
 * remote audit call, to a thread of its own.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface SessionEndedListener {

    /**
     * Reports one ended session.
     *
     * @param event the ended session, never {@code null}
     */
    void sessionEnded(SessionEndedEvent event);
}
