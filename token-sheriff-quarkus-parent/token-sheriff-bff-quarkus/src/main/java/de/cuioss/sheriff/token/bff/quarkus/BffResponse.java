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

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * What an endpoint of the extension answers, without a type of the HTTP framework ({@code BFF-1}).
 * <p>
 * Every response is {@code Cache-Control: no-store}: the canonical constructor adds the header to a response
 * that does not carry it. That is the one place the rule of {@code BFF-2} is applied — a response that sets
 * or clears a cookie can therefore not be built without it — and it covers every other answer of an
 * authentication endpoint as well.
 *
 * @param status  the HTTP status
 * @param headers the response headers in the order they are emitted; a name may repeat, as
 *                {@code Set-Cookie} does
 * @param body    the response body, or {@code null} for none
 * @since 1.0
 */
public record BffResponse(int status, List<Header> headers, @Nullable String body) {

    /** The header every response carries. */
    public static final String CACHE_CONTROL = "Cache-Control";

    /** The value of {@link #CACHE_CONTROL} on every response. */
    public static final String NO_STORE = "no-store";

    /** The header a cookie is set or cleared with. */
    public static final String SET_COOKIE = "Set-Cookie";

    /** The header of a redirect's target. */
    public static final String LOCATION = "Location";

    /** The header that names the body's media type. */
    public static final String CONTENT_TYPE = "Content-Type";

    /**
     * Copies the headers and makes sure the response says {@code no-store}: a {@code Cache-Control} header
     * without the directive is given it, and a response without the header is given
     * {@code Cache-Control: no-store}.
     *
     * @throws NullPointerException if {@code headers} is {@code null}
     */
    public BffResponse {
        List<Header> copy = new ArrayList<>();
        boolean named = false;
        for (Header header : Objects.requireNonNull(headers, "headers must not be null")) {
            if (CACHE_CONTROL.equalsIgnoreCase(header.name())) {
                named = true;
                copy.add(saysNoStore(header.value()) ? header
                        : new Header(header.name(), header.value() + ", " + NO_STORE));
            } else {
                copy.add(header);
            }
        }
        if (!named) {
            copy.add(new Header(CACHE_CONTROL, NO_STORE));
        }
        headers = List.copyOf(copy);
    }

    private static boolean saysNoStore(String cacheControl) {
        for (String directive : cacheControl.split(",")) {
            if (NO_STORE.equalsIgnoreCase(directive.strip())) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param status the HTTP status
     * @return a builder for a response with that status
     */
    public static Builder status(int status) {
        return new Builder(status);
    }

    /**
     * @param name the header's name, compared without regard to case
     * @return the values of that header, in order; empty when the response does not carry it
     */
    public List<String> headerValues(String name) {
        return headers.stream().filter(header -> header.name().equalsIgnoreCase(name)).map(Header::value).toList();
    }

    /**
     * Names the status only: a header can hold a cookie and a body an identity view.
     *
     * @return a representation without any response content
     */
    @Override
    public String toString() {
        return "BffResponse[status=" + status + "]";
    }

    /**
     * One response header.
     *
     * @param name  the header's name
     * @param value the header's value
     * @since 1.0
     */
    public record Header(String name, String value) {

        /**
         * @throws NullPointerException if a component is {@code null}
         */
        public Header {
            Objects.requireNonNull(name, "name must not be null");
            Objects.requireNonNull(value, "value must not be null");
        }

        /**
         * Names the header only: the value of a {@code Set-Cookie} header is a credential.
         *
         * @return a representation without the value
         */
        @Override
        public String toString() {
            return "Header[name=" + name + "]";
        }
    }

    /**
     * Collects the parts of a response.
     *
     * @since 1.0
     */
    public static final class Builder {

        private final int status;
        private final List<Header> headers = new ArrayList<>();
        private @Nullable String body;

        private Builder(int status) {
            this.status = status;
        }

        /**
         * @param name  the header's name
         * @param value the header's value
         * @return this builder
         */
        public Builder header(String name, String value) {
            headers.add(new Header(name, value));
            return this;
        }

        /**
         * @param setCookieHeaders the {@code Set-Cookie} values to emit, each as its own header
         * @return this builder
         */
        public Builder cookies(List<String> setCookieHeaders) {
            setCookieHeaders.forEach(value -> header(SET_COOKIE, value));
            return this;
        }

        /**
         * @param contentType the body's media type
         * @param content     the body
         * @return this builder
         */
        public Builder body(String contentType, String content) {
            header(CONTENT_TYPE, contentType);
            return content(content);
        }

        /**
         * @param content the body, for a response whose media type is already among the headers
         * @return this builder
         */
        public Builder content(String content) {
            this.body = content;
            return this;
        }

        /**
         * @return the response
         */
        public BffResponse build() {
            return new BffResponse(status, headers, body);
        }
    }
}
