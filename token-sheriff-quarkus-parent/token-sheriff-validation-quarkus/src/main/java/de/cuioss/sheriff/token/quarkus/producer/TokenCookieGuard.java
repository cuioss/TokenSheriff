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

import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The checks a token needs when it comes from a cookie and not from the {@code Authorization} header.
 * <p>
 * A browser sends a cookie with every request to the application, also with one another site started.
 * A token in the {@code Authorization} header is set by the code of the application and has no such
 * weakness. So a request that carries the token cookie and can change state is accepted only when the
 * browser says that the application's own origin sent it, and a request that holds the cookie more than
 * once is refused, because a cookie of the same name set for a parent domain or another path would
 * otherwise be read in place of the application's own.
 *
 * @since 1.0
 */
final class TokenCookieGuard {

    /** The prefix that binds a cookie to one host, the path {@code /} and a secure connection. */
    static final String HOST_PREFIX = "__Host-";

    /** RFC 9110 §9.2.1: the methods that do not change the state of the resource. */
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private static final String SAME_ORIGIN = "same-origin";

    private TokenCookieGuard() {
    }

    /**
     * @param headerMap the headers of the request, keys in lower case
     * @param name      the name of the token cookie
     * @return how often the request holds a cookie of that name, whatever its value, over all
     *         {@code Cookie} headers
     */
    static int count(Map<String, List<String>> headerMap, String name) {
        int found = 0;
        for (String header : headerMap.getOrDefault("cookie", List.of())) {
            if (header == null) {
                continue;
            }
            for (String pair : header.split(";")) {
                String trimmed = pair.trim();
                int separator = trimmed.indexOf('=');
                if (separator > 0 && name.equals(trimmed.substring(0, separator).trim())) {
                    found++;
                }
            }
        }
        return found;
    }

    /**
     * @param method the method of the request, {@code null} when it cannot be read
     * @return whether the method is one that does not change state; a method that cannot be read is not
     */
    static boolean isSafeMethod(@Nullable String method) {
        return method != null && SAFE_METHODS.contains(method.toUpperCase(Locale.ROOT));
    }

    /**
     * Whether the browser states that the application's own origin sent the request: either
     * {@code Sec-Fetch-Site: same-origin}, which a page cannot set, or an {@code Origin} header that names
     * the origin of the application. A request with neither is not shown to come from there.
     *
     * @param headerMap         the headers of the request, keys in lower case
     * @param applicationOrigin the origin of the application, {@code null} when it is not known
     * @return whether the request is shown to come from the application's own origin
     */
    static boolean isFromOwnOrigin(Map<String, List<String>> headerMap, @Nullable String applicationOrigin) {
        if (single(headerMap, "sec-fetch-site").filter(SAME_ORIGIN::equalsIgnoreCase).isPresent()) {
            return true;
        }
        Optional<String> expected = originOf(applicationOrigin);
        return expected.isPresent() && single(headerMap, "origin").flatMap(TokenCookieGuard::originOf).equals(expected);
    }

    /**
     * @param address an absolute address or an origin, may be {@code null}
     * @return scheme, host and port of the address in one spelling: lower case, without the default port
     */
    static Optional<String> originOf(@Nullable String address) {
        if (address == null) {
            return Optional.empty();
        }
        try {
            URI uri = new URI(address.trim());
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null) {
                return Optional.empty();
            }
            scheme = scheme.toLowerCase(Locale.ROOT);
            int port = uri.getPort();
            boolean defaultPort = port == -1 || "https".equals(scheme) && port == 443
                    || "http".equals(scheme) && port == 80;
            return Optional.of(scheme + "://" + host.toLowerCase(Locale.ROOT) + (defaultPort ? "" : ":" + port));
        } catch (URISyntaxException _) {
            return Optional.empty();
        }
    }

    /** The value of a header that is present exactly once; two values state nothing. */
    private static Optional<String> single(Map<String, List<String>> headerMap, String name) {
        List<String> values = headerMap.getOrDefault(name, List.of());
        return values.size() == 1 ? Optional.ofNullable(values.getFirst()).map(String::trim) : Optional.empty();
    }
}
