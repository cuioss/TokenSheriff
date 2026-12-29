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
package de.cuioss.sheriff.token.quarkus.producer;

import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * Enumeration representing the different states of bearer token validation.
 * <p>
 * This enum provides structured information about the outcome of bearer token
 * processing, allowing consumers to understand exactly what happened during
 * token validation and respond appropriately.
 * <p>
 * Each status corresponds to a specific validation scenario, and appropriate
 * HTTP responses can be created using {@link BearerTokenResult#createErrorResponse()}.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@RegisterForReflection(methods = false, fields = false)
public enum BearerTokenStatus {

    /**
     * The bearer token was successfully validated and all requirements were met.
     * <p>
     * This indicates that:
     * <ul>
     *   <li>The token was extracted from the Authorization header, or from the configured cookie
     *       as fallback</li>
     *   <li>The token was successfully parsed and validated</li>
     *   <li>All required scopes, roles, and groups were present</li>
     *   <li>An AccessTokenContent instance was created</li>
     * </ul>
     */
    FULLY_VERIFIED,

    /**
     * No bearer token was provided in the Authorization header, nor (when the cookie fallback is
     * configured) in the token cookie.
     * <p>
     * This indicates that either:
     * <ul>
     *   <li>The Authorization header is missing</li>
     *   <li>The Authorization header is empty</li>
     *   <li>The Authorization header does not start with "Bearer " (a bare "Bearer" whose trailing
     *       space was stripped on the way in falls under this case)</li>
     * </ul>
     */
    NO_TOKEN_GIVEN,

    /**
     * The bearer token could not be parsed or validated.
     * <p>
     * This occurs when a TokenValidationException is thrown during token
     * validation, indicating issues such as:
     * <ul>
     *   <li>Invalid JWT structure</li>
     *   <li>Expired token</li>
     *   <li>Invalid signature</li>
     *   <li>Missing required claims</li>
     * </ul>
     */
    PARSING_ERROR,

    /**
     * The bearer token was valid but did not meet the specified requirements.
     * <p>
     * This indicates that the token was successfully parsed and validated,
     * but failed to meet one or more of the BearerToken annotation requirements:
     * <ul>
     *   <li>Missing required scopes</li>
     *   <li>Missing required roles</li>
     *   <li>Missing required groups</li>
     * </ul>
     */
    CONSTRAINT_VIOLATION,

    /**
     * The bearer token request is malformed according to RFC 6750.
     * <p>
     * This occurs when the Authorization header starts with "Bearer " but the token after the prefix
     * is empty or blank. The cookie fallback is not consulted in this case. A server or proxy may
     * strip the trailing space of a bare "Bearer ", which then reads as {@link #NO_TOKEN_GIVEN}.
     * <p>
     * In cookie mode it is also the status of a request that holds the token cookie more than once,
     * and of a request with a method other than GET, HEAD, OPTIONS or TRACE whose token came from the
     * cookie and which is not shown to come from the application's own origin.
     * According to RFC 6750, this should result in a 400 Bad Request response
     * with error code "invalid_request".
     */
    INVALID_REQUEST
}