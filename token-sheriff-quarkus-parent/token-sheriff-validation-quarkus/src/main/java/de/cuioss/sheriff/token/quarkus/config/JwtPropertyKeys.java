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
package de.cuioss.sheriff.token.quarkus.config;

import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import io.quarkus.runtime.annotations.RegisterForReflection;
import lombok.experimental.UtilityClass;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.*;

/**
 * Constants for JWT property keys used in the Token-Sheriff Quarkus module.
 * <p>
 * This class follows the DSL-style nested constants pattern to organize
 * property keys in a hierarchical, discoverable manner.
 * </p>
 * <p>
 * All properties are prefixed with "sheriff.token".
 * </p>
 *
 * @since 1.0
 */
@UtilityClass
public final class JwtPropertyKeys {

    /**
     * The common prefix for all JWT properties.
     */
    public static final String PREFIX = "sheriff.token";
    public static final String DOT_JWKS = ".jwks";
    public static final String DOT_ENABLED = ".enabled";

    /**
     * Derives the keys declared under a base, expecting at least one key.
     * <p>
     * Equivalent to {@link #declaredKeysUnder(Class, String, Set, int)} with a minimum of {@code 1}, so an
     * empty derivation is refused.
     * </p>
     *
     * @param declaringClass the class whose key definitions are read
     * @param base           the prefix the derived keys share
     * @param excluded       the keys under {@code base} that are not part of the result
     * @return the derived keys, sorted in natural {@link String} order, as an unmodifiable list
     * @throws IllegalStateException if a field cannot be read, if a field reads {@code null}, or if no key
     *                               is derived
     */
    static List<String> declaredKeysUnder(Class<?> declaringClass, String base, Set<String> excluded) {
        return declaredKeysUnder(declaringClass, base, excluded, 1);
    }

