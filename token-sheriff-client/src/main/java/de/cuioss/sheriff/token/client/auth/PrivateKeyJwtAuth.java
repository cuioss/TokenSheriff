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

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.validation.security.JwsAlgorithm;
import de.cuioss.sheriff.token.validation.util.JsonStringEscaper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.AlgorithmParameters;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.ECKey;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.RSAKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPrivateKeySpec;
import java.security.spec.PSSParameterSpec;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.EnumSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * {@code private_key_jwt} client authentication (RFC 7523 / RFC 7521): the client authenticates with
 * a short-lived JWT assertion signed by its private key, so no shared secret ever leaves the client.
 * <p>
 * The assertion is signed with a JDK {@link Signature} — the engine adds no cryptographic library of
 * its own. The supported JOSE signing algorithms are the RSA PKCS#1 v1.5 family
 * ({@code RS256} / {@code RS384} / {@code RS512}), the RSASSA-PSS family
 * ({@code PS256} / {@code PS384} / {@code PS512}), and the ECDSA family
 * ({@code ES256} / {@code ES384} / {@code ES512}, emitted in the JOSE-required IEEE P1363
 * {@code R||S} format).
 * <p>
 * The signing key must fit the algorithm, or the constructor refuses it: an RSA key of at least
 * {@value KeyPairPolicy#MINIMUM_RSA_MODULUS_BITS} bits for the RSA families (RFC 7518, sections 3.3 and 3.5; a key
 * restricted to RSASSA-PSS fits the {@code PS} algorithms only), and for {@code ES256}, {@code ES384} and
 * {@code ES512} an EC key on P-256, P-384 and P-521 (section 3.4). A key whose material stays in its provider, as
 * one of a hardware module may, tells no size or curve and is judged by its algorithm name alone.
 * <p>
 * The audience of the assertion is the issuer identifier of the authorization server (RFC 8414) and no other
 * value. RFC 10070, section 4, which updates RFC 7523, makes the issuer identifier the sole audience of a client
 * authentication assertion and forbids the URL of the token endpoint as audience; an authorization server that
 * follows it refuses every other value. The same assertion and audience serve the token, the pushed authorization
 * request and the revocation endpoint. The class writes the {@code audience} it is given into the assertion and
 * does not compare it with anything, so the caller passes the issuer identifier, as {@code ClientConfiguration}
 * holds it. The header {@code typ} of the assertion is {@code JWT}; RFC 10070 recommends
 * {@code client-authentication+jwt} and asks an authorization server not to refuse an assertion without it.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc7523">RFC 7523 - JWT Client Authentication</a>
 * @see <a href="https://www.rfc-editor.org/rfc/rfc10070">RFC 10070 - Updates to OAuth 2.0 JSON Web Token (JWT)
 *      Client Authentication and Assertion-Based Authorization Grants</a>
 */
public class PrivateKeyJwtAuth implements ClientAuthentication {

    private static final String PARAM_CLIENT_ASSERTION_TYPE = "client_assertion_type";
    private static final String PARAM_CLIENT_ASSERTION = "client_assertion";
    private static final String ASSERTION_TYPE_JWT_BEARER =
            "urn:ietf:params:oauth:client-assertion-type:jwt-bearer";

    private static final long ASSERTION_LIFETIME_SECONDS = 60L;
    private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();

    /**
     * The {@link JwsAlgorithm} subset this authentication method accepts — the RSA and ECDSA
     * families. The subset is declared here rather than inherited from the catalog wholesale
     * because {@code EdDSA} is deliberately not offered for {@code private_key_jwt}.
     */
    static final Set<JwsAlgorithm> SUPPORTED_ALGORITHMS = EnumSet.of(
            JwsAlgorithm.RS256, JwsAlgorithm.RS384, JwsAlgorithm.RS512,
            JwsAlgorithm.PS256, JwsAlgorithm.PS384, JwsAlgorithm.PS512,
            JwsAlgorithm.ES256, JwsAlgorithm.ES384, JwsAlgorithm.ES512);

    private static final String KEY_TYPE_EC = "EC";

