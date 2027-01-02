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
package de.cuioss.sheriff.token.validation;

import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import lombok.experimental.UtilityClass;

/**
 * Provides logging messages for the Token-Sheriff library module.
 * All messages follow the format: TokenSheriff-[identifier]: [message]
 * <p>
 * Implements requirements:
 * <ul>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-7">VALIDATION-7: Logging</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-7.1">VALIDATION-7.1: Log Levels</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-7.2">VALIDATION-7.2: Log Content</a></li>
 * </ul>
 * <p>
 * For more detailed information about log messages, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/LogMessages.adoc">Log Messages Documentation</a>
 *
 * @since 1.0
 */
@UtilityClass
public final class JWTValidationLogMessages {

    private static final String PREFIX = "TokenSheriff";

    /**
     * Contains error-level log messages for significant problems that require attention.
     * These messages indicate failures that impact functionality but don't necessarily
     * prevent the application from continuing to run.
     */
    @UtilityClass
    public static final class ERROR {
        public static final LogRecord JWKS_CONTENT_SIZE_EXCEEDED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(201)
                .template("JWKS content size exceeds maximum allowed size (upperLimit=%s, actual=%s)")
                .build();

        public static final LogRecord JWKS_INVALID_JSON = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(202)
                .template("Failed to parse JWKS JSON: %s")
                .build();

        public static final LogRecord JWKS_LOAD_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(203)
                .template("Failed to load JWKS for issuer %s: %s")
                .build();

        public static final LogRecord JWKS_INITIALIZATION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(205)
                .template("JWKS initialization failed: %s for issuer: %s")
                .build();

        public static final LogRecord JWKS_LOAD_EXECUTION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(206)
                .template("JWKS load execution failed: %s for issuer: %s")
                .build();
    }

    /**
     * Contains info-level log messages for general operational information.
     * These messages provide high-level information about the normal operation
     * of the application that is useful for monitoring.
     */
    @UtilityClass
    public static final class INFO {
        public static final LogRecord TOKEN_FACTORY_INITIALIZED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(1)
                .template("TokenValidator initialized with %s")
                .build();

        /**
         * Logged when a JWKS refresh installs a changed key set. Parameters: the issuer the keys
         * belong to, then the key ids of the newly installed key set in sorted order.
         */
        public static final LogRecord JWKS_KEYS_UPDATED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(2)
                .template("JWKS keys updated for issuer %s, key ids: %s")
                .build();

        public static final LogRecord JWKS_BACKGROUND_REFRESH_STARTED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(3)
                .template("Background JWKS refresh started with interval: %s seconds")
                .build();

        public static final LogRecord ISSUER_CONFIG_SKIPPED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(4)
                .template("Skipping disabled issuer configuration %s")
                .build();

        public static final LogRecord JWKS_LOADED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(7)
                .template("JWKS loaded successfully for issuer: %s")
                .build();

        public static final LogRecord ISSUER_CONFIG_LOADED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(8)
                .template("Issuer configuration loaded successfully: %s")
                .build();

        public static final LogRecord JWE_DECRYPTION_ENABLED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(9)
                .template("JWE decryption enabled with %s decryption key(s)")
                .build();

        /**
         * Logged when a key lookup for an unknown key id claims the opt-in unknown-kid refresh window
         * and schedules one background JWKS fetch. Parameters: the sanitised key id, then the issuer.
         * Lookups that find the window or the fetch already claimed log at DEBUG only.
         */
        public static final LogRecord UNKNOWN_KID_REFRESH_SCHEDULED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(10)
                .template("Key id '%s' is unknown for issuer %s, scheduled one background JWKS refresh")
                .build();
    }

    /**
     * Contains warning-level log messages for potential issues that don't prevent
     * normal operation but may indicate problems. These messages highlight situations
     * that should be monitored or addressed to prevent future errors.
     */
    @UtilityClass
    public static final class WARN {
        public static final LogRecord TOKEN_SIZE_EXCEEDED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(100)
                .template("Token exceeds maximum size limit of %s bytes, validation will be rejected")
                .build();

