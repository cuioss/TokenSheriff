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
import java.util.*;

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
    private static final String SEC_FETCH_SITE = "sec-fetch-site";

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
     * @return whether the method is one that does not change state; a method that cannot be read is not,
     *         nor is one in another case, since a method name is case-sensitive (RFC 9110 §9.1)
     */
    static boolean isSafeMethod(@Nullable String method) {
        return method != null && SAFE_METHODS.contains(method);
    }

    /**
     * @param method    the method of the request, {@code null} when it cannot be read
     * @param headerMap the headers of the request, keys in lower case
     * @return whether the request changes no state: a safe method without an {@code Upgrade} header. A
     *         request that asks for another protocol, as the handshake of a WebSocket does with a
     *         {@code GET}, opens a channel that a page of another site could then use
     */
    static boolean isSafeRequest(@Nullable String method, Map<String, List<String>> headerMap) {
        return isSafeMethod(method) && !headerMap.containsKey("upgrade");
    }

    /**
     * Whether the browser states that the application's own origin sent the request: either
     * {@code Sec-Fetch-Site: same-origin}, which a page cannot set, or an {@code Origin} header that names
     * the origin of the application. A request with neither is not shown to come from there.
     * <p>
     * Where the request has a {@code Sec-Fetch-Site} header, that header alone decides: a browser that
     * says {@code cross-site} or {@code same-site} is not overruled by an {@code Origin} that matches,
     * which happens when the server derives its own address with the wrong scheme behind a proxy.
     * The {@code Origin} header is the evidence of a client that sends no {@code Sec-Fetch-Site}.
     *
     * @param headerMap         the headers of the request, keys in lower case
     * @param applicationOrigin the origin of the application, {@code null} when it is not known
     * @return whether the request is shown to come from the application's own origin
     */
    static boolean isFromOwnOrigin(Map<String, List<String>> headerMap, @Nullable String applicationOrigin) {
        if (headerMap.containsKey(SEC_FETCH_SITE)) {
            return single(headerMap, SEC_FETCH_SITE).filter(SAME_ORIGIN::equalsIgnoreCase).isPresent();
        }
        Optional<String> expected = originOf(applicationOrigin);
        return expected.isPresent() && single(headerMap, "origin").flatMap(TokenCookieGuard::originOf).equals(expected);
    }

    /**
     * @param address an absolute address or an origin, may be {@code null}
     * @return scheme, host and port of the address in one spelling: lower case, without the default port.
     *         Path, query and fragment are cut off before the address is parsed, so a character there
     *         that is no part of a URI does not hide the origin. Empty for an address without scheme or
     *         host, and for one with user information
     */
    static Optional<String> originOf(@Nullable String address) {
        if (address == null) {
            return Optional.empty();
        }
        try {
            URI uri = new URI(schemeAndAuthority(address.trim()));
            String scheme = uri.getScheme();
            String host = uri.getHost();
            if (scheme == null || host == null || uri.getRawUserInfo() != null) {
                // An origin has no user information; an address with it names no origin here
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

    /** The address up to the end of its authority: without path, query and fragment. */
    private static String schemeAndAuthority(String address) {
        int authority = address.indexOf("://");
        if (authority < 0) {
            return address;
        }
        int end = authority + 3;
        while (end < address.length() && "/?#".indexOf(address.charAt(end)) < 0) {
            end++;
        }
        return address.substring(0, end);
    }

    /** The value of a header that is present exactly once; two values state nothing. */
    private static Optional<String> single(Map<String, List<String>> headerMap, String name) {
        List<String> values = headerMap.getOrDefault(name, List.of());
        return values.size() == 1 ? Optional.ofNullable(values.getFirst()).map(String::trim) : Optional.empty();
    }
}
