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
package de.cuioss.sheriff.token.client.quarkus;

import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.commons.error.TokenSheriffException;
import de.cuioss.sheriff.token.quarkus.error.ProblemDetailExceptionMapper;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Answers a request that joined a failed refresh as the request that led it is answered ({@code CLIENT-25}):
 * the problem document is that of the failure the {@link JoinedRefreshException} carries. Without this mapper
 * an unreachable identity provider would be a {@code 502} for one request and a {@code 500} for the others.
 *
 * @since 1.0
 */
@Provider
public class JoinedRefreshExceptionMapper implements ExceptionMapper<JoinedRefreshException> {

    @Override
    public Response toResponse(JoinedRefreshException exception) {
        return new ProblemDetailExceptionMapper().toResponse(rendered(exception));
    }

    /** The failure the problem document is chosen by: the cause, or the exception itself for a foreign one. */
    static TokenSheriffException rendered(JoinedRefreshException exception) {
        return exception.getCause() instanceof TokenSheriffException cause ? cause : exception;
    }
}
