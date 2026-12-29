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
package de.cuioss.sheriff.token.quarkus.error;

import de.cuioss.sheriff.token.commons.error.TokenSheriffException;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

/**
 * Maps the Token-Sheriff typed exception hierarchy ({@link TokenSheriffException} and its
 * subtypes) to {@code application/problem+json} per
 * <a href="https://www.rfc-editor.org/rfc/rfc9457">RFC 9457</a> at the Quarkus HTTP edge.
 * <p>
 * This is the edge realization of the error-model split (see
 * {@code doc/commons/specification/error-model.adoc}): library code throws typed exceptions;
 * the edge renders them. The rendered problem document carries only a stable {@code type},
 * a generic {@code title}/{@code detail} and the {@code status} — never the underlying
 * exception message, stack trace or any internal identifier (COMMONS-13, threat T-LEAK).
 *
 * @since 1.0
 */
@Provider
public class ProblemDetailExceptionMapper implements ExceptionMapper<TokenSheriffException> {

    /** The RFC 9457 media type. */
    public static final String PROBLEM_JSON = ProblemDocument.MEDIA_TYPE;

    /**
     * The {@code Bearer} challenge and the cache headers of the bearer-token rejections of this module,
     * which the 401 of this mapper carries as well. A test compares them with the answer of
     * {@code BearerTokenResponseFactory} for a refused token. The mapper sees an exception and no
     * configuration, so it does not add the {@code DPoP} challenge a rejection carries where an issuer
     * accepts DPoP.
     */
    static final String INVALID_TOKEN_CHALLENGE = "Bearer realm=\"protected-resource\", error=\"invalid_token\","
            + " error_description=\"The access token is invalid\"";
    static final String CACHE_CONTROL = "no-store, no-cache, must-revalidate";
    static final String PRAGMA = "no-cache";


    @Override
    public Response toResponse(TokenSheriffException exception) {
        final int status;
        final String slug;
        final String title;
        final String detail;
        if (exception instanceof TransportException) {
            status = Response.Status.BAD_GATEWAY.getStatusCode();
            slug = "idp-communication";
            title = "Upstream identity provider error";
            detail = "The identity provider could not be reached or returned an invalid response.";
        } else if (exception instanceof TokenValidationException) {
            status = Response.Status.UNAUTHORIZED.getStatusCode();
            slug = "token-invalid";
            title = "Token validation failed";
            detail = "The presented token could not be validated.";
        } else {
            status = Response.Status.INTERNAL_SERVER_ERROR.getStatusCode();
            slug = "internal-error";
            title = "Request could not be processed";
            detail = "The request could not be processed.";
        }
        Response.ResponseBuilder response = Response.status(status)
                .type(PROBLEM_JSON)
                .header("Cache-Control", CACHE_CONTROL)
                .header("Pragma", PRAGMA)
                .entity(ProblemDocument.json(slug, title, status, detail));
        if (status == Response.Status.UNAUTHORIZED.getStatusCode()) {
            // RFC 6750 §3: a 401 for a token that was presented and refused names the error
            response.header("WWW-Authenticate", INVALID_TOKEN_CHALLENGE);
        }
        return response.build();
    }
}
