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

import org.jspecify.annotations.Nullable;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What an endpoint of the extension reads from an HTTP request, without a type of the HTTP framework
 * ({@code BFF-1}).
 *
 * @param method       the request method, upper case
 * @param cookieHeader the raw {@code Cookie} header, or {@code null} when the request carries none
 * @param rawQuery     the raw query string without its {@code ?}, or {@code null}
 * @param sourceKey    what the pending-login store counts started logins by: the address the request came
 *                     from as the server sees it, never a value the client chose
 * @param body         the request body of a form post, or {@code null}
 * @param proof        what the request says about where it comes from: {@code Origin},
 *                     {@code Sec-Fetch-Site} and the anti-CSRF token. A browser sets the first two itself
 *                     and a page cannot change them
 * @param mountPoint   the path the application's routes are mounted under, without a trailing slash —
 *                     {@code /app} for {@code quarkus.http.root-path=/app}, empty for the root. It is what
 *                     the server mounted, never what the client sent, and it is prefixed to a path of the
 *                     extension that a browser is sent to
 * @since 1.0
 */
public record BffRequest(String method, @Nullable String cookieHeader, @Nullable String rawQuery, String sourceKey,
@Nullable String body, Proof proof, String mountPoint) {

    /** The header a browser states the relation of a request's initiator to its target in. */
    public static final String SEC_FETCH_SITE = "Sec-Fetch-Site";

    /** The header a browser names the origin of a request's initiator in. */
    public static final String ORIGIN = "Origin";

    /** The header a request carries the anti-CSRF token in, when that token is enabled ({@code BFF-4}). */
    public static final String CSRF_TOKEN = "X-CSRF-Token";

    private static final String SAME_ORIGIN = "same-origin";
    private static final Set<String> OTHER_SITES = Set.of("cross-site", "same-site");

    /**
     * @throws NullPointerException if {@code method}, {@code sourceKey}, {@code proof} or {@code mountPoint} is {@code null}
     */
    public BffRequest {
        Objects.requireNonNull(method, "method must not be null");
        Objects.requireNonNull(sourceKey, "sourceKey must not be null");
        Objects.requireNonNull(proof, "proof must not be null");
        Objects.requireNonNull(mountPoint, "mountPoint must not be null");
    }

    /**
     * Whether a page of this origin caused the request: {@code Sec-Fetch-Site: same-origin}. A request
     * without the header is not taken as same-origin — a browser too old to send it, or a client that is no
     * browser — and neither is {@code same-site}, which a sibling host can cause, nor {@code none}, the value
     * of a navigation the user started from the address bar or a bookmark.
     *
     * @return {@code true} only for {@code same-origin}
     */
    public boolean isSameOrigin() {
        return proof.isSameOrigin();
    }

    /**
     * Whether the browser says that a page of another origin caused the request: {@code Sec-Fetch-Site:
     * cross-site}, or {@code same-site}, which a sibling host causes. A request without the header, one of a
     * browser too old to send it, is not recognised.
     *
     * @return {@code true} only when the request names another site
     */
    boolean isCausedByOtherSite() {
        String fetchSite = proof.fetchSite();
        return fetchSite != null && OTHER_SITES.contains(fetchSite);
    }

    /**
     * @param name the parameter's name
     * @return the value of the query parameter, empty when the query does not carry it, carries it more
     *         than once or carries it in an encoding that cannot be decoded
     */
    public Optional<String> queryParameter(String name) {
        return parameter(rawQuery, name);
    }

    /**
     * @param name the parameter's name
     * @return the value of the parameter of the {@code application/x-www-form-urlencoded} body, empty as
     *         {@link #queryParameter} documents
     */
    public Optional<String> formParameter(String name) {
        return parameter(body, name);
    }

    /**
     * Names the method only: the cookie header, the query and the body can each hold a credential.
     *
     * @return a representation without any request content
     */
    @Override
    public String toString() {
        return "BffRequest[method=" + method + "]";
    }

    /** A parameter the input repeats is not chosen between: it counts as absent. */
    private static Optional<String> parameter(@Nullable String encoded, String name) {
        if (encoded == null || encoded.isEmpty()) {
            return Optional.empty();
        }
        Map<String, String> values = new HashMap<>();
        Set<String> seen = new HashSet<>();
        Set<String> repeated = new HashSet<>();
        for (String pair : encoded.split("&")) {
            int separator = pair.indexOf('=');
            String decodedName = decoded(separator < 0 ? pair : pair.substring(0, separator));
            if (decodedName == null) {
                continue;
            }
            // The name counts before its value is decoded: an occurrence with a malformed value is still an
            // occurrence, and must not let another one of the name supply the value.
            if (!seen.add(decodedName)) {
                repeated.add(decodedName);
            }
            String decodedValue = decoded(separator < 0 ? "" : pair.substring(separator + 1));
            if (decodedValue != null) {
                values.putIfAbsent(decodedName, decodedValue);
            }
        }
        return repeated.contains(name) ? Optional.empty() : Optional.ofNullable(values.get(name));
    }

    /** The decoded text, or {@code null} for a malformed percent-escape. */
    private static @Nullable String decoded(String raw) {
        try {
            return URLDecoder.decode(raw, StandardCharsets.UTF_8);
        } catch (IllegalArgumentException _) {
            return null;
        }
    }

    /**
     * What a request says about where it comes from: the headers the anti-CSRF check reads ({@code BFF-4}).
     *
     * @param origin     the {@code Origin} header, or {@code null}
     * @param fetchSite  the {@code Sec-Fetch-Site} header, or {@code null}
     * @param csrfToken  the {@value BffRequest#CSRF_TOKEN} header, or {@code null}
     * @since 1.0
     */
    public record Proof(@Nullable String origin, @Nullable String fetchSite, @Nullable String csrfToken) {

        /** A request that says nothing about where it comes from. */
        public static final Proof NONE = new Proof(null, null, null);

        /** @return {@code true} only for {@code Sec-Fetch-Site: same-origin} */
        public boolean isSameOrigin() {
            return SAME_ORIGIN.equals(fetchSite);
        }

        /**
         * @return which of the headers the request carries and none of their values: the anti-CSRF token is
         *         a secret of the session, and the other two are what a caller sent
         */
        @Override
        public String toString() {
            return "Proof[origin=" + presence(origin) + ", fetchSite=" + presence(fetchSite) + ", csrfToken="
                    + presence(csrfToken) + "]";
        }

        private static String presence(@Nullable String header) {
            return header == null ? "absent" : "present";
        }
    }
}
