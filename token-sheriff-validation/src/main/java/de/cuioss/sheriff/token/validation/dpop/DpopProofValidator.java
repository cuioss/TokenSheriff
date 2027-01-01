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
package de.cuioss.sheriff.token.validation.dpop;

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.JwkKey;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.jwks.key.JwkKeyHandler;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.SignatureTemplateManager;
import de.cuioss.sheriff.token.validation.pipeline.SignatureVerificationUtil;
import de.cuioss.sheriff.token.validation.security.SignatureAlgorithmPreferences;
import de.cuioss.sheriff.token.validation.util.JsonStructureBounds;
import de.cuioss.sheriff.token.validation.util.JwkThumbprintUtil;
import de.cuioss.sheriff.token.validation.util.Sha256Util;
import de.cuioss.sheriff.token.validation.util.StrictBase64Url;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.logging.LogRecord;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.PublicKey;
import java.security.SignatureException;
import java.security.interfaces.ECPublicKey;
import java.security.spec.InvalidKeySpecException;
import java.time.Clock;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Validates DPoP (Demonstrating Proof of Possession) proofs per RFC 9449.
 * <p>
 * This validator checks:
 * <ol>
 *   <li>Presence of the DPoP HTTP header</li>
 *   <li>Extraction of {@code cnf.jkt} from the access token</li>
 *   <li>DPoP proof JWT structure: size, nesting depth and array size, typ, alg, and a jwk that holds no
 *       private key member and is a usable key, including that an ECDSA {@code alg} matches the
 *       curve of the embedded JWK ({@code ES256}/{@code P-256}, {@code ES384}/{@code P-384},
 *       {@code ES512}/{@code P-521}, RFC 7518 §3.4)</li>
 *   <li>JWK Thumbprint match against cnf.jkt</li>
 *   <li>jti presence</li>
 *   <li>iat freshness check</li>
 *   <li>ath (access token hash) match</li>
 *   <li>htm/htu match against the HTTP request</li>
 *   <li>DPoP proof signature using embedded JWK</li>
 *   <li>jti uniqueness (replay protection) — last, so that only a proof that passed every
 *       stateless check consumes its {@code jti}</li>
 * </ol>
 * <p>
 * The signature is the one expensive check, and the sender picks the key. It is therefore verified only for
 * a proof whose key is the one the token is bound to and whose claims fit the request. A proof with
 * several faults is reported under the first check it fails.
 * <p>
 * <strong>Certificate binding is not enforced.</strong> Only {@code cnf.jkt} is checked. A token with another
 * confirmation method, as {@code cnf.x5t#S256} of RFC 8705, is accepted without that check, with a WARN record;
 * a {@code cnf.jkt} that is no string is refused. Without a {@link DpopConfig} for the issuer no validator
 * exists, and {@code cnf} is not read at all.
 * <p>
 * DPoP proof JWTs are decoded manually (not via {@code NonValidatingJwtParser})
 * because the DPoP proof header contains {@code jwk} as a nested JSON object,
 * while DSL-JSON's {@code JwtHeader} expects it as a String.
 *
 * @since 1.0
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9449">RFC 9449</a>
 */
public class DpopProofValidator {

    private static final CuiLogger LOGGER = new CuiLogger(DpopProofValidator.class);
    private static final String DPOP_HEADER_NAME = "dpop";
    private static final String DPOP_TYP = "dpop+jwt";
    private static final String CLAIM_CNF = "cnf";
    private static final String MEMBER_JKT = "jkt";
    private static final Set<String> SUPPORTED_KEY_TYPES = Set.of("RSA", "EC", "OKP");

    private final DpopConfig config;
    private final int clockSkewSeconds;
    private final SecurityEventCounter securityEventCounter;
    private final DpopReplayProtection replayProtection;
    private final SignatureAlgorithmPreferences algorithmPreferences;
    private final SignatureTemplateManager signatureTemplateManager;
    private final ParserConfig parserConfig;
    private final DslJson<Object> dslJson;
    private final Clock clock;

    /**
     * Holds the decoded parts of a DPoP proof JWT.
     *
     * @param parts     the three Base64url-encoded JWT parts (header, payload, signature)
     * @param headerMap the decoded JWT header as a map
     * @param bodyMap   the decoded JWT payload as a map
     */
    private record DecodedDpopProof(List<String> parts, MapRepresentation headerMap, MapRepresentation bodyMap) {
    }

    /**
     * Creates a new DpopProofValidator.
     *
     * @param issuerConfig            the issuer configuration (must have non-null dpopConfig)
     * @param securityEventCounter    the security event counter
     * @param replayProtection        shared replay protection instance
     * @param signatureTemplateManager shared signature template manager (reused across validators)
     * @param parserConfig            shared ParserConfig whose token/payload size bounds are applied to the DPoP proof
     * @param dslJson                 shared DslJson instance from ParserConfig
     */
    public DpopProofValidator(IssuerConfig issuerConfig,
            SecurityEventCounter securityEventCounter,
            DpopReplayProtection replayProtection,
            SignatureTemplateManager signatureTemplateManager,
            ParserConfig parserConfig,
            DslJson<Object> dslJson) {
        this(issuerConfig, securityEventCounter, replayProtection, signatureTemplateManager, parserConfig, dslJson,
                Clock.systemUTC());
    }

    /**
     * Creates a validator that reads the current time from the given clock, so that a test can stand at the
     * edges of the time window. The parameters are those of the public constructor and the clock.
     */
    DpopProofValidator(IssuerConfig issuerConfig,
            SecurityEventCounter securityEventCounter,
            DpopReplayProtection replayProtection,
            SignatureTemplateManager signatureTemplateManager,
            ParserConfig parserConfig,
            DslJson<Object> dslJson,
            Clock clock) {
        this.config = issuerConfig.getDpopConfig();
        this.clockSkewSeconds = issuerConfig.getClockSkewSeconds();
        this.securityEventCounter = securityEventCounter;
        this.replayProtection = replayProtection;
        this.algorithmPreferences = issuerConfig.getAlgorithmPreferences();
        this.signatureTemplateManager = signatureTemplateManager;
        this.parserConfig = parserConfig;
        this.dslJson = dslJson;
        this.clock = clock;
    }

    /**
     * Validates the DPoP proof for an access token request.
     *
     * @param request        the access token request containing HTTP headers
     * @param accessTokenJwt the decoded access token JWT
     * @param rawAccessToken the raw access token string (for ath computation)
     * @throws TokenValidationException if DPoP validation fails
     */
    public void validate(AccessTokenRequest request, DecodedJwt accessTokenJwt, String rawAccessToken) {
        Optional<String> cnfJkt = extractCnfJkt(accessTokenJwt);

        // RFC 9449 §7.1 and §7.2: the scheme is judged before the proof header is read, so a request
        // with the wrong scheme is reported as that, whatever its proof, and leaves no jti in the
        // replay cache
        DpopSchemeRule.judge(request, rawAccessToken, cnfJkt.isPresent(), securityEventCounter);
        String dpopProofString = extractDpopHeader(request);

        if (dpopProofString == null) {
            if (config.isRequired()) {
                // DPoP is required: reject regardless of cnf.jkt
                if (cnfJkt.isPresent()) {
                    rejectWith(EventType.DPOP_PROOF_MISSING, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING,
                            "DPoP proof is required but the DPoP HTTP header is missing");
                } else {
                    rejectWith(EventType.DPOP_CNF_MISSING, JWTValidationLogMessages.WARN.DPOP_CNF_MISSING,
                            "DPoP is required but access token does not contain cnf.jkt claim");
                }
            }
            // Not required: check if access token has cnf.jkt binding
            if (cnfJkt.isPresent()) {
                rejectWith(EventType.DPOP_PROOF_MISSING, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING,
                        "DPoP proof is required but the DPoP HTTP header is missing");
            }
            // No cnf.jkt and not required -> bearer mode, no-op
            return;
        }

        // cnf.jkt must be present if DPoP header is provided
        if (cnfJkt.isEmpty()) {
            rejectWith(EventType.DPOP_CNF_MISSING, JWTValidationLogMessages.WARN.DPOP_CNF_MISSING,
                    "DPoP is required but access token does not contain cnf.jkt claim");
        }
        String expectedThumbprint = cnfJkt.get();

        DecodedDpopProof decoded = decodeDpopProofJwt(dpopProofString);
        validateDpopProofHeaderAndSignature(decoded, expectedThumbprint, rawAccessToken, request);
    }

    /**
     * Extracts and validates the DPoP proof string from the HTTP request headers.
     * <p>
     * RFC 9449 Section 7 requires the DPoP header to be single-valued.
     *
     * @param request the access token request containing HTTP headers
     * @return the DPoP proof string, or {@code null} if the header is absent
     * @throws TokenValidationException if multiple DPoP headers are present or the proof exceeds the size limit
     */
    private String extractDpopHeader(AccessTokenRequest request) {
        // HTTP header names are case-insensitive (RFC 9110). Look the DPoP header up case-insensitively
        // so a client that sends "DPoP" (the canonical RFC 9449 casing) is honored and cannot be
        // silently downgraded to bearer mode by a case mismatch (M4). AccessTokenRequest already stores
        // headers in a case-insensitive map; this lookup is defense-in-depth for maps built elsewhere.
        List<String> dpopHeaders = getHeaderIgnoreCase(request.httpHeaders(), DPOP_HEADER_NAME);
        if (dpopHeaders.isEmpty()) {
            return null;
        }
        if (dpopHeaders.size() > 1) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "Multiple DPoP headers found; RFC 9449 requires exactly one");
        }
        String dpopProofString = dpopHeaders.getFirst();
        if (dpopProofString != null && dpopProofString.length() > parserConfig.getMaxTokenSize()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof exceeds maximum size of %s bytes".formatted(parserConfig.getMaxTokenSize()));
        }
        return dpopProofString;
    }

    /**
     * Looks a header up case-insensitively, tolerating any header-name casing (RFC 9110).
     *
     * @param headers the HTTP header map
     * @param name    the canonical header name to resolve
     * @return the header values, or an empty list if no matching header is present
     */
    private static List<String> getHeaderIgnoreCase(Map<String, List<String>> headers, String name) {
        List<String> direct = headers.get(name);
        if (direct != null) {
            return direct;
        }
        for (Map.Entry<String, List<String>> entry : headers.entrySet()) {
            if (name.equalsIgnoreCase(entry.getKey())) {
                return entry.getValue();
            }
        }
        return List.of();
    }

    /**
     * Extracts the {@code cnf.jkt} (confirmation key thumbprint) from the access token payload.
     * <p>
     * A {@code jkt} that is present and no string is refused: the token is bound to a key this validator
     * cannot name, and must not pass as a bearer token. Any other confirmation method is not checked by this
     * library; it is reported, and the token is judged by its {@code jkt} alone.
     *
     * @param accessTokenJwt the decoded access token JWT
     * @return an {@link Optional} containing the JWK thumbprint, or empty if not present
     * @throws TokenValidationException if {@code cnf.jkt} is present and no string
     */
    private Optional<String> extractCnfJkt(DecodedJwt accessTokenJwt) {
        Optional<Object> confirmation = accessTokenJwt.body().getValue(CLAIM_CNF);
        if (confirmation.isEmpty()) {
            return Optional.empty();
        }
        if (!(confirmation.get() instanceof Map<?, ?> methods)) {
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_CNF_METHOD_NOT_CHECKED, "a value that is no object");
            return Optional.empty();
        }
        String unchecked = methods.keySet().stream().map(String::valueOf)
                .filter(method -> !MEMBER_JKT.equals(method)).sorted().collect(Collectors.joining(", "));
        if (!unchecked.isEmpty()) {
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_CNF_METHOD_NOT_CHECKED,
                    ErrorTextSanitizer.sanitize(unchecked));
        }
        if (!methods.containsKey(MEMBER_JKT)) {
            return Optional.empty();
        }
        if (methods.get(MEMBER_JKT) instanceof String thumbprint) {
            return Optional.of(thumbprint);
        }
        rejectWith(EventType.DPOP_CNF_MISSING, JWTValidationLogMessages.WARN.DPOP_CNF_JKT_INVALID,
                "The cnf.jkt claim of the access token is not a string");
        return Optional.empty(); // unreachable
    }

    /**
     * Decodes and structurally validates a DPoP proof JWT string.
     * <p>
     * Validates that the JWT has exactly three parts and that the {@code typ} header is
     * {@code dpop+jwt} (case-insensitive). Does not verify the signature.
     * <p>
     * Note: {@code NonValidatingJwtParser} cannot be used here because the DPoP proof
     * header contains {@code jwk} as a nested JSON object, while DSL-JSON's
     * {@code JwtHeader} expects it as a String.
     *
     * @param dpopProofString the raw DPoP proof JWT string
     * @return the decoded header map, payload map, and raw parts
     * @throws TokenValidationException if the JWT structure is invalid or cannot be decoded
     */
    private DecodedDpopProof decodeDpopProofJwt(String dpopProofString) {
        // Negative limit: keep trailing empty segments so "h.p.s." is rejected as a 4-part proof
        String[] parts = dpopProofString.split("\\.", -1);
        if (parts.length != 3) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof must have 3 parts (header.payload.signature) but has %s".formatted(parts.length));
        }

        MapRepresentation headerMap;
        MapRepresentation bodyMap;
        try {
            byte[] headerBytes = StrictBase64Url.decode(parts[0]);
            byte[] bodyBytes = StrictBase64Url.decode(parts[1]);
            int maxPayloadSize = parserConfig.getMaxPayloadSize();
            if (headerBytes.length > maxPayloadSize || bodyBytes.length > maxPayloadSize) {
                rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                        "DPoP proof decoded part exceeds the configured maximum payload size of %s bytes"
                                .formatted(maxPayloadSize));
            }
            // The same limits a token is held to, before the recursive parser reads the text
            requireStructuralBounds(headerBytes);
            requireStructuralBounds(bodyBytes);
            headerMap = MapRepresentation.fromJson(dslJson, headerBytes);
            bodyMap = MapRepresentation.fromJson(dslJson, bodyBytes);
        } catch (IllegalArgumentException | IOException | ArrayIndexOutOfBoundsException e) {
            // The catch also covers an ArrayIndexOutOfBoundsException, which is outside the library's
            // declared IOException contract. Both take the same rejection.
            // A DSL-JSON parse error quotes the client-supplied proof bytes around the failure position;
            // rejectWith neutralizes the whole message against log injection (CWE-117) before it is
            // logged or thrown, so it is not sanitised here a second time.
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "Failed to decode DPoP proof JWT: %s".formatted(e.getMessage()));
            return null; // unreachable but needed for compilation
        }

        // Validate typ header: must be dpop+jwt (case-insensitive)
        String typ = headerMap.getString("typ").orElse(null);
        if (typ == null || !DPOP_TYP.equalsIgnoreCase(typ)) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof typ must be '%s' but was '%s'".formatted(DPOP_TYP, typ));
        }

        return new DecodedDpopProof(List.of(parts), headerMap, bodyMap);
    }

    /**
     * Refuses a decoded part of a proof whose JSON exceeds the configured nesting depth or array size, or is
     * malformed in a way that could hide such an excess.
     *
     * @param json the decoded part
     * @throws TokenValidationException if a limit is exceeded or the text is malformed
     */
    private void requireStructuralBounds(byte[] json) {
        Optional<JsonStructureBounds.Violation> violation = JsonStructureBounds.violation(json, parserConfig);
        if (violation.isPresent()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    (violation.get().malformed() ? "DPoP proof is no valid JSON: " : "DPoP proof JSON structure bounds exceeded: ")
                            + violation.get().reason());
        }
    }

    /**
     * Validates the DPoP proof header fields (alg, jwk), checks the JWK thumbprint against the
     * expected value, validates claims, verifies the signature and finally
     * records the proof's {@code jti} for replay protection.
     * <p>
     * Before the signature is verified, an ECDSA {@code alg} must match the curve of the proof JWK
     * ({@code ES256} needs {@code P-256}, {@code ES384} needs {@code P-384}, {@code ES512} needs
     * {@code P-521}); a mismatch is rejected as {@code DPOP_PROOF_INVALID}.
     */
    private void validateDpopProofHeaderAndSignature(DecodedDpopProof decoded, String expectedThumbprint,
            String rawAccessToken, AccessTokenRequest request) {
        MapRepresentation headerMap = decoded.headerMap();

        // Validate alg header: must be asymmetric
        String alg = headerMap.getString("alg").orElse(null);
        if (alg == null || !algorithmPreferences.isSupported(alg)) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof algorithm '%s' is not supported".formatted(alg));
        }

        // Extract embedded jwk from DPoP proof header
        Optional<Map<String, Object>> jwkOpt = headerMap.getMap("jwk");
        if (jwkOpt.isEmpty()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof header is missing required 'jwk' field");
        }
        Map<String, Object> jwkMap = jwkOpt.get();
        PublicKey proofPublicKey = parsePublicKey(jwkMap);

        // Bind an ES* alg to the curve of the proof JWK before the signature is verified
        validateEcdsaAlgorithmMatchesCurve(alg, jwkMap, proofPublicKey);

        // Validate JWK Thumbprint before the signature: the sender picks the key, and a proof for a key the
        // token is not bound to must not cost a signature verification.
        // JwkThumbprintUtil declares IllegalArgumentException for an unsupported 'kty' or a missing
        // required member, and it is deliberately left unchecked there because the class is dual-use:
        // the client's DpopProofGenerator calls it from its constructor, where a malformed local JWK is
        // an embedder contract violation, not a token failure. It cannot raise that exception here,
        // because parsePublicKey above rejects the proof with DPOP_PROOF_INVALID for exactly the same
        // inputs: it requires 'kty' to be one of RSA/EC/OKP, and JwkKeyHandler then requires precisely
        // the members RFC 7638 canonicalization needs for that key type ({e,n} / {crv,x,y} / {crv,x}).
        // Those member sets are identical, so by this line every member the thumbprint needs is
        // present. No translation is added: it would be unreachable code that no test could exercise.
        String computedThumbprint = JwkThumbprintUtil.computeThumbprint(jwkMap);
        if (!computedThumbprint.equals(expectedThumbprint)) {
            // computedThumbprint is a locally computed digest; expectedThumbprint is the token's
            // cnf.jkt, i.e. remote text, and is sanitised before it reaches the log or the thrown
            // message (ADR-0022).
            String sanitizedExpected = ErrorTextSanitizer.sanitize(expectedThumbprint);
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_THUMBPRINT_MISMATCH, computedThumbprint,
                    sanitizedExpected);
            securityEventCounter.increment(EventType.DPOP_THUMBPRINT_MISMATCH);
            throw new TokenValidationException(EventType.DPOP_THUMBPRINT_MISMATCH,
                    "DPoP proof JWK thumbprint '%s' does not match token cnf.jkt '%s'"
                            .formatted(computedThumbprint, sanitizedExpected));
        }

        String jti = validateDpopClaims(decoded.bodyMap(), rawAccessToken, request);

        // Validate DPoP proof signature
        verifyDpopSignature(decoded.parts().toArray(String[]::new), proofPublicKey, alg);

        // Replay protection runs last: a proof rejected by any stateless check above must not
        // consume its jti, otherwise it would burn the replay slot of the legitimate proof.
        if (!replayProtection.checkAndStore(jti)) {
            String sanitizedJti = ErrorTextSanitizer.sanitize(jti);
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_REPLAY_DETECTED, sanitizedJti);
            securityEventCounter.increment(EventType.DPOP_REPLAY_DETECTED);
            throw new TokenValidationException(EventType.DPOP_REPLAY_DETECTED,
                    "DPoP proof replay detected for jti: %s".formatted(sanitizedJti));
        }

        LOGGER.debug("DPoP proof validation successful");
    }

    /**
     * Validates the {@code jti} presence and the {@code iat}, {@code ath}, {@code htu}, and
     * {@code htm} claims of a DPoP proof JWT payload per RFC 9449.
     * <p>
     * The {@code jti} is only checked for presence here, and a blank one counts as missing; its uniqueness (replay protection) is
     * checked by the caller after every stateless check has passed.
     *
     * @param bodyMap        the decoded DPoP proof payload
     * @param rawAccessToken the raw access token string used to verify the {@code ath} claim
     * @param request        the access token request containing HTTP context for htu/htm validation
     * @return the proof's {@code jti} value
     * @throws TokenValidationException if any claim is missing, invalid, or fails validation
     */
    private String validateDpopClaims(MapRepresentation bodyMap, String rawAccessToken, AccessTokenRequest request) {
        // Validate jti presence (uniqueness is checked last by the caller)
        Optional<String> jti = bodyMap.getString("jti").filter(value -> !value.isBlank());
        if (jti.isEmpty()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING_CLAIM,
                    "DPoP proof is missing required claim: jti");
        }

        // Validate iat (freshness)
        Optional<Number> iat = bodyMap.getNumber("iat");
        if (iat.isEmpty()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING_CLAIM,
                    "DPoP proof is missing required claim: iat");
        }
        long iatSeconds = iat.get().longValue();
        long nowSeconds = clock.instant().getEpochSecond();
        long age = nowSeconds - iatSeconds;
        if (age < -clockSkewSeconds || age > config.getProofMaxAgeSeconds()) {
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_PROOF_EXPIRED);
            securityEventCounter.increment(EventType.DPOP_PROOF_EXPIRED);
            throw new TokenValidationException(EventType.DPOP_PROOF_EXPIRED,
                    "DPoP proof iat claim is outside acceptable freshness window");
        }

        // Validate ath (access token hash)
        Optional<String> ath = bodyMap.getString("ath");
        if (ath.isEmpty()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING_CLAIM,
                    "DPoP proof is missing required claim: ath");
        }
        String expectedAth = computeAccessTokenHash(rawAccessToken);
        if (!expectedAth.equals(ath.get())) {
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_ATH_MISMATCH);
            securityEventCounter.increment(EventType.DPOP_ATH_MISMATCH);
            throw new TokenValidationException(EventType.DPOP_ATH_MISMATCH,
                    "DPoP proof ath claim does not match access token hash");
        }

        // Validate htm and htu (RFC 9449 Section 4.3)
        validateHtuHtm(bodyMap, request);

        return jti.get();
    }

    /**
     * Validates the {@code htu} (HTTP URI) and {@code htm} (HTTP method) claims of the DPoP proof
     * against the actual HTTP request per RFC 9449 Section 4.3.
     * <p>
     * If the request does not carry URI/method information, validation is skipped with a WARN log.
     * The {@code htu} comparison strips query string and fragment per RFC 9449, and a mismatch is reported
     * with the values compared: a query string can carry a credential and is not repeated.
     */
    private void validateHtuHtm(MapRepresentation bodyMap, AccessTokenRequest request) {
        if (request.requestUri() == null || request.requestUri().isBlank()
                || request.requestMethod() == null || request.requestMethod().isBlank()) {
            // When a DPoP proof is present, htu/htm validation must not be skipped —
            // a proof valid for a different endpoint would be accepted otherwise.
            securityEventCounter.increment(EventType.DPOP_PROOF_INVALID);
            throw new TokenValidationException(EventType.DPOP_PROOF_INVALID,
                    "DPoP htu/htm validation failed: request URI and method are required when a DPoP proof is present");
        }

        // Validate htm (HTTP method)
        Optional<String> htm = bodyMap.getString("htm");
        if (htm.isEmpty()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING_CLAIM,
                    "DPoP proof is missing required claim: htm");
        }
        if (!request.requestMethod().equalsIgnoreCase(htm.get())) {
            String sanitizedHtm = ErrorTextSanitizer.sanitize(htm.get());
            String sanitizedMethod = ErrorTextSanitizer.sanitize(request.requestMethod());
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_HTM_MISMATCH, sanitizedHtm, sanitizedMethod);
            securityEventCounter.increment(EventType.DPOP_HTM_MISMATCH);
            throw new TokenValidationException(EventType.DPOP_HTM_MISMATCH,
                    "DPoP proof htm claim '%s' does not match request method '%s'"
                            .formatted(sanitizedHtm, sanitizedMethod));
        }

        // Validate htu (HTTP URI) — strip query and fragment per RFC 9449
        Optional<String> htu = bodyMap.getString("htu");
        if (htu.isEmpty()) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_MISSING_CLAIM,
                    "DPoP proof is missing required claim: htu");
        }
        String normalizedHtu = stripQueryAndFragment(htu.get());
        String normalizedRequestUri = stripQueryAndFragment(request.requestUri());
        if (!normalizedHtu.equals(normalizedRequestUri)) {
            String sanitizedHtu = ErrorTextSanitizer.sanitize(withoutUserInfo(normalizedHtu));
            String sanitizedUri = ErrorTextSanitizer.sanitize(withoutUserInfo(normalizedRequestUri));
            LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_HTU_MISMATCH, sanitizedHtu, sanitizedUri);
            securityEventCounter.increment(EventType.DPOP_HTU_MISMATCH);
            throw new TokenValidationException(EventType.DPOP_HTU_MISMATCH,
                    "DPoP proof htu claim '%s' does not match request URI '%s'"
                            .formatted(sanitizedHtu, sanitizedUri));
        }
    }

    /**
     * Normalizes a URI for {@code htu} comparison per RFC 9449 §4.3 and RFC 3986 §6.
     * <p>
     * Beyond stripping the query string and fragment, this lower-cases the scheme and host
     * (case-insensitive per RFC 3986 §6.2.2.1), strips the default port for {@code http} (80)
     * and {@code https} (443) (§6.2.3), and resolves dot-segments in the path via
     * {@link URI#normalize()} (§6.2.2.3), which also drops empty path segments, so that syntactically different but semantically
     * equivalent URIs compare equal and cannot be used to bypass the {@code htu} check. An empty path
     * counts as {@code /} (§6.2.3). The result never holds a query string or fragment, also when the text
     * is no URI that can be normalised.
     */
    private static String stripQueryAndFragment(String text) {
        String uri = text.substring(0, endOfPath(text));
        try {
            var parsed = new URI(uri).normalize();
            String host = parsed.getHost();
            if (host == null && parsed.getRawAuthority() == null) {
                // No authority at all: nothing to normalise, the comparison is on the text as given
                return uri;
            }
            if (host == null) {
                // Opaque or registry-based authority — cannot safely decompose host/port;
                // fall back to scheme/authority/path with query and fragment stripped.
                return lowerCaseOrNull(parsed.getScheme()) + "://" + parsed.getRawAuthority()
                        + rawPathOf(parsed);
            }
            String scheme = lowerCaseOrNull(parsed.getScheme());
            int port = parsed.getPort();
            if (("http".equals(scheme) && port == 80) || ("https".equals(scheme) && port == 443)) {
                port = -1;
            }
            // The path is compared without decoding it: "/a%2Fb" and "/a/b" name two
            // resources, and a proof for one must not pass for the other
            String userInfo = parsed.getRawUserInfo();
            return scheme + "://" + (userInfo == null ? "" : userInfo + "@") + host.toLowerCase(Locale.ROOT)
                    + (port == -1 ? "" : ":" + port) + rawPathOf(parsed);
        } catch (URISyntaxException e) {
            // A malformed URI is compared as it was written
            return uri;
        }
    }

    /** The URI for a message: user information can hold a password. */
    private static String withoutUserInfo(String uri) {
        int slashes = uri.indexOf("//");
        if (slashes < 0) {
            return uri;
        }
        int authority = slashes + 2;
        int path = uri.indexOf('/', authority);
        int at = uri.lastIndexOf('@', path < 0 ? uri.length() : path);
        return at < authority ? uri : uri.substring(0, authority) + uri.substring(at + 1);
    }

    /** The index of the first {@code ?} or {@code #}, or the length of the text. */
    private static int endOfPath(String uri) {
        int index = 0;
        while (index < uri.length() && uri.charAt(index) != '?' && uri.charAt(index) != '#') {
            index++;
        }
        return index;
    }

    /**
     * The path as it was written, in the one spelling RFC 3986 §6.2.2 gives equivalent paths: the hex digits
     * of an escape in upper case, the escape of an unreserved character replaced by that character, and a
     * character outside ASCII escaped. An escaped reserved character, as {@code %2F}, stays escaped: it
     * does not mean the same as the character. An empty path is {@code /}.
     */
    private static String rawPathOf(URI uri) {
        String rawPath = uri.getRawPath();
        if (rawPath == null || rawPath.isEmpty()) {
            return "/";
        }
        StringBuilder normalised = new StringBuilder(rawPath.length());
        int index = 0;
        while (index < rawPath.length()) {
            int codePoint = rawPath.codePointAt(index);
            int escaped = codePoint == '%' ? escapedValue(rawPath, index) : -1;
            if (escaped >= 0) {
                appendEscapedOrUnreserved(normalised, escaped);
                index += 3;
            } else {
                appendCharacter(normalised, codePoint);
                index += Character.charCount(codePoint);
            }
        }
        return normalised.toString();
    }

    /** The value of the escape at the index, or -1 when no two hex digits follow the percent sign. */
    private static int escapedValue(String path, int index) {
        if (index + 2 >= path.length()) {
            return -1;
        }
        int high = Character.digit(path.charAt(index + 1), 16);
        int low = Character.digit(path.charAt(index + 2), 16);
        return high < 0 || low < 0 ? -1 : high * 16 + low;
    }

    private static void appendEscapedOrUnreserved(StringBuilder target, int value) {
        boolean unreserved = value < 0x80 && (Character.isLetterOrDigit(value) || value == '-' || value == '.'
                || value == '_' || value == '~');
        if (unreserved) {
            target.append((char) value);
        } else {
            appendEscape(target, value);
        }
    }

    private static void appendCharacter(StringBuilder target, int codePoint) {
        if (codePoint < 0x80) {
            target.append((char) codePoint);
        } else {
            for (byte octet : Character.toString(codePoint).getBytes(StandardCharsets.UTF_8)) {
                appendEscape(target, octet & 0xFF);
            }
        }
    }

    private static void appendEscape(StringBuilder target, int octet) {
        target.append('%').append(Character.toUpperCase(Character.forDigit(octet >> 4, 16)))
                .append(Character.toUpperCase(Character.forDigit(octet & 0xF, 16)));
    }

    private static String lowerCaseOrNull(String value) {
        return value == null ? null : value.toLowerCase(Locale.ROOT);
    }

    private PublicKey parsePublicKey(Map<String, Object> jwkMap) {
        MapRepresentation jwkRep = new MapRepresentation(jwkMap);
        String kty = jwkRep.getString("kty").orElse(null);
        if (kty == null) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof JWK is missing required 'kty' field or it is not a string");
        }

        if (!SUPPORTED_KEY_TYPES.contains(kty)) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "Unsupported DPoP proof key type: %s".formatted(kty));
        }
        // RFC 9449 section 4.3: the jwk must not contain a private key. The member is named, its value is not.
        jwkMap.keySet().stream().filter(JwkKey.PRIVATE_MEMBERS::contains).sorted().findFirst().ifPresent(member ->
                rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                        "DPoP proof JWK must not contain the private key member '%s'".formatted(member)));

        try {
            // Create a JwkKey from the map using type-safe accessors
            JwkKey jwkKey = new JwkKey(
                    kty,
                    jwkRep.getString("kid").orElse(null),
                    jwkRep.getString("alg").orElse(null),
                    jwkRep.getString("n").orElse(null),
                    jwkRep.getString("e").orElse(null),
                    jwkRep.getString("crv").orElse(null),
                    jwkRep.getString("x").orElse(null),
                    jwkRep.getString("y").orElse(null)
            );

            return switch (kty) {
                // Sub-2048-bit RSA keys (M1) are rejected inside JwkKeyHandler.parseRsaKey, which throws
                // InvalidKeySpecException ("RSA key modulus is %d bits; minimum accepted is %d bits"); the
                // catch block below converts that into the same DPOP_PROOF_INVALID rejection, so no
                // duplicate pre-check is needed here.
                case "RSA" -> JwkKeyHandler.parseRsaKey(jwkKey);
                case "EC" -> JwkKeyHandler.parseEcKey(jwkKey);
                default -> JwkKeyHandler.parseOkpKey(jwkKey);
            };
        } catch (InvalidKeySpecException e) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "Failed to parse DPoP proof public key: %s".formatted(e.getMessage()));
            return null; // unreachable
        }
    }

    /**
     * Requires an ECDSA proof algorithm to match the curve of the proof JWK, per RFC 7518 §3.4:
     * {@code ES256} needs {@code P-256}, {@code ES384} needs {@code P-384} and {@code ES512} needs
     * {@code P-521}.
     * <p>
     * Without this binding an {@code ES384} or {@code ES512} proof carrying a smaller-curve key
     * reaches signature verification, the ECDSA component-range check then uses the order
     * {@code n} of the key's curve rather than of the curve the algorithm names, and a genuine
     * signature made with that key under the algorithm's hash verifies. The check only
     * applies when {@code alg} is an ECDSA algorithm and the parsed key is an {@link ECPublicKey}.
     * An EC key with a non-ECDSA algorithm, or a non-EC key with an ECDSA algorithm, is left to
     * the signature verification step, which rejects it as before.
     * <p>
     * The token path is unchanged and needs no counterpart here: {@code KeyProcessor} drops a JWKS
     * key whose {@code alg} disagrees with its curve, and
     * {@code TokenSignatureValidator.isAlgorithmCompatible} requires an exact algorithm match for EC
     * keys. The check therefore lives here rather than in the shared {@link SignatureVerificationUtil}.
     *
     * @param alg            the proof's {@code alg} header, already checked to be supported
     * @param jwkMap         the proof's embedded JWK
     * @param proofPublicKey the key parsed from {@code jwkMap}
     * @throws TokenValidationException if an ECDSA algorithm does not match the JWK curve
     */
    private void validateEcdsaAlgorithmMatchesCurve(String alg, Map<String, Object> jwkMap,
            PublicKey proofPublicKey) {
        if (!SignatureVerificationUtil.isEcdsaAlgorithm(alg) || !(proofPublicKey instanceof ECPublicKey)) {
            return;
        }
        // parseEcKey has already accepted this crv (it rejects every curve but P-256, P-384 and P-521),
        // so determineEcAlgorithm cannot throw for it and no catch is needed.
        String curve = new MapRepresentation(jwkMap).getString("crv").orElseThrow();
        String curveAlgorithm = JwkKeyHandler.determineEcAlgorithm(curve);
        if (!curveAlgorithm.equals(alg)) {
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof algorithm '%s' does not match the proof JWK curve '%s', which requires algorithm '%s'"
                            .formatted(alg, curve, curveAlgorithm));
        }
    }

    private void verifyDpopSignature(String[] parts, PublicKey publicKey, String algorithm) {
        try {
            String dataToVerify = parts[0] + "." + parts[1];
            byte[] dataBytes = dataToVerify.getBytes(StandardCharsets.UTF_8);
            byte[] signatureBytes = StrictBase64Url.decode(parts[2]);

            if (!SignatureVerificationUtil.verifySignature(
                    signatureTemplateManager, publicKey, algorithm, dataBytes, signatureBytes)) {
                rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                        "DPoP proof signature verification failed");
            }
        } catch (InvalidKeyException | SignatureException | IllegalArgumentException e) {
            // IllegalArgumentException: the signature part is not valid Base64url
            rejectWith(EventType.DPOP_PROOF_INVALID, JWTValidationLogMessages.WARN.DPOP_PROOF_INVALID,
                    "DPoP proof signature verification failed: %s".formatted(e.getMessage()));
        }
    }

    private String computeAccessTokenHash(String rawAccessToken) {
        // Delegates to Sha256Util so the broken-JRE case is raised as a TokenValidationException in
        // exactly one place, rather than duplicated here with its own unchecked translation.
        byte[] hash = Sha256Util.digest(rawAccessToken.getBytes(StandardCharsets.US_ASCII));
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
    }

    /**
     * Logs a rejection at WARN, counts it and throws it.
     * <p>
     * Callers quote proof header values ({@code typ}, {@code alg}, the JWK {@code kty} and
     * {@code crv}) and exception messages that echo the proof input, all of which are remote text. The
     * message is therefore sanitised here, once, before it reaches the log line and before it becomes
     * the exception message (ADR-0022, CWE-117), so no caller has to sanitise its own arguments.
     *
     * @param eventType the security event to count and to carry on the exception
     * @param logRecord the WARN record the message is logged under
     * @param message   the rejection message, possibly quoting remote text
     * @throws TokenValidationException always
     */
    private void rejectWith(EventType eventType,
            LogRecord logRecord, String message) {
        String sanitizedMessage = ErrorTextSanitizer.sanitize(message);
        LOGGER.warn(logRecord, sanitizedMessage);
        securityEventCounter.increment(eventType);
        throw new TokenValidationException(eventType, sanitizedMessage);
    }
}
