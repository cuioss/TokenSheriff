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
package de.cuioss.sheriff.token.client.dpop;

import de.cuioss.sheriff.token.validation.jwks.key.JwkKeyHandler;
import de.cuioss.sheriff.token.validation.security.JwsAlgorithm;
import de.cuioss.sheriff.token.validation.util.JsonStringEscaper;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import org.jspecify.annotations.Nullable;

import java.security.PublicKey;
import java.security.interfaces.RSAKey;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * A public JSON Web Key ready to publish, for example in a JWKS document or a client registration.
 * <p>
 * The key members come from {@link JwkPublicMembers#of(PublicKey)}, so the published JWK and the
 * RFC 7638 thumbprint of the same key never disagree. {@link #builder(PublicKey)} adds the optional
 * {@code use}, {@code alg} and {@code kid} members; {@code kid} defaults to the RFC 7638 thumbprint of
 * the key. The members are kept in a stable order — {@code kty}, {@code use}, {@code alg}, {@code kid},
 * then the key members ({@code n}, {@code e} for RSA; {@code crv}, {@code x}, {@code y} for EC;
 * {@code crv}, {@code x} for OKP) — so two builds of the same input render byte-identical JSON.
 * {@snippet :
 * PublishableJwk jwk = PublishableJwk.builder(keyPair.getPublic())
 *         .use("sig")
 *         .alg("ES256")
 *         .build();
 * String json = jwk.toJson();
 * }
 * <p>
 * A publishable JWK never carries private-key material: it is assembled from the public members of a public
 * key and {@code use}, {@code alg} and {@code kid}, and from nothing else. For a JWK assembled elsewhere,
 * {@link #requireNoPrivateMembers(Map)} refuses a private member ({@code d}, {@code p}, {@code q}, {@code dp},
 * {@code dq}, {@code qi}, {@code oth} or the symmetric {@code k}). A key a validator of the library refuses is
 * not published either: an RSA key must have at least {@value JwkKeyHandler#MIN_RSA_KEY_SIZE_BITS} bits. Every
 * refusal is an {@link IllegalArgumentException} with a
 * fixed text that names no member value and no key material. Instances are immutable and safe for
 * concurrent use.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7517#section-4">RFC 7517 §4 - JWK Format</a>
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7638">RFC 7638 - JSON Web Key (JWK) Thumbprint</a>
 */
public final class PublishableJwk {

    /** Refusal text for a {@code use} other than {@code sig} or {@code enc}. */
    static final String USE_NOT_ALLOWED = "JWK use must be sig or enc";

    /** Refusal text for an {@code alg} that is unknown or does not fit the key type. */
    static final String ALG_NOT_ALLOWED = "JWK alg must be a supported algorithm for the key type";

    /** Refusal text for {@code use} {@code enc} beside an {@code alg}, every one of which signs. */
    static final String USE_CONTRADICTS_ALG = "JWK use enc contradicts a signature alg";

    /** Refusal text for an RSA key below {@link JwkKeyHandler#MIN_RSA_KEY_SIZE_BITS}. */
    static final String RSA_KEY_TOO_SHORT = "JWK RSA key must have at least 2048 bits";

    /** Refusal text for a {@code kid} that is blank or not printable US-ASCII. */
    static final String KID_INVALID = "JWK kid must be non-blank printable US-ASCII";

    /** Refusal text for a JWK carrying a private-key member. */
    static final String PRIVATE_MEMBER_PRESENT = "JWK must not carry a private-key member";

    /** Refusal text for a second {@link Builder#build()} on the same builder. */
    static final String BUILDER_ALREADY_USED = "PublishableJwk builder can build only once";

    /** The JWK members that hold private-key or symmetric-key material (RFC 7518 §6). */
    private static final Set<String> PRIVATE_MEMBERS = Set.of("d", "p", "q", "dp", "dq", "qi", "oth", "k");

    private static final String KTY = "kty";
    private static final String USE = "use";
    private static final String ALG = "alg";
    private static final String KID = "kid";
    private static final String KTY_EC = "EC";

    /** The key members of each key type, in publication order. */
    private static final Map<String, List<String>> KEY_MEMBER_ORDER = Map.of(
            "RSA", List.of("n", "e"),
            KTY_EC, List.of("crv", "x", "y"),
            "OKP", List.of("crv", "x"));

    private final Map<String, String> members;

    private PublishableJwk(Map<String, String> members) {
        this.members = Collections.unmodifiableMap(members);
    }

    /**
     * Starts a publishable JWK for a public key.
     *
     * @param publicKey the public key; must not be {@code null}
     * @return a single-use builder
     * @throws IllegalArgumentException if the key is not an RSA, EC P-256 or OKP Ed25519 key, as
     *         {@link JwkPublicMembers#of(PublicKey)} refuses it, or an RSA key shorter than
     *         {@value JwkKeyHandler#MIN_RSA_KEY_SIZE_BITS} bits
     */
    public static Builder builder(PublicKey publicKey) {
        Objects.requireNonNull(publicKey, "publicKey must not be null");
        Map<String, Object> keyMembers = JwkPublicMembers.of(publicKey);
        if (publicKey instanceof RSAKey rsaKey
                && rsaKey.getModulus().bitLength() < JwkKeyHandler.MIN_RSA_KEY_SIZE_BITS) {
            throw new IllegalArgumentException(RSA_KEY_TOO_SHORT);
        }
        return new Builder(keyMembers);
    }

    /**
     * Refuses a JWK that carries a private-key member: {@code d}, {@code p}, {@code q}, {@code dp},
     * {@code dq}, {@code qi}, {@code oth} or {@code k}.
     *
     * @param jwk the JWK members to check; must not be {@code null}
     * @throws IllegalArgumentException if a private-key member is present; the message is a fixed text
     *         that names no value
     */
    public static void requireNoPrivateMembers(Map<String, ?> jwk) {
        Objects.requireNonNull(jwk, "jwk must not be null");
        for (String name : PRIVATE_MEMBERS) {
            if (jwk.containsKey(name)) {
                throw new IllegalArgumentException(PRIVATE_MEMBER_PRESENT);
            }
        }
    }

    /**
     * @return the members, unmodifiable and in publication order
     */
    public Map<String, String> members() {
        return members;
    }

    /**
     * @return the JWK as compact JSON, members in publication order
     */
    public String toJson() {
        StringBuilder json = new StringBuilder("{");
        for (Map.Entry<String, String> member : members.entrySet()) {
            if (json.length() > 1) {
                json.append(',');
            }
            json.append('"').append(JsonStringEscaper.escape(member.getKey())).append("\":\"")
                    .append(JsonStringEscaper.escape(member.getValue())).append('"');
        }
        return json.append('}').toString();
    }

    @Override
    public boolean equals(@Nullable Object other) {
        return other instanceof PublishableJwk jwk && members.equals(jwk.members);
    }

    @Override
    public int hashCode() {
        return members.hashCode();
    }

    @Override
    public String toString() {
        return "PublishableJwk" + toJson();
    }

    /**
     * Assembles one {@link PublishableJwk}. A builder is single-use: {@link #build()} succeeds once.
     * It is not safe for concurrent use.
     *
     * @since 1.0
     */
    public static final class Builder {

        private final Map<String, Object> keyMembers;
        private @Nullable String use;
        private @Nullable String alg;
        private @Nullable String kid;
        private boolean built;

        private Builder(Map<String, Object> keyMembers) {
            this.keyMembers = keyMembers;
        }

        /**
         * Sets the {@code use} member.
         *
         * @param use {@code sig} or {@code enc}; must not be {@code null}
         * @return this builder
         * @throws IllegalArgumentException if the value is neither {@code sig} nor {@code enc}
         */
        public Builder use(String use) {
            Objects.requireNonNull(use, "use must not be null");
            if (!"sig".equals(use) && !"enc".equals(use)) {
                throw new IllegalArgumentException(USE_NOT_ALLOWED);
            }
            this.use = use;
            return this;
        }

        /**
         * Sets the {@code alg} member. The name must resolve through the shared {@link JwsAlgorithm}
         * catalog to an algorithm of the key's type; an EC key admits {@code ES256} only, the one
         * algorithm of curve P-256.
         *
         * @param alg the JWA algorithm name; must not be {@code null}
         * @return this builder
         * @throws IllegalArgumentException if the name is unknown to the catalog or does not fit the key
         */
        public Builder alg(String alg) {
            Objects.requireNonNull(alg, "alg must not be null");
            String kty = (String) keyMembers.get(KTY);
            boolean fits = JwsAlgorithm.fromJwaName(alg)
                    .filter(algorithm -> algorithm.getKeyType().equals(kty))
                    .filter(algorithm -> !KTY_EC.equals(kty) || algorithm == JwsAlgorithm.ES256)
                    .isPresent();
            if (!fits) {
                throw new IllegalArgumentException(ALG_NOT_ALLOWED);
            }
            this.alg = alg;
            return this;
        }

        /**
         * Sets the {@code kid} member, replacing the default RFC 7638 thumbprint.
         *
         * @param kid the key id; must not be {@code null}, blank or contain characters outside
         *            printable US-ASCII
         * @return this builder
         * @throws IllegalArgumentException if the key id is blank or not printable US-ASCII
         */
        public Builder kid(String kid) {
            Objects.requireNonNull(kid, "kid must not be null");
            if (kid.isBlank() || !kid.chars().allMatch(c -> c >= 0x20 && c <= 0x7E)) {
                throw new IllegalArgumentException(KID_INVALID);
            }
            this.kid = kid;
            return this;
        }

        /**
         * Builds the JWK.
         *
         * @return the publishable JWK
         * @throws IllegalStateException if this builder has already built
         * @throws IllegalArgumentException if {@code use} is {@code enc} and an {@code alg} is set: every
         *         algorithm {@link #alg(String)} admits signs
         */
        public PublishableJwk build() {
            if (built) {
                throw new IllegalStateException(BUILDER_ALREADY_USED);
            }
            if ("enc".equals(use) && alg != null) {
                throw new IllegalArgumentException(USE_CONTRADICTS_ALG);
            }
            built = true;
            String kty = (String) keyMembers.get(KTY);
            Map<String, String> assembled = new LinkedHashMap<>();
            assembled.put(KTY, kty);
            putIfPresent(assembled, USE, use);
            putIfPresent(assembled, ALG, alg);
            assembled.put(KID, kid != null ? kid : JwkThumbprintUtil.computeThumbprint(keyMembers));
            for (String name : KEY_MEMBER_ORDER.get(kty)) {
                assembled.put(name, (String) keyMembers.get(name));
            }
            return new PublishableJwk(assembled);
        }

        private static void putIfPresent(Map<String, String> target, String name, @Nullable String value) {
            if (value != null) {
                target.put(name, value);
            }
        }
    }
}
