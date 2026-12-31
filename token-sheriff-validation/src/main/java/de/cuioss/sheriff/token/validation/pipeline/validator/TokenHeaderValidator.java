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
package de.cuioss.sheriff.token.validation.pipeline.validator;

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.IdTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.RefreshTokenRequest;
import de.cuioss.sheriff.token.validation.domain.context.TokenValidationRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Validator for JWT Token headers.
 * <p>
 * This class validates the following header elements:
 * <ul>
 *   <li>Algorithm (alg) - against configured SignatureAlgorithmPreferences</li>
 *   <li>Issuer (iss) - against configured expected issuer</li>
 *   <li>Absence of embedded JWK - to prevent CVE-2018-0114 attacks</li>
 *   <li>Token type (typ) - {@code logout+jwt}, {@code dpop+jwt}, {@code secevent+jwt} and
 *       {@code token-introspection+jwt}, and for a token that is not an access token also {@code at+jwt},
 *       are always refused as the type of another kind of token; an access token is also held to the
 *       issuer's expected token type, when one is configured (RFC 9068)</li>
 * </ul>
 * <p>
 * The validator logs appropriate warning messages for validation failures.
 * <p>
 * For more details on the validation process, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#token-validation-pipeline">Token Validation Pipeline</a>
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @author Oliver Wolff
 */
public class TokenHeaderValidator {

    private static final CuiLogger LOGGER = new CuiLogger(TokenHeaderValidator.class);

    /** Upper bound for the length of a token-header value rendered into a log line. */
    private static final int MAX_LOGGED_VALUE_LENGTH = 64;

    /** The type of a logout token (OpenID Connect Back-Channel Logout 1.0, section 2.4), in its short form. */
    private static final String LOGOUT_TOKEN_TYPE = "logout+jwt";

    /** The type of a DPoP proof (RFC 9449, section 4.2), in its short form. */
    private static final String DPOP_PROOF_TYPE = "dpop+jwt";

    /** The type of a security event token (RFC 8417, section 2.3), in its short form. */
    private static final String SECURITY_EVENT_TOKEN_TYPE = "secevent+jwt";

    /** The type of a token introspection response as a JWT (RFC 9701, section 5), in its short form. */
    private static final String INTROSPECTION_RESPONSE_TYPE = "token-introspection+jwt";

    /** The type of a JWT access token (RFC 9068, section 2.1), in its short form. */
    private static final String ACCESS_TOKEN_TYPE = "at+jwt";

    /** The types of a token of no kind a request asks for: refused whatever kind is asked for. */
    private static final Set<String> TYPES_OF_NO_REQUESTED_KIND = Set.of(LOGOUT_TOKEN_TYPE, DPOP_PROOF_TYPE,
            SECURITY_EVENT_TOKEN_TYPE, INTROSPECTION_RESPONSE_TYPE);

    /** The same types and that of an access token: refused where another kind than an access token is asked for. */
    private static final Set<String> TYPES_OF_NO_REQUESTED_KIND_AND_ACCESS_TOKENS = Stream
            .concat(TYPES_OF_NO_REQUESTED_KIND.stream(), Stream.of(ACCESS_TOKEN_TYPE))
            .collect(Collectors.toUnmodifiableSet());

    /** The prefix a media type may omit in the {@code typ} header (RFC 7515, section 4.1.9). */
    private static final String MEDIA_TYPE_PREFIX = "application/";

    /** What the refusal names as the type of a token that has no {@code typ} header. */
    private static final String MISSING_TYPE = "(missing)";

    private final IssuerConfig issuerConfig;

    /** The issuer's expected token type in its short form, {@code null} when none is configured. */
    private final @Nullable String expectedAccessTokenType;

    /**
     * The counter for security events.
     */
    private final SecurityEventCounter securityEventCounter;

    /**
     * Constructs a TokenHeaderValidator with the specified IssuerConfig.
     *
     * @param issuerConfig         the issuer configuration
     * @param securityEventCounter the counter for security events
     */
    public TokenHeaderValidator(IssuerConfig issuerConfig, SecurityEventCounter securityEventCounter) {
        this.issuerConfig = issuerConfig;
        this.securityEventCounter = securityEventCounter;
        String configuredType = issuerConfig.getExpectedTokenType();
        this.expectedAccessTokenType = configuredType == null || configuredType.isBlank()
                ? null
                : shortForm(configuredType.strip());
    }


