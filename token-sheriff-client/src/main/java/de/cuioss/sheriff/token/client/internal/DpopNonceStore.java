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
package de.cuioss.sheriff.token.client.internal;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Keeps the last {@code DPoP-Nonce} an authorization server supplied, for each endpoint it was supplied
 * by, so that the next request to that endpoint carries it on its first attempt (RFC 9449 section 8.2).
 * <p>
 * A value is kept only when it can be echoed: not blank, at most {@value #MAX_NONCE_LENGTH} characters
 * and free of {@code CR}, {@code LF} and {@code NUL}
 * ({@link HeaderValues#containsLineBreakOrNul(String)}), the characters a DPoP proof refuses. Any other
 * value is ignored and the value kept before stays.
 * <p>
 * The store holds the nonces of at most {@value #MAX_ENDPOINTS} endpoints. When one more arrives, the
 * endpoint used longest ago is dropped. A dropped or missing nonce costs one refused request: the
 * server asks for a nonce and the request is sent again.
 * <p>
 * Thread safe: every access holds the monitor of this instance, and no call leaves it for I/O.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc9449#section-8.2">RFC 9449 section 8.2</a>
 */
public final class DpopNonceStore {

    /** The number of endpoints whose last nonce is kept. */
    public static final int MAX_ENDPOINTS = 16;

    /** The longest nonce that is kept, in characters. */
    public static final int MAX_NONCE_LENGTH = 512;

    private static final String ENDPOINT_REQUIRED = "endpoint must not be null";

    private final Map<String, String> nonces = new LinkedHashMap<>(MAX_ENDPOINTS, 0.75f, true) {

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_ENDPOINTS;
        }
    };

    /**
     * @param value the candidate nonce; must not be {@code null}
     * @return whether {@code value} can be echoed in a DPoP proof and is therefore kept
     */
    public static boolean isEchoable(String value) {
        return !value.isBlank() && value.length() <= MAX_NONCE_LENGTH
                && !HeaderValues.containsLineBreakOrNul(value);
    }

    /**
     * Records {@code nonce} as the last one {@code endpoint} supplied, replacing an earlier one. A value
     * that {@link #isEchoable(String)} refuses is ignored.
     *
     * @param endpoint the URL the request was sent to; must not be {@code null}
     * @param nonce    the value of the {@code DPoP-Nonce} response header; must not be {@code null}
     */
    public void remember(String endpoint, String nonce) {
        Objects.requireNonNull(endpoint, ENDPOINT_REQUIRED);
        Objects.requireNonNull(nonce, "nonce must not be null");
        if (!isEchoable(nonce)) {
            return;
        }
        synchronized (this) {
            nonces.put(endpoint, nonce);
        }
    }

    /**
     * Drops {@code nonce} when it is still the one kept for {@code endpoint}. The caller does so when the
     * endpoint refused a request that carried the nonce and named no new one: a nonce that is sent again
     * and again after such a refusal would fail every later request. A newer nonce kept meanwhile stays.
     *
     * @param endpoint the URL the request was sent to; must not be {@code null}
     * @param nonce    the nonce the refused request carried; must not be {@code null}
     */
    public void forget(String endpoint, String nonce) {
        Objects.requireNonNull(endpoint, ENDPOINT_REQUIRED);
        Objects.requireNonNull(nonce, "nonce must not be null");
        synchronized (this) {
            nonces.remove(endpoint, nonce);
        }
    }

    /**
     * @param endpoint the URL the next request is sent to; must not be {@code null}
     * @return the last nonce {@code endpoint} supplied, or empty when it supplied none or it was dropped
     */
    public Optional<String> lastNonce(String endpoint) {
        Objects.requireNonNull(endpoint, ENDPOINT_REQUIRED);
        synchronized (this) {
            return Optional.ofNullable(nonces.get(endpoint));
        }
    }
}