        public static final LogRecord TOKEN_IS_EMPTY = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(101)
                .template("The given validation was empty, request will be rejected")
                .build();

        public static final LogRecord KEY_NOT_FOUND = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(102)
                .template("No key found with ID: %s")
                .build();

        public static final LogRecord FAILED_TO_DECODE_JWT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(103)
                .template("Failed to decode JWT Token")
                .build();

        public static final LogRecord INVALID_JWT_FORMAT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(104)
                .template("Invalid JWT Token format: expected 3 parts (JWS) or 5 parts (JWE) but got %s")
                .build();

        public static final LogRecord DECODED_PART_SIZE_EXCEEDED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(105)
                .template("Decoded part exceeds maximum size limit of %s bytes")
                .build();

        public static final LogRecord JSON_STRUCTURE_BOUNDS_EXCEEDED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(108)
                .template("JSON structure bounds exceeded: %s")
                .build();

        public static final LogRecord UNSUPPORTED_ALGORITHM = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(106)
                .template("Unsupported algorithm: %s")
                .build();

        public static final LogRecord TOKEN_NBF_FUTURE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(107)
                .template("Token has a 'not before' claim that is more than %s seconds in the future")
                .build();

        public static final LogRecord MISSING_CLAIM = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(109)
                .template("Token is missing required claim: %s")
                .build();

        public static final LogRecord TOKEN_EXPIRED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(110)
                .template("Token has expired")
                .build();

        public static final LogRecord AZP_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(111)
                .template("Token authorized party '%s' does not match expected client ID '%s'")
                .build();

        public static final LogRecord AUDIENCE_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(113)
                .template("Token audience %s does not match any of the expected audiences %s")
                .build();

        public static final LogRecord NO_ISSUER_CONFIG = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(114)
                .template("No configuration found for issuer: %s")
                .build();

        public static final LogRecord ALGORITHM_REJECTED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(115)
                .template("Algorithm %s is explicitly rejected for security reasons")
                .build();


        public static final LogRecord JWK_MISSING_KTY = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(117)
                .template("JWK is missing required field 'kty'")
                .build();

        public static final LogRecord JWK_UNSUPPORTED_KEY_TYPE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(118)
                .template("Unsupported key type: %s")
                .build();

        public static final LogRecord JWK_KEY_ID_TOO_LONG = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(119)
                .template("Key ID exceeds maximum length: %s")
                .build();

        public static final LogRecord JWK_INVALID_ALGORITHM = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(120)
                .template("Invalid or unsupported algorithm: %s for a key of type %s with the key ID: %s")
                .build();

        public static final LogRecord BACKGROUND_REFRESH_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(122)
                .template("Background JWKS refresh failed: %s")
                .build();

        public static final LogRecord JWKS_URI_RESOLUTION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(123)
                .template("Failed to resolve JWKS URI from well-known resolver")
                .build();

        public static final LogRecord JWKS_OBJECT_NULL = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(124)
                .template("JWKS object is null")
                .build();

        public static final LogRecord JWKS_KEYS_ARRAY_TOO_LARGE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(125)
                .template("JWKS keys array exceeds maximum size: %s")
                .build();

        public static final LogRecord JWKS_KEYS_ARRAY_EMPTY = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(126)
                .template("JWKS keys array is empty")
                .build();

        public static final LogRecord RSA_KEY_PARSE_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(127)
                .template("Failed to parse RSA key with ID %s: %s")
                .build();

        public static final LogRecord EC_KEY_PARSE_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(128)
                .template("Failed to parse EC key with ID %s: %s")
                .build();

