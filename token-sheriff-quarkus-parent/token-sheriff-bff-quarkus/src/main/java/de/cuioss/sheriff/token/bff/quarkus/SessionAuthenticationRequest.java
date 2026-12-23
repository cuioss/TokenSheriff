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

import io.quarkus.security.identity.request.BaseAuthenticationRequest;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The credential of a browser request for the identity filter ({@code BFF-5}): its raw {@code Cookie}
 * header. {@link BffAuthenticationMechanism} creates it, {@link BffIdentityProvider} answers it and leaves
 * the {@code Set-Cookie} values the answer must carry in it.
 *
 * @since 1.0
 */
public final class SessionAuthenticationRequest extends BaseAuthenticationRequest {

    private static final String SET_COOKIE_HEADERS = "token-sheriff.bff.set-cookie";

    private final @Nullable String cookieHeader;

    /**
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     */
    public SessionAuthenticationRequest(@Nullable String cookieHeader) {
        this.cookieHeader = cookieHeader;
    }

    /** @return the raw request {@code Cookie} header, may be absent */
    public @Nullable String cookieHeader() {
        return cookieHeader;
    }

    /**
     * @param setCookieHeaders the {@code Set-Cookie} values the answer to the request must carry
     */
    void setCookieHeaders(List<String> setCookieHeaders) {
        setAttribute(SET_COOKIE_HEADERS, List.copyOf(setCookieHeaders));
    }

    /** @return the {@code Set-Cookie} values the answer to the request must carry, possibly none */
    List<String> setCookieHeaders() {
        List<String> headers = getAttribute(SET_COOKIE_HEADERS);
        return headers == null ? List.of() : headers;
    }
}