    /** The second name a provider gives the algorithm of an EC key: Bouncy Castle, for the keys of its ECDSA key factory. */
    private static final String KEY_ALGORITHM_ECDSA = "ECDSA";
    private static final String KEY_TYPE_RSA = "RSA";
    private static final String RSASSA_PSS = "RSASSA-PSS";

    private static final Map<JwsAlgorithm, NamedCurve> CURVES = Map.of(
            JwsAlgorithm.ES256, new NamedCurve("P-256", "secp256r1"),
            JwsAlgorithm.ES384, new NamedCurve("P-384", "secp384r1"),
            JwsAlgorithm.ES512, new NamedCurve("P-521", "secp521r1"));

    private final String clientId;
    private final String audience;
    private final PrivateKey privateKey;
    private final String keyId;
    private final JwsAlgorithm algorithm;
    private final String jcaAlgorithm;

    /**
     * @param clientId   the OAuth 2.0 client id (used as the assertion {@code iss} and {@code sub});
     *                   must not be {@code null}
     * @param audience   the assertion {@code aud}: the issuer identifier of the authorization server
     *                   (RFC 10070, section 4), never the URL of an endpoint; must not be {@code null}
     * @param privateKey the client's signing private key; must not be {@code null}
     * @param keyId      the {@code kid} identifying the public key at the AS; must not be {@code null}
     * @param algorithm  the JWT signing algorithm — one of {@code RS256}/{@code RS384}/{@code RS512},
     *                   {@code PS256}/{@code PS384}/{@code PS512}, or {@code ES256}/{@code ES384}/{@code ES512}
     * @throws IllegalArgumentException if the algorithm is not one of these, or {@code privateKey} does not fit it;
     *                                  the message names the algorithm and what it needs, and nothing of the key
     */
    public PrivateKeyJwtAuth(String clientId, String audience, PrivateKey privateKey, String keyId,
            String algorithm) {
        this.clientId = Objects.requireNonNull(clientId, "clientId must not be null");
        this.audience = Objects.requireNonNull(audience, "audience must not be null");
        Objects.requireNonNull(privateKey, "privateKey must not be null");
        this.keyId = Objects.requireNonNull(keyId, "keyId must not be null");
        Objects.requireNonNull(algorithm, "algorithm must not be null");
        this.algorithm = requireSupportedAlgorithm(algorithm);
        requireFittingKey(this.algorithm, privateKey);
        this.privateKey = signingKeyOf(this.algorithm, privateKey);
        this.jcaAlgorithm = jcaSignatureAlgorithmOf(this.algorithm);
    }

    @Override
    public ClientAuthMethod method() {
        return ClientAuthMethod.PRIVATE_KEY_JWT;
    }

    @Override
    public void decorate(Map<String, String> formParameters, Map<String, String> requestHeaders) {
        formParameters.put(PARAM_CLIENT_ASSERTION_TYPE, ASSERTION_TYPE_JWT_BEARER);
        formParameters.put(PARAM_CLIENT_ASSERTION, buildAssertion());
    }

    private String buildAssertion() {
        long now = Instant.now().getEpochSecond();
        String header = "{\"alg\":\"" + algorithm.getJwaName() + "\",\"typ\":\"JWT\",\"kid\":\""
                + JsonStringEscaper.escape(keyId) + "\"}";
        // audience is the issuer identifier the caller configured (RFC 10070, section 4); escape
        // every JSON control character per RFC 8259, not only quote/backslash.
        String payload = "{\"iss\":\"" + JsonStringEscaper.escape(clientId) + "\",\"sub\":\""
                + JsonStringEscaper.escape(clientId) + "\",\"aud\":\"" + JsonStringEscaper.escape(audience)
                + "\",\"jti\":\"" + UUID.randomUUID() + "\",\"iat\":" + now
                + ",\"exp\":" + (now + ASSERTION_LIFETIME_SECONDS) + "}";

        String signingInput = encode(header) + "." + encode(payload);
        return signingInput + "." + sign(signingInput);
    }

