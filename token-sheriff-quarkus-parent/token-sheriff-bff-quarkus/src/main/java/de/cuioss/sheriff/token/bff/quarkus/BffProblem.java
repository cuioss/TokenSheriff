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
package de.cuioss.sheriff.token.bff.quarkus;

import java.util.Map;

/**
 * The refusals of the extension's endpoints, each rendered as an RFC 9457 problem document
 * ({@code COMMONS-11}). Every member of a document is a constant of this enum: nothing a request carried and
 * no message of an exception reaches a body.
 *
 * @since 1.0
 */
enum BffProblem {

    /** A callback that completes no login: no pending login for it, or the provider refused it. */
    LOGIN_REFUSED(400, "login-refused", "Login refused",
        "The login could not be completed. Start it again."),

    /** A request whose parameters cannot be read. */
    INVALID_REQUEST(400, "invalid-request", "Invalid request",
            "The request carries a parameter that is missing, repeated or malformed."),

    /** A back-channel logout token that was not accepted. */
    LOGOUT_TOKEN_REFUSED(400, "logout-token-refused", "Logout token refused",
            "The logout token was not accepted."),

    /** A step-up return that completes no step-up. */
    STEP_UP_REFUSED(400, "step-up-refused", "Step-up refused",
            "The step-up could not be completed. Start it again."),

    /** A request that needs a session and carries none. */
    NO_SESSION(401, "no-session", "No live session", "The request carries no live session."),

    /** A request that must come from a page of this origin and does not. */
    CROSS_SITE_REQUEST(403, "cross-site-request", "Cross-site request refused",
            "The request must be made by a page of this origin."),

    /** A step-up for a session another issuer authenticated. */
    OTHER_ISSUER(403, "step-up-not-possible", "Step-up not possible",
            "The session was not authenticated by the configured identity provider."),

    /** A back-channel logout sent to a deployment that cannot end a session for the identity provider. */
    NOT_FOUND(404, "not-found", "Not found", "This deployment does not offer the requested endpoint."),

    /** A method the endpoint does not serve. */
    METHOD_NOT_ALLOWED(405, "method-not-allowed", "Method not allowed",
            "The endpoint accepts POST only."),

    /** A step-up whose session was written by another request in the meantime. */
    SUPERSEDED(409, "step-up-superseded", "Step-up superseded",
            "The session changed while the step-up was completed. Start it again."),

    /** A logout that could not clear what the session held. */
    LOGOUT_FAILED(500, "logout-failed", "Logout failed",
            "The session could not be ended completely. Try again."),

    /** A failure no rule of the extension answers. */
    UNEXPECTED_FAILURE(500, "internal-error", "Internal error", "The request could not be processed."),

    /** The identity provider could not be used. */
    PROVIDER_UNUSABLE(502, "idp-communication", "Upstream identity provider error",
            "The identity provider could not be reached or returned an invalid response."),

    /** A store of the extension is at its bound. */
    CAPACITY_REACHED(503, "capacity-reached", "Service at capacity",
            "Too many logins are in progress or too many sessions are open. Try again later.");

    /** The RFC 9457 media type. */
    static final String PROBLEM_JSON = "application/problem+json";

    /** Base URI under which problem {@code type} values are published. */
    static final String TYPE_BASE = "https://cuioss.github.io/TokenSheriff/problems/";

    /** The header that keeps the address of an endpoint out of the {@code Referer} of the next request. */
    static final String REFERRER_POLICY = "Referrer-Policy";

    /** The value of {@link #REFERRER_POLICY} on every answer of an endpoint. */
    static final String NO_REFERRER = "no-referrer";

    /** The member of the {@code 401} challenge that names the address a login starts at. */
    static final String LOGIN_MEMBER = "login";

    /** The seconds a client is asked to wait after a {@code 503}. */
    static final String RETRY_AFTER_SECONDS = "60";

    private final int status;
    private final String body;

    BffProblem(int status, String slug, String title, String detail) {
        this.status = status;
        this.body = document(status, slug, title, detail);
    }

    private static String document(int status, String slug, String title, String detail) {
        return "{\"type\":\"" + TYPE_BASE + slug + "\",\"title\":\"" + title + "\",\"status\":" + status
                + ",\"detail\":\"" + detail + "\"}";
    }

    /**
     * The answer to a request the router refused before an endpoint saw it, such as a body over the limit
     * ({@code 413}).
     *
     * @param status the client-error status the router raised
     * @return a response builder with that status and a problem document for it
     */
    static BffResponse.Builder routerRefusal(int status) {
        return BffResponse.status(status).header(REFERRER_POLICY, NO_REFERRER).body(PROBLEM_JSON,
                document(status, "request-refused", "Request refused", "The request was not accepted."));
    }

    /**
     * The challenge of a request that needs a session and carries none ({@code BFF-5}): the
     * {@link #NO_SESSION} problem with the address a login starts at as its {@code login} member, for a
     * script that cannot follow a redirect to the identity provider.
     *
     * @param loginAddress the path of the login start, as the server mounted it; never a value of the
     *                     request
     * @return a response builder with status {@code 401} and that problem document
     */
    static BffResponse.Builder noSession(String loginAddress) {
        String document = NO_SESSION.body;
        // The member is appended to the constant document; JsonWriter escapes the address.
        return BffResponse.status(NO_SESSION.status).header(REFERRER_POLICY, NO_REFERRER).body(PROBLEM_JSON,
                document.substring(0, document.length() - 1) + ","
                        + JsonWriter.write(Map.of(LOGIN_MEMBER, loginAddress)).substring(1));
    }

    /** @return the HTTP status of the refusal */
    int status() {
        return status;
    }

    /** @return the problem document */
    String body() {
        return body;
    }

    /**
     * @return a response builder with this refusal's status and document; a {@code 503} also names when to
     *         try again, a {@code 405} which method is served
     */
    BffResponse.Builder response() {
        BffResponse.Builder builder = BffResponse.status(status).header(REFERRER_POLICY, NO_REFERRER)
                .body(PROBLEM_JSON, body);
        if (this == CAPACITY_REACHED) {
            builder.header("Retry-After", RETRY_AFTER_SECONDS);
        }
        if (this == METHOD_NOT_ALLOWED) {
            builder.header("Allow", "POST");
        }
        return builder;
    }
}
