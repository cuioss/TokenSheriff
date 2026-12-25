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
package de.cuioss.sheriff.token.client.auth;

import de.cuioss.sheriff.token.client.auth.KeyPairPolicy.KeyType;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;
import java.util.Optional;

/**
 * A refusal of {@link PemKeyPairLoader}: the PEM content, or the file holding it, is not a key pair the
 * loader accepts.
 * <p>
 * The exception is an {@link IllegalArgumentException}, so a caller catching that type keeps working;
 * {@link #reason()} names the refusal as a {@link Reason} a caller can branch on instead of comparing
 * message texts. {@link #getMessage()} is the fixed text of the reason: it never contains the file path
 * or any key material, and no cause is ever attached.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public final class PemKeyPairRefusedException extends IllegalArgumentException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Why {@link PemKeyPairLoader} refused the content. Each value carries the fixed message text of its
     * refusal.
     *
     * @since 1.0
     */
    public enum Reason {
        /** The path is missing, a directory or another non-regular file. */
        NOT_A_REGULAR_FILE(PemKeyPairLoader.NOT_A_REGULAR_FILE),
        /** The file could not be read. */
        UNREADABLE(PemKeyPairLoader.UNREADABLE),
        /** The content is larger than {@link PemKeyPairLoader#MAX_FILE_BYTES}. */
        TOO_LARGE(PemKeyPairLoader.TOO_LARGE),
        /** The content is not printable US-ASCII text. */
        NOT_ASCII(PemKeyPairLoader.NOT_ASCII),
        /** The content carries text outside a PEM block. */
        TEXT_OUTSIDE_BLOCK(PemKeyPairLoader.TEXT_OUTSIDE_BLOCK),
        /** A PEM label other than {@code PRIVATE KEY} or {@code PUBLIC KEY}. */
        UNKNOWN_LABEL(PemKeyPairLoader.UNKNOWN_LABEL),
        /** An encrypted PKCS#8, PKCS#1 or SEC1 private-key block. */
        UNSUPPORTED_PRIVATE_KEY_ENCODING(PemKeyPairLoader.UNSUPPORTED_PRIVATE_KEY_ENCODING),
        /** A second block carrying an already-seen label. */
        REPEATED_BLOCK(PemKeyPairLoader.REPEATED_BLOCK),
        /** An {@code END} line whose label differs from its {@code BEGIN} line. */
        LABEL_MISMATCH(PemKeyPairLoader.LABEL_MISMATCH),
        /** A boundary line inside a block body. */
        BOUNDARY_INSIDE_BLOCK(PemKeyPairLoader.BOUNDARY_INSIDE_BLOCK),
        /** A block without an {@code END} line. */
        UNTERMINATED_BLOCK(PemKeyPairLoader.UNTERMINATED_BLOCK),
        /** A block body that is empty, carries a blank line or is not valid base64. */
        INVALID_BASE64(PemKeyPairLoader.INVALID_BASE64),
        /** The private-key or the public-key block is missing. */
        MISSING_BLOCK(PemKeyPairLoader.MISSING_BLOCK),
        /** The public key is not of a key type the policy admits. */
        KEY_TYPE_NOT_ALLOWED(PemKeyPairLoader.KEY_TYPE_NOT_ALLOWED),
        /** The public-key block does not decode as a public key of any type the registered security providers know. */
        PUBLIC_KEY_NOT_DECODABLE(PemKeyPairLoader.PUBLIC_KEY_NOT_DECODABLE),
        /** The RSA key is shorter than the policy minimum. */
        RSA_MODULUS_TOO_SHORT(PemKeyPairLoader.RSA_MODULUS_TOO_SHORT),
        /** The EC key is not a valid point on curve P-256. */
        EC_KEY_NOT_P256(PemKeyPairLoader.EC_KEY_NOT_P256),
        /** The private and public keys do not form one key pair. */
        KEY_PAIR_MISMATCH(PemKeyPairLoader.KEY_PAIR_MISMATCH);

        private final String message;

        Reason(String message) {
            this.message = message;
        }

        /**
         * @return the fixed message text of this refusal, the {@link #getMessage()} of its exception
         */
        public String message() {
            return message;
        }
    }

    private final Reason reason;

    private final @Nullable KeyType detectedKeyType;

    /**
     * @param reason the refusal; its fixed text becomes the message
     */
    PemKeyPairRefusedException(Reason reason) {
        this(reason, null);
    }

    /**
     * @param reason          the refusal; its fixed text becomes the message
     * @param detectedKeyType the key type the refused public key decoded as, or {@code null}
     */
    PemKeyPairRefusedException(Reason reason, @Nullable KeyType detectedKeyType) {
        super(Objects.requireNonNull(reason, "reason").message());
        this.reason = reason;
        this.detectedKeyType = detectedKeyType;
    }

    /**
     * @return why the content was refused
     */
    public Reason reason() {
        return reason;
    }

    /**
     * @return the key type the public key decoded as; present only for
     *         {@link Reason#KEY_TYPE_NOT_ALLOWED} when the public key is of a type the policy does not
     *         admit
     */
    public Optional<KeyType> detectedKeyType() {
        return Optional.ofNullable(detectedKeyType);
    }
}
