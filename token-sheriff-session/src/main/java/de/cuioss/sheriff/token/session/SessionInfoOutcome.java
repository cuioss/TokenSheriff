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

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * The framework-neutral answer of the session-info view ({@code SESSION-10}): the HTTP status, the JSON
 * body as a map, and the response headers, for the caller to render at its own edge.
 * <p>
 * <strong>Every outcome is uncacheable.</strong> Whatever the status, {@link #headers()} carries
 * {@code Cache-Control: no-store}, so neither the browser nor an intermediary keeps an identity view, and the
 * caller emits the headers as they are. The content type is {@code application/json} for a disclosed view
 * and {@code application/problem+json} for a refusal.
 * <p>
 * No token appears in a body: a view holds the allowed claims and the session's metadata, a refusal an
 * RFC 9457 problem detail without any claim value. {@link #toString()} names the status only.
 *
 * @param status  the HTTP status the caller answers with: {@code 200}, {@code 401} or {@code 403}
 * @param body    the JSON body, in member order; unmodifiable
 * @param headers the response headers the caller emits as they are; unmodifiable
 * @since 1.0
 */
public record SessionInfoOutcome(int status, Map<String, Object> body, Map<String, String> headers) {

    /** The status of a disclosed view. */
    public static final int OK = 200;

    /** The status of a request that carries no live session. */
    public static final int UNAUTHORIZED = 401;

    /** The status of a request that names a claim the operator has not allowed. */
    public static final int FORBIDDEN = 403;

    private static final String CACHE_CONTROL = "Cache-Control";
    private static final String NO_STORE = "no-store";
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String APPLICATION_JSON = "application/json";
    private static final String PROBLEM_JSON = "application/problem+json";

    /**
     * Copies both maps into unmodifiable maps that keep their order.
     *
     * @throws NullPointerException if a map is {@code null}
     */
    public SessionInfoOutcome {
        body = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(body,
                "body must not be null")));
        headers = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(headers,
                "headers must not be null")));
    }

    /**
     * @param body the view: the allowed claims and the session's metadata
     * @return a {@code 200} outcome served as {@code application/json}
     */
    static SessionInfoOutcome disclosed(Map<String, Object> body) {
        return new SessionInfoOutcome(OK, body, headers(APPLICATION_JSON));
    }

    /**
     * @return the {@code 401} problem outcome of a request without a live session; never a redirect
     */
    static SessionInfoOutcome unauthenticated() {
        return problem(UNAUTHORIZED, "No live session");
    }

    /**
     * @return the {@code 403} problem outcome of a request that names a claim outside the allowlist
     */
    static SessionInfoOutcome forbidden() {
        return problem(FORBIDDEN, "Claim not permitted");
    }

    /**
     * @return {@code true} if this outcome discloses a view
     */
    public boolean isDisclosed() {
        return status == OK;
    }

    private static SessionInfoOutcome problem(int status, String title) {
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", "about:blank");
        problem.put("title", title);
        problem.put("status", status);
        return new SessionInfoOutcome(status, problem, headers(PROBLEM_JSON));
    }

    private static Map<String, String> headers(String contentType) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put(CACHE_CONTROL, NO_STORE);
        headers.put(CONTENT_TYPE, contentType);
        return headers;
    }

    /**
     * Names the status only, so an identity view never reaches a log line through an outcome.
     *
     * @return a representation that carries no claim value
     */
    @Override
    public String toString() {
        return "SessionInfoOutcome[status=" + status + "]";
    }
}
