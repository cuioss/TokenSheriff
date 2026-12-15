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
 * Thrown by {@link SessionBinding#end(SessionHandle)} when the session has ended but clearing its tokens
 * and rotation family failed ({@code SESSION-3}).
 * <p>
 * The session itself has ended, exactly once: no handle resolves it any more, and a second
 * {@code end} finds nothing. Its tokens, however, may still be held in the token store under an id no
 * handle reaches, and nothing retries the clear. The exception keeps that state apart from an empty
 * result, which means the session held no tokens.
 * <p>
 * The message names the class of the failure only, never its message, which a custom token store may
 * fill with token material; for the same reason the failure is not attached as the cause.
 *
 * @since 1.0
 */
public class SessionTokenClearException extends IllegalStateException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * @param failureClassName the class name of the failure the token clear threw, never {@code null}
     */
    public SessionTokenClearException(String failureClassName) {
        super("The session has ended, but clearing its tokens failed: " + failureClassName);
    }
}
