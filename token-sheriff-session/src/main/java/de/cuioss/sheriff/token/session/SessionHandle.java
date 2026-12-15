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

import org.jspecify.annotations.Nullable;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.Objects;
import java.util.Optional;

/**
 * The browser-facing handle of a session ({@code SESSION-1}): 256 random bits, encoded base64url without
 * padding.
 * <p>
 * The handle is the bearer credential the browser presents; it is <em>not</em> the session's internal
 * id. The internal id keys the client engine's {@code TokenStore}, never leaves the server, and stays the
 * same for the life of the session, while the handle can be re-issued — after a step-up, for example —
 * and the previous handle then resolves nothing.
 * <p>
 * <strong>Generation.</strong> {@link #generate(SecureRandom)} draws {@value #HANDLE_BYTES} bytes from the
 * caller's {@link SecureRandom}. The caller holds that generator per instance, never in a static field,
 * so a native-image build cannot capture a seeded generator at build time.
 * <p>
 * <strong>Comparison.</strong> {@link #equals(Object)} compares the raw bytes with
 * {@link MessageDigest#isEqual(byte[], byte[])}, so the time a comparison takes reveals neither content
 * nor prefix of a handle.
 * <p>
 * <strong>Parsing.</strong> {@link #parse(String)} accepts exactly the encoding {@link #value()}
 * produces and answers anything else — {@code null}, a wrong length, a character outside the base64url
 * alphabet — with an empty result rather than an exception, since the value comes from the browser.
 * <p>
 * {@link #toString()} masks the value. Instances are immutable and thread-safe.
 *
 * @since 1.0
 */
public final class SessionHandle {

    /** The number of random bytes in a handle: 256 bits. */
    public static final int HANDLE_BYTES = 32;

    /** The length of the base64url encoding of {@value #HANDLE_BYTES} bytes without padding. */
    private static final int ENCODED_LENGTH = 43;

    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] bytes;

    private SessionHandle(byte[] bytes) {
        this.bytes = bytes;
    }

    /**
     * Draws a new handle.
     *
     * @param random the generator to draw {@value #HANDLE_BYTES} bytes from, never {@code null}
     * @return a new handle
     * @throws NullPointerException if {@code random} is {@code null}
     */
    public static SessionHandle generate(SecureRandom random) {
        Objects.requireNonNull(random, "random must not be null");
        byte[] entropy = new byte[HANDLE_BYTES];
        random.nextBytes(entropy);
        return new SessionHandle(entropy);
    }

    /**
     * Reads a handle the browser presented.
     *
     * @param encoded the presented value, may be {@code null}
     * @return the handle, or empty when {@code encoded} is not the base64url encoding, without padding,
     *         of exactly {@value #HANDLE_BYTES} bytes
     */
    public static Optional<SessionHandle> parse(@Nullable String encoded) {
        if (encoded == null || encoded.length() != ENCODED_LENGTH) {
            return Optional.empty();
        }
        byte[] decoded;
        try {
            decoded = DECODER.decode(encoded);
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
        if (decoded.length != HANDLE_BYTES || !ENCODER.encodeToString(decoded).equals(encoded)) {
            // The last character carries two unused bits; only the canonical form, the one value()
            // produces, names a handle, so one handle never has two accepted spellings.
            return Optional.empty();
        }
        return Optional.of(new SessionHandle(decoded));
    }

    /**
     * @return the base64url encoding, without padding, of the handle's bytes — the value handed to the
     *         browser
     */
    public String value() {
        return ENCODER.encodeToString(bytes);
    }

    /**
     * Compares the handles' bytes in constant time.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is a handle with the same bytes
     */
    @Override
    public boolean equals(@Nullable Object other) {
        if (this == other) {
            return true;
        }
        return other instanceof SessionHandle handle && MessageDigest.isEqual(bytes, handle.bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    /**
     * Masks the value, so a handle never reaches a log line, an exception message or a debugger view.
     *
     * @return a representation that carries no part of the value
     */
    @Override
    public String toString() {
        return "SessionHandle[***]";
    }
}