    /**
     * Derives the keys declared under a base: the values of the {@code public static final String}
     * fields of {@code declaringClass} that start with {@code base}, without {@code base} itself and
     * without {@code excluded}, sorted in natural {@link String} order.
     * <p>
     * The order is the natural {@link String} sort, not the source order of the fields:
     * {@link Class#getDeclaredFields()} returns the fields in no particular order, so the result is sorted
     * to stay the same on every JVM and in a native image.
     * </p>
     * <p>
     * The derivation fails closed, it never returns a shorter list than the caller expects:
     * </p>
     * <ul>
     *   <li>A {@code public static final String} field that reads {@code null} is refused with an
     *       {@link IllegalStateException} naming the field: such a field is not a compile-time constant, or it
     *       is declared after the list that is derived from it, so its value is not known yet. The message
     *       carries the field name only, never a value.</li>
     *   <li>A result with fewer than {@code minimumKeys} keys is refused with an {@link IllegalStateException}
     *       whose fixed message names {@code declaringClass} and {@code base}, never a derived value: an empty
     *       or short derivation, for example when the fields are not visible to reflection, is not mistaken
     *       for a class that declares fewer keys.</li>
     * </ul>
     * <p>
     * Called from a static initializer, either refusal fails the initialization of the declaring class, and
     * so the startup, in any image: on the JVM and in a native image alike.
     * </p>
     *
     * @param declaringClass the class whose key definitions are read
     * @param base           the prefix the derived keys share
     * @param excluded       the keys under {@code base} that are not part of the result
     * @param minimumKeys    the minimum number of keys the caller expects the derivation to return
     * @return the derived keys, at least {@code minimumKeys} of them, sorted in natural {@link String} order,
     * as an unmodifiable list
     * @throws IllegalStateException if a field cannot be read, if a field reads {@code null}, or if fewer than
     *                               {@code minimumKeys} keys are derived
     */
    static List<String> declaredKeysUnder(Class<?> declaringClass, String base, Set<String> excluded,
            int minimumKeys) {
        List<String> keys = new ArrayList<>();
        for (Field field : declaringClass.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers)
                    && field.getType() == String.class) {
                String value = constantValue(field);
                if (value.startsWith(base) && !value.equals(base) && !excluded.contains(value)) {
                    keys.add(value);
                }
            }
        }
        if (keys.size() < minimumKeys) {
            throw new IllegalStateException("Key derivation on " + declaringClass.getName() + " under base " + base
                    + " returned " + keys.size() + " keys, expected at least " + minimumKeys);
        }
        keys.sort(Comparator.naturalOrder());
        return List.copyOf(keys);
    }

    private static String constantValue(Field field) {
        Object value;
        try {
            value = field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Key definition " + field.getName() + " is not readable", e);
        }
        if (value == null) {
            throw new IllegalStateException("Key definition " + field.getName()
                    + " reads null: it is not a compile-time constant or is declared after the derived list");
        }
        return (String) value;
    }

    /**
     * Properties related to JWT parser configuration.
     */
    @UtilityClass
    public static final class PARSER {
        /**
         * Base path for parser configurations.
         */
        public static final String BASE = PREFIX + ".parser";

        /**
         * Maximum size of a JWT token in bytes to prevent overflow attacks.
         */
        public static final String MAX_TOKEN_SIZE = BASE + ".max-token-size";

        /**
         * Maximum size of decoded JSON payload in bytes.
         */
        public static final String MAX_PAYLOAD_SIZE = BASE + ".max-payload-size";

        /**
         * Maximum string length for JSON parsing in bytes.
         */
        public static final String MAX_STRING_LENGTH = BASE + ".max-string-length";

    }

    /**
     * Properties related to JWT issuers configuration.
     * <p>
     * These keys use a template system for dynamic issuer configuration.
     * Usage pattern: KEY.formatted("issuerName") where "issuerName" is an arbitrary string.
     * </p>
     * <p>
     * Example: ENABLED.formatted("default") -> "sheriff.token.issuers.default.enabled"
     * </p>
     * <p>
     * <strong>JWKS Source Configuration (Mutually Exclusive):</strong>
     * Only one JWKS source may be configured per issuer:
     * <ul>
     *   <li>{@link #JWKS_URL} - Direct JWKS endpoint (requires {@link #ISSUER_IDENTIFIER})</li>
     *   <li>{@link #WELL_KNOWN_URL} - Well-known discovery (requires {@link #ISSUER_IDENTIFIER}; the discovered issuer is checked against it)</li>
     *   <li>{@link #JWKS_FILE_PATH} - Local file (requires {@link #ISSUER_IDENTIFIER})</li>
     *   <li>{@link #JWKS_CONTENT} - Inline content (requires {@link #ISSUER_IDENTIFIER})</li>
     * </ul>
     */
    @UtilityClass
    @RegisterForReflection(fields = true)
    public static final class ISSUERS {
        /**
         * Base template for issuer configurations.
         */
        public static final String BASE = PREFIX + ".issuers.%s.";

        /**
         * Base template for JWKS configurations.
         */
        public static final String JWKS_BASE = BASE + "jwks.";

        /**
         * Base template for HTTP configurations.
         */
        public static final String HTTP_BASE = JWKS_BASE + "http.";

        // === Core Configuration ===

        /**
         * Whether this issuer configuration is enabled.
         * Template: "sheriff.token.issuers.%s.enabled"
         * <p>
         * When set to {@code false}, this issuer configuration will be ignored during
         * token validation and will not attempt to use the underlying {@link JwksLoader}.
         * This allows for easy enabling/disabling of specific issuers without removing
         * their configuration.
         * Default value is {@code false}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig
         */
        public static final String ENABLED = BASE + "enabled";

        /**
         * The issuer identifier that will be matched against the "iss" claim in JWT tokens.
         * Template: "sheriff.token.issuers.%s.issuer-identifier"
         * <p>
         * This field is required for every enabled issuer. An explicit identifier is the default
         * and recommended form, also together with {@link #WELL_KNOWN_URL}, where the {@code issuer}
         * advertised by the discovery document is checked against it.
         * This identifier must match the "iss" claim in validated tokens.
         * </p>
         * <p>
         * <strong>Required</strong> for {@link #JWKS_URL}, {@link #WELL_KNOWN_URL}, {@link #JWKS_FILE_PATH},
         * and {@link #JWKS_CONTENT}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig
         */
        public static final String ISSUER_IDENTIFIER = BASE + "issuer-identifier";

        /**
         * Set of expected audience values (comma-separated) for every kind of token that has no list of
         * its own.
         * Template: "sheriff.token.issuers.%s.expected-audience"
         * <p>
         * These values are matched against the "aud" claim in the token.
         * If the token's audience claim matches any of these values, it is considered valid. An access
         * token is matched against {@link #EXPECTED_ACCESS_TOKEN_AUDIENCE} and an ID token against
         * {@link #EXPECTED_ID_TOKEN_AUDIENCE} instead when that property is set.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getExpectedAudience()
         */
        public static final String EXPECTED_AUDIENCE = BASE + "expected-audience";

        /**
         * Set of expected audience values of an access token (comma-separated), VALIDATION-8.8.
         * Template: "sheriff.token.issuers.%s.expected-access-token-audience"
         * <p>
         * When set, the "aud" claim of an access token is matched against these values only. Not set
         * (default), access tokens are matched against {@link #EXPECTED_AUDIENCE}. A value that is also
         * expected of an ID token fails at startup unless {@link #SHARED_TOKEN_AUDIENCE_ALLOWED} is set.
         * A value that names no audience, such as {@code ", ,"}, fails at startup as well; an empty
         * value counts as not set.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getExpectedAccessTokenAudience()
         */
        public static final String EXPECTED_ACCESS_TOKEN_AUDIENCE = BASE + "expected-access-token-audience";

        /**
         * Set of expected audience values of an ID token (comma-separated), VALIDATION-8.8.
         * Template: "sheriff.token.issuers.%s.expected-id-token-audience"
         * <p>
         * When set, the "aud" claim of an ID token is matched against these values only. Not set
         * (default), ID tokens are matched against {@link #EXPECTED_AUDIENCE}; the BFF extension sets it to
         * the client id for the issuer of its login. A value that is also expected of an access token fails
         * at startup unless {@link #SHARED_TOKEN_AUDIENCE_ALLOWED} is set. A value that names no
         * audience, such as {@code ", ,"}, fails at startup as well; an empty value counts as not set.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getExpectedIdTokenAudience()
         */
        public static final String EXPECTED_ID_TOKEN_AUDIENCE = BASE + "expected-id-token-audience";

        /**
         * Whether one audience value may be expected of access tokens and of ID tokens alike, VALIDATION-8.8.
         * Template: "sheriff.token.issuers.%s.shared-token-audience-allowed"
         * <p>
         * Default value is {@code false}: once {@link #EXPECTED_ACCESS_TOKEN_AUDIENCE} or
         * {@link #EXPECTED_ID_TOKEN_AUDIENCE} is set, a value both kinds accept fails at startup. Set to
         * {@code true} only when the audience of the API is the client id; the setting is logged at WARN
         * at startup.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#isSharedTokenAudienceAllowed()
         */
        public static final String SHARED_TOKEN_AUDIENCE_ALLOWED = BASE + "shared-token-audience-allowed";

        /**
         * Names of the claims an access token must carry (comma-separated), for example {@code scope},
         * VALIDATION-8.9.
         * Template: "sheriff.token.issuers.%s.access-token-required-claims"
         * <p>
         * An access token that lacks one of them is refused. ID tokens are not checked. Not set
         * (default), no claim is required, because no claim is common to the access tokens of all
         * identity providers.
         * A value that names no claim, such as {@code ", ,"}, fails at startup; an empty value counts
         * as not set.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getAccessTokenRequiredClaims()
         */
        public static final String ACCESS_TOKEN_REQUIRED_CLAIMS = BASE + "access-token-required-claims";

        /**
         * Accept this issuer without an expected audience.
         * Template: "sheriff.token.issuers.%s.audience-validation-disabled"
         * <p>
         * A kind of token for which no audience is configured is then not checked against one. An
         * audience property that is set is applied all the same.
         * </p>
         */
        public static final String AUDIENCE_VALIDATION_DISABLED = BASE + "audience-validation-disabled";

        /**
         * Set of expected client ID values (comma-separated).
         * Template: "sheriff.token.issuers.%s.expected-client-id"
         * <p>
         * These values are matched against the "azp" claim in the token. A token without "azp" is refused, also when
         * its "client_id" claim matches.
         * If the token's client ID claim matches any of these values, it is considered valid.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig
         */
        public static final String EXPECTED_CLIENT_ID = BASE + "expected-client-id";

        /**
         * Signature algorithm preferences (comma-separated).
         * Template: "sheriff.token.issuers.%s.algorithm-preferences"
         * <p>
         * This is one list: the signature algorithms accepted during token validation. Acceptance is by
         * membership only; the order of the list does not influence which algorithm a token may use.
         * Absent, it defaults to every supported JWS algorithm. A token whose algorithm is not in the
         * list is rejected. Independently of the list, the fixed rejected set
         * ({@code HS256}, {@code HS384}, {@code HS512} and {@code none}) is always refused,
         * and naming one of those algorithms here fails at startup.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig
         */
        public static final String ALGORITHM_PREFERENCES = BASE + "algorithm-preferences";

        /**
         * Whether the "sub" (subject) claim is optional for this issuer.
         * Template: "sheriff.token.issuers.%s.claim-sub-optional"
         * <p>
         * When set to {@code true}, the mandatory claims validator will not require the "sub" claim
         * to be present in tokens from this issuer. This provides a workaround for identity providers
         * that don't include the subject claim in access tokens by default.
         * </p>
         * <p>
         * <strong>Warning:</strong> RFC 7519 Section 4.1.2 leaves the "sub" claim optional. RFC 9068 Section 2.2
         * requires it of a JWT access token and OpenID Connect Core Section 2 of an ID token; {@code true}
         * gives up that requirement for this issuer.
         * Use this option only when necessary and ensure appropriate alternative validation mechanisms.
         * </p>
         * <p>
         * Default value is {@code false} (subject claim is mandatory).
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#isClaimSubOptional()
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.2">RFC 7519 - 4.1.2. "sub" (Subject) Claim</a>
         */
        public static final String CLAIM_SUB_OPTIONAL = BASE + "claim-sub-optional";

        /**
         * Whether the audience claim is optional for access tokens from this issuer.
         * Template: "sheriff.token.issuers.%s.access-token-audience-optional"
         * <p>
         * Default value is {@code false} (audience claim is required for access tokens
         * when an audience is expected of them, by expected-access-token-audience or
         * expected-audience).
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#isAccessTokenAudienceOptional()
         */
        public static final String ACCESS_TOKEN_AUDIENCE_OPTIONAL = BASE + "access-token-audience-optional";

        /**
         * Expected JWT "typ" header value of the access tokens of this issuer (e.g., "at+jwt").
         * Template: "sheriff.token.issuers.%s.expected-token-type"
         * <p>
         * When configured, access tokens with a missing or mismatched "typ" header will be rejected;
         * {@code at+jwt} and {@code application/at+jwt} are the same type. The ID tokens of the issuer are
         * not compared with it. When not set (default), no particular type is demanded of an access token.
         * </p>
         * <p>
         * With or without this setting, a "typ" that names another kind of token is rejected:
         * {@code logout+jwt}, {@code dpop+jwt}, {@code secevent+jwt} and {@code token-introspection+jwt}
         * for an access token, these four and {@code at+jwt} for an ID token. A value that names one of
         * these other kinds, or that holds a media type parameter, fails the start of an enabled issuer:
         * no access token would pass it.
         * </p>
         * <p>
         * <strong>Security recommendation:</strong> Set to {@code "at+jwt"} if your IdP issues
         * RFC 9068-compliant tokens to prevent token type confusion attacks on the access-token path.
         * The setting does not constrain what is accepted as an ID token.
         * </p>
         *
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068">RFC 9068</a>
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getExpectedTokenType()
         */
        public static final String EXPECTED_TOKEN_TYPE = BASE + "expected-token-type";

        /**
         * Clock skew tolerance in seconds for time-based claim validation (exp, nbf).
         * Template: "sheriff.token.issuers.%s.clock-skew-seconds"
         * <p>
         * Accommodates clock drift between the token issuer and the validator in distributed systems.
         * A token is considered expired once {@code now >= exp + clockSkewSeconds}.
         * </p>
         * <p>
         * Default value is {@code 60} seconds.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getClockSkewSeconds()
         * @see <a href="https://download.eclipse.org/microprofile/microprofile-jwt-auth-2.1/microprofile-jwt-auth-spec-2.1.html">MP-JWT 2.1 - mp.jwt.verify.clock.skew</a>
         */
        public static final String CLOCK_SKEW_SECONDS = BASE + "clock-skew-seconds";

        /**
         * Maximum token age in seconds based on the {@code iat} claim.
         * Template: "sheriff.token.issuers.%s.max-token-age-seconds"
         * <p>
         * When set, tokens where {@code now - iat > maxTokenAgeSeconds + clockSkewSeconds}
         * are rejected, even if not yet expired.
         * </p>
         * <p>
         * Default value is disabled (no maximum token age enforcement).
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig#getMaxTokenAgeSeconds()
         * @see <a href="https://download.eclipse.org/microprofile/microprofile-jwt-auth-2.1/microprofile-jwt-auth-spec-2.1.html">MP-JWT 2.1 - mp.jwt.verify.token.age</a>
         */
        public static final String MAX_TOKEN_AGE_SECONDS = BASE + "max-token-age-seconds";

        // === DPoP Configuration (RFC 9449) ===

        /**
         * Base template for DPoP configurations.
         */
        public static final String DPOP_BASE = BASE + "dpop.";

        /**
         * Whether DPoP validation is enabled for this issuer.
         * Template: "sheriff.token.issuers.%s.dpop.enabled"
         * <p>
         * When set to {@code true}, DPoP validation per RFC 9449 is activated.
         * Tokens with a {@code cnf.jkt} claim will be validated against a DPoP proof JWT.
         * </p>
         * <p>
         * Default value is {@code false}.
         * </p>
         *
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc9449">RFC 9449</a>
         */
        public static final String DPOP_ENABLED = DPOP_BASE + "enabled";

        /**
         * Whether DPoP is required for all tokens from this issuer.
         * Template: "sheriff.token.issuers.%s.dpop.required"
         * <p>
         * When {@code true}, tokens without a {@code cnf.jkt} claim are rejected.
         * When {@code false} (default), tokens without {@code cnf.jkt} pass normally (bearer mode).
         * </p>
         */
        public static final String DPOP_REQUIRED = DPOP_BASE + "required";

        /**
         * Maximum age in seconds for DPoP proof {@code iat} claims.
         * Template: "sheriff.token.issuers.%s.dpop.proof-max-age-seconds"
         * <p>
         * Default value is {@code 300} (5 minutes).
         * </p>
         */
        public static final String DPOP_PROOF_MAX_AGE_SECONDS = DPOP_BASE + "proof-max-age-seconds";

        /**
         * Soft cap on the number of jti entries in the DPoP replay protection cache.
         * Template: "sheriff.token.issuers.%s.dpop.nonce-cache-size"
         * <p>
         * Default value is {@code 10000}.
         * </p>
         * <p>
         * This is not a hard maximum: a jti still inside its TTL window is never evicted, so the
         * cache can exceed the cap by at most the number of jtis that arrive within one TTL window.
         * </p>
         */
        public static final String DPOP_NONCE_CACHE_SIZE = DPOP_BASE + "nonce-cache-size";

        /**
         * Time-to-live in seconds for jti entries in the DPoP replay cache.
         * Template: "sheriff.token.issuers.%s.dpop.nonce-cache-ttl-seconds"
         * <p>
         * Default value is {@code 360} ({@link #DPOP_PROOF_MAX_AGE_SECONDS} default of 300 plus 60 seconds
         * clock skew).
         * </p>
         * <p>
         * A jti is kept at least for the maximum age of the proof plus the clock skew of the issuer: a
         * smaller value is raised to that time, so a jti cannot expire while its proof is still acceptable.
         * </p>
         * <p>
         * The cache is held in memory by one node. A proof still inside its maximum age can be used a second
         * time at another node, and at this node after a restart.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.dpop.DpopConfig#DEFAULT_NONCE_CACHE_TTL_SECONDS
         */
        public static final String DPOP_NONCE_CACHE_TTL_SECONDS = DPOP_BASE + "nonce-cache-ttl-seconds";

        /**
         * The {@code dpop.*} sub-property templates that only take effect while {@link #DPOP_ENABLED} is
         * {@code true}, sorted in natural {@link String} order, as an unmodifiable list.
         * <p>
         * The list is derived once, when this class is initialized, from the {@code dpop.*} key
         * definitions of this class: every {@code public static final String} whose value starts with
         * {@link #DPOP_BASE}, without {@link #DPOP_BASE} itself and {@link #DPOP_ENABLED}. On an enabled
         * issuer whose DPoP validation is not enabled, the orphaned-DPoP guard rejects a configured value of
         * any of them and fails startup instead of ignoring it, so a new {@code dpop.*} key is covered as soon
         * as it is declared here. A disabled issuer is skipped before that guard runs, so its {@code dpop.*}
         * values are not checked.
         * </p>
         * <p>
         * The derivation fails closed: it expects at least the four sub-properties declared above
         * ({@link #DPOP_NONCE_CACHE_SIZE}, {@link #DPOP_NONCE_CACHE_TTL_SECONDS},
         * {@link #DPOP_PROOF_MAX_AGE_SECONDS} and {@link #DPOP_REQUIRED}), and refuses an empty or shorter
         * result with an {@link IllegalStateException}; a {@code public static final String} field of this
         * class that reads {@code null} (not a compile-time constant, or declared after this list) is refused
         * the same way. Either refusal fails the initialization of this class, and so the startup, in any
         * image: on the JVM and in a native image alike. The guard never lets the orphaned-DPoP check run
         * against a short list.
         * </p>
         * <p>
         * The {@code 4} passed to the derivation is that fail-closed floor, not the exact count: a fifth
         * {@code dpop.*} key declared here passes the floor and joins the list. The exact set is pinned by
         * {@code JwtPropertyKeysDerivationGuardTest}, which asserts the derived list equals the four constants
         * above, so a key added to or missing from the list fails that test until the test is updated with it.
         * </p>
         */
        public static final List<String> DPOP_SUB_PROPERTIES = Collections.unmodifiableList(
                declaredKeysUnder(ISSUERS.class, DPOP_BASE, Set.of(DPOP_ENABLED), 4));

        // === JWKS Source Configuration (Mutually Exclusive) ===

        /**
         * The URL of the JWKS endpoint for direct loading.
         * Template: "sheriff.token.issuers.%s.jwks.http.url"
         * <p>
         * This method configures the issuer to load JWKS (JSON Web Key Set) from a remote HTTP endpoint.
         * This is the most common configuration for production environments where JWKS are served
         * by an identity provider or authorization server.
         * </p>
         * <p>
         * <strong>Mutually exclusive</strong> with {@link #WELL_KNOWN_URL}, {@link #JWKS_FILE_PATH}, and {@link #JWKS_CONTENT}.
         * <strong>Requires</strong> {@link #ISSUER_IDENTIFIER}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig
         */
        public static final String JWKS_URL = HTTP_BASE + "url";

        /**
         * The URL of the OpenID Connect discovery document (well-known endpoint).
         * Template: "sheriff.token.issuers.%s.jwks.http.well-known-url"
         * <p>
         * This method configures the JWKS loading using well-known endpoint discovery from a URL string.
         * This method creates a WellKnownConfig internally for dynamic JWKS URI resolution.
         * The JWKS URI will be extracted at runtime from the well-known discovery document.
         * </p>
         * <p>
         * <strong>Mutually exclusive</strong> with {@link #JWKS_URL}, {@link #JWKS_FILE_PATH}, and {@link #JWKS_CONTENT}.
         * <strong>Requires</strong> {@link #ISSUER_IDENTIFIER}; the discovered issuer is checked against it.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig
         */
        public static final String WELL_KNOWN_URL = HTTP_BASE + "well-known-url";

        /**
         * File path for loading JWKS from a local file.
         * Template: "sheriff.token.issuers.%s.jwks.file-path"
         * <p>
         * This method configures the issuer to load JWKS (JSON Web Key Set) from a local file.
         * This is useful for development environments, testing, or scenarios where JWKS are
         * distributed as part of the application deployment.
         * The file should contain a valid JWKS JSON structure with public keys only.
         * </p>
         * <p>
         * <strong>Mutually exclusive</strong> with {@link #JWKS_URL}, {@link #WELL_KNOWN_URL}, and {@link #JWKS_CONTENT}.
         * <strong>Requires</strong> {@link #ISSUER_IDENTIFIER}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig
         */
        public static final String JWKS_FILE_PATH = JWKS_BASE + "file-path";

        /**
         * JWKS content directly as a JSON string.
         * Template: "sheriff.token.issuers.%s.jwks.content"
         * <p>
         * This method configures the issuer to use JWKS (JSON Web Key Set) provided directly
         * as a JSON string. This is useful for testing, embedded configurations, or scenarios
         * where JWKS are generated or provided programmatically.
         * The content should be a valid JWKS JSON structure containing public keys only.
         * </p>
         * <p>
         * <strong>Mutually exclusive</strong> with {@link #JWKS_URL}, {@link #WELL_KNOWN_URL}, and {@link #JWKS_FILE_PATH}.
         * <strong>Requires</strong> {@link #ISSUER_IDENTIFIER}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.IssuerConfig
         */
        public static final String JWKS_CONTENT = JWKS_BASE + "content";

        /**
         * The templates of the properties that each name a source of the keys of an issuer. An issuer
         * names exactly one of them.
         */
        public static final List<String> KEY_SOURCES = List.of(JWKS_URL, WELL_KNOWN_URL, JWKS_FILE_PATH,
                JWKS_CONTENT);

        // === HTTP Configuration (Only for JWKS_URL and WELL_KNOWN_URL) ===

        /**
         * The refresh interval in seconds for HTTP-based JWKS loading.
         * Template: "sheriff.token.issuers.%s.jwks.http.refresh-interval-seconds"
         * <p>
         * The interval in seconds at which to refresh the keys.
         * If set to 0, no time-based caching will be used.
         * It defaults to 10 minutes (600 seconds).
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig
         */
        public static final String REFRESH_INTERVAL_SECONDS = HTTP_BASE + "refresh-interval-seconds";

        /**
         * The opt-in maximum key staleness in seconds for HTTP-based JWKS loading.
         * Template: "sheriff.token.issuers.%s.jwks.http.max-staleness-seconds"
         * <p>
         * Default: unset, which means off. Installed keys are then served while background refreshes
         * keep failing, and the loader stays {@code OK}, as without this key.
         * </p>
         * <p>
         * A set value is an upper bound on how long installed keys may go without a successful refresh.
         * Once it is exceeded, the loader leaves {@code OK} until a refresh succeeds again, so the issuer
         * stops resolving and its tokens are rejected (ADR-0017). The bound is checked only when a
         * background refresh cycle fails, so it is not an immediate rejection deadline: tokens can still
         * resolve after the configured duration until the next failed cycle (or while a slow refresh is
         * still running). Choose a bound of at least several
         * {@link #REFRESH_INTERVAL_SECONDS refresh intervals}, so a single failed cycle does not degrade
         * the issuer.
         * </p>
         * <p>
         * The value must be a positive whole number of seconds. An unparseable or non-positive value fails
         * startup, and so does a value combined with a refresh interval of {@code 0}.
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}: a value on an
         * issuer without HTTP JWKS loading fails startup instead of being ignored (ADR-0026).
         * </p>
         *
         * @see HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#maxStaleness(java.time.Duration)
         */
        public static final String MAX_STALENESS_SECONDS = HTTP_BASE + "max-staleness-seconds";

        /**
         * The opt-in unknown-{@code kid} refresh window in seconds for HTTP-based JWKS loading.
         * Template: "sheriff.token.issuers.%s.jwks.http.unknown-kid-refresh-window-seconds"
         * <p>
         * Default: unset, which means off. A token whose {@code kid} is not in the installed key set is
         * then rejected without any fetch, and new keys are picked up only by the periodic refresh.
         * </p>
         * <p>
         * A set value lets a key lookup that misses the installed and retired key sets schedule at most one
         * background JWKS fetch per window for this issuer. The lookup itself performs no I/O and does not
         * wait, so the token that triggered the fetch is still rejected. The fetched key set is installed
         * when it adds a key id that the installed and retired-in-grace key sets lack, and a later token
         * with that {@code kid} resolves once an installed key set holds it.
         * </p>
         * <p>
         * The value must be a whole number of seconds from {@code 5} to {@code 3600}. An unparseable,
         * non-positive or out-of-range value fails startup, and so does a value combined with a refresh
         * interval of {@code 0}.
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}: a value on an
         * issuer without HTTP JWKS loading fails startup instead of being ignored (ADR-0026).
         * </p>
         *
         * @see HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#unknownKidRefreshWindow(java.time.Duration)
         */
        public static final String UNKNOWN_KID_REFRESH_WINDOW_SECONDS = HTTP_BASE + "unknown-kid-refresh-window-seconds";

        /**
         * Whether a failed initial JWKS load is retried with backoff for HTTP-based JWKS loading.
         * Template: "sheriff.token.issuers.%s.jwks.http.initial-load-retry"
         * <p>
         * Default: {@code false}. A failed initial load is then retried only by the periodic refresh, at the
         * {@link #REFRESH_INTERVAL_SECONDS refresh interval}.
         * </p>
         * <p>
         * With {@code true}, an initial load that ends without installed keys is retried after 1 second,
         * the delay doubling up to 30 seconds and never above the refresh interval, until keys are
         * installed, the loader reaches a terminal error or it is closed. The periodic refresh keeps its
         * interval.
         * </p>
         * <p>
         * The value is a boolean. {@code true} combined with a refresh interval of {@code 0} fails startup.
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}: a value on an
         * issuer without HTTP JWKS loading fails startup instead of being ignored (ADR-0026).
         * </p>
         *
         * @see HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#initialLoadRetry(boolean)
         */
        public static final String INITIAL_LOAD_RETRY = HTTP_BASE + "initial-load-retry";

        /**
         * The property templates that only an HTTP-based JWKS loader honours and that fail startup when
         * configured on an issuer without HTTP JWKS loading (ADR-0026), in declaration order.
         * <p>
         * This is the single definition of that set: every property that only an HTTP JWKS loader honours
         * and that must not be silently ignored on a non-HTTP issuer must be listed here. The source
         * selectors {@link #JWKS_URL} and {@link #WELL_KNOWN_URL} are not part of it, since they select
         * HTTP JWKS loading.
         * </p>
         */
        public static final List<String> HTTP_ONLY_PROPERTIES = List.of(
                MAX_STALENESS_SECONDS,
                UNKNOWN_KID_REFRESH_WINDOW_SECONDS,
                INITIAL_LOAD_RETRY);

        /**
         * The connection timeout in seconds for HTTP requests.
         * Template: "sheriff.token.issuers.%s.jwks.http.connect-timeout-seconds"
         * <p>
         * Sets the connection timeout in seconds for HTTP requests to JWKS endpoints.
         * This timeout controls how long to wait when establishing a connection to the remote server.
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig
         */
        public static final String CONNECT_TIMEOUT_SECONDS = HTTP_BASE + "connect-timeout-seconds";

        /**
         * The read timeout in seconds for HTTP requests.
         * Template: "sheriff.token.issuers.%s.jwks.http.read-timeout-seconds"
         * <p>
         * Sets the read timeout in seconds for HTTP requests to JWKS endpoints.
         * It is the request timeout and bounds the wait until the response headers arrive. Whether it
         * also bounds the body read that follows depends on the JDK: on the client back-channel path,
         * with a stalled body, it was observed not to on JDK 21 and 25 and to on JDK 27. The JWKS and
         * discovery reads use the same JDK client and the same cui-http request timeout but were not
         * run themselves. On every JDK the body read is bounded in size by the response-size limit.
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig
         */
        public static final String READ_TIMEOUT_SECONDS = HTTP_BASE + "read-timeout-seconds";

        /**
         * The grace period in seconds for retired keys during rotation.
         * Template: "sheriff.token.issuers.%s.jwks.http.key-rotation-grace-period-seconds"
         * <p>
         * Sets the grace period for which retired keys remain valid after key rotation.
         * During this period, tokens signed with recently rotated keys can still be validated,
         * preventing service disruptions for in-flight requests. Set to 0 to immediately
         * invalidate old keys upon rotation.
         * </p>
         * <p>
         * Default value is {@code 300} (5 minutes).
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see HttpJwksLoaderConfig#getKeyRotationGracePeriod()
         * @see <a href="https://github.com/cuioss/TokenSheriff/issues/110">Issue #110: Key rotation grace period</a>
         */
        public static final String KEY_ROTATION_GRACE_PERIOD_SECONDS = HTTP_BASE + "key-rotation-grace-period-seconds";

        /**
         * The maximum number of retired key sets to retain.
         * Template: "sheriff.token.issuers.%s.jwks.http.max-retired-key-sets"
         * <p>
         * Sets the maximum number of retired key sets to keep in memory during the grace period.
         * This prevents unbounded memory growth when keys rotate frequently. Older retired
         * key sets beyond this limit are removed even if still within the grace period.
         * </p>
         * <p>
         * Default value is {@code 3}.
         * </p>
         * <p>
         * <strong>Only applicable</strong> for {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig#getMaxRetiredKeySets()
         * @see <a href="https://github.com/cuioss/TokenSheriff/issues/110">Issue #110: Key rotation grace period</a>
         */
        public static final String MAX_RETIRED_KEY_SETS = HTTP_BASE + "max-retired-key-sets";

        /**
         * Whether cleartext {@code http://} JWKS and well-known discovery URLs are permitted for this issuer.
         * Template: "sheriff.token.issuers.%s.jwks.http.allow-insecure-http"
         * <p>
         * By default, the transport layer requires {@code https://} for JWKS and well-known discovery
         * fetches and rejects cleartext {@code http://} URLs. Setting this to {@code true} opts into
         * cleartext transport, which is only appropriate for local development and integration tests
         * (for example, a Keycloak reached over {@code http://localhost}).
         * </p>
         * <p>
         * <strong>Security warning:</strong> Never enable this in production. Cleartext transport exposes
         * JWKS material and discovery documents to interception and tampering.
         * </p>
         * <p>
         * Default value is {@code false} (HTTPS required). Applies to both {@link #JWKS_URL} and
         * {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#allowInsecureHttp(boolean)
         */
        public static final String ALLOW_INSECURE_HTTP = HTTP_BASE + "allow-insecure-http";

        /**
         * Whether TLS hostname verification is enforced for this issuer's JWKS transport.
         * Template: "sheriff.token.issuers.%s.jwks.http.verify-hostname"
         * <p>
         * By default the transport layer verifies that the certificate presented by the JWKS or
         * well-known discovery endpoint matches the host actually contacted. Setting this to
         * {@code false} relaxes <strong>hostname matching only</strong> — certificate chain trust,
         * expiry, and algorithm constraints all remain fully enforced, so an untrusted or expired
         * certificate is still rejected. It is only appropriate for local development and test
         * topologies serving SAN-mismatched certificates.
         * </p>
         * <p>
         * <strong>Security warning:</strong> Never disable this in production. Without hostname
         * verification there is no guarantee that the certificate presented belongs to the host
         * actually contacted, which re-opens the man-in-the-middle vector that chain validation
         * alone does not close.
         * </p>
         * <p>
         * Default value is {@code true} (hostname verification enforced). Applies to both
         * {@link #JWKS_URL} and {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#verifyHostname(boolean)
         */
        public static final String VERIFY_HOSTNAME = HTTP_BASE + "verify-hostname";

        /**
         * Whether egress to loopback/link-local/site-local/ULA/metadata addresses is permitted for this issuer.
         * Template: "sheriff.token.issuers.%s.jwks.http.allow-loopback-egress"
         * <p>
         * By default, the transport layer's egress guard rejects JWKS and well-known discovery fetches
         * whose host resolves to a loopback, link-local, site-local, unique-local, or cloud-metadata
         * address, mitigating SSRF. Setting this to {@code true} opts into loopback egress, which is
         * only appropriate for local development and integration tests (for example, a Keycloak reached
         * over {@code http://localhost}).
         * </p>
         * <p>
         * <strong>Security warning:</strong> Never enable this in production. It weakens the SSRF egress
         * guard on both the advertised JWKS URI and the well-known discovery fetch.
         * </p>
         * <p>
         * Default value is {@code false} (loopback egress rejected). Applies to both {@link #JWKS_URL} and
         * {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#allowLoopbackEgress(boolean)
         */
        public static final String ALLOW_LOOPBACK_EGRESS = HTTP_BASE + "allow-loopback-egress";

        /**
         * Comma-separated list of hosts to add to the SSRF egress guard's explicit allow-list for this issuer.
         * Template: "sheriff.token.issuers.%s.jwks.http.allowed-egress-hosts"
         * <p>
         * Allow-listed hosts bypass the egress guard's address-range checks entirely, so a JWKS or
         * well-known discovery endpoint whose host resolves to a site-local, link-local, or ULA address
         * (for example a Docker service name such as {@code keycloak} on a container bridge network) can
         * be reached despite the secure-by-default egress policy. Matching is case-insensitive.
         * </p>
         * <p>
         * Each element is a bare host name exactly as the URL host reads — an ASCII host name, a dotted
         * IPv4 literal, or an IPv6 literal, bare ({@code ::1}) or bracketed ({@code [::1]}) — never with a
         * port. Blank elements are dropped. An element carrying a port ({@code keycloak:8080},
         * {@code [::1]:443}) or otherwise not a bare host fails startup with an
         * {@link IllegalStateException} that names this property but not the element.
         * </p>
         * <p>
         * Unlike {@link #ALLOW_LOOPBACK_EGRESS} — which only permits {@code 127.0.0.0/8} / {@code ::1}
         * loopback resolutions — this allow-list is the mechanism for reaching Docker-internal service
         * names whose bridge-network addresses fall in the private (site-local) ranges.
         * </p>
         * <p>
         * <strong>Security warning:</strong> Never allow-list attacker-influenceable hosts in production.
         * Scope this narrowly to trusted local/dev and integration-test topologies.
         * </p>
         * <p>
         * Default value is empty (no host allow-listed). Applies to both {@link #JWKS_URL} and
         * {@link #WELL_KNOWN_URL}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder#allowedEgressHost(String)
         */
        public static final String ALLOWED_EGRESS_HOSTS = HTTP_BASE + "allowed-egress-hosts";

    }

    /**
     * Properties related to token extraction configuration.
     * <p>
     * These properties control how tokens are extracted from HTTP requests.
     * By default, tokens are extracted from the Authorization header.
     * When configured for cookie-based extraction, the Authorization header is
     * still tried first and the token is read from a named HTTP cookie only as a
     * fallback, when the Authorization header carries no {@code Bearer}-prefixed token.
     * </p>
     * <p>
     * All properties are prefixed with "sheriff.token.token".
     * </p>
     *
     * @since 1.0
     */
    @UtilityClass
    public static final class TOKEN {
        private static final String BASE = PREFIX + ".token";

        /**
         * The HTTP header to extract the token from.
         * Property: "sheriff.token.token.header"
         * <p>
         * Supported values:
         * <ul>
         *   <li>{@code Authorization} (default) - standard Bearer token from Authorization header</li>
         *   <li>{@code Cookie} - try the Authorization header first and fall back to the named HTTP
         *       cookie ({@link #COOKIE_NAME}) when the Authorization header carries no Bearer token. A
         *       token from the cookie is accepted for GET, HEAD, OPTIONS and TRACE without an
         *       {@code Upgrade} header; for every other request only when it is shown to come from the
         *       application's own origin: by {@code Sec-Fetch-Site: same-origin}, which needs no
         *       {@code Origin}, or, where the request has no {@code Sec-Fetch-Site} header, by a matching
         *       {@code Origin}. Another {@code Sec-Fetch-Site} value is not overruled by a matching
         *       {@code Origin}. A request that holds the cookie more than once is refused</li>
         * </ul>
         */
        public static final String HEADER = BASE + ".header";

        /**
         * The cookie name to fall back to when header is set to Cookie and the Authorization
         * header carries no Bearer token.
         * Property: "sheriff.token.token.cookie-name"
         * <p>
         * Default value is {@code __Host-Bearer}. A browser accepts a cookie of a name with the
         * {@code __Host-} prefix only with {@code Secure}, with {@code Path=/} and without {@code Domain},
         * so that no other host of the site can set it. A name without the prefix is reported at startup.
         * </p>
         */
        public static final String COOKIE_NAME = BASE + ".cookie-name";
    }

    /**
     * DPoP settings of the application, as opposed to those of an issuer.
     * <p>
     * All properties are prefixed with "sheriff.token.dpop".
     * </p>
     *
     * @since 1.0
     */
    @UtilityClass
    public static final class DPOP {
        private static final String BASE = PREFIX + ".dpop";

        /**
         * The origin under which clients reach the application, as {@code scheme://host[:port]}.
         * Property: "sheriff.token.dpop.public-origin"
         * <p>
         * When set, the {@code htu} claim of a DPoP proof is compared with this origin followed by
         * the path of the request, so the host name a client sends plays no part. Without it, the
         * {@code htu} claim is compared with the address the server derives from the request.
         * </p>
         * <p>
         * In cookie mode ({@link TOKEN#HEADER}) it is also the origin the {@code Origin} header of a
         * request must name, when the token came from the cookie, the request can change state or asks
         * for another protocol ({@code Upgrade}), and it has no {@code Sec-Fetch-Site} header. With that
         * header, its value decides and the {@code Origin} is not compared.
         * </p>
         */
        public static final String PUBLIC_ORIGIN = BASE + ".public-origin";
    }

    /**
     * Global Keycloak mapper configuration properties.
     * <p>
     * These properties control the activation of built-in Keycloak claim mappers
     * globally across all configured issuers. The mappers are registered as CDI beans
     * and discovered by the {@link de.cuioss.sheriff.token.quarkus.mapper.ClaimMapperRegistry}.
     * </p>
     * <p>
     * All properties are prefixed with "sheriff.token.keycloak".
     * </p>
     *
     */
    @UtilityClass
    public static final class KEYCLOAK {
        /**
         * Base path for global Keycloak configurations.
         */
        public static final String BASE = PREFIX + ".keycloak";

        /**
         * Enable the Keycloak default roles mapper globally.
         * Property: "sheriff.token.keycloak.default-roles-mapper.enabled"
         * <p>
         * When enabled, the {@link de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultRolesMapper}
         * is registered as a CDI bean and applied to all configured issuers.
         * It maps Keycloak's {@code realm_access.roles} to the {@code roles} claim.
         * </p>
         * <p>
         * Default value is {@code false}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultRolesMapper
         */
        public static final String DEFAULT_ROLES_MAPPER_ENABLED = BASE + ".default-roles-mapper.enabled";

        /**
         * Enable the Keycloak default groups mapper globally.
         * Property: "sheriff.token.keycloak.default-groups-mapper.enabled"
         * <p>
         * When enabled, the {@link de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultGroupsMapper}
         * is registered as a CDI bean and applied to all configured issuers.
         * It processes Keycloak's standard {@code groups} claim.
         * </p>
         * <p>
         * Default value is {@code false}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultGroupsMapper
         */
        public static final String DEFAULT_GROUPS_MAPPER_ENABLED = BASE + ".default-groups-mapper.enabled";
    }

    /**
     * Properties related to health checks.
     */
    @UtilityClass
    public static final class HEALTH {
        /**
         * Base path for health check configurations.
         */
        public static final String BASE = PREFIX + ".health";

        /**
         * Properties related to JWKS endpoint health checks.
         */
        @UtilityClass
        public static final class JWKS {
            /**
             * Base path for JWKS health check configurations.
             */
            public static final String BASE = HEALTH.BASE + DOT_JWKS;

            /**
             * The cache time-to-live in seconds for health check results.
             */
            public static final String CACHE_SECONDS = BASE + ".cache-seconds";

            /**
             * Whether the JWKS readiness probe reports the issuers of an externally produced
             * {@code TokenValidator}.
             * <p>
             * Default: {@code false}. With the default, an external validator is reported as
             * {@code UP} with {@code checkedEndpoints=0} and {@code readiness=EXTERNAL_VALIDATOR}, as
             * before. When set to {@code true}, the probe reports each enabled issuer of the external
             * validator through its read-only, non-fetching issuer status view and turns {@code DOWN}
             * when any of them is not ready. The key has no effect when the extension's own
             * {@code sheriff.token.issuers.*} namespace is configured.
             * </p>
             */
            public static final String REPORT_EXTERNAL_VALIDATOR = BASE + ".report-external-validator";

            /**
             * Whether the JWKS readiness probe discloses the identifier of each reported issuer as
             * {@code issuer.N.url}.
             * <p>
             * Default: {@code true}. When set to {@code false}, the {@code issuer.N.url} entries are
             * omitted from the probe as a whole: for the issuers of the extension's own
             * {@code sheriff.token.issuers.*} namespace and for the issuers of an external validator
             * reported through {@link #REPORT_EXTERNAL_VALIDATOR} alike. Only the per-issuer
             * {@code jwksType}, {@code status} and {@code loadState}, the counts and the readiness verdict are
             * reported.
             * </p>
             */
            public static final String DISCLOSE_ISSUER = BASE + ".disclose-issuer";

        }
    }

    /**
     * Interval for metrics collection in seconds.
     * Property: "sheriff.token.metrics.collection.interval"
     * <p>
     * Controls how frequently the {@link de.cuioss.sheriff.token.quarkus.metrics.JwtMetricsCollector}
     * updates Micrometer metrics from the internal counters and monitors.
     * </p>
     * <p>
     * Default value is {@code 10s} for production environments.
     * For integration tests, this can be set to {@code 2s} for faster testing.
     * </p>
     */
    public static final String METRICS_COLLECTION_INTERVAL = PREFIX + ".metrics.collection.interval";

    /**
     * Properties related to HTTP access log filtering configuration.
     * <p>
     * These properties control the custom access log filter that provides
     * more granular logging control than Quarkus built-in access logging.
     * The filter is switched on by {@link #ENABLED} and can filter by status codes and paths.
     * </p>
     * <p>
     * All properties are prefixed with "cui.http.access-log.filter". An entry is logged at INFO under the
     * category of the filter class, {@code de.cuioss.sheriff.token.quarkus.logging.CustomAccessLogFilter}.
     * </p>
     */
    @UtilityClass
    public static final class ACCESSLOG {
        /**
         * Base path for access log filter configurations.
         */
        public static final String BASE = "cui.http.access-log.filter";

        /**
         * Minimum HTTP status code to log.
         * Template: "cui.http.access-log.filter.min-status-code"
         * <p>
         * Only responses with status codes >= this value will be logged.
         * Common values:
         * - 200: Log all responses (equivalent to standard access log)
         * - 400: Log only client and server errors (default)
         * - 500: Log only server errors
         * </p>
         * <p>
         * Default value is {@code 400}.
         * </p>
         */
        public static final String MIN_STATUS_CODE = BASE + ".min-status-code";

        /**
         * Maximum HTTP status code to log.
         * Template: "cui.http.access-log.filter.max-status-code"
         * <p>
         * Only responses with status codes {@code <=} this value will be logged.
         * Set to 599 to include all error codes.
         * </p>
         * <p>
         * Default value is {@code 599}.
         * </p>
         */
        public static final String MAX_STATUS_CODE = BASE + ".max-status-code";

        /**
         * Specific HTTP status codes to always log (comma-separated).
         * Template: "cui.http.access-log.filter.include-status-codes"
         * <p>
         * These status codes will be logged regardless of min/max range.
         * Useful for logging specific success codes (like 201, 202) along with errors.
         * </p>
         * <p>
         * Example: "201,202,204" to log created and accepted responses.
         * </p>
         */
        public static final String INCLUDE_STATUS_CODES = BASE + ".include-status-codes";

        /**
         * URL path patterns to include in logging (comma-separated).
         * Template: "cui.http.access-log.filter.include-paths"
         * <p>
         * If specified, only requests matching these patterns will be considered for logging.
         * Uses simple glob patterns (* and **).
         * Empty list means all paths are eligible.
         * </p>
         * <p>
         * Example: "/api/**,/health/**" to log only API and health endpoints.
         * </p>
         */
        public static final String INCLUDE_PATHS = BASE + ".include-paths";

        /**
         * URL path patterns to exclude from logging (comma-separated).
         * Template: "cui.http.access-log.filter.exclude-paths"
         * <p>
         * These patterns override include patterns.
         * Uses simple glob patterns (* and **).
         * Common exclusions: /health/*, /metrics/*, /jwt/validate
         * </p>
         * <p>
         * Example: "/health/**,/metrics/**" to exclude health and metrics endpoints.
         * </p>
         */
        public static final String EXCLUDE_PATHS = BASE + ".exclude-paths";

        /**
         * Log format pattern.
         * Template: "cui.http.access-log.filter.pattern"
         * <p>
         * Supports placeholders:
         * - {method}: HTTP method (GET, POST, etc.)
         * - {path}: Request path
         * - {status}: HTTP status code
         * - {duration}: Request duration in milliseconds
         * - {remoteAddr}: Remote IP address
         * - {userAgent}: User-Agent header
         * </p>
         * <p>
         * Default pattern: "{remoteAddr} {method} {path} -> {status} ({duration}ms)"
         * </p>
         */
        public static final String PATTERN = BASE + ".pattern";

        /**
         * Whether the access log filter is enabled.
         * Template: "cui.http.access-log.filter.enabled"
         * <p>
         * When set to true, the access log filter will process HTTP requests and responses
         * according to the configured filtering rules. When false, the filter is disabled
         * and no access logging will occur.
         * </p>
         * <p>
         * Default value is {@code false}.
         * </p>
         */
        public static final String ENABLED = BASE + DOT_ENABLED;
    }

    /**
     * Properties related to JWE (JSON Web Encryption) decryption configuration.
     * <p>
     * These properties configure JWE token decryption at the TokenValidator level
     * (not per-issuer), because the decryption private key belongs to this Resource Server.
     * </p>
     */
    @UtilityClass
    public static final class JWE {
        /**
         * Base path for JWE configurations.
         */
        public static final String BASE = PREFIX + ".jwe";

        /**
         * Path to a PKCS#8 PEM file containing the decryption private key.
         * Property: "sheriff.token.jwe.decryption-key-path"
         */
        public static final String DECRYPTION_KEY_PATH = BASE + ".decryption-key-path";

        /**
         * Key ID for the single decryption key.
         * Property: "sheriff.token.jwe.decryption-key-id"
         */
        public static final String DECRYPTION_KEY_ID = BASE + ".decryption-key-id";

        /**
         * Path to a keystore (JKS or PKCS#12) containing the decryption key.
         * Property: "sheriff.token.jwe.keystore-path"
         */
        public static final String KEYSTORE_PATH = BASE + ".keystore-path";

        /**
         * Keystore password.
         * Property: "sheriff.token.jwe.keystore-password"
         */
        public static final String KEYSTORE_PASSWORD = BASE + ".keystore-password";

        /**
         * Alias of the key entry in the keystore.
         * Property: "sheriff.token.jwe.key-alias"
         */
        public static final String KEY_ALIAS = BASE + ".key-alias";

        /**
         * Key entry password in the keystore.
         * Property: "sheriff.token.jwe.key-password"
         */
        public static final String KEY_PASSWORD = BASE + ".key-password";

        /**
         * Prefix for multiple decryption keys for rotation support.
         * Pattern: "sheriff.token.jwe.decryption-keys.{kid}.path"
         */
        public static final String MULTI_KEY_PREFIX = BASE + ".decryption-keys.";

        /**
         * Default key ID when multiple keys are configured. Without it the default is the first key the
         * configuration reports, an order that is not guaranteed.
         * Property: "sheriff.token.jwe.default-key-id"
         */
        public static final String DEFAULT_KEY_ID = BASE + ".default-key-id";

        /**
         * Comma-separated list of allowed key management algorithms.
         * Property: "sheriff.token.jwe.key-management-algorithms"
         * <p>
         * Default: RSA-OAEP, RSA-OAEP-256, ECDH-ES
         */
        public static final String KEY_MANAGEMENT_ALGORITHMS = BASE + ".key-management-algorithms";

        /**
         * Comma-separated list of allowed content encryption algorithms.
         * Property: "sheriff.token.jwe.content-encryption-algorithms"
         * <p>
         * Default: A128GCM, A256GCM, A128CBC-HS256, A256CBC-HS512
         */
        public static final String CONTENT_ENCRYPTION_ALGORITHMS = BASE + ".content-encryption-algorithms";

        /**
         * Maximum size in bytes of a 5-part compact JWE.
         * Property: "sheriff.token.jwe.max-encrypted-token-size"
         * <p>
         * Default and upper bound: 32768 (32 KiB); a larger value fails at startup. This is the
         * effective limit for a JWE: both the token string check and the parser apply it, so a JWE
         * up to this size is accepted. A 3-part JWS, and the inner JWS after decryption, stay bound
         * by the parser's {@code maxTokenSize} (8 KiB by default).
         */
        public static final String MAX_ENCRYPTED_TOKEN_SIZE = BASE + ".max-encrypted-token-size";
    }

    /**
     * Properties related to HTTP retry configuration.
     */
    @UtilityClass
    public static final class RETRY {
        private static final String PREFIX_RETRY = PREFIX + ".retry";

        /**
         * Whether retry is enabled globally.
         * Default: true
         */
        public static final String ENABLED = PREFIX_RETRY + DOT_ENABLED;

        /**
         * Maximum number of retry attempts.
         * Default: 5
         */
        public static final String MAX_ATTEMPTS = PREFIX_RETRY + ".max-attempts";

        /**
         * Initial retry delay in milliseconds.
         * Default: 1000
         */
        public static final String INITIAL_DELAY_MS = PREFIX_RETRY + ".initial-delay-ms";

        /**
         * Maximum retry delay in milliseconds.
         * Default: 30000
         */
        public static final String MAX_DELAY_MS = PREFIX_RETRY + ".max-delay-ms";

        /**
         * Exponential backoff multiplier.
         * Default: 2.0
         */
        public static final String BACKOFF_MULTIPLIER = PREFIX_RETRY + ".backoff-multiplier";

        /**
         * Jitter factor for randomization.
         * Default: 0.1
         */
        public static final String JITTER_FACTOR = PREFIX_RETRY + ".jitter-factor";
    }

    /**
     * Properties related to access token caching configuration.
     */
    @UtilityClass
    public static final class CACHE {
        /**
         * Base path for cache configurations.
         */
        public static final String BASE = PREFIX + ".cache.access-token";

        /**
         * Maximum number of access tokens to cache.
         * Template: "sheriff.token.cache.access-token.max-size"
         * <p>
         * Controls the maximum number of validated access tokens that will be cached
         * to improve performance by avoiding redundant validations.
         * Set to 0 to disable caching completely.
         * </p>
         * <p>
         * Default value is {@code 1000}.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.cache.AccessTokenCacheConfig
         */
        public static final String MAX_SIZE = BASE + ".max-size";

        /**
         * Interval in seconds between cache eviction runs.
         * Template: "sheriff.token.cache.access-token.eviction-interval-seconds"
         * <p>
         * Controls how frequently the cache checks for and removes expired tokens.
         * This helps maintain cache size and ensures expired tokens are not served
         * from the cache.
         * </p>
         * <p>
         * Default value is {@code 10} seconds.
         * </p>
         *
         * @see de.cuioss.sheriff.token.validation.cache.AccessTokenCacheConfig
         */
        public static final String EVICTION_INTERVAL_SECONDS = BASE + ".eviction-interval-seconds";
    }

}