        public static final LogRecord CLAIM_SUB_OPTIONAL_WARNING = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(131)
                .template("IssuerConfig for issuer '%s' has claimSubOptional=true. A token without the 'sub' claim is accepted, although this library requires the claim for ACCESS_TOKEN and ID_TOKEN types by default, following OpenID Connect Core 1.0 section 2 (ID token) and RFC 9068 section 2.2 (JWT access token). Use this setting only when necessary and ensure appropriate alternative validation mechanisms.")
                .build();

        public static final LogRecord BACKGROUND_REFRESH_NO_HANDLER = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(133)
                .template("Background refresh skipped - no HTTP handler available")
                .build();

        public static final LogRecord BACKGROUND_REFRESH_PARSE_ERROR = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(134)
                .template("Background refresh parse error: %s for issuer: %s")
                .build();

        public static final LogRecord ISSUER_CONFIG_LOAD_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(135)
                .template("Failed to load issuer configuration for %s, status: %s")
                .build();

        public static final LogRecord JWKS_LOAD_TIMEOUT = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(136)
                .template("Timeout waiting for JWKS to load for issuer: %s")
                .build();

        public static final LogRecord JWKS_LOAD_INTERRUPTED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(137)
                .template("Interrupted while waiting for JWKS to load for issuer: %s")
                .build();

        public static final LogRecord ISSUER_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(138)
                .template("Configured issuer '%s' does not match discovered issuer '%s' from well-known document")
                .build();

        public static final LogRecord OKP_KEY_PARSE_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(142)
                .template("Failed to parse OKP key with ID %s: %s")
                .build();

        public static final LogRecord TOKEN_TYPE_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(143)
                .template("Token type '%s' does not match expected type '%s'")
                .build();

        // DPoP validation issues (RFC 9449)
        public static final LogRecord DPOP_PROOF_MISSING = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(144)
                .template("DPoP proof is required but the DPoP HTTP header is missing")
                .build();

        public static final LogRecord DPOP_PROOF_INVALID = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(145)
                .template("DPoP proof has invalid format: %s")
                .build();

        public static final LogRecord DPOP_PROOF_EXPIRED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(146)
                .template("DPoP proof iat claim is outside acceptable freshness window")
                .build();

        public static final LogRecord DPOP_THUMBPRINT_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(147)
                .template("DPoP proof JWK thumbprint '%s' does not match token cnf.jkt '%s'")
                .build();

        public static final LogRecord DPOP_REPLAY_DETECTED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(148)
                .template("DPoP proof replay detected for jti: %s")
                .build();

        public static final LogRecord DPOP_PROOF_MISSING_CLAIM = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(149)
                .template("DPoP proof is missing required claim: %s")
                .build();

        public static final LogRecord DPOP_ATH_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(150)
                .template("DPoP proof ath claim does not match access token hash")
                .build();

        public static final LogRecord DPOP_CNF_MISSING = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(151)
                .template("DPoP is required but access token does not contain cnf.jkt claim")
                .build();

        // JWE decryption issues (RFC 7516)
        public static final LogRecord JWE_DECRYPTION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(152)
                .template("Failed to decrypt JWE token: %s")
                .build();

        public static final LogRecord JWE_UNSUPPORTED_ALGORITHM = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(153)
                .template("Unsupported JWE algorithm: alg=%s, enc=%s")
                .build();

        public static final LogRecord JWE_DECRYPTION_NOT_CONFIGURED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(154)
                .template("Received JWE token but no decryption configuration is available")
                .build();

        public static final LogRecord JWE_DECRYPTION_KEY_NOT_FOUND = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(155)
                .template("No decryption key found for key ID: %s")
                .build();

        public static final LogRecord JWE_NESTED_NOT_ALLOWED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(157)
                .template("Nested JWE tokens are not allowed")
                .build();

        public static final LogRecord TOKEN_AGE_EXCEEDED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(158)
                .template("Token age exceeds maximum allowed age")
                .build();

        public static final LogRecord CUSTOM_RULE_REJECTED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(159)
                .template("Custom validation rule rejected token: %s")
                .build();

