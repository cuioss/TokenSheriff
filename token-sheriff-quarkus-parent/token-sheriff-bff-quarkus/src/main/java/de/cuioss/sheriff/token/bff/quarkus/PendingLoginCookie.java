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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import org.jspecify.annotations.Nullable;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * The pending-login cookie ({@code BFF-2}): what ties the browser that started a login to the callback that
 * completes it.
 * <p>
 * The cookie is {@code __Host-}, {@code HttpOnly}, {@code Secure}, {@code Path=/} and {@code SameSite=Lax} —
 * {@code Lax} and not {@code Strict}, because it must arrive on the top-level navigation the identity
 * provider's redirect causes. It lives as long as the pending-login store keeps the login, and it is cleared
 * by the callback that uses it. Its value holds five fields:
 * <ul>
 *   <li>the <em>reference</em> the pending-login store returned for the login;</li>
 *   <li>the <em>browser binding</em>, a random value the store releases the login for only when it is
 *       presented again ({@code CLIENT-37}) — a callback from a browser that does not hold it is
 *       refused;</li>
 *   <li>a SHA-256 digest of the login's {@code state}. The callback compares it with the {@code state} it
 *       was called with <em>before</em> it asks the store, so a callback forged with another {@code state}
 *       — a cross-site link, for one — does not use up the login the user has in progress;</li>
 *   <li>whether a page of another site caused the start ({@code BFF-4}): the login then replaces no live
 *       session. With {@code SameSite=Strict} the start does not see the session such a page would replace,
 *       so the request that completes the login has to know;</li>
 *   <li>the address to return to after the login: the one the application's {@link ReturnAddressPolicy}
 *       allowed at the start, kept as it is up to {@value ReturnAddresses#MAX_LENGTH} bytes of UTF-8. The
 *       cookie decides nothing about it: a value changed in the browser is put to the policy again before
 *       the redirect, as every stored address is.</li>
 * </ul>
 * The cookie is not signed: the store accepts a reference only with its binding, and every other field is
 * checked on use. Nothing in it is a credential of the identity provider.
 * <p>
 * A browser holds one such cookie: a login started in a second tab replaces the cookie of the first, whose
 * callback is then refused and has to be started again.
 *
 * @param reference     the pending-login store's reference
 * @param binding       the browser-binding value
 * @param stateDigest   the digest of the login's {@code state}, base64url
 * @param foreign       whether a page of another site caused the start
 * @param returnAddress the address to return to; empty when none is carried
 * @since 1.0
 */
record PendingLoginCookie(String reference, String binding, String stateDigest, boolean foreign,
String returnAddress) {

    /** The cookie's name. */
    static final String NAME = BffRuntimeConfig.PENDING_LOGIN_COOKIE_NAME;

    /** The attributes of every value of the cookie, the clearing one included. */
    static final String ATTRIBUTES = "; Path=/; Secure; HttpOnly; SameSite=Lax";

    /** The longest value that is read; a longer one names no login. */
    static final int MAX_VALUE_LENGTH = 2_048;

    private static final int BINDING_BYTES = 32;
    private static final String SEPARATOR = ".";
    private static final String BY_ANOTHER_SITE = "f";
    private static final String BY_THIS_SITE = "o";
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    /**
     * @throws NullPointerException if a component is {@code null}
     */
    PendingLoginCookie {
        Objects.requireNonNull(reference, "reference must not be null");
        Objects.requireNonNull(binding, "binding must not be null");
        Objects.requireNonNull(stateDigest, "stateDigest must not be null");
        Objects.requireNonNull(returnAddress, "returnAddress must not be null");
    }

    /**
     * @param random the source of the value; the caller holds it per instance, never in a static field
     * @return a fresh browser-binding value of 256 random bits, base64url
     */
    static String newBinding(SecureRandom random) {
        byte[] bytes = new byte[BINDING_BYTES];
        random.nextBytes(bytes);
        return ENCODER.encodeToString(bytes);
    }

    /**
     * @param state the {@code state} of an authorization request
     * @return its SHA-256 digest, base64url
     */
    static String digestOf(String state) {
        try {
            return ENCODER.encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(state.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /**
     * Reads the cookie from a request. The header is split at each {@code ;}; a header that carries the name
     * more than once names no login, and neither does a value that does not hold the five fields.
     *
     * @param cookieHeader the raw {@code Cookie} header, may be absent
     * @return the cookie, or empty; nothing is thrown for what a browser sent
     */
    static Optional<PendingLoginCookie> read(@Nullable String cookieHeader) {
        if (cookieHeader == null) {
            return Optional.empty();
        }
        String found = null;
        for (String pair : cookieHeader.split(";")) {
            int separator = pair.indexOf('=');
            if (separator > 0 && NAME.equals(pair.substring(0, separator).strip())) {
                if (found != null) {
                    return Optional.empty();
                }
                found = pair.substring(separator + 1).strip();
            }
        }
        return found == null ? Optional.empty() : decode(found);
    }

    private static Optional<PendingLoginCookie> decode(String value) {
        if (value.length() > MAX_VALUE_LENGTH) {
            return Optional.empty();
        }
        // Split from the right: the last four fields hold no dot, a store's reference may.
        int fourth = value.lastIndexOf(SEPARATOR);
        int third = value.lastIndexOf(SEPARATOR, fourth - 1);
        int second = value.lastIndexOf(SEPARATOR, third - 1);
        int first = value.lastIndexOf(SEPARATOR, second - 1);
        if (first <= 0 || second - first == 1 || third - second == 1) {
            return Optional.empty();
        }
        String origin = value.substring(third + 1, fourth);
        if (!BY_ANOTHER_SITE.equals(origin) && !BY_THIS_SITE.equals(origin)) {
            return Optional.empty();
        }
        try {
            String returnAddress = new String(DECODER.decode(value.substring(fourth + 1)), StandardCharsets.UTF_8);
            return Optional.of(new PendingLoginCookie(value.substring(0, first), value.substring(first + 1, second),
                    value.substring(second + 1, third), BY_ANOTHER_SITE.equals(origin), carried(returnAddress)));
        } catch (IllegalArgumentException _) {
            return Optional.empty();
        }
    }

    /**
     * @param state the {@code state} a callback was called with, may be absent
     * @return whether it is the {@code state} of the login this cookie belongs to; compared in constant time
     */
    boolean belongsTo(@Nullable String state) {
        return state != null && MessageDigest.isEqual(stateDigest.getBytes(StandardCharsets.UTF_8),
                digestOf(state).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * @param lifetime how long the pending-login store keeps the login
     * @return the {@code Set-Cookie} value that sets this cookie for that time
     */
    String setCookieHeader(Duration lifetime) {
        return NAME + "=" + value() + "; Max-Age=" + lifetime.toSeconds() + ATTRIBUTES;
    }

    /**
     * @return whether the value of this cookie is one {@link #read} accepts: at most
     *         {@value #MAX_VALUE_LENGTH} characters. The binding, the digest and the return address are
     *         bounded; the reference is the pending-login store's, and a replacement store chooses its length
     */
    boolean fits() {
        return value().length() <= MAX_VALUE_LENGTH;
    }

    /**
     * The return address the cookie carries for the one the application's {@link ReturnAddressPolicy}
     * allowed. The cookie keeps the policy's answer as it is, an absolute address included; only an answer
     * longer than {@value ReturnAddresses#MAX_LENGTH} bytes of UTF-8, which the cookie has no room for,
     * is left out, and the policy is then asked without an address. The address read back is no decision: the policy is asked again before the redirect.
     *
     * @param allowed the address the policy allowed
     * @return the address the cookie carries; empty when it has no room for it
     */
    static String carried(String allowed) {
        return allowed.getBytes(StandardCharsets.UTF_8).length > ReturnAddresses.MAX_LENGTH ? "" : allowed;
    }

    private String value() {
        return String.join(SEPARATOR, reference, binding, stateDigest, foreign ? BY_ANOTHER_SITE : BY_THIS_SITE,
                ENCODER.encodeToString(carried(returnAddress).getBytes(StandardCharsets.UTF_8)));
    }

    /**
     * @return the {@code Set-Cookie} value that clears the cookie
     */
    static String clearingSetCookieHeader() {
        return NAME + "=; Max-Age=0" + ATTRIBUTES;
    }

    /**
     * Names no field: reference and binding together release a pending login.
     *
     * @return a representation without any value of the cookie
     */
    @Override
    public String toString() {
        return "PendingLoginCookie[redacted]";
    }
}