    /**
     * Validates a decoded JWT Token's header with access to the full validation request context.
     * <p>
     * This validator checks:
     * <ul>
     *   <li>Algorithm (alg) claim presence and support</li>
     *   <li>Key ID (kid) claim presence for signature validation</li>
     *   <li>Absence of embedded JWK to prevent CVE-2018-0114 attacks</li>
     *   <li>Token type (typ) against the kind of token the request asks for</li>
     * </ul>
     * <p>
     * The kind of the request decides the token type check. A {@code typ} that names another kind of token is
     * refused, whether or not the issuer configures an expected token type: {@code logout+jwt},
     * {@code dpop+jwt}, {@code secevent+jwt} and {@code token-introspection+jwt} for an
     * {@link AccessTokenRequest}, these four and {@code at+jwt} for any other request. The
     * issuer's expected token type applies to an {@link AccessTokenRequest} only. Both comparisons ignore case
     * and the prefix {@code application/}; the refusal of another kind also ignores surrounding blanks and a
     * media type parameter. An absent {@code typ} and any other value pass the first check. Of an encrypted
     * token the parser hands over the header of the signed token inside, so that header is the one judged.
     * <p>
     * Note: Issuer validation is now performed at the TokenValidator level during
     * issuer configuration resolution, not here.
     * </p>
     *
     * @param decodedJwt the decoded JWT Token to validate
     * @param request the token validation request providing HTTP context
     * @throws TokenValidationException if the token header is invalid
     */
    public void validate(DecodedJwt decodedJwt, TokenValidationRequest request) {
        LOGGER.trace("Validating token header");

        validateAlgorithm(decodedJwt);
        validateKeyId(decodedJwt);
        // Issuer validation removed - now handled in TokenValidator.resolveIssuerConfig()
        validateNoEmbeddedJwk(decodedJwt);
        validateTokenType(decodedJwt, request);

        LOGGER.debug("Token header is valid");
    }

    /**
     * Validates a decoded JWT Token's header for signature-only verification.
     * <p>
     * Applies the same algorithm, key ID and embedded-JWK checks as
     * {@link #validate(DecodedJwt, TokenValidationRequest)} but skips the token type check, both the refusal
     * of a type that names another kind and the per-issuer {@code expectedTokenType}: one issuer signs several
     * token types with the same keys, and the signature-only entry returns the {@code typ} header verbatim for
     * the caller to judge.
     *
     * @param decodedJwt the decoded JWT Token to validate
     * @throws TokenValidationException if the algorithm is missing or unsupported, the key ID is
     *                                  missing, or the header embeds a JWK
     */
    public void validateWithoutTokenType(DecodedJwt decodedJwt) {
        LOGGER.trace("Validating token header without token type");

        validateAlgorithm(decodedJwt);
        validateKeyId(decodedJwt);
        validateNoEmbeddedJwk(decodedJwt);

        LOGGER.debug("Token header is valid (token type not checked)");
    }

    /**
     * Validates that the token does not contain an embedded JWK in the header.
     * This is protection against the embedded JWK attack (CVE-2018-0114).
     *
     * @param decodedJwt the decoded JWT Token
     * @throws TokenValidationException if the token contains an embedded JWK
     */
    @SuppressWarnings("java:S3655") // owolff: False Positive: isPresent is checked before calling get()
    private void validateNoEmbeddedJwk(DecodedJwt decodedJwt) {
        JwtHeader header = decodedJwt.header();
        if (header.getJwk().isPresent()) {
            LOGGER.warn(JWTValidationLogMessages.WARN.UNSUPPORTED_ALGORITHM, "Embedded JWK");
            securityEventCounter.increment(SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM,
                    "Embedded JWK in token header is not allowed"
            );
        }
    }

    /**
     * Validates the validation's algorithm against the configured algorithm preferences.
     *
     * @param decodedJwt the decoded JWT Token
     * @throws TokenValidationException if the algorithm is invalid
     */
    private void validateAlgorithm(DecodedJwt decodedJwt) {
        var algorithm = decodedJwt.getAlg();

        if (algorithm.isEmpty()) {
            LOGGER.warn(JWTValidationLogMessages.WARN.MISSING_CLAIM, "alg");
            securityEventCounter.increment(SecurityEventCounter.EventType.MISSING_CLAIM);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.MISSING_CLAIM,
                    "Missing required algorithm (alg) claim in token header"
            );
        }