        public static final LogRecord JWK_MISSING_KID = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(160)
                .template("JWK entry without 'kid' field skipped — kid is required for key identification")
                .build();

        public static final LogRecord JWK_RSA_DEFAULTING_TO_RS256 = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(161)
                .template("RSA JWK without 'alg' field — defaulting to RS256 for key ID: %s")
                .build();

        public static final LogRecord ACCESS_TOKEN_AUDIENCE_MISSING = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(162)
                .template("Access token is missing required audience claim. Expected audience: %s")
                .build();

        public static final LogRecord DPOP_HTU_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(163)
                .template("DPoP proof htu claim '%s' does not match request URI '%s'")
                .build();

        public static final LogRecord DPOP_HTM_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(164)
                .template("DPoP proof htm claim '%s' does not match request method '%s'")
                .build();

        public static final LogRecord AUDIENCE_AZP_FALLBACK = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(165)
                .template("Audience claim missing but azp claim '%s' matches expected audience — using azp as fallback")
                .build();

        public static final LogRecord ACCESS_TOKEN_AUDIENCE_OPTIONAL_SKIPPED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(166)
                .template("Access token audience validation skipped (accessTokenAudienceOptional=true). Expected audience: %s")
                .build();

        public static final LogRecord AZP_CLIENT_ID_FALLBACK = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(167)
                .template("azp claim missing, using client_id claim '%s' for authorized party validation (RFC 9068)")
                .build();

        public static final LogRecord DUPLICATE_JWKS_KID = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(171)
                .template("Duplicate kid '%s' in JWKS: a later key overwrote an earlier one — the JWKS should carry a unique kid per key")
                .build();

        public static final LogRecord JWKS_REFRESH_RETURNED_NO_KEYS = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(169)
                .template("JWKS refresh for issuer '%s' produced no usable keys — retaining the current key set instead of retiring it")
                .build();

        public static final LogRecord JWKS_KEYS_STALE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(170)
                .template("JWKS for issuer '%s' has not been refreshed successfully since %s, exceeding the configured maximum staleness of %s; the loader reports a non-OK status until a refresh succeeds")
                .build();

        /**
         * Logged once when the {@code jwks_uri} advertised by the well-known discovery document cannot
         * be used, for example because it is malformed or uses cleartext HTTP while insecure HTTP is not
         * allowed. The loader ends in a terminal error status and stops retrying. Parameters: the issuer,
         * then a fixed reason text naming both causes. The advertised {@code jwks_uri} and the refusal
         * message of the HTTP handler configuration, which echoes it, are not logged; no document content
         * is logged.
         */
        public static final LogRecord JWKS_URI_UNUSABLE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(172)
                .template("Advertised jwks_uri for issuer %s cannot be used, the loader stops retrying: %s")
                .build();

        /**
         * Logged when the background JWKS fetch triggered by an unknown key id is discarded. Nothing
         * is installed and nothing is counted as a failed refresh cycle: keys, retired key sets,
         * status and endpoint stay unchanged. Parameters: the issuer, then a fixed reason text; no
         * remote content is logged.
         */
        public static final LogRecord UNKNOWN_KID_REFRESH_DISCARDED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(173)
                .template("Unknown-kid JWKS refresh for issuer %s discarded, the installed keys stay in place: %s")
                .build();

        /**
         * An issuer configuration accepts one audience value for access tokens and for ID tokens alike,
         * by its {@code sharedTokenAudienceAllowed} switch. Logged once when the configuration is built,
         * with the values both kinds accept.
         */
        public static final LogRecord SHARED_TOKEN_AUDIENCE_ALLOWED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(174)
                .template("IssuerConfig for issuer '%s' has sharedTokenAudienceAllowed=true: an audience value expected of access tokens and of ID tokens alike is accepted, so the audience does not tell the two kinds apart. Shared values: %s")
                .build();