    private String sign(String signingInput) {
        try {
            Signature signature = Signature.getInstance(jcaAlgorithm);
            Optional<PSSParameterSpec> pssParameters = algorithm.getPssParameters();
            if (pssParameters.isPresent()) {
                // RSASSA-PSS requires explicit parameters: MGF1 over the same hash and a salt length
                // equal to the digest length, per RFC 7518 §3.5.
                signature.setParameter(pssParameters.get());
            }
            signature.initSign(privateKey);
            signature.update(signingInput.getBytes(StandardCharsets.UTF_8));
            return BASE64_URL.encodeToString(signature.sign());
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Failed to sign private_key_jwt client assertion", e);
        }
    }

    private static String encode(String json) {
        return BASE64_URL.encodeToString(json.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Resolves a JWA {@code alg} name against the shared catalog and refuses anything outside
     * {@link #SUPPORTED_ALGORITHMS} — the catalog also carries {@code EdDSA}, which this
     * authentication method does not offer.
     *
     * @param algorithm the requested JWT signing algorithm
     * @return the catalog entry for the algorithm
     * @throws IllegalArgumentException if the algorithm is unknown to the catalog or outside the
     *         supported subset
     */
    private static JwsAlgorithm requireSupportedAlgorithm(String algorithm) {
        return JwsAlgorithm.fromJwaName(algorithm)
                .filter(SUPPORTED_ALGORITHMS::contains)
                .orElseThrow(() -> new IllegalArgumentException(
                        "unsupported private_key_jwt signing algorithm: " + algorithm));
    }

    private static void requireFittingKey(JwsAlgorithm algorithm, PrivateKey key) {
        if (KEY_TYPE_EC.equals(algorithm.getKeyType())) {
            requireEcKey(algorithm, key);
        } else {
            requireRsaKey(algorithm, key);
        }
    }

    private static void requireRsaKey(JwsAlgorithm algorithm, PrivateKey key) {
        boolean pssKey = RSASSA_PSS.equals(key.getAlgorithm());
        boolean fits = pssKey ? algorithm.getPssParameters().isPresent() : KEY_TYPE_RSA.equals(key.getAlgorithm());
        if (!fits) {
            throw unfitKey(algorithm, "an RSA key");
        }
        if (key instanceof RSAKey rsaKey
                && rsaKey.getModulus().bitLength() < KeyPairPolicy.MINIMUM_RSA_MODULUS_BITS) {
            throw unfitKey(algorithm, "an RSA key of at least " + KeyPairPolicy.MINIMUM_RSA_MODULUS_BITS + " bits");
        }
        if (pssKey && key instanceof RSAKey rsaKey && !admitsParametersOf(algorithm, rsaKey)) {
            throw unfitKey(algorithm, "an RSA key that admits the PSS parameters of " + algorithm.getJwaName());
        }
    }

    /**
     * Whether the restriction an {@code RSASSA-PSS} key may carry (RFC 4055 §3.1) lets the algorithm sign with it:
     * the same digest, mask generation and trailer, and a salt that is not shorter than the key asks for. A key that
     * names no restriction admits every algorithm.
     */
    private static boolean admitsParametersOf(JwsAlgorithm algorithm, RSAKey key) {
        if (!(key.getParams() instanceof PSSParameterSpec admitted)) {
            return true;
        }
        PSSParameterSpec needed = algorithm.getPssParameters().orElseThrow();
        PSSParameterSpec withNeededSalt = new PSSParameterSpec(admitted.getDigestAlgorithm(),
                admitted.getMGFAlgorithm(), admitted.getMGFParameters(), needed.getSaltLength(),
                admitted.getTrailerField());
        return admitted.getSaltLength() <= needed.getSaltLength() && isSameEncoding(withNeededSalt, needed);
    }

    /** Compares the encoded parameters, because a digest has several names: {@code SHA256} is {@code SHA-256}. */
    private static boolean isSameEncoding(PSSParameterSpec one, PSSParameterSpec other) {
        try {
            return Arrays.equals(encoded(one), encoded(other));
        } catch (GeneralSecurityException | IOException _) {
            // Parameters without an encoding are none the signature accepts
            return false;
        }
    }

    private static byte[] encoded(PSSParameterSpec parameters) throws GeneralSecurityException, IOException {
        AlgorithmParameters encoder = AlgorithmParameters.getInstance(RSASSA_PSS);
        encoder.init(parameters);
        return encoder.getEncoded();
    }

    /**
     * An EC key names its algorithm {@code EC} or {@code ECDSA}, by its provider; the name says the family and
     * the curve says whether the key fits the algorithm.
     */
    private static void requireEcKey(JwsAlgorithm algorithm, PrivateKey key) {
        String keyAlgorithm = key.getAlgorithm();
        if (!KEY_TYPE_EC.equals(keyAlgorithm) && !KEY_ALGORITHM_ECDSA.equals(keyAlgorithm)) {
            throw unfitKey(algorithm, "an EC key");
        }
        NamedCurve curve = CURVES.get(algorithm);
        // A provider that keeps the curve to itself returns no parameters; the key is then judged by its name
        boolean otherCurve = key instanceof ECKey ecKey
                && Optional.ofNullable(ecKey.getParams()).map(parameters -> !curve.isCurveOf(parameters)).orElse(false);
        if (otherCurve) {
            throw unfitKey(algorithm, "an EC key on curve " + curve.joseName());
        }
    }

    /**
     * The key the assertion is signed with. The JDK signs in the {@code R||S} format JOSE needs and refuses an
     * EC key that is not named {@code EC}; a provider that names its keys {@code ECDSA}, as Bouncy Castle does,
     * need not offer that format. A key named {@code ECDSA} that gives out its value is therefore turned into
     * an EC key of the same value and curve, by the first provider that has an EC key factory, by default the
     * JDK's. The value then lives in a second key object, which destroying the first does not reach. A key that
     * keeps its value to its provider, as a key of a hardware module does, has no encoding
     * ({@link PrivateKey#getFormat()} is {@code null}). It is not asked for its value and stays as it is: its
     * provider has to sign in that format.
     */
    private static PrivateKey signingKeyOf(JwsAlgorithm algorithm, PrivateKey key) {
        if (!KEY_ALGORITHM_ECDSA.equals(key.getAlgorithm()) || !(key instanceof ECPrivateKey ecKey)
                || key.getFormat() == null) {
            return key;
        }
        Optional<ECPrivateKeySpec> value = Optional.ofNullable(ecKey.getParams())
                .flatMap(curve -> Optional.ofNullable(ecKey.getS()).map(s -> new ECPrivateKeySpec(s, curve)));
        if (value.isEmpty()) {
            return key;
        }
        try {
            return KeyFactory.getInstance(KEY_TYPE_EC).generatePrivate(value.get());
        } catch (GeneralSecurityException _) {
            throw unfitKey(algorithm, "an EC key the JDK can sign with");
        }
    }

    private static IllegalArgumentException unfitKey(JwsAlgorithm algorithm, String needed) {
        return new IllegalArgumentException("the algorithm " + algorithm.getJwaName() + " needs " + needed);
    }

    /** The curve an ECDSA algorithm is defined on, by its JOSE and its JCA name. */
    private record NamedCurve(String joseName, String jcaName) {

        boolean isCurveOf(ECParameterSpec parameters) {
            try {
                AlgorithmParameters named = AlgorithmParameters.getInstance(KEY_TYPE_EC);
                named.init(new ECGenParameterSpec(jcaName));
                ECParameterSpec expected = named.getParameterSpec(ECParameterSpec.class);
                return expected.getCurve().equals(parameters.getCurve())
                        && expected.getGenerator().equals(parameters.getGenerator())
                        && expected.getOrder().equals(parameters.getOrder());
            } catch (GeneralSecurityException e) {
                throw new IllegalStateException("curve " + jcaName + " is not available", e);
            }
        }
    }

    /**
     * Resolves the JCA signature-algorithm name to instantiate for a catalog entry. The catalog
     * leaves the EC family's name open because JCA spells the same algorithm two ways; JOSE ECDSA
     * signatures are the raw {@code R||S} concatenation (RFC 7518 §3.4), so this call site composes
     * the in-P1363-format spelling.
     *
     * @param algorithm the catalog entry to resolve
     * @return the JCA signature-algorithm name
     */
    private static String jcaSignatureAlgorithmOf(JwsAlgorithm algorithm) {
        return algorithm.getJcaSignatureAlgorithm().orElseGet(
                () -> algorithm.getDigest().orElseThrow().replace("-", "") + "withECDSAinP1363Format");
    }
}