        if (!issuerConfig.getAlgorithmPreferences().isSupported(algorithm.get())) {
            // The alg comes from the untrusted token header: escaped and bounded before it is logged (CWE-117)
            LOGGER.warn(JWTValidationLogMessages.WARN.UNSUPPORTED_ALGORITHM,
                    ErrorTextSanitizer.sanitize(algorithm.get(), '?', MAX_LOGGED_VALUE_LENGTH, "..."));
            securityEventCounter.increment(SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM);
            throw new TokenValidationException(
                    SecurityEventCounter.EventType.UNSUPPORTED_ALGORITHM,
                    "Unsupported algorithm: %s".formatted(
                            ErrorTextSanitizer.sanitize(algorithm.get(), '?', MAX_LOGGED_VALUE_LENGTH, "..."))
            );
        }

        LOGGER.debug("Algorithm is valid: %s",
                ErrorTextSanitizer.sanitize(algorithm.get(), '?', MAX_LOGGED_VALUE_LENGTH, "..."));
    }

    /**
     * Validates that the token contains a key ID (kid) claim in the header.
     * The kid is required for signature validation to identify the correct key.
     *
     * @param decodedJwt the decoded JWT Token
     * @throws TokenValidationException if the kid claim is missing
     */
    private void validateKeyId(DecodedJwt decodedJwt) {
        var kid = decodedJwt.getKid();
        if (kid.isEmpty()) {
            LOGGER.warn(JWTValidationLogMessages.WARN.MISSING_CLAIM, "kid");
            securityEventCounter.increment(SecurityEventCounter.EventType.MISSING_CLAIM);
            JwtHeader header = decodedJwt.header();
            StringBuilder headerInfo = new StringBuilder("Available header claims:");
            boolean hasAny = false;

            if (header.getAlg().isPresent()) {
                headerInfo.append(" alg=").append(
                        ErrorTextSanitizer.sanitize(header.alg(), '?', MAX_LOGGED_VALUE_LENGTH, "..."));
                hasAny = true;
            }

            var typOpt = header.getTyp();
            if (typOpt.isPresent()) {
                headerInfo.append(hasAny ? "," : "").append(" typ=").append(
                        ErrorTextSanitizer.sanitize(typOpt.orElse(""), '?', MAX_LOGGED_VALUE_LENGTH, "..."));
                hasAny = true;
            }

            if (!hasAny) {
                headerInfo.append(" none");
            }

            throw new TokenValidationException(
                    SecurityEventCounter.EventType.MISSING_CLAIM,
                    "Missing required key ID (kid) claim in token header. " + headerInfo
            );
        }
        LOGGER.debug("Key ID is valid: %s", ErrorTextSanitizer.sanitize(kid.get(), '?', MAX_LOGGED_VALUE_LENGTH, "..."));
    }

    /**
     * Validates the token's "typ" header against the kind of token the request asks for.
     * <p>
     * A type that names another kind of token is refused for every request. The expected token type of the
     * issuer is compared for an access token only, so that an issuer that expects {@code at+jwt} still
     * validates its ID tokens.
     * </p>
     *
     * @param decodedJwt the decoded JWT Token
     * @param request    the request, whose type says which kind of token is expected
     * @throws TokenValidationException if the type names another kind of token, or if it is not the type
     *                                  expected of an access token
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-4">RFC 9068, section 4</a>
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.11">RFC 8725, section 3.11</a>
     */
    private void validateTokenType(DecodedJwt decodedJwt, TokenValidationRequest request) {
        ExpectedKind kind = switch (request) {
            case AccessTokenRequest ignored -> ExpectedKind.ACCESS_TOKEN;
            case IdTokenRequest ignored -> ExpectedKind.ID_TOKEN;
            // The refresh-token pipeline does not check headers. A request that reaches this validator all
            // the same is held to the longer list.
            case RefreshTokenRequest ignored -> ExpectedKind.REFRESH_TOKEN;
        };
        Optional<String> typ = decodedJwt.header().getTyp();

        if (typ.map(TokenHeaderValidator::mediaType).filter(kind.foreignTypes::contains).isPresent()) {
            throw tokenTypeMismatch(decodedJwt, kind.label);
        }
        String expectedType = expectedAccessTokenType;
        if (kind == ExpectedKind.ACCESS_TOKEN && expectedType != null
                && typ.map(TokenHeaderValidator::shortForm).filter(expectedType::equals).isEmpty()) {
            throw tokenTypeMismatch(decodedJwt, expectedType);
        }
        LOGGER.debug("Token type is acceptable for: %s", kind.label);
    }

    /**
     * Logs and counts a token type mismatch.
     *
     * @param decodedJwt the decoded JWT Token whose type was refused
     * @param expected   what was expected: the configured token type in its short form, or the kind of
     *                   token
     * @return the exception to throw
     */
    private TokenValidationException tokenTypeMismatch(DecodedJwt decodedJwt, String expected) {
        // The typ comes from the untrusted token header: unsafe characters replaced and the text bounded
        // before it is logged (CWE-117)
        String sanitizedType = ErrorTextSanitizer.sanitize(decodedJwt.header().getTyp().orElse(MISSING_TYPE),
                '?', MAX_LOGGED_VALUE_LENGTH, "...");
        LOGGER.warn(JWTValidationLogMessages.WARN.TOKEN_TYPE_MISMATCH, sanitizedType, expected);
        securityEventCounter.increment(SecurityEventCounter.EventType.TOKEN_TYPE_MISMATCH);
        return new TokenValidationException(
                SecurityEventCounter.EventType.TOKEN_TYPE_MISMATCH,
                "Token type '%s' does not match expected type '%s'".formatted(sanitizedType, expected)
        );
    }

    /**
     * Brings a token type into the form the expected token type is compared in: in lower case and without
     * the prefix {@code application/}, which RFC 7515, section 4.1.9, allows a sender to omit. RFC 9068,
     * section 4, names these two forms of {@code at+jwt} and no other, so nothing else is dropped.
     *
     * @param type the header value or the configured type
     * @return the short form, for example {@code at+jwt} for {@code Application/AT+JWT}
     */
    static String shortForm(String type) {
        String lowerCase = type.toLowerCase(Locale.ROOT);
        return lowerCase.startsWith(MEDIA_TYPE_PREFIX) ? lowerCase.substring(MEDIA_TYPE_PREFIX.length()) : lowerCase;
    }

    /**
     * Brings a {@code typ} header value into the form the types of other kinds of token are looked up in: the
     * {@link #shortForm(String) short form} of the media type, without a parameter and without blanks around
     * it. A value is taken for another kind rather too often than too seldom, because a token that is
     * refused wrongly is noticed and one that is accepted wrongly is not.
     *
     * @param typ the header value
     * @return the media type, for example {@code logout+jwt} for {@code application/logout+jwt; v=1}
     */
    static String mediaType(String typ) {
        int parameterStart = typ.indexOf(';');
        String withoutParameter = parameterStart < 0 ? typ : typ.substring(0, parameterStart);
        return shortForm(withoutParameter.strip()).strip();
    }

    /**
     * Says whether a token type is one this validator refuses for every access token, as the type of another
     * kind of token. An issuer that expected such a type of its access tokens would accept none: the type is
     * refused before it is compared with the expected one.
     *
     * @param type a token type, as a {@code typ} header or the issuer's expected token type names it
     * @return whether an access token of that type is refused, in any spelling {@link #mediaType(String)}
     *         reads as that type
     */
    public static boolean isRefusedOfAccessTokens(String type) {
        return ExpectedKind.ACCESS_TOKEN.foreignTypes.contains(mediaType(type));
    }

    /**
     * The one source of the name a refusal gives a kind of token: the label of the kind with the name of
     * the token type. {@code LogoutEventValidator} names the kind by it too.
     *
     * @param kind the kind of token a caller asked for
     * @return its label, for example {@code access token}
     */
    static String labelOf(TokenType kind) {
        ExpectedKind expected = switch (kind) {
            case ACCESS_TOKEN -> ExpectedKind.ACCESS_TOKEN;
            case ID_TOKEN -> ExpectedKind.ID_TOKEN;
            case REFRESH_TOKEN -> ExpectedKind.REFRESH_TOKEN;
        };
        return expected.label;
    }

    /**
     * The kind of token a request asks for, with the token types that name another kind. {@link #labelOf(TokenType)}
     * names the constant of each {@link TokenType}.
     */
    private enum ExpectedKind {

        ACCESS_TOKEN("access token", TYPES_OF_NO_REQUESTED_KIND),
        ID_TOKEN("ID token", TYPES_OF_NO_REQUESTED_KIND_AND_ACCESS_TOKENS),
        REFRESH_TOKEN("refresh token", TYPES_OF_NO_REQUESTED_KIND_AND_ACCESS_TOKENS);

        private final String label;
        private final Set<String> foreignTypes;

        ExpectedKind(String label, Set<String> foreignTypes) {
            this.label = label;
            this.foreignTypes = foreignTypes;
        }
    }

}