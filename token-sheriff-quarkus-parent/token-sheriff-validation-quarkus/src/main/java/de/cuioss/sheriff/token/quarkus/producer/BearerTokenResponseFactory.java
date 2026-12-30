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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.http.BearerChallenge;
import de.cuioss.sheriff.token.quarkus.error.ProblemDocument;
import de.cuioss.tools.logging.CuiLogger;
import jakarta.ws.rs.core.Response;
import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static de.cuioss.sheriff.token.quarkus.TokenSheriffQuarkusLogMessages.ERROR;

/**
 * Factory class for creating HTTP responses based on bearer token validation results.
 * <p>
 * This factory follows OAuth 2.0 Bearer Token specification (RFC 6750) and OAuth Step-Up
 * Authentication Challenge (draft-ietf-oauth-step-up-authn-challenge-17) best practices
 * to create appropriate HTTP responses for different validation scenarios.
 * <p>
 * HTTP Status Code mappings:
 * <ul>
 *   <li>FULLY_VERIFIED: 200 (OK) - Should not be called for successful validation</li>
 *   <li>NO_TOKEN_GIVEN: 401 (Unauthorized) - Missing Bearer token</li>
 *   <li>PARSING_ERROR: 401 (Unauthorized) - Invalid or expired token</li>
 *   <li>CONSTRAINT_VIOLATION: 401 (Unauthorized) for required scopes, 403 (Forbidden) for required roles/groups</li>
 *   <li>INVALID_REQUEST: 400 (Bad Request) - malformed credentials; in cookie mode also a doubled token
 *       cookie and a state-changing request that is not shown to come from the application's own origin</li>
 *   <li>CONSTRAINT_VIOLATION whose required scopes no {@code insufficient_scope} challenge can carry:
 *       500 (Internal Server Error) without a {@code WWW-Authenticate} header - a server-side
 *       misconfiguration, see {@link #createErrorResponse(BearerTokenResult)}</li>
 * </ul>
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@UtilityClass
public class BearerTokenResponseFactory {

    private static final CuiLogger LOGGER = new CuiLogger(BearerTokenResponseFactory.class);

    private static final String SLUG_TOKEN_MISSING = "token-missing";
    private static final String SLUG_TOKEN_INVALID = "token-invalid";
    private static final String SLUG_INSUFFICIENT_RIGHTS = "insufficient-rights";
    private static final String SLUG_INVALID_REQUEST = "invalid-request";
    private static final String SLUG_INTERNAL_ERROR = "internal-error";

    private static final String TITLE_TOKEN_MISSING = "Bearer token required";
    private static final String TITLE_TOKEN_INVALID = "Token validation failed";
    private static final String TITLE_INSUFFICIENT_RIGHTS = "Insufficient rights";
    private static final String TITLE_INVALID_REQUEST = "Malformed request";
    private static final String TITLE_INTERNAL_ERROR = "Request could not be processed";

    private static final String DETAIL_TOKEN_MISSING = "The request carries no bearer token.";
    private static final String DETAIL_TOKEN_INVALID = "The presented token could not be validated.";
    private static final String DETAIL_MISSING_SCOPE = "The token does not grant a scope this request requires.";
    private static final String DETAIL_MISSING_ROLE_OR_GROUP =
            "The token does not carry a role or group this request requires.";
    private static final String DEFAULT_INVALID_REQUEST = "Invalid bearer token format";

    static final String SERVER_MISCONFIGURATION = "Bearer token authorization could not be completed due to a server configuration error";

    // HTTP Header Constants
    private static final String HEADER_WWW_AUTHENTICATE = "WWW-Authenticate";
    private static final String HEADER_CACHE_CONTROL = "Cache-Control";
    private static final String HEADER_PRAGMA = "Pragma";

    // Header Values
    private static final String CACHE_CONTROL_VALUE = "no-store, no-cache, must-revalidate";
    private static final String PRAGMA_VALUE = "no-cache";

    // OAuth Constants
    private static final String PROTECTED_RESOURCE_REALM = "protected-resource";
    private static final String BEARER_REALM = "Bearer realm=\"" + PROTECTED_RESOURCE_REALM + "\"";
    private static final String BEARER_SCHEME = "Bearer";
    private static final String DPOP_SCHEME = "DPoP";
    private static final String REALM_PARAMETER = "realm=\"" + PROTECTED_RESOURCE_REALM + "\"";

    // OAuth Error Codes
    private static final String ERROR_INVALID_TOKEN = "invalid_token";
    private static final String ERROR_INSUFFICIENT_PRIVILEGES = "insufficient_privileges";

    // OAuth Parameters
    private static final String PARAM_ERROR = "error";
    private static final String PARAM_ERROR_DESCRIPTION = "error_description";
    private static final String PARAM_REQUIRED_ROLES = "required_roles";
    private static final String PARAM_REQUIRED_GROUPS = "required_groups";

    // Error Messages
    private static final String ERROR_MSG_INVALID_TOKEN = "The access token is invalid";
    private static final String ERROR_MSG_HIGHER_PRIVILEGES = "The request requires higher privileges than provided by the access token";


    /**
     * Creates the HTTP error response for the given bearer token validation result, answering a required scope
     * set that no {@code insufficient_scope} challenge can carry with a defined response instead of an exception.
     * <p>
     * {@link #createResponse(BearerTokenResult)} refuses such a scope set with the
     * {@link IllegalArgumentException} of {@link BearerChallenge}: a scope name outside the RFC 6749 §3.3
     * {@code scope-token} grammar, more than {@value BearerChallenge#MAX_SCOPE_TOKENS} distinct scopes, or a
     * challenge longer than {@value BearerChallenge#MAX_LENGTH} characters. The deployment check of
     * {@code @BearerAuth} and {@code @BearerToken} refuses most such sets at build time, but not every one (see
     * the {@code requiredScopes} Javadoc of both annotations). A set it misses is a server-side
     * misconfiguration, so this method answers it with 500 (Internal Server Error), a problem document
     * with the detail {@value #SERVER_MISCONFIGURATION}, the cache headers of every other error response and no
     * {@code WWW-Authenticate} header, and logs {@code TokenSheriff_Q-201} once at ERROR, naming the sanitised
     * scopes. The token is not logged.
     *
     * @param result The bearer token validation result containing status and context information
     * @return Response object with appropriate HTTP status code, headers, and body
     * @throws IllegalStateException if the result is {@code FULLY_VERIFIED}
     */
    static Response createErrorResponse(BearerTokenResult result) {
        try {
            return createResponse(result);
        } catch (IllegalArgumentException refusal) {
            return createUnrepresentableScopeResponse(result.getRequiredScopes(), refusal);
        }
    }

    /**
     * Logs a required scope set the challenge cannot carry and answers it as a server misconfiguration.
     *
     * @param requiredScopes the scopes the challenge refused
     * @param refusal        the refusal of {@link BearerChallenge}
     * @return the 500 response without a {@code WWW-Authenticate} header
     */
    private static Response createUnrepresentableScopeResponse(Collection<String> requiredScopes,
            IllegalArgumentException refusal) {
        LOGGER.error(ERROR.UNREPRESENTABLE_REQUIRED_SCOPES, requiredScopes.size(),
                ErrorTextSanitizer.sanitize(String.join(" ", new TreeSet<>(requiredScopes))),
                ErrorTextSanitizer.sanitize(refusal.getMessage()));
        return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                .type(ProblemDocument.MEDIA_TYPE)
                .header(HEADER_CACHE_CONTROL, CACHE_CONTROL_VALUE)
                .header(HEADER_PRAGMA, PRAGMA_VALUE)
                .entity(ProblemDocument.json(SLUG_INTERNAL_ERROR, TITLE_INTERNAL_ERROR, 500, SERVER_MISCONFIGURATION))
                .build();
    }

    /**
     * Creates an appropriate HTTP response for the given bearer token validation result.
     *
     * @param result The bearer token validation result containing status and context information
     * @return Response object with appropriate HTTP status code, headers, and body
     * @throws IllegalArgumentException if the required scopes cannot be carried by the {@code insufficient_scope}
     *                                  challenge; {@link #createErrorResponse(BearerTokenResult)} answers that case
     */
    static Response createResponse(BearerTokenResult result) {
        return switch (result.getStatus()) {
            case FULLY_VERIFIED -> throw new IllegalStateException(
                    "FULLY_VERIFIED is handled by BearerTokenResult directly, not the error response factory");
            case NO_TOKEN_GIVEN -> createNoTokenResponse(result);
            case PARSING_ERROR -> createParsingErrorResponse(result);
            case CONSTRAINT_VIOLATION -> createConstraintViolationResponse(result);
            case INVALID_REQUEST -> createInvalidRequestResponse(result);
        };
    }

    /**
     * Creates an unauthorized response when no token is provided.
     */
    private static Response createNoTokenResponse(BearerTokenResult result) {
        return withDpopChallenge(Response.status(Response.Status.UNAUTHORIZED), result, null)
                .type(ProblemDocument.MEDIA_TYPE)
                .header(HEADER_WWW_AUTHENTICATE, BEARER_REALM)
                .header(HEADER_CACHE_CONTROL, CACHE_CONTROL_VALUE)
                .header(HEADER_PRAGMA, PRAGMA_VALUE)
                .entity(ProblemDocument.json(SLUG_TOKEN_MISSING, TITLE_TOKEN_MISSING, 401, DETAIL_TOKEN_MISSING))
                .build();
    }

    /**
     * Creates an unauthorized response for token parsing errors.
     */
    private static Response createParsingErrorResponse(BearerTokenResult result) {
        String wwwAuthenticate = buildInvalidTokenHeader();
        return withDpopChallenge(Response.status(Response.Status.UNAUTHORIZED), result, ERROR_INVALID_TOKEN)
                .type(ProblemDocument.MEDIA_TYPE)
                .header(HEADER_WWW_AUTHENTICATE, wwwAuthenticate)
                .header(HEADER_CACHE_CONTROL, CACHE_CONTROL_VALUE)
                .header(HEADER_PRAGMA, PRAGMA_VALUE)
                .entity(ProblemDocument.json(SLUG_TOKEN_INVALID, TITLE_TOKEN_INVALID, 401, DETAIL_TOKEN_INVALID))
                .build();
    }

    /**
     * Creates a bad request response for invalid bearer token format (RFC 6750 violation).
     * <p>
     * According to RFC 6750, malformed bearer token requests (e.g., empty token)
     * should return 400 Bad Request with error code "invalid_request".
     */
    private static Response createInvalidRequestResponse(BearerTokenResult result) {
        String reason = result.getErrorMessage().orElse(DEFAULT_INVALID_REQUEST);
        String wwwAuthenticate = buildInvalidRequestHeader(reason);
        return Response.status(Response.Status.BAD_REQUEST)
                .type(ProblemDocument.MEDIA_TYPE)
                .header(HEADER_WWW_AUTHENTICATE, wwwAuthenticate)
                .header(HEADER_CACHE_CONTROL, CACHE_CONTROL_VALUE)
                .header(HEADER_PRAGMA, PRAGMA_VALUE)
                .entity(ProblemDocument.json(SLUG_INVALID_REQUEST, TITLE_INVALID_REQUEST, 400, reason))
                .build();
    }

    /**
     * Creates a response for constraint violations (missing scopes, roles, or groups). The
     * {@code insufficient_scope} challenge names all required scopes, not only the missing ones.
     * <p>
     * Design Decision: Scope violations (401) take priority over role/group violations (403).
     * Per RFC 9470 (Step-Up Authentication) and RFC 6750 Section 3.1, an {@code insufficient_scope}
     * 401 is an actionable challenge — the client can re-authenticate with higher scope/ACR.
     * Role/group violations are terminal (no re-authentication will fix them) and result in 403.
     * When both are present, returning 401 first gives the client a chance to step up; if the
     * subsequent request satisfies scopes but still lacks roles/groups, the server then returns 403.
     * The {@code WWW-Authenticate} header schema only accommodates scope/ACR info per the RFCs.
     * </p>
     */
    private static Response createConstraintViolationResponse(BearerTokenResult result) {
        // Scope violation → 401 (actionable step-up per RFC 9470), role/group → 403 (terminal)
        // getMissingScopes() decides whether a scope is missing; the challenge then names every required
        // scope, the full set RFC 6750 Section 3.1 asks for
        boolean hasScopeViolation = !result.getMissingScopes().isEmpty();

        if (hasScopeViolation) {
            // OAuth Step-Up Authentication Challenge for insufficient scope (RFC 9470)
            // RFC 6750 Section 3.1: scope parameter contains the full scope necessary for access
            String wwwAuthenticate = insufficientScopeChallenge(result.getRequiredScopes());
            return withDpopChallenge(Response.status(Response.Status.UNAUTHORIZED), result, null)
                    .type(ProblemDocument.MEDIA_TYPE)
                    .header(HEADER_WWW_AUTHENTICATE, wwwAuthenticate)
                    .header(HEADER_CACHE_CONTROL, CACHE_CONTROL_VALUE)
                    .header(HEADER_PRAGMA, PRAGMA_VALUE)
                    .entity(ProblemDocument.json(SLUG_INSUFFICIENT_RIGHTS, TITLE_INSUFFICIENT_RIGHTS, 401,
                            DETAIL_MISSING_SCOPE))
                    .build();
        } else {
            // Role/group violation - 403 Forbidden with OAuth-style error structure
            String wwwAuthenticate = buildInsufficientPrivilegesHeader(result.getMissingRoles(), result.getMissingGroups());
            return Response.status(Response.Status.FORBIDDEN)
                    .type(ProblemDocument.MEDIA_TYPE)
                    .header(HEADER_WWW_AUTHENTICATE, wwwAuthenticate)
                    .header(HEADER_CACHE_CONTROL, CACHE_CONTROL_VALUE)
                    .header(HEADER_PRAGMA, PRAGMA_VALUE)
                    .entity(ProblemDocument.json(SLUG_INSUFFICIENT_RIGHTS, TITLE_INSUFFICIENT_RIGHTS, 403,
                            DETAIL_MISSING_ROLE_OR_GROUP))
                    .build();
        }
    }

    /**
     * Builds the {@code WWW-Authenticate} value of the {@code insufficient_scope} challenge this factory sends
     * when required scopes are missing: realm {@code protected-resource}, the fixed {@code error_description}
     * and the given scopes, through {@link BearerChallenge}.
     * <p>
     * {@link BearerChallenge} refuses a scope name outside the RFC 6749 §3.3 {@code scope-token} grammar, more
     * than {@value BearerChallenge#MAX_SCOPE_TOKENS} distinct scopes and a challenge longer than
     * {@value BearerChallenge#MAX_LENGTH} characters, rather than escaping them into the header. The deployment
     * check of {@code @BearerAuth} and {@code @BearerToken} builds its challenge through this method, so an
     * annotation-declared scope set it checks is checked on exactly the value sent here. A set the deployment
     * check does not cover (an interface default method, a concrete-typed override of a generic method) can
     * still reach the refusal at request time; the request path answers it through
     * {@link #createErrorResponse(BearerTokenResult)} with a defined 500 response. A direct caller passing such a
     * set gets the {@link IllegalArgumentException}.
     *
     * @param requiredScopes the scopes the challenge names
     * @return the {@code WWW-Authenticate} field value
     * @throws IllegalArgumentException if {@link BearerChallenge} refuses the scopes or the resulting challenge
     */
    public static String insufficientScopeChallenge(Collection<String> requiredScopes) {
        return BearerChallenge.insufficientScope()
                .realm(PROTECTED_RESOURCE_REALM)
                .errorDescription(ERROR_MSG_HIGHER_PRIVILEGES)
                .scopes(requiredScopes)
                .build();
    }

    /**
     * Adds the {@code DPoP} challenge of RFC 9449 §7.1 to a 401 response, where an issuer accepts DPoP.
     * It is a second {@code WWW-Authenticate} value beside the {@code Bearer} one and names the signature
     * algorithms a proof may use.
     *
     * @param response the response under construction
     * @param result   the refusal; its algorithm list is empty when no issuer accepts DPoP
     * @param error    the error code of the challenge, or {@code null} for none
     * @return the given builder
     */
    private static Response.ResponseBuilder withDpopChallenge(Response.ResponseBuilder response,
            BearerTokenResult result, @Nullable String error) {
        if (result.getDpopAlgorithms().isEmpty()) {
            return response;
        }
        StringBuilder challenge = new StringBuilder(DPOP_SCHEME).append(' ').append(REALM_PARAMETER);
        if (error != null) {
            challenge.append(", ").append(PARAM_ERROR).append("=\"").append(error).append('"');
        }
        challenge.append(", algs=\"").append(joinAndEscape(result.getDpopAlgorithms())).append('"');
        return response.header(HEADER_WWW_AUTHENTICATE, challenge.toString());
    }

    /**
     * Builds a WWW-Authenticate header for invalid token errors.
     *
     * @return Formatted WWW-Authenticate header value for invalid tokens
     */
    private static String buildInvalidTokenHeader() {
        return "%s %s, %s=\"%s\", %s=\"%s\"".formatted(
                BEARER_SCHEME, REALM_PARAMETER, PARAM_ERROR, ERROR_INVALID_TOKEN,
                PARAM_ERROR_DESCRIPTION, ERROR_MSG_INVALID_TOKEN);
    }

    /**
     * Builds a WWW-Authenticate header for invalid request errors (RFC 6750).
     * Used when the bearer token format is invalid (e.g., empty token).
     *
     * @param errorDescription The error description; it may be a text an application gave to
     *                         {@link BearerTokenResult#invalidRequest}, so it is reduced to the characters
     *                         RFC 6750 §3 allows in {@code error_description}
     * @return Formatted WWW-Authenticate header value for invalid requests
     */
    private static String buildInvalidRequestHeader(String errorDescription) {
        return "%s %s, %s=\"%s\", %s=\"%s\"".formatted(
                BEARER_SCHEME, REALM_PARAMETER, PARAM_ERROR, "invalid_request",
                PARAM_ERROR_DESCRIPTION, descriptionText(errorDescription));
    }

    /**
     * RFC 6750 §3: {@code error_description} holds printable ASCII without the quotation mark and the
     * backslash. Every other character becomes a question mark, so that no text ends the parameter, adds
     * another one or starts a new header line.
     */
    private static String descriptionText(String text) {
        StringBuilder allowed = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char character = text.charAt(i);
            boolean printable = character >= 0x20 && character <= 0x7E;
            allowed.append(printable && character != '"' && character != '\\' ? character : '?');
        }
        return allowed.toString();
    }

    /**
     * Builds a WWW-Authenticate header for insufficient privileges errors.
     * Uses OAuth-style error structure adapted for role/group privileges.
     *
     * @param requiredRoles The collection of required roles
     * @param requiredGroups The collection of required groups
     * @return Formatted WWW-Authenticate header value for insufficient privileges
     */
    private static String buildInsufficientPrivilegesHeader(Collection<String> requiredRoles, Collection<String> requiredGroups) {
        StringBuilder sb = buildBaseAuthenticateHeader(ERROR_INSUFFICIENT_PRIVILEGES);

        // Add missing roles and groups as custom parameters
        if (!requiredRoles.isEmpty()) {
            String rolesValue = joinAndEscape(requiredRoles);
            sb.append(", ").append(PARAM_REQUIRED_ROLES).append("=\"").append(rolesValue).append("\"");
        }

        if (!requiredGroups.isEmpty()) {
            String groupsValue = joinAndEscape(requiredGroups);
            sb.append(", ").append(PARAM_REQUIRED_GROUPS).append("=\"").append(groupsValue).append("\"");
        }

        return sb.toString();
    }

    /**
     * Builds the base WWW-Authenticate header structure with bearer scheme, realm, and error.
     *
     * @param errorCode The OAuth error code
     * @return StringBuilder with base header structure
     */
    private static StringBuilder buildBaseAuthenticateHeader(String errorCode) {
        StringBuilder sb = new StringBuilder();
        sb.append(BEARER_SCHEME).append(" ").append(REALM_PARAMETER);
        sb.append(", ").append(PARAM_ERROR).append("=\"").append(errorCode).append("\"");
        sb.append(", ").append(PARAM_ERROR_DESCRIPTION).append("=\"").append(ERROR_MSG_HIGHER_PRIVILEGES).append("\"");
        return sb;
    }

    /**
     * Joins a collection of strings with spaces after escaping them for a quoted-string.
     *
     * @param values The collection of strings to join
     * @return Space-separated string with escaped backslashes and quotes
     */
    private static String joinAndEscape(Collection<String> values) {
        return values.stream()
                .map(BearerTokenResponseFactory::escapeQuotes)
                .collect(Collectors.joining(" "));
    }

    /**
     * Escapes a value for an RFC 9110 §5.6.4 quoted-string: the backslash first, then the double quote,
     * so an escape the value itself carries cannot end the quoted-string early.
     *
     * @param input The input string
     * @return String with each backslash and double quote preceded by a backslash
     */
    private static String escapeQuotes(String input) {
        return input == null ? "" : input.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
