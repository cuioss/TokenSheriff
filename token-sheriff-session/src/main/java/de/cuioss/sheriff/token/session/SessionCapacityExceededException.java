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

import java.io.Serial;

/**
 * Thrown when a new session is refused because the binding's session store already holds its total bound
 * of live sessions ({@code SESSION-1}).
 * <p>
 * This is the visible, fail-closed refusal at the total bound: the new session is refused, never
 * silently dropped, and no session of another subject is ended to make room. Expired sessions are swept
 * before the refusal, so only a store full of live sessions refuses. The message names the bound only and
 * echoes no claim value.
 *
 * @since 1.0
 */
public class SessionCapacityExceededException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * @param maxSessions the total bound the store reached
     */
    public SessionCapacityExceededException(int maxSessions) {
        super("Session store reached its total bound of " + maxSessions + " live sessions; the new session is refused");
    }
}