        /**
         * An access token lacks a claim the issuer's {@code accessTokenRequiredClaims} names. The
         * token is refused.
         */
        public static final LogRecord ACCESS_TOKEN_REQUIRED_CLAIM_MISSING = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(175)
                .template("Access token is missing the claim(s) %s required by accessTokenRequiredClaims")
                .build();

        /**
         * An issuer configuration sets {@code audienceValidationDisabled} and expects an audience of
         * one kind of token only, so the audience of the other kind is not checked. Logged once when
         * the configuration is built.
         */
        public static final LogRecord AUDIENCE_OF_KIND_NOT_CHECKED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(176)
                .template("IssuerConfig for issuer '%s' has audienceValidationDisabled=true and expects no audience of %s: their audience is not checked, although %s is set for the other kind")
                .build();

        /**
         * The authorization scheme of the request does not fit the access token (RFC 9449 §7.1 and §7.2):
         * a DPoP-bound token sent as {@code Bearer}, or the {@code DPoP} scheme with a token that is not
         * bound or for an issuer without DPoP.
         */
        public static final LogRecord DPOP_SCHEME_MISMATCH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(177)
                .template("Authorization scheme does not fit the access token: %s")
                .build();

        /**
         * Logged once by {@code IssuerConfig.IssuerConfigBuilder#build()} for an enabled issuer whose
         * clock skew is above the threshold. The arguments are the issuer identifier, the configured
         * skew and the threshold, in seconds.
         */
        public static final LogRecord CLOCK_SKEW_LARGE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(179)
                .template("IssuerConfig for issuer '%s' has a clock skew of %s seconds, above %s: an expired token stays accepted for that long, and a token is accepted that long before its nbf")
                .build();

        /**
         * Logged by {@code IssuerConfig.IssuerConfigBuilder#build()} once for each setting of an
         * enabled issuer that switches a security check off or narrows it. The arguments are the
         * issuer identifier, the setting with its value and what it leaves unchecked.
         */
        public static final LogRecord SECURITY_CHECK_RELAXED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(180)
                .template("IssuerConfig for issuer '%s' relaxes a security check with %s: %s")
                .build();

        /**
         * A custom claim mapper stands in the place of the standard mapper of a claim. Logged once
         * per build of an enabled issuer and replaced claim; {@code roles} and {@code groups}, the
         * claims an application maps itself, are not announced. The arguments are the issuer
         * identifier and the name of the claim.
         */
        public static final LogRecord STANDARD_CLAIM_MAPPER_REPLACED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(181)
                .template("IssuerConfig for issuer '%s' replaces the standard mapper of the claim '%s' by a custom mapper: what the checks of the library read of this claim is what that mapper returns")
                .build();

        /**
         * The signature of a token was refused: it does not verify, its bytes cannot be decoded, or
         * the verifier failed. The token is refused; the argument is the sanitised reason.
         */
        public static final LogRecord SIGNATURE_VALIDATION_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(182)
                .template("Failed to validate the token signature: %s")
                .build();

        /**
         * The {@code cnf} claim of an access token names a confirmation method this library does not
         * check, as {@code x5t#S256}. The token is not refused for it. The argument is the sanitised list
         * of the methods.
         */
        public static final LogRecord DPOP_CNF_METHOD_NOT_CHECKED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(183)
                .template("Access token is bound by a confirmation method (cnf) that is not checked: %s")
                .build();

        /**
         * The {@code cnf.jkt} claim of an access token is present and no string, so the key the token is
         * bound to is unknown. The token is refused.
         */
        public static final LogRecord DPOP_CNF_JKT_INVALID = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(184)
                .template("Access token names no usable confirmation key: %s")
                .build();

        /**
         * A key of a key set was published with a private member, as {@code d}. The key stays usable, but
         * whoever reads the key set can sign tokens with it. The argument is the sanitised key id, never the
         * value.
         */
        public static final LogRecord JWK_PRIVATE_MEMBER_PUBLISHED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(185)
                .template("The key set publishes private key material with the key ID: %s. Replace this key at the issuer")
                .build();

    }

}
