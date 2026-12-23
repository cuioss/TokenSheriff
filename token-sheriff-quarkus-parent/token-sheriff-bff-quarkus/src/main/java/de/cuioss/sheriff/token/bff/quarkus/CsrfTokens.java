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

import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionInfoView;
import org.jspecify.annotations.Nullable;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Optional;

/**
 * The anti-CSRF token of a session ({@code BFF-4}, ADR-0033 Q8): the optional second proof beside the
 * {@code Origin} and {@code Sec-Fetch-Site} check.
 * <p>
 * The token is an HMAC-SHA256 over the session's reference and absolute deadline, under a key this instance
 * draws at creation and never exports. Nothing is stored per session: the token is computed when the
 * session-info view delivers it and again when a request presents it. It is the same for the session's
 * life, so a page reads it once; it is of no use for another session, and of none after a restart, when a
 * page reads the view again. A page of another origin cannot read the view, so it cannot learn the token.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
final class CsrfTokens implements SessionInfoView.CsrfTokenSource {

    private static final String ALGORITHM = "HmacSHA256";
    private static final int KEY_BYTES = 32;

    /** Keyed once; {@code doFinal} returns it to that state. Guarded by itself. */
    private final Mac mac;

    /**
     * @param random the source of the key
     * @throws IllegalStateException if the platform offers no HMAC-SHA256
     */
    CsrfTokens(SecureRandom random) {
        this(random, ALGORITHM);
    }

    /**
     * @param random    the source of the key
     * @param algorithm the name of the MAC algorithm
     * @throws IllegalStateException if the platform does not offer the algorithm; thrown here, at the start
     *                               of the application, and not on the first request
     */
    CsrfTokens(SecureRandom random, String algorithm) {
        byte[] bytes = new byte[KEY_BYTES];
        random.nextBytes(bytes);
        try {
            mac = Mac.getInstance(algorithm);
            mac.init(new SecretKeySpec(bytes, algorithm));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            throw new IllegalStateException("The MAC algorithm of the anti-CSRF token is not available: "
                    + algorithm, e);
        }
    }

    @Override
    public Optional<String> csrfToken(ResolvedSession session) {
        return Optional.of(tokenOf(session));
    }

    /**
     * @param session   the session the request carries
     * @param presented the token the request presents, or {@code null}
     * @return whether {@code presented} is the session's token; compared in constant time
     */
    boolean matches(ResolvedSession session, @Nullable String presented) {
        if (presented == null) {
            return false;
        }
        return MessageDigest.isEqual(tokenOf(session).getBytes(StandardCharsets.US_ASCII),
                presented.getBytes(StandardCharsets.US_ASCII));
    }

    private String tokenOf(ResolvedSession session) {
        byte[] message = ByteBuffer.allocate(2 * Long.BYTES)
                .putLong(session.sessionReference())
                .putLong(session.absoluteDeadline().getEpochSecond())
                .array();
        byte[] tag;
        // A Mac is not thread-safe; the computation over sixteen bytes is too short to contend on.
        synchronized (mac) {
            tag = mac.doFinal(message);
        }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(tag);
    }
}
