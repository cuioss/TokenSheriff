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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.commons.error.TokenSheriffException;

import java.io.Serial;

/**
 * Reports to a caller that joined a refresh in flight that this refresh failed.
 * <p>
 * Of several callers that refresh one session at the same time, one sends the token request and the others
 * wait for its outcome. The one that sent the request receives its failure as it was raised. Every other
 * caller receives an instance of this type of its own, raised on its own thread, whose
 * {@linkplain #getCause() cause} is that failure: a {@link Throwable} is mutable, and one instance shared by
 * several threads would mix their stack traces and suppressed exceptions.
 * <p>
 * The refresh has been disposed of by the caller that led it: tokens it owed a revocation were revoked, and a
 * session it had to end has ended. {@link RefreshFlow#classify(Throwable)} answers for the cause, so a caller
 * that classifies failures handles both forms alike.
 *
 * @since 1.0
 */
public class JoinedRefreshException extends TokenSheriffException {

    @Serial
    private static final long serialVersionUID = 1L;

    private static final String MESSAGE = "the refresh this call joined has failed";

    /**
     * @param failure the failure of the refresh that was joined
     */
    public JoinedRefreshException(Throwable failure) {
        super(MESSAGE, failure);
    }
}
