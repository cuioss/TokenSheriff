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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.EgressPolicy;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.commons.transport.LoadingStatusProvider;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.dpop.DpopConfig;
import de.cuioss.sheriff.token.validation.jwks.JwksLoader;
import de.cuioss.sheriff.token.validation.jwks.JwksLoaderFactory;
import de.cuioss.sheriff.token.validation.pipeline.validator.TokenHeaderValidator;
import de.cuioss.sheriff.token.validation.security.SignatureAlgorithmPreferences;
import de.cuioss.tools.base.Preconditions;
import de.cuioss.tools.logging.CuiLogger;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Configuration class for issuer settings.
 * It aggregates all information needed to validate a JWT token.
 * <p>
 * This class contains the issuer URL, expected audience, expected client ID,
 * configuration for JwksLoader and {@link SignatureAlgorithmPreferences}.
 * </p>
 * <p>
 * The JwksLoader is initialized through {@link IssuerConfigCache}, which calls
 * {@link JwksLoader#initJWKSLoader(SecurityEventCounter)} asynchronously.
 * The loaded keys can be accessed through the {@link #jwksLoader} field.
 * </p>
 * <p>
 * This class is immutable after construction and thread-safe once the JwksLoader is initialized.
 * </p>
 * <p>
 * Usage example:
 * {@snippet :
 * // Create an issuer configuration with HTTP-based JWKS loading (well-known discovery)
 * IssuerConfig issuerConfig = IssuerConfig.builder()
 *     .issuerIdentifier("https://example.com")
 *     .expectedAudience("https://api.example.com")
 *     .httpJwksLoaderConfig(HttpJwksLoaderConfig.builder()
 *         .wellKnownUrl("https://example.com/.well-known/openid-configuration")
 *         .refreshIntervalSeconds(60)
 *         .build())
 *     .build(); // Validation happens automatically during build(); the identifier is
 *               // compared with the issuer advertised by the discovery document
 *
 * String issuer = issuerConfig.getIssuerIdentifier();
 * }
 * <p>
 * Implements requirements:
 * <ul>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-3">VALIDATION-3: Multi-Issuer Support</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-4">VALIDATION-4: Key Management</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.4">VALIDATION-8.4: Claims Validation</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.8">VALIDATION-8.8: An Audience per Kind of Token</a></li>
 *   <li><a href="../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-8.9">VALIDATION-8.9: Claims Required of an Access Token</a></li>
 * </ul>
 * <p>
 * For more detailed specifications, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#_issuerconfig_and_multi_issuer_support">Technical Components Specification - IssuerConfig and Multi-Issuer Support</a>
 *
 * @since 1.0
 */
// doNotUseGetters: getIssuerIdentifier() intentionally throws for disabled configs,
// which must remain safe to log/compare (e.g. ISSUER_CONFIG_SKIPPED)
@EqualsAndHashCode(doNotUseGetters = true)
@ToString(doNotUseGetters = true)
public class IssuerConfig implements LoadingStatusProvider {

    private static final CuiLogger LOGGER = new CuiLogger(IssuerConfig.class);

    /**
     * Default clock skew tolerance in seconds.
     *
     * @see #clockSkewSeconds
     */
    public static final int DEFAULT_CLOCK_SKEW_SECONDS = 60;

    /**
     * Whether this issuer configuration is enabled.
     * <p>
     * When set to {@code false}, this issuer configuration will be ignored during
     * token validation and will not attempt to use the underlying {@link JwksLoader}.
     * This allows for easy enabling/disabling of specific issuers without removing
     * their configuration.
     * <p>
     * Default value is {@code true}.
     */
    @Getter
    private final boolean enabled;

    /**
     * The issuer identifier for token validation.
     * <p>
     * This field is required for all enabled issuer configurations, regardless of the
     * JWKS loading variant. For well-known discovery, the issuer advertised by the discovery
     * document is always compared against this value; a mismatch is a hard loader failure:
     * no keys are loaded and an {@code ISSUER_MISMATCH} security event is counted. This
     * configured value is always authoritative.
     * </p>
     * <p>
     * This identifier must match the "iss" claim in validated tokens.
     * </p>
     */
    @Nullable
    private final String issuerIdentifier;

    /**
     * Set of expected audience values for every kind of token that has no list of its own.
     * These values are matched against the "aud" claim in the token.
     * If the token's audience claim matches any of these values, it is considered valid.
     * <p>
     * An access token is checked against {@link #expectedAccessTokenAudience} and an ID token against
     * {@link #expectedIdTokenAudience} when that list is set, and against this set otherwise:
     * {@link #getEffectiveAudience(TokenType)} gives the list that applies. With this set alone, one
     * value is valid for both kinds, so the audience does not tell an ID token from an access token.
     * </p>
     * <p>
     * Every kind needs an expected audience, from its own list or from this set: a kind without one
     * fails at build time. With {@link #audienceValidationDisabled} set to {@code true} the build
     * passes and the audience of that kind is not checked.
     * </p>
     */
    @Getter
    private final Set<String> expectedAudience;

    /**
     * Set of expected audience values of an access token (VALIDATION-8.8).
     * <p>
     * When non-empty, the "aud" claim of an access token is matched against these values only, and
     * {@link #expectedAudience} no longer applies to access tokens. When empty (default), access tokens are
     * matched against {@link #expectedAudience}. The audience of an access token names the resource
     * server it is issued for, which is not the client that requested it.
     * </p>
     * <p>
     * A value that is also expected of an ID token fails at build time unless
     * {@link #sharedTokenAudienceAllowed} is {@code true}.
     * </p>
     *
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-4">RFC 9068 - 4. Validating JWT Access Tokens</a>
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually Exclusive Validation Rules for Different Kinds of JWTs</a>
     */
    @Getter
    private final Set<String> expectedAccessTokenAudience;

    /**
     * Set of expected audience values of an ID token (VALIDATION-8.8).
     * <p>
     * When non-empty, the "aud" claim of an ID token is matched against these values only, and
     * {@link #expectedAudience} no longer applies to ID tokens. When empty (default), ID tokens are
     * matched against {@link #expectedAudience}. The audience of an ID token contains the client id of
     * the relying party.
     * </p>
     * <p>
     * A value that is also expected of an access token fails at build time unless
     * {@link #sharedTokenAudienceAllowed} is {@code true}.
     * </p>
     *
     * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core - 2. ID Token</a>
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually Exclusive Validation Rules for Different Kinds of JWTs</a>
     */
    @Getter
    private final Set<String> expectedIdTokenAudience;

    /**
     * Whether one audience value may be expected of access tokens and of ID tokens alike (VALIDATION-8.8).
     * <p>
     * Default is {@code false}: once {@link #expectedAccessTokenAudience} or
     * {@link #expectedIdTokenAudience} is set, a value that both kinds accept fails at build time,
     * because a token of one kind would pass the audience check of the other. Set to {@code true} only
     * for an application whose API audience is its client id; the setting is logged at WARN when the
     * configuration is built. An issuer that sets {@link #expectedAudience} alone is not refused and
     * needs no switch.
     * </p>
     */
    @Getter
    private final boolean sharedTokenAudienceAllowed;

    /**
     * Names of the claims an access token must carry (VALIDATION-8.9).
     * <p>
     * An access token that lacks one of them is refused as
     * {@link SecurityEventCounter.EventType#ACCESS_TOKEN_REQUIRED_CLAIM_MISSING}. The setting applies to
     * access tokens only, so a claim that the ID tokens of the issuer do not carry, such as
     * {@code scope}, refuses an ID token as an access token; it does not keep an access token from
     * passing as an ID token. Only the presence of the claim is checked, not its value: an empty
     * string or array is present, JSON {@code null} is absent.
     * </p>
     * <p>
     * A claim is present when the validated token carries it, which is the payload member as its claim
     * mapper reads it: a mapper that reads no value from the member, as the Keycloak groups mapper does
     * from a member that is not an array, leaves the claim absent. The check is the first one of the
     * claim validator, before the claims every token must carry, so a missing {@code sub} that the
     * list names is reported as a missing required claim. The presence of {@code iss} and the JSON
     * type of a claim are judged earlier and reported as {@code MISSING_CLAIM}.
     * </p>
     * <p>
     * Default is empty (no claim is required): no claim is common to the access tokens of all identity
     * providers. RFC 9068 requires {@code client_id}; Keycloak 26.8, as the integration tests of this
     * project run it, puts {@code scope} and no {@code client_id} into the access token of a user
     * login, and no {@code scope} into its ID token.
     * </p>
     *
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually Exclusive Validation Rules for Different Kinds of JWTs</a>
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-2.2">RFC 9068 - 2.2. Data Structure</a>
     */
    @Getter
    private final Set<String> accessTokenRequiredClaims;

    /**
     * Whether an issuer without an expected audience is accepted.
     * <p>
     * When {@code false} (default), every kind of token needs an expected audience
     * ({@link #getEffectiveAudience(TokenType)}), and a configuration without one fails at build time.
     * When {@code true}, a kind without an expected audience is not checked against one. A list that
     * is set is applied all the same.
     * <p>
     * Default value is {@code false} (audience validation is required).
     */
    @Getter
    private final boolean audienceValidationDisabled;

    /**
     * Set of expected client ID values.
     * These values are matched against the "azp" claim in the token, and against "client_id" in a token without
     * "azp" only when {@code clientIdFallbackEnabled} is set. A match with any of these values is valid.
     */
    @Getter
    private final Set<String> expectedClientId;

    /**
     * Whether the "sub" (subject) claim is optional for this issuer.
     * <p>
     * Design Decision: pragmatic accommodation for identity providers (e.g., Keycloak) that omit
     * the subject claim in access tokens. Default is secure ({@code false}). This is intentional
     * and not a compatibility workaround.
     * <p>
     * When set to {@code true}, the mandatory claims validator will not require the "sub" claim
     * to be present in tokens from this issuer.
     * </p>
     * <p>
     * <strong>Warning:</strong> Setting this to {@code true} relaxes a requirement of this library.
     * RFC 7519, section 4.1.2, makes the "sub" claim optional. This library requires it for
     * ACCESS_TOKEN and ID_TOKEN types, as OpenID Connect Core 1.0, section 2, does for an ID token
     * and RFC 9068, section 2.2, for a JWT access token.
     * Use this option only when necessary and ensure appropriate alternative validation mechanisms.
     * </p>
     * <p>
     * Default value is {@code false} (subject claim is mandatory).
     * </p>
     *
     * @see de.cuioss.sheriff.token.validation.domain.claim.ClaimName#SUBJECT
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.2">RFC 7519 - 4.1.2. "sub" (Subject) Claim</a>
     */
    @Getter
    private final boolean claimSubOptional;

    /**
     * Whether the audience ("aud") claim is optional for access tokens from this issuer.
     * <p>
     * Design Decision: pragmatic accommodation for identity providers that omit
     * the audience claim in access tokens. Default is secure ({@code false}).
     * </p>
     * <p>
     * When set to {@code true}, access tokens without an "aud" claim will pass audience
     * validation even when an audience is expected of access tokens
     * ({@link #getEffectiveAudience(TokenType)}). ID tokens always
     * require the "aud" claim regardless of this setting.
     * </p>
     * <p>
     * <strong>Warning:</strong> Setting this to {@code true} means that an access token
     * that simply omits the "aud" claim will bypass audience validation entirely — a
     * confused deputy risk. RFC 9068 Section 2.2 requires "aud" for JWT access tokens, and
     * Section 4 requires the resource server to check it. Use this option only
     * when your IdP is known to omit the "aud" claim in access tokens and you cannot
     * configure it to include it.
     * </p>
     * <p>
     * Default value is {@code false} (audience claim is required for access tokens
     * when an audience is expected of them).
     * </p>
     *
     * @see de.cuioss.sheriff.token.validation.domain.claim.ClaimName#AUDIENCE
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-2.2">RFC 9068 - 2.2. Data Structure</a>
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-4">RFC 9068 - 4. Validating JWT Access Tokens</a>
     */
    @Getter
    private final boolean accessTokenAudienceOptional;

    /**
     * Whether the azp→audience fallback is enabled for this issuer.
     * <p>
     * The fallback accepts an access token that omits the audience ("aud") claim when its authorized-party
     * ("azp") claim matches an audience expected of access tokens — conflating client identity (azp) with intended
     * recipient (aud). Default is {@code false} (fallback disabled): a genuine audience claim is
     * required and an azp match is never accepted as a substitute. Set to {@code true} only if an
     * issuer is known to omit {@code aud} and cannot be reconfigured. An ID token must carry
     * {@code aud} whatever this flag says.
     * </p>
     */
    @Getter
    private final boolean azpAudienceFallbackEnabled;

    /**
     * Whether the RFC 9068 {@code client_id}→{@code azp} fallback is enabled for this issuer.
     * <p>
     * The fallback accepts a token that omits the {@code azp} claim when its {@code client_id} claim
     * matches an expected client ID. Default is {@code false} (fallback disabled): a genuine
     * {@code azp} claim is required and a {@code client_id} match is never accepted as a substitute.
     * Set to {@code true} only if an issuer is known to omit {@code azp} and cannot be reconfigured.
     * </p>
     */
    @Getter
    private final boolean clientIdFallbackEnabled;

    // Design Decision: expectedTokenType defaults to null (no particular typ is demanded of an
    // access token).
    //
    // RFC 9068 Section 2.1 requires typ: at+jwt for JWT access tokens, and demanding this
    // would prevent token type confusion attacks (e.g., substituting an ID token for an
    // access token). However, most major IdPs do NOT set typ: at+jwt:
    //   - Keycloak sets typ: JWT
    //   - Zitadel sets typ: JWT or omits it
    //   - Dex omits the typ header entirely
    //   - Azure AD B2C uses proprietary typ values
    //
    // Defaulting to "at+jwt" would break nearly every real-world deployment. Defaulting to
    // "JWT" would accept everything and provide no security value (any JWT type passes).
    // Therefore: opt-in via expected-token-type=at+jwt for IdPs that support RFC 9068.
    //
    // That is a reason not to demand a type. It is no reason to accept a token whose typ names
    // another kind: the TokenHeaderValidator refuses logout+jwt, dpop+jwt, secevent+jwt and
    // token-introspection+jwt for an access token, and these four and at+jwt for an ID token, without
    // any setting. The setting applies to access tokens only, so that an issuer that expects at+jwt
    // still validates its ID tokens.

    /**
     * The expected value for the JWT "typ" header parameter of an access token.
     * <p>
     * When configured (e.g., {@code "at+jwt"}), the
     * {@link de.cuioss.sheriff.token.validation.pipeline.validator.TokenHeaderValidator}
     * will validate that the "typ" header of an access token matches this value. The comparison is
     * case-insensitive, and the long form of a media type is the same type as its short form:
     * {@code application/at+jwt} matches {@code at+jwt}, whichever of the two is configured. The
     * setting applies to access tokens only: the ID tokens of the same issuer are not compared with
     * it, so an application that validates both kinds of token can set it.
     * </p>
     * <p>
     * The value names the type of an access token. {@code logout+jwt}, {@code dpop+jwt},
     * {@code secevent+jwt} and {@code token-introspection+jwt} name another kind of token and are
     * refused before this value is compared, so an issuer that expected one of them would refuse
     * every access token. {@link IssuerConfigBuilder#build()} therefore refuses such a value for an
     * enabled issuer, in any case and with or without the prefix {@code application/}, and a value
     * that holds a media type parameter ({@code ;}), which the "typ" of a token is compared with as
     * a whole.
     * </p>
     * <p>
     * When {@code null} (default), no particular type is demanded of an access token.
     * </p>
     * <p>
     * With or without this setting, a "typ" that names another kind of token is refused:
     * {@code logout+jwt}, {@code dpop+jwt}, {@code secevent+jwt} and
     * {@code token-introspection+jwt} for an access token, these four and {@code at+jwt} for
     * an ID token. This rule refuses neither an absent "typ" nor any other value, such as
     * {@code JWT}, so without the setting the header does not tell an ID token typed {@code JWT}
     * from an access token.
     * </p>
     * <p>
     * <strong>Security recommendation:</strong> Set this to {@code "at+jwt"} if your identity
     * provider issues RFC 9068-compliant tokens. This prevents token type confusion attacks on
     * the access-token path (e.g., using an ID token as an access token). It does not constrain
     * what is accepted as an ID token. Most IdPs (Keycloak, Zitadel, Dex,
     * Azure AD B2C) do not set {@code typ: at+jwt} by default — verify your IdP's behavior
     * before enabling.
     * </p>
     *
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-2.1">RFC 9068 - 2.1. Header</a>
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-4">RFC 9068 - 4. Validating JWT Access Tokens</a>
     */
    @Getter
    @Nullable
    private final String expectedTokenType;

    /**
     * Optional DPoP (Demonstrating Proof of Possession) configuration per RFC 9449.
     * <p>
     * When non-null, DPoP validation is enabled for this issuer. Tokens containing
     * a {@code cnf.jkt} claim will be validated against a DPoP proof JWT from
     * the {@code DPoP} HTTP header.
     * </p>
     * <p>
     * When {@code null} (default), DPoP validation is disabled and tokens are
     * treated as bearer tokens.
     * </p>
     *
     * @see <a href="https://datatracker.ietf.org/doc/html/rfc9449">RFC 9449</a>
     */
    @Getter
    @Nullable
    private final DpopConfig dpopConfig;

    /**
     * Clock skew tolerance in seconds for time-based claim validation (exp, nbf).
     * <p>
     * Accommodates clock drift between the token issuer and the validator in distributed systems.
     * A token is considered expired once {@code now >= exp + clockSkewSeconds}.
     * </p>
     * <p>
     * Default value is {@code 60} seconds.
     * </p>
     *
     * @see de.cuioss.sheriff.token.validation.domain.context.ValidationContext
     * @see <a href="https://download.eclipse.org/microprofile/microprofile-jwt-auth-2.1/microprofile-jwt-auth-spec-2.1.html">MP-JWT 2.1 - mp.jwt.verify.clock.skew</a>
     */
    @Getter
    private final int clockSkewSeconds;

    /**
     * Maximum token age in seconds based on the {@code iat} claim, or {@code null} if disabled.
     * <p>
     * When set, tokens where {@code now - iat > maxTokenAgeSeconds + clockSkewSeconds}
     * are rejected, even if not yet expired. This provides an additional security control
     * beyond standard expiration checking.
     * </p>
     * <p>
     * Default value is {@code null} (disabled).
     * </p>
     *
     * @see de.cuioss.sheriff.token.validation.domain.context.ValidationContext
     * @see <a href="https://download.eclipse.org/microprofile/microprofile-jwt-auth-2.1/microprofile-jwt-auth-spec-2.1.html">MP-JWT 2.1 - mp.jwt.verify.token.age</a>
     */
    @Getter
    @Nullable
    private final Integer maxTokenAgeSeconds;

    @Getter
    private final SignatureAlgorithmPreferences algorithmPreferences;

    /**
     * Custom claim mappers that take precedence over the default ones.
     * The key is the claim name, and the value is the mapper to use for that claim.
     */
    @Getter
    private final Map<String, ClaimMapper> claimMappers;

    /**
     * The JwksLoader instance used for loading JWKS keys.
     * This can be null initially and will be initialized
     * with the SecurityEventCounter by the TokenValidator.
     */
    @Getter
    @Nullable
    private final JwksLoader jwksLoader;


    /**
     * Gets the issuer identifier for token validation.
     * <p>
     * Returns the configured issuer identifier, which is required for all enabled
     * configurations and validated during {@link IssuerConfigBuilder#build()}.
     * For well-known discovery, the discovered issuer never overrides this value;
     * a mismatch is a hard loader failure: no keys are loaded and the loader counts an
     * {@code ISSUER_MISMATCH} security event.
     *
     * @return the issuer identifier, never null
     * @throws IllegalStateException if called on a disabled configuration that was
     *         built without an issuer identifier
     */
    public String getIssuerIdentifier() {
        Preconditions.checkState(issuerIdentifier != null,
                "issuerIdentifier is null - it is only optional for disabled issuer configurations, which must not be used for validation");
        return issuerIdentifier;
    }

    /**
     * Gives the audience values a token of the given kind is checked against (VALIDATION-8.8).
     *
     * @param tokenType the kind of token
     * @return {@link #getExpectedAccessTokenAudience()} for an access token and
     *         {@link #getExpectedIdTokenAudience()} for an ID token when that list is set, otherwise
     *         {@link #getExpectedAudience()}, which also applies to every other kind; never
     *         {@code null}. For an access token and an ID token of an enabled issuer it is empty only
     *         when {@link #isAudienceValidationDisabled()} is {@code true}
     */
    public Set<String> getEffectiveAudience(TokenType tokenType) {
        Set<String> ownList = switch (tokenType) {
            case ACCESS_TOKEN -> expectedAccessTokenAudience;
            case ID_TOKEN -> expectedIdTokenAudience;
            case REFRESH_TOKEN -> Set.of();
        };
        return ownList.isEmpty() ? expectedAudience : ownList;
    }

    /**
     * Checks the health status of this issuer configuration.
     * <p>
     * This method provides a unified view of both configuration state (enabled) and runtime state (healthy).
     * The health check process:
     * <ol>
     *   <li>Returns {@link LoaderStatus#UNDEFINED} immediately if the issuer is disabled</li>
     *   <li>Returns {@link LoaderStatus#UNDEFINED} if the JwksLoader is not initialized</li>
     *   <li>Delegates to the underlying {@link JwksLoader#getLoaderStatus()} method</li>
     * </ol>
     * <p>
     * This is a non-blocking status read: it never triggers loading of JWKS content itself,
     * it only reports the loader's current state. The method is designed to be fail-fast
     * and thread-safe.
     * <p>
     * The status reflects the combined state of configuration and runtime health:
     * <ul>
     *   <li>{@link LoaderStatus#UNDEFINED} - Issuer is disabled or JwksLoader not initialized</li>
     *   <li>{@link LoaderStatus#OK} - Issuer is enabled and JwksLoader is healthy</li>
     *   <li>{@link LoaderStatus#ERROR} - Issuer is enabled but JwksLoader has errors</li>
     * </ul>
     *
     * @return the current health status of this issuer configuration
     */
    @Override
    public LoaderStatus getLoaderStatus() {
        // Return UNDEFINED if the issuer is disabled or jwksLoader is not configured
        if (!enabled || jwksLoader == null) {
            return LoaderStatus.UNDEFINED;
        }
        // Delegate to the underlying JwksLoader
        return jwksLoader.getLoaderStatus();
    }

    /**
     * Creates a new builder for IssuerConfig.
     *
     * @return a new IssuerConfigBuilder instance
     */
    public static IssuerConfigBuilder builder() {
        return new IssuerConfigBuilder();
    }

    /**
     * Custom builder class that includes validation in the build() method.
     * <p>
     * This builder provides a fluent API for constructing {@link IssuerConfig} instances with proper validation.
     * It supports various JWKS loading methods including HTTP-based discovery, file-based loading, and in-memory content.
     * </p>
     * <p>
     * The builder validates configuration consistency during the {@link #build()} method call, ensuring that:
     * <ul>
     *   <li>At least one JWKS loading method is configured for enabled issuers</li>
     *   <li>Issuer identifier is provided for enabled issuers</li>
     *   <li>Algorithm preferences and claim mappers are properly initialized</li>
     * </ul>
     */
    @SuppressWarnings("JavadocLinkAsPlainText")
    public static class IssuerConfigBuilder {
        private static final String EXPECTED_AUDIENCE = "expectedAudience";
        private static final String EXPECTED_ACCESS_TOKEN_AUDIENCE = "expectedAccessTokenAudience";
        private static final String EXPECTED_ID_TOKEN_AUDIENCE = "expectedIdTokenAudience";
        private static final String EXPECTED_CLIENT_ID = "expectedClientId";

        /**
         * The claims an application maps itself: no specification defines their form, and the
         * library ships mappers of its own for them, as the ones for Keycloak. A custom mapper for
         * one of them is not announced.
         */
        private static final Set<ClaimName> MAPPED_BY_THE_APPLICATION = Set.of(ClaimName.ROLES, ClaimName.GROUPS);

        /**
         * Claims that no {@link ClaimName} lists and that checks of the client and the session
         * layer read from the mapped claims: the nonce, the step-up claims, the access token hash
         * and the session id. A custom mapper for one of them is announced like one for a
         * standard claim. {@code AnnouncedClaimNamesTest} holds this set against the claim
         * constants of those two modules.
         */
        private static final Set<String> READ_BY_CHECKS_OUTSIDE_CLAIM_NAME =
                Set.of("nonce", "acr", "amr", "auth_time", "at_hash", "sid");

        /** A clock skew above this many seconds is logged when the configuration is built. */
        private static final int CLOCK_SKEW_WARN_THRESHOLD_SECONDS = 300;
        private static final String ACCESS_TOKENS = "access tokens";
        private static final String ID_TOKENS = "ID tokens";

        private boolean enabled = true;
        private @Nullable String issuerIdentifier;
        private @Nullable Set<String> expectedAudience;
        private @Nullable Set<String> expectedAccessTokenAudience;
        private @Nullable Set<String> expectedIdTokenAudience;
        private boolean sharedTokenAudienceAllowed = false;
        private @Nullable Set<String> accessTokenRequiredClaims;
        private boolean audienceValidationDisabled = false;
        private @Nullable Set<String> expectedClientId;
        private boolean claimSubOptional = false;
        private boolean accessTokenAudienceOptional = false;
        private boolean azpAudienceFallbackEnabled = false;
        private boolean clientIdFallbackEnabled = false;
        private @Nullable String expectedTokenType;
        private @Nullable DpopConfig dpopConfig;
        private int clockSkewSeconds = DEFAULT_CLOCK_SKEW_SECONDS;
        private @Nullable Integer maxTokenAgeSeconds;
        private SignatureAlgorithmPreferences algorithmPreferences = new SignatureAlgorithmPreferences();
        private @Nullable Map<String, ClaimMapper> claimMappers;
        private @Nullable JwksLoader jwksLoader;

        private @Nullable HttpJwksLoaderConfig httpJwksLoaderConfig;
        private @Nullable String jwksFilePath;
        private @Nullable String jwksContent;

        /** Set by the one successful {@link #build()} of this builder. */
        private boolean built;

        /**
         * Sets whether this issuer configuration is enabled.
         * <p>
         * When set to {@code false}, this issuer configuration will be ignored during token validation
         * and will not attempt to use the underlying {@link JwksLoader}. This allows for easy
         * enabling/disabling of specific issuers without removing their configuration.
         * </p>
         * <p>
         * Default value is {@code true}.
         * </p>
         *
         * @param enabled {@code true} to enable this issuer configuration, {@code false} to disable it
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        /**
         * Sets the issuer identifier for token validation.
         * <p>
         * This identifier must match the "iss" claim in validated tokens. It is required for
         * all enabled issuer configurations, regardless of the JWKS loading variant. For
         * well-known discovery, set it to the issuer URL of the discovery document. It is propagated
         * into the loader configuration and always compared with the discovered issuer; a mismatch is
         * a hard loader failure: no keys are loaded and an {@code ISSUER_MISMATCH} security event is
         * counted.
         * </p>
         * <p>
         * Examples:
         * <ul>
         *   <li>{@code "https://auth.example.com"} - Standard OIDC issuer URL</li>
         *   <li>{@code "https://accounts.google.com"} - Google OAuth2 issuer</li>
         *   <li>{@code "internal-service"} - Internal service identifier</li>
         * </ul>
         *
         * @param issuerIdentifier the issuer identifier that must match the "iss" claim in tokens
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.1">RFC 7519 - "iss" (Issuer) Claim</a>
         */
        public IssuerConfigBuilder issuerIdentifier(String issuerIdentifier) {
            this.issuerIdentifier = issuerIdentifier;
            return this;
        }

        /**
         * Adds a single expected audience value for token validation.
         * <p>
         * This value will be matched against the "aud" claim in tokens. If the token's audience
         * claim matches any of the configured expected audiences, it is considered valid.
         * Multiple audience values can be added by calling this method multiple times.
         * </p>
         * <p>
         * The values apply to every kind of token that has no list of its own: an access token is
         * matched against {@link #expectedAccessTokenAudience(String)} and an ID token against
         * {@link #expectedIdTokenAudience(String)} instead once that list is set.
         * </p>
         * <p>
         * Examples:
         * <ul>
         *   <li>{@code "my-client-app"} - Client application identifier</li>
         *   <li>{@code "https://api.example.com"} - API endpoint URL</li>
         *   <li>{@code "urn:my-service"} - URN-based service identifier</li>
         * </ul>
         *
         * @param expectedAudience the audience value that tokens must match
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.3">RFC 7519 - "aud" (Audience) Claim</a>
         */
        public IssuerConfigBuilder expectedAudience(String expectedAudience) {
            if (this.expectedAudience == null) {
                this.expectedAudience = new LinkedHashSet<>();
            }
            this.expectedAudience.add(expectedAudience);
            return this;
        }

        /**
         * Sets the complete set of expected audience values for token validation.
         * <p>
         * This replaces any previously configured audience values. The token's "aud" claim
         * must match at least one of these values for the token to be considered valid. The values
         * apply to every kind of token that has no list of its own
         * ({@link #expectedAccessTokenAudience(Set)}, {@link #expectedIdTokenAudience(Set)}).
         * </p>
         * <p>
         * The set is copied: a later change to it has no effect on the configuration.
         * </p>
         *
         * @param expectedAudience the set of audience values that tokens must match
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.3">RFC 7519 - "aud" (Audience) Claim</a>
         */
        public IssuerConfigBuilder expectedAudience(Set<String> expectedAudience) {
            // A copy: the caller's set may be immutable, and a later call of the single-value method adds to it
            this.expectedAudience = new LinkedHashSet<>(orEmpty(expectedAudience));
            return this;
        }

        /**
         * Adds a single expected audience value of an access token (VALIDATION-8.8).
         * <p>
         * Once a value is set, the "aud" claim of an access token is matched against these values only
         * and no longer against {@link #expectedAudience(String)}. Name the resource server the access
         * tokens are issued for, such as {@code "https://api.example.com"}, not the client id. Multiple
         * values can be added by calling this method multiple times.
         * </p>
         *
         * @param expectedAccessTokenAudience the audience value an access token must match, not blank
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-4">RFC 9068 - 4. Validating JWT Access Tokens</a>
         */
        public IssuerConfigBuilder expectedAccessTokenAudience(String expectedAccessTokenAudience) {
            if (this.expectedAccessTokenAudience == null) {
                this.expectedAccessTokenAudience = new LinkedHashSet<>();
            }
            this.expectedAccessTokenAudience.add(expectedAccessTokenAudience);
            return this;
        }

        /**
         * Sets the complete set of expected audience values of an access token (VALIDATION-8.8).
         * <p>
         * This replaces any previously configured value. An empty set leaves access tokens to
         * {@link #expectedAudience(Set)}.
         * </p>
         * <p>
         * The set is copied: a later change to it has no effect on the configuration.
         * </p>
         *
         * @param expectedAccessTokenAudience the audience values an access token must match one of,
         *                                    none of them blank
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068#section-4">RFC 9068 - 4. Validating JWT Access Tokens</a>
         */
        public IssuerConfigBuilder expectedAccessTokenAudience(Set<String> expectedAccessTokenAudience) {
            // A copy: the caller's set may be immutable, and a later call of the single-value method adds to it
            this.expectedAccessTokenAudience = new LinkedHashSet<>(orEmpty(expectedAccessTokenAudience));
            return this;
        }

        /**
         * Adds a single expected audience value of an ID token (VALIDATION-8.8).
         * <p>
         * Once a value is set, the "aud" claim of an ID token is matched against these values only and
         * no longer against {@link #expectedAudience(String)}. Name the client id of the relying party.
         * Multiple values can be added by calling this method multiple times.
         * </p>
         *
         * @param expectedIdTokenAudience the audience value an ID token must match, not blank
         * @return this builder instance for method chaining
         * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core - 2. ID Token</a>
         */
        public IssuerConfigBuilder expectedIdTokenAudience(String expectedIdTokenAudience) {
            if (this.expectedIdTokenAudience == null) {
                this.expectedIdTokenAudience = new LinkedHashSet<>();
            }
            this.expectedIdTokenAudience.add(expectedIdTokenAudience);
            return this;
        }

        /**
         * Sets the complete set of expected audience values of an ID token (VALIDATION-8.8).
         * <p>
         * This replaces any previously configured value. An empty set leaves ID tokens to
         * {@link #expectedAudience(Set)}.
         * </p>
         * <p>
         * The set is copied: a later change to it has no effect on the configuration.
         * </p>
         *
         * @param expectedIdTokenAudience the audience values an ID token must match one of, none of them
         *                                blank
         * @return this builder instance for method chaining
         * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core - 2. ID Token</a>
         */
        public IssuerConfigBuilder expectedIdTokenAudience(Set<String> expectedIdTokenAudience) {
            // A copy: the caller's set may be immutable, and a later call of the single-value method adds to it
            this.expectedIdTokenAudience = new LinkedHashSet<>(orEmpty(expectedIdTokenAudience));
            return this;
        }

        /**
         * Sets whether one audience value may be expected of access tokens and of ID tokens alike
         * (VALIDATION-8.8).
         * <p>
         * When {@code false} (the default), {@link #build()} refuses a configuration that sets
         * {@link #expectedAccessTokenAudience(String)} or {@link #expectedIdTokenAudience(String)} and
         * in which one value is expected of both kinds. Set to {@code true} only when the audience of
         * the API is the client id; {@link #build()} then logs the shared values at WARN.
         * </p>
         *
         * @param sharedTokenAudienceAllowed {@code true} to accept an audience value for both kinds,
         *                                   {@code false} to refuse such a configuration
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder sharedTokenAudienceAllowed(boolean sharedTokenAudienceAllowed) {
            this.sharedTokenAudienceAllowed = sharedTokenAudienceAllowed;
            return this;
        }

        /**
         * Adds the name of a claim an access token must carry (VALIDATION-8.9).
         * <p>
         * An access token without the claim is refused. ID tokens are not checked, so a claim the
         * identity provider puts into access tokens only, such as {@code "scope"} or
         * {@code "client_id"}, refuses an ID token that is presented as an access token. Multiple names
         * can be added by calling this method multiple times. By default no claim is required.
         * </p>
         *
         * @param claimName the name of the claim, not blank
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually Exclusive Validation Rules for Different Kinds of JWTs</a>
         */
        public IssuerConfigBuilder accessTokenRequiredClaim(String claimName) {
            if (this.accessTokenRequiredClaims == null) {
                this.accessTokenRequiredClaims = new LinkedHashSet<>();
            }
            this.accessTokenRequiredClaims.add(claimName);
            return this;
        }

        /**
         * Sets the complete set of names of the claims an access token must carry (VALIDATION-8.9).
         * <p>
         * This replaces any previously configured name. An empty set requires no claim.
         * </p>
         * <p>
         * The set is copied: a later change to it has no effect on the configuration.
         * </p>
         *
         * @param accessTokenRequiredClaims the names of the claims, none of them blank
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually Exclusive Validation Rules for Different Kinds of JWTs</a>
         */
        public IssuerConfigBuilder accessTokenRequiredClaims(Set<String> accessTokenRequiredClaims) {
            // A copy: the caller's set may be immutable, and a later call of the single-value method adds to it
            this.accessTokenRequiredClaims = new LinkedHashSet<>(orEmpty(accessTokenRequiredClaims));
            return this;
        }

        /**
         * Accepts an issuer without an expected audience.
         * <p>
         * When set to {@code true}, a kind of token for which no audience is configured is not checked
         * against one. A list that is set, {@link #expectedAudience} or one per kind, is applied all
         * the same. Use this only when the issuer does not include the "aud" claim in tokens and
         * audience validation is not required.
         *
         * @param audienceValidationDisabled {@code true} to accept an issuer without an expected audience
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder audienceValidationDisabled(boolean audienceValidationDisabled) {
            this.audienceValidationDisabled = audienceValidationDisabled;
            return this;
        }

        /**
         * Adds a single expected client ID value for token validation.
         * <p>
         * This value will be matched against the "azp" (authorized party) claim in tokens, and against "client_id"
         * in a token without "azp" only when {@link #clientIdFallbackEnabled(boolean)} is switched on.
         * If the claim matches any of the configured expected client IDs,
         * it is considered valid. Multiple client ID values can be added by calling this method multiple times.
         * </p>
         * <p>
         * Examples:
         * <ul>
         *   <li>{@code "web-app-client"} - Web application client identifier</li>
         *   <li>{@code "mobile-app-android"} - Mobile application client identifier</li>
         *   <li>{@code "service-to-service"} - Service-to-service client identifier</li>
         * </ul>
         *
         * @param expectedClientId the client ID value that tokens must match
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.4">RFC 7519 - Registered Claim Names</a>
         * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core - ID Token</a>
         */
        public IssuerConfigBuilder expectedClientId(String expectedClientId) {
            if (this.expectedClientId == null) {
                this.expectedClientId = new LinkedHashSet<>();
            }
            this.expectedClientId.add(expectedClientId);
            return this;
        }

        /**
         * Sets the complete set of expected client ID values for token validation.
         * <p>
         * This replaces any previously configured client ID values. The token's "azp"
         * claim must match at least one of these values for the token to be considered valid. "client_id" stands in
         * for a missing "azp" only when {@link #clientIdFallbackEnabled(boolean)} is switched on.
         * </p>
         * <p>
         * The set is copied: a later change to it has no effect on the configuration.
         * </p>
         *
         * @param expectedClientId the set of client ID values that tokens must match
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.4">RFC 7519 - Registered Claim Names</a>
         * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OpenID Connect Core - ID Token</a>
         */
        public IssuerConfigBuilder expectedClientId(Set<String> expectedClientId) {
            // A copy: the caller's set may be immutable, and a later call of the single-value method adds to it
            this.expectedClientId = new LinkedHashSet<>(orEmpty(expectedClientId));
            return this;
        }

        /**
         * Sets whether the "sub" (subject) claim is optional for this issuer.
         * <p>
         * When set to {@code true}, the mandatory claims validator will not require the "sub" claim
         * to be present in tokens from this issuer. This provides a workaround for identity providers
         * that don't include the subject claim in access tokens by default.
         * </p>
         * <p>
         * <strong>Warning:</strong> Setting this to {@code true} relaxes a requirement of this library.
         * RFC 7519, section 4.1.2, makes the "sub" claim optional. This library requires it for
         * ACCESS_TOKEN and ID_TOKEN types, as OpenID Connect Core 1.0, section 2, does for an ID token
         * and RFC 9068, section 2.2, for a JWT access token.
         * Use this option only when necessary and ensure appropriate alternative validation mechanisms.
         * </p>
         * <p>
         * Default value is {@code false} (subject claim is mandatory).
         * </p>
         *
         * @param claimSubOptional {@code true} to make the subject claim optional, {@code false} to require it
         * @return this builder instance for method chaining
         * @see de.cuioss.sheriff.token.validation.domain.claim.ClaimName#SUBJECT
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc7519#section-4.1.2">RFC 7519 - 4.1.2. "sub" (Subject) Claim</a>
         */
        public IssuerConfigBuilder claimSubOptional(boolean claimSubOptional) {
            this.claimSubOptional = claimSubOptional;
            return this;
        }

        /**
         * Sets whether the audience claim is optional for access tokens from this issuer.
         *
         * @param accessTokenAudienceOptional {@code true} to allow access tokens without audience claim,
         *                                     {@code false} to require it when an audience is expected
         *                                     of access tokens
         * @return this builder instance for method chaining
         * @see de.cuioss.sheriff.token.validation.domain.claim.ClaimName#AUDIENCE
         */
        public IssuerConfigBuilder accessTokenAudienceOptional(boolean accessTokenAudienceOptional) {
            this.accessTokenAudienceOptional = accessTokenAudienceOptional;
            return this;
        }

        /**
         * Sets whether the azp→audience fallback is enabled for this issuer.
         * <p>
         * When {@code false} (the default), a token that omits the audience ("aud") claim is never
         * accepted on the strength of a matching authorized-party ("azp") claim. Set to {@code true}
         * only if an issuer is known to omit {@code aud} and cannot be reconfigured. The fallback
         * applies to access tokens only.
         * </p>
         *
         * @param azpAudienceFallbackEnabled {@code true} to allow azp to substitute for a missing audience,
         *                                   {@code false} to require a genuine audience claim
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder azpAudienceFallbackEnabled(boolean azpAudienceFallbackEnabled) {
            this.azpAudienceFallbackEnabled = azpAudienceFallbackEnabled;
            return this;
        }

        /**
         * Sets whether the RFC 9068 {@code client_id}→{@code azp} fallback is enabled for this issuer.
         * <p>
         * When {@code false} (the default), a token that omits the {@code azp} claim is never accepted
         * on the strength of a matching {@code client_id} claim. Set to {@code true} only if an issuer
         * is known to omit {@code azp} and cannot be reconfigured.
         * </p>
         *
         * @param clientIdFallbackEnabled {@code true} to allow client_id to substitute for a missing azp,
         *                                {@code false} to require a genuine azp claim
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder clientIdFallbackEnabled(boolean clientIdFallbackEnabled) {
            this.clientIdFallbackEnabled = clientIdFallbackEnabled;
            return this;
        }

        /**
         * Sets the expected JWT "typ" header parameter value of the access tokens of this issuer.
         * <p>
         * When configured, the {@link de.cuioss.sheriff.token.validation.pipeline.validator.TokenHeaderValidator}
         * will validate that the "typ" header of an access token matches this value (e.g., "at+jwt" per
         * RFC 9068). The comparison is case-insensitive, and {@code application/at+jwt} and
         * {@code at+jwt} are the same type. ID tokens are not compared with this value.
         * </p>
         * <p>
         * When not set (default), no particular type is demanded of an access token. A "typ" that names
         * another kind of token ({@code logout+jwt}, {@code dpop+jwt}, {@code secevent+jwt},
         * {@code token-introspection+jwt}; for an ID token also {@code at+jwt}) is refused with or
         * without this setting.
         * </p>
         * <p>
         * {@link #build()} refuses, for an enabled issuer, a value that names one of these other kinds,
         * since no access token would pass, and a value that holds a media type parameter.
         * </p>
         *
         * @param expectedTokenType the expected token type value of an access token (e.g., "at+jwt")
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc9068">RFC 9068</a>
         */
        public IssuerConfigBuilder expectedTokenType(String expectedTokenType) {
            this.expectedTokenType = expectedTokenType;
            return this;
        }

        /**
         * Sets the DPoP (Demonstrating Proof of Possession) configuration for this issuer.
         * <p>
         * When set, DPoP validation per RFC 9449 is enabled. Tokens with a {@code cnf.jkt}
         * claim will require a valid DPoP proof JWT in the {@code DPoP} HTTP header.
         * </p>
         *
         * @param dpopConfig the DPoP configuration, or {@code null} to disable
         * @return this builder instance for method chaining
         * @see <a href="https://datatracker.ietf.org/doc/html/rfc9449">RFC 9449</a>
         */
        public IssuerConfigBuilder dpopConfig(DpopConfig dpopConfig) {
            this.dpopConfig = dpopConfig;
            return this;
        }

        /**
         * Sets the clock skew tolerance in seconds for time-based claim validation.
         * <p>
         * Accommodates clock drift between the token issuer and the validator in distributed systems.
         * A token is considered expired once {@code now >= exp + clockSkewSeconds}.
         * </p>
         * <p>
         * Default value is {@code 60} seconds. A value above 300
         * seconds is accepted, because some deployments need it, and {@link #build()} logs it once as
         * {@code TokenSheriff-179}: the skew is the time a token stays accepted after its expiry.
         * </p>
         *
         * @param clockSkewSeconds the clock skew tolerance in seconds (must be non-negative)
         * @return this builder instance for method chaining
         * @see <a href="https://download.eclipse.org/microprofile/microprofile-jwt-auth-2.1/microprofile-jwt-auth-spec-2.1.html">MP-JWT 2.1 - mp.jwt.verify.clock.skew</a>
         */
        public IssuerConfigBuilder clockSkewSeconds(int clockSkewSeconds) {
            Preconditions.checkArgument(clockSkewSeconds >= 0, "clockSkewSeconds must not be negative, but was %s", clockSkewSeconds);
            this.clockSkewSeconds = clockSkewSeconds;
            return this;
        }

        /**
         * Sets the maximum token age in seconds based on the {@code iat} claim.
         * <p>
         * When set, tokens where {@code now - iat > maxTokenAgeSeconds + clockSkewSeconds}
         * are rejected, even if not yet expired.
         * </p>
         * <p>
         * Default value is {@code null} (disabled).
         * </p>
         *
         * @param maxTokenAgeSeconds the maximum token age in seconds, or {@code null} to disable
         * @return this builder instance for method chaining
         * @see <a href="https://download.eclipse.org/microprofile/microprofile-jwt-auth-2.1/microprofile-jwt-auth-spec-2.1.html">MP-JWT 2.1 - mp.jwt.verify.token.age</a>
         */
        @SuppressWarnings("java:S2589") // Null check is intentional — parameter is @Nullable
        public IssuerConfigBuilder maxTokenAgeSeconds(@Nullable Integer maxTokenAgeSeconds) {
            if (null != maxTokenAgeSeconds) {
                Preconditions.checkArgument(maxTokenAgeSeconds >= 0, "maxTokenAgeSeconds must not be negative, but was %s", maxTokenAgeSeconds);
            }
            this.maxTokenAgeSeconds = maxTokenAgeSeconds;
            return this;
        }

        /**
         * Sets the signature algorithm preferences for token validation.
         * <p>
         * This configuration controls which signature algorithms are accepted during token
         * validation. Acceptance is by membership only: the order of the list does not influence
         * which algorithm a token may use. It can be used to enforce security policies, such as
         * restricting validation to an explicit set of algorithms. An algorithm is supported only if
         * it is in the preferred list and not rejected. Every listed algorithm must also be a member of
         * the {@link de.cuioss.sheriff.token.validation.security.JwsAlgorithm} catalog: a list naming an
         * algorithm outside it is accepted by {@code SignatureAlgorithmPreferences}, but constructing the
         * {@code TokenValidator} then fails with an {@link IllegalArgumentException}.
         * </p>
         * <p>
         * If not explicitly set, the default preferences ({@code new SignatureAlgorithmPreferences()})
         * are used: every algorithm of the
         * {@link de.cuioss.sheriff.token.validation.security.JwsAlgorithm} catalog.
         * </p>
         * <p>
         * Example usage:
         * {@snippet :
         * SignatureAlgorithmPreferences preferences =
         *     new SignatureAlgorithmPreferences(List.of("RS256", "ES256"));
         * builder.algorithmPreferences(preferences);
         * }
         *
         * @param algorithmPreferences the signature algorithm preferences to use
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder algorithmPreferences(SignatureAlgorithmPreferences algorithmPreferences) {
            this.algorithmPreferences = algorithmPreferences;
            return this;
        }

        /**
         * Adds a custom claim mapper for a specific claim name.
         * <p>
         * Claim mappers allow custom processing of JWT claims during token validation.
         * They can be used to transform claim values, validate custom claim formats,
         * or extract nested information from complex claim structures.
         * </p>
         * <p>
         * Custom claim mappers take precedence over the default claim processing logic.
         * Multiple mappers can be added by calling this method multiple times with different claim names.
         * </p>
         * <p>
         * Example usage:
         * <pre>
         * ClaimMapper customScopeMapper = new CustomScopeMapper();
         * builder.claimMapper("scope", customScopeMapper);
         *
         * ClaimMapper rolesMapper = new RolesMapper();
         * builder.claimMapper("roles", rolesMapper);
         * </pre>
         *
         * @param key the name of the claim to apply the custom mapper to
         * @param claimMapper the custom mapper implementation for processing the claim
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder claimMapper(String key, ClaimMapper claimMapper) {
            if (this.claimMappers == null) {
                this.claimMappers = new LinkedHashMap<>();
            }
            this.claimMappers.put(key, claimMapper);
            return this;
        }

        /**
         * Sets a custom JwksLoader implementation.
         * <p>
         * This method allows providing a pre-configured custom {@link JwksLoader} instead of
         * using one of the built-in factory methods. This is useful for advanced use cases
         * where custom JWKS loading logic is required.
         * </p>
         * <p>
         * When using a custom JwksLoader, ensure that:
         * <ul>
         *   <li>The loader implements proper error handling and retry logic</li>
         *   <li>The loader's {@link JwksLoader#getJwksType()} method returns an appropriate type</li>
         *   <li>{@link #issuerIdentifier(String)} is set — it is required for all enabled configurations</li>
         *   <li>A loader whose {@link JwksLoader#getJwksType()} is {@link JwksType#WELL_KNOWN} reports the same
         *       identifier from {@link JwksLoader#getIssuerIdentifier()}; {@link #build()} rejects a missing or
         *       differing identifier with an {@link IllegalArgumentException}, because the identifier cannot be
         *       propagated into an already built loader</li>
         * </ul>
         * <p>
         * A third-party {@link JwksLoader} implementation that reports {@link JwksType#WELL_KNOWN} is responsible
         * for comparing the issuer advertised by the discovery document with its identifier itself; this builder
         * can only verify the identifier it reports.
         * </p>
         * <p>
         * A builder takes exactly one key source: {@link #build()} refuses an enabled issuer that has a
         * custom JwksLoader beside {@link #httpJwksLoaderConfig}, {@link #jwksFilePath} or
         * {@link #jwksContent}.
         * </p>
         * <p>
         * That rule holds for one builder. One loader instance set on two builders gives two issuers
         * one key set, and the validator that is closed first closes the loader of the other: give
         * each issuer a loader of its own.
         * </p>
         *
         * @param jwksLoader the custom JwksLoader implementation to use
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder jwksLoader(JwksLoader jwksLoader) {
            this.jwksLoader = jwksLoader;
            return this;
        }

        // Configuration methods for different JWKS types
        /**
         * Sets the HTTP JWKS loader configuration for remote JWKS loading.
         * <p>
         * This method configures the issuer to load JWKS (JSON Web Key Set) from a remote HTTP endpoint.
         * This is the most common configuration for production environments where JWKS are served
         * by an identity provider or authorization server.
         * </p>
         * <p>
         * The HTTP loader supports several loading methods:
         * <ul>
         *   <li><strong>Direct JWKS URL:</strong> Load directly from a JWKS endpoint</li>
         *   <li><strong>Well-Known Discovery:</strong> Use OpenID Connect discovery to find the JWKS endpoint</li>
         *   <li><strong>Background Refresh:</strong> Automatically refresh JWKS in the background</li>
         *   <li><strong>Caching and ETags:</strong> Efficient caching with HTTP ETags support</li>
         * </ul>
         * <p>
         * Example configurations:
         * <pre>
         * // Direct JWKS URL
         * HttpJwksLoaderConfig directConfig = HttpJwksLoaderConfig.builder()
         *     .jwksUrl("https://auth.example.com/.well-known/jwks.json")
         *     .issuerIdentifier("https://auth.example.com") // mandatory for direct JWKS configuration
         *     .refreshIntervalSeconds(300) // 5 minutes
         *     .build();
         *
         * // Well-Known Discovery
         * HttpJwksLoaderConfig discoveryConfig = HttpJwksLoaderConfig.builder()
         *     .wellKnownUrl("https://auth.example.com/.well-known/openid-configuration")
         *     .refreshIntervalSeconds(600) // 10 minutes
         *     .build();
         *
         * builder.httpJwksLoaderConfig(directConfig);
         * </pre>
         * <p>
         * <strong>Important:</strong> The {@link #issuerIdentifier(String)} is required for
         * well-known discovery as well: set it to the issuer URL of the discovery document.
         * {@link #build()} propagates it into the loader configuration, so the loader always compares
         * the issuer advertised by the discovery document against it. A mismatch is a hard failure:
         * no keys are loaded, an {@code ISSUER_MISMATCH} security event is counted and every token for
         * that issuer is rejected. The identifier need not be repeated on the {@link HttpJwksLoaderConfig};
         * if it is, it must be identical, otherwise {@link #build()} throws an {@link IllegalArgumentException}.
         * </p>
         *
         * @param httpJwksLoaderConfig the HTTP JWKS loader configuration
         * @return this builder instance for method chaining
         * @see HttpJwksLoaderConfig
         * @see <a href="https://openid.net/specs/openid-connect-discovery-1_0.html">OpenID Connect Discovery</a>
         */
        public IssuerConfigBuilder httpJwksLoaderConfig(HttpJwksLoaderConfig httpJwksLoaderConfig) {
            this.httpJwksLoaderConfig = httpJwksLoaderConfig;
            return this;
        }

        /**
         * Sets the file path for loading JWKS from a local file.
         * <p>
         * This method configures the issuer to load JWKS (JSON Web Key Set) from a local file.
         * This is useful for development environments, testing, or scenarios where JWKS are
         * distributed as part of the application deployment.
         * </p>
         * <p>
         * The file should contain a valid JWKS JSON structure with public keys only.
         * {@link #build()} of an enabled issuer reads the file and throws an
         * {@link IllegalArgumentException} if it cannot be read. The content is parsed once, when the
         * loader is initialized ({@link JwksLoader#initJWKSLoader(SecurityEventCounter)}), and the keys
         * are kept in memory: a later change of the file has no effect. A disabled issuer does not read
         * the file.
         * </p>
         * <p>
         * Example usage:
         * <pre>
         * // Absolute path
         * builder.jwksFilePath("/etc/security/jwks.json");
         *
         * // Relative path (relative to application working directory)
         * builder.jwksFilePath("config/jwks.json");
         * </pre>
         * <p>
         * The value is a path of the file system. A {@code classpath:} prefix is not supported: it would
         * be taken for a part of the file name.
         * </p>
         * <p>
         * <strong>Required:</strong> When using file-based JWKS loading, the {@link #issuerIdentifier(String)}
         * must be explicitly provided as it cannot be determined from the file content.
         * </p>
         * <p>
         * <strong>Security Note:</strong> Ensure the JWKS file contains only public keys and is properly
         * secured with appropriate file system permissions.
         * </p>
         *
         * @param jwksFilePath the path to the JWKS file (absolute or relative)
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder jwksFilePath(String jwksFilePath) {
            this.jwksFilePath = jwksFilePath;
            return this;
        }

        /**
         * Sets the JWKS content directly as a JSON string.
         * <p>
         * This method configures the issuer to use JWKS (JSON Web Key Set) provided directly
         * as a JSON string. This is useful for testing, embedded configurations, or scenarios
         * where JWKS are generated or provided programmatically.
         * </p>
         * <p>
         * The content should be a valid JWKS JSON structure containing public keys only.
         * The content is parsed once, when the loader is initialized
         * ({@link JwksLoader#initJWKSLoader(SecurityEventCounter)}), and the keys are kept in memory.
         * </p>
         * <p>
         * Example usage:
         * <pre>
         * String jwksJson = """{
         *   "keys": [
         *     {
         *       "kty": "RSA",
         *       "kid": "key-1",
         *       "n": "...",
         *       "e": "AQAB",
         *       "alg": "RS256"
         *     }
         *   ]
         * }""";
         *
         * builder.jwksContent(jwksJson);
         * </pre>
         * <p>
         * <strong>Required:</strong> When using in-memory JWKS content, the {@link #issuerIdentifier(String)}
         * must be explicitly provided as it cannot be determined from the content.
         * </p>
         * <p>
         * <strong>Security Note:</strong> Ensure the JWKS content contains only public keys and never
         * include private key material in the JWKS content.
         * </p>
         *
         * @param jwksContent the JWKS content as a JSON string
         * @return this builder instance for method chaining
         */
        public IssuerConfigBuilder jwksContent(String jwksContent) {
            this.jwksContent = jwksContent;
            return this;
        }

        /**
         * Builds and validates the IssuerConfig instance.
         * <p>
         * This method performs comprehensive validation of the configuration and creates the final
         * {@link IssuerConfig} instance. It ensures that all required fields are properly set
         * and that the configuration is internally consistent.
         * </p>
         * <p>
         * Validation includes:
         * <ul>
         *   <li><strong>JWKS Configuration:</strong> At least one JWKS loading method must be configured for enabled issuers</li>
         *   <li><strong>Issuer Identifier:</strong> Required for all enabled issuer configurations</li>
         *   <li><strong>Loader Identifier:</strong> An identifier set on the {@link HttpJwksLoaderConfig} must be
         *       identical to the issuer identifier; an absent one is propagated from the issuer identifier</li>
         *   <li><strong>Pre-built Well-Known Loader:</strong> A {@link JwksLoader} of type {@link JwksType#WELL_KNOWN}
         *       supplied via {@link #jwksLoader(JwksLoader)} must report the same issuer identifier</li>
         *   <li><strong>Audience per Kind:</strong> Access tokens and ID tokens each need an expected audience,
         *       from the list of the kind or from {@link #expectedAudience(String)}, unless
         *       {@link #audienceValidationDisabled(boolean)} is set</li>
         *   <li><strong>Shared Audience:</strong> Once a list per kind is set, a value expected of both kinds is
         *       refused unless {@link #sharedTokenAudienceAllowed(boolean)} is set</li>
         *   <li><strong>One Key Source:</strong> Exactly one of {@link #jwksLoader(JwksLoader)},
         *       {@link #httpJwksLoaderConfig(HttpJwksLoaderConfig)}, {@link #jwksFilePath(String)} and
         *       {@link #jwksContent(String)} is set</li>
         *   <li><strong>Blank Audience and Client ID:</strong> A blank value in {@link #expectedAudience(String)},
         *       in the list of a kind or in {@link #expectedClientId(String)} is refused: it matches no token</li>
         *   <li><strong>Required Claims:</strong> A name in {@link #accessTokenRequiredClaims(Set)} must not be blank</li>
         *   <li><strong>Null Element:</strong> None of the lists ({@link #expectedAudience(Set)}, the list of a
         *       kind, {@link #expectedClientId(Set)}, {@link #accessTokenRequiredClaims(Set)}) may hold
         *       {@code null}, and neither may a claim mapper or its claim name be {@code null}. This is the
         *       one check that runs for a disabled issuer as well</li>
         *   <li><strong>Clock Skew:</strong> A {@link #clockSkewSeconds(int)} above
         *       300 seconds is accepted and logged once as
         *       {@code TokenSheriff-179}</li>
         *   <li><strong>Expected Token Type:</strong> {@link #expectedTokenType(String)} must not name the type
         *       of another kind of token, nor hold a media type parameter, whitespace within the type or a character that is not printed</li>
         *   <li><strong>Algorithm Preferences:</strong> Initialized with secure defaults if not explicitly set</li>
         *   <li><strong>Claim Mappers:</strong> Initialized as empty map if not explicitly set</li>
         * </ul>
         * <p>
         * The method creates the {@link JwksLoader} of the one configured key source: the custom
         * {@link JwksLoader}, or an HTTP-based, a file-based or an in-memory loader.
         * <p>
         * A builder builds one {@code IssuerConfig}. The loader belongs to that configuration, so a second
         * call is refused instead of handing the key source of the first issuer to a second one: use a
         * new builder, and for an HTTP source a new {@link HttpJwksLoaderConfig}, for each issuer. A call
         * that failed with an {@link IllegalArgumentException} does not count, the builder can be
         * corrected and built.
         *
         * @return a fully configured and validated {@link IssuerConfig} instance
         * @throws IllegalArgumentException if the configuration is invalid or incomplete
         * @throws IllegalStateException    if this builder has built an {@code IssuerConfig} before
         */
        public IssuerConfig build() {
            if (built) {
                throw new IllegalStateException(
                        "This IssuerConfigBuilder has built an IssuerConfig already. A builder builds one issuer with one key source: a second build() would hand the key loader of the first issuer to the second. Use a new builder for each IssuerConfig.");
            }
            // The loader stays a local value: the builder keeps what the caller set and nothing it created
            JwksLoader builtLoader = jwksLoader;
            // If enabled, validate and create JwksLoader if needed
            if (enabled) {
                String configuredIssuer = validateConfiguration();
                requireNoNullElement(configuredIssuer);
                validateAudienceConfiguration(configuredIssuer);
                validateAccessTokenRequiredClaims(configuredIssuer);
                validateExpectedTokenType(configuredIssuer);
                // Last, so that a refused configuration leaves no loader behind
                builtLoader = createJwksLoaderIfNeeded(configuredIssuer);
                if (clockSkewSeconds > CLOCK_SKEW_WARN_THRESHOLD_SECONDS) {
                    // Configured, and escaped all the same, as every logged text is
                    LOGGER.warn(JWTValidationLogMessages.WARN.CLOCK_SKEW_LARGE,
                            ErrorTextSanitizer.sanitize(configuredIssuer), clockSkewSeconds,
                            CLOCK_SKEW_WARN_THRESHOLD_SECONDS);
                }
                warnOfRelaxedChecks(configuredIssuer);
                warnOfReplacedStandardMappers(configuredIssuer);
            } else {
                // The one check of a disabled issuer: its lists are copied below, and a copy fails on a
                // null element without naming the setting
                requireNoNullElement(issuerIdentifier != null ? issuerIdentifier : "unknown");
            }

            // Warn when the subject claim is made optional, for a disabled issuer as well
            if (claimSubOptional) {
                LOGGER.warn(JWTValidationLogMessages.WARN.CLAIM_SUB_OPTIONAL_WARNING, issuerIdentifier != null ? issuerIdentifier : "unknown");
            }

            IssuerConfig config = buildConfig(builtLoader);
            built = true;
            return config;
        }

        private IssuerConfig buildConfig(@Nullable JwksLoader builtLoader) {
            return new IssuerConfig(enabled, issuerIdentifier,
                    expectedAudience != null ? expectedAudience : Set.of(),
                    new TokenKindSettings(orEmpty(expectedAccessTokenAudience), orEmpty(expectedIdTokenAudience),
                            sharedTokenAudienceAllowed, orEmpty(accessTokenRequiredClaims)),
                    audienceValidationDisabled,
                    expectedClientId != null ? expectedClientId : Set.of(),
                    claimSubOptional, accessTokenAudienceOptional,
                    azpAudienceFallbackEnabled, clientIdFallbackEnabled, expectedTokenType,
                    dpopConfig, clockSkewSeconds, maxTokenAgeSeconds, algorithmPreferences,
                    claimMappers != null ? claimMappers : Map.of(), builtLoader);
        }

        private static Set<String> orEmpty(@Nullable Set<String> values) {
            return values != null ? values : Set.of();
        }

        /**
         * Validates the audience settings of an enabled issuer: every kind of token needs an expected
         * audience, and once a list per kind is set no value may be expected of both kinds.
         *
         * @param configuredIssuer the identifier of this issuer configuration
         * @throws IllegalArgumentException if a list holds a blank value, if a kind has no
         *                                  expected audience while audience validation is not
         *                                  disabled, or if a value is expected of both kinds while
         *                                  {@code sharedTokenAudienceAllowed} is not set
         */
        private void validateAudienceConfiguration(String configuredIssuer) {
            Set<String> general = orEmpty(expectedAudience);
            Set<String> ofAccessTokens = orEmpty(expectedAccessTokenAudience);
            Set<String> ofIdTokens = orEmpty(expectedIdTokenAudience);
            boolean accessTokensFallBack = ofAccessTokens.isEmpty();
            boolean idTokensFallBack = ofIdTokens.isEmpty();
            boolean listPerKind = !accessTokensFallBack || !idTokensFallBack;
            requireNoBlankValue(configuredIssuer, EXPECTED_ACCESS_TOKEN_AUDIENCE, ofAccessTokens);
            requireNoBlankValue(configuredIssuer, EXPECTED_ID_TOKEN_AUDIENCE, ofIdTokens);
            // A blank value matches no token, with or without a list per kind: an issuer whose only
            // audience is blank would pass the "audience is set" rule and refuse every token
            requireNoBlankValue(configuredIssuer, EXPECTED_AUDIENCE, general);
            if (orEmpty(expectedClientId).stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException(
                        "%s of issuer '%s' holds a blank value. Name each client id a token may carry in azp, or leave the list out."
                                .formatted(EXPECTED_CLIENT_ID, configuredIssuer));
            }

            if (general.isEmpty() && audienceValidationDisabled) {
                warnOfKindWithoutAudience(configuredIssuer, ofAccessTokens, ofIdTokens);
            } else if (general.isEmpty()) {
                requireListOfEveryKind(configuredIssuer, ofAccessTokens, ofIdTokens);
            }

            String settingOfAccessTokens = accessTokensFallBack ? EXPECTED_AUDIENCE : EXPECTED_ACCESS_TOKEN_AUDIENCE;
            String settingOfIdTokens = idTokensFallBack ? EXPECTED_AUDIENCE : EXPECTED_ID_TOKEN_AUDIENCE;
            SortedSet<String> shared = new TreeSet<>(accessTokensFallBack ? general : ofAccessTokens);
            shared.retainAll(idTokensFallBack ? general : ofIdTokens);
            if (sharedTokenAudienceAllowed) {
                LOGGER.warn(JWTValidationLogMessages.WARN.SHARED_TOKEN_AUDIENCE_ALLOWED, configuredIssuer, shared);
                return;
            }
            // expectedAudience alone applies to both kinds by definition and is not refused
            if (listPerKind && !shared.isEmpty()) {
                throw new IllegalArgumentException(
                        "The audience %s of issuer '%s' is expected of access tokens (%s) and of ID tokens (%s) alike, so a token of one kind passes the audience check of the other. Give each kind an audience of its own, or set sharedTokenAudienceAllowed(true) if the audience of the API is the client id."
                                .formatted(shared, configuredIssuer, settingOfAccessTokens, settingOfIdTokens));
            }
        }

        /**
         * One WARN per standard claim whose mapper this issuer replaces (VALIDATION-8.10): a custom
         * mapper for {@code aud} or {@code exp} decides what the checks read of that claim, and
         * nothing else says so above DEBUG.
         */
        private void warnOfReplacedStandardMappers(String configuredIssuer) {
            if (claimMappers == null) {
                return;
            }
            Set<String> read = new TreeSet<>(READ_BY_CHECKS_OUTSIDE_CLAIM_NAME);
            for (ClaimName standard : ClaimName.values()) {
                if (!MAPPED_BY_THE_APPLICATION.contains(standard)) {
                    read.add(standard.getName());
                }
            }
            for (String claim : read) {
                // Only a name the library defines is logged, and escaped all the same, as every logged text is
                if (claimMappers.containsKey(claim)) {
                    LOGGER.warn(JWTValidationLogMessages.WARN.STANDARD_CLAIM_MAPPER_REPLACED,
                            ErrorTextSanitizer.sanitize(configuredIssuer), ErrorTextSanitizer.sanitize(claim));
                }
            }
        }

        /**
         * One WARN per relaxed setting of this issuer, so that a check that is switched off shows at
         * start and not only in the configuration. The egress settings are read from the HTTP key
         * source; a loader the caller built carries its own.
         */
        private void warnOfRelaxedChecks(String configuredIssuer) {
            // Configured, and escaped all the same, as every logged text is
            String issuer = ErrorTextSanitizer.sanitize(configuredIssuer);
            if (audienceValidationDisabled) {
                LOGGER.warn(JWTValidationLogMessages.WARN.SECURITY_CHECK_RELAXED, issuer,
                        "audienceValidationDisabled=true", "the audience of a token is not checked without an expected audience");
            }
            if (httpJwksLoaderConfig == null) {
                return;
            }
            EgressPolicy egressPolicy = httpJwksLoaderConfig.getEgressPolicy();
            if (egressPolicy.isAllowLoopback()) {
                LOGGER.warn(JWTValidationLogMessages.WARN.SECURITY_CHECK_RELAXED, issuer,
                        "allowLoopbackEgress=true", "key and discovery endpoints on a loopback address are fetched");
            }
            if (!egressPolicy.getAllowedHosts().isEmpty()) {
                // Entries of the allow-list are configured, and validated as bare hosts when they are added
                String allowedHosts = "allowedEgressHost=" + new TreeSet<>(egressPolicy.getAllowedHosts());
                LOGGER.warn(JWTValidationLogMessages.WARN.SECURITY_CHECK_RELAXED, issuer, allowedHosts,
                        "the addresses of these hosts are not checked before a fetch");
            }
        }

        /**
         * A blank value matches no token, so a list that holds one only looks as if it were set.
         *
         * @throws IllegalArgumentException if the list holds a blank value
         */
        private static void requireNoBlankValue(String configuredIssuer, String setting, Set<String> values) {
            if (values.stream().anyMatch(String::isBlank)) {
                throw new IllegalArgumentException(
                        "%s of issuer '%s' holds a blank value. Name each audience a token may carry, or leave the list out."
                                .formatted(setting, configuredIssuer));
            }
        }

        /**
         * With {@code audienceValidationDisabled} and the list of one kind alone, the audience of the
         * other kind is not checked, which the list does not show: the log names it.
         */
        private static void warnOfKindWithoutAudience(String configuredIssuer, Set<String> ofAccessTokens,
                Set<String> ofIdTokens) {
            if (ofAccessTokens.isEmpty() == ofIdTokens.isEmpty()) {
                return;
            }
            if (ofAccessTokens.isEmpty()) {
                LOGGER.warn(JWTValidationLogMessages.WARN.AUDIENCE_OF_KIND_NOT_CHECKED, configuredIssuer,
                        ACCESS_TOKENS, EXPECTED_ID_TOKEN_AUDIENCE);
            } else {
                LOGGER.warn(JWTValidationLogMessages.WARN.AUDIENCE_OF_KIND_NOT_CHECKED, configuredIssuer,
                        ID_TOKENS, EXPECTED_ACCESS_TOKEN_AUDIENCE);
            }
        }

        /**
         * Without {@code expectedAudience}, each kind needs a list of its own.
         *
         * @throws IllegalArgumentException if a kind has none
         */
        private static void requireListOfEveryKind(String configuredIssuer, Set<String> ofAccessTokens,
                Set<String> ofIdTokens) {
            if (ofAccessTokens.isEmpty() && ofIdTokens.isEmpty()) {
                throw new IllegalArgumentException(
                        "expectedAudience must be non-empty for issuer '%s'. ".formatted(configuredIssuer)
                                + "Either configure expected audience values or set audienceValidationDisabled(true).");
            }
            if (ofAccessTokens.isEmpty()) {
                throw kindWithoutAudience(configuredIssuer, ACCESS_TOKENS, EXPECTED_ACCESS_TOKEN_AUDIENCE,
                        EXPECTED_ID_TOKEN_AUDIENCE);
            }
            if (ofIdTokens.isEmpty()) {
                throw kindWithoutAudience(configuredIssuer, ID_TOKENS, EXPECTED_ID_TOKEN_AUDIENCE,
                        EXPECTED_ACCESS_TOKEN_AUDIENCE);
            }
        }

        private static IllegalArgumentException kindWithoutAudience(String configuredIssuer, String kind,
                String ownSetting, String otherSetting) {
            return new IllegalArgumentException(
                    "No audience is expected of the %s of issuer '%s': %s is set, so set %s as well. An issuer that validates one kind of token only names its audience in expectedAudience alone."
                            .formatted(kind, configuredIssuer, otherSetting, ownSetting));
        }

        /**
         * @param configuredIssuer the identifier of this issuer configuration
         * @throws IllegalArgumentException if a name of a required claim is blank
         */
        private void validateAccessTokenRequiredClaims(String configuredIssuer) {
            for (String claimName : orEmpty(accessTokenRequiredClaims)) {
                if (claimName.isBlank()) {
                    throw new IllegalArgumentException(
                            "accessTokenRequiredClaims of issuer '%s' holds a blank claim name. Name each claim an access token must carry, such as scope or client_id."
                                    .formatted(configuredIssuer));
                }
            }
        }

        /**
         * A list that holds {@code null} is refused by name, before a check or a copy of it fails on the
         * element with a {@link NullPointerException} that names nothing.
         *
         * @param configuredIssuer the identifier of this issuer configuration
         * @throws IllegalArgumentException if a list holds a {@code null} element
         */
        private void requireNoNullElement(String configuredIssuer) {
            requireNoNullElement(configuredIssuer, EXPECTED_AUDIENCE, expectedAudience);
            requireNoNullElement(configuredIssuer, EXPECTED_ACCESS_TOKEN_AUDIENCE, expectedAccessTokenAudience);
            requireNoNullElement(configuredIssuer, EXPECTED_ID_TOKEN_AUDIENCE, expectedIdTokenAudience);
            requireNoNullElement(configuredIssuer, EXPECTED_CLIENT_ID, expectedClientId);
            requireNoNullElement(configuredIssuer, "accessTokenRequiredClaims", accessTokenRequiredClaims);
            if (claimMappers != null) {
                // Map.copyOf refuses a null key or value without naming the setting
                for (Map.Entry<String, ClaimMapper> entry : claimMappers.entrySet()) {
                    if (entry.getKey() == null || entry.getValue() == null) {
                        throw new IllegalArgumentException(
                                "claimMapper of issuer '%s' holds a null entry: claim name '%s', mapper %s. Name the claim and give it a mapper, or leave the entry out."
                                        .formatted(configuredIssuer, entry.getKey(),
                                                entry.getValue() == null ? "null" : "set"));
                    }
                }
            }
        }

        private static void requireNoNullElement(String configuredIssuer, String setting,
                @Nullable Set<String> values) {
            // The lists are LinkedHashSets, which answer contains(null); the immutable sets do not
            if (orEmpty(values).stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "%s of issuer '%s' holds a null element. Leave the element out, or name a value."
                                .formatted(setting, configuredIssuer));
            }
        }

        /**
         * An expected token type no access token can pass is refused: the type of another kind of token,
         * which {@link TokenHeaderValidator} refuses before it compares the expected type, and a value with
         * a media type parameter, which the "typ" of a token is compared with as a whole, and a value
         * with whitespace or a character that is not printed within it, such as U+00A0 or U+200B, which no
         * media type holds. A blank value is no setting, and whitespace around the value is not compared.
         *
         * @param configuredIssuer the identifier of this issuer configuration
         * @throws IllegalArgumentException if the expected token type names another kind of token, holds
         *                                  a media type parameter or holds whitespace or a character that is not printed
         */
        private void validateExpectedTokenType(String configuredIssuer) {
            String configuredType = expectedTokenType;
            if (configuredType == null || configuredType.isBlank()) {
                return;
            }
            if (TokenHeaderValidator.isRefusedOfAccessTokens(configuredType)) {
                throw new IllegalArgumentException(
                        "expectedTokenType '%s' of issuer '%s' names the type of another kind of token, which is refused for every access token, so no access token would pass. Name the type of the access tokens of the issuer, such as at+jwt, or leave the setting out."
                                .formatted(configuredType, configuredIssuer));
            }
            if (configuredType.contains(";")) {
                throw new IllegalArgumentException(
                        "expectedTokenType '%s' of issuer '%s' holds a media type parameter. The typ header of an access token is compared with the whole value, so a token typed without that parameter would be refused. Name the type alone, such as at+jwt."
                                .formatted(configuredType, configuredIssuer));
            }
            if (configuredType.strip().codePoints().anyMatch(IssuerConfigBuilder::isNotPrinted)) {
                throw new IllegalArgumentException(
                        "expectedTokenType '%s' of issuer '%s' holds whitespace or a character that is not printed. The typ header of an access token is compared with the whole value, so a token typed without that character would be refused. Name the type without it, such as at+jwt."
                                .formatted(configuredType, configuredIssuer));
            }
        }

        /** Whitespace and a space of any kind, a control character and a format character such as U+200B. */
        private static boolean isNotPrinted(int codePoint) {
            return Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)
                    || Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT;
        }

        /**
         * Validates the configuration of an enabled issuer.
         *
         * @return the validated, non-blank issuer identifier
         * @throws IllegalArgumentException if no JWKS source is configured or the identifier is missing
         */
        private String validateConfiguration() {
            // Validate that at least one JWKS loading method is configured
            List<String> keySources = new ArrayList<>();
            addIfSet(keySources, "jwksLoader", jwksLoader);
            addIfSet(keySources, "httpJwksLoaderConfig", httpJwksLoaderConfig);
            addIfSet(keySources, "jwksFilePath", jwksFilePath);
            addIfSet(keySources, "jwksContent", jwksContent);
            if (keySources.isEmpty()) {
                throw new IllegalArgumentException("""
                        No JwksLoader configuration is present for enabled issuer. \
                        One of httpJwksLoaderConfig, jwksFilePath, jwksContent, or a custom jwksLoader must be provided.""");
            }
            if (keySources.size() > 1) {
                // The first of them used to win in silence, so the keys in use were not the ones the
                // configuration showed last
                throw new IllegalArgumentException(
                        "More than one key source is configured for one issuer: %s. Configure exactly one of httpJwksLoaderConfig, jwksFilePath, jwksContent and jwksLoader."
                                .formatted(keySources));
            }

            // issuerIdentifier is required for every enabled configuration, regardless of
            // the JWKS loading method. Validator maps and caches are keyed by this value
            // before any (async) JWKS loading has completed, so it cannot be supplied by
            // well-known discovery.
            if (issuerIdentifier == null || issuerIdentifier.isBlank()) {
                throw new IllegalArgumentException("""
                        issuerIdentifier is required (non-blank) for enabled issuer configurations. \
                        For well-known discovery, set it to the issuer URL of the discovery document.""");
            }
            return issuerIdentifier;
        }

        private static void addIfSet(List<String> names, String name, @Nullable Object value) {
            if (value != null) {
                names.add(name);
            }
        }

        /**
         * Returns the loader of the one configured key source. A loader created here is not stored in
         * the builder.
         */
        private @Nullable JwksLoader createJwksLoaderIfNeeded(String configuredIssuer) {
            if (jwksLoader != null) {
                validatePreBuiltLoader(jwksLoader, configuredIssuer);
                return jwksLoader;
            }
            // SecurityEventCounter will be set later via initJWKSLoader()
            if (httpJwksLoaderConfig != null) {
                return JwksLoaderFactory.createHttpLoader(
                        propagateIssuerIdentifier(httpJwksLoaderConfig, configuredIssuer));
            }
            if (jwksFilePath != null) {
                return JwksLoaderFactory.createFileLoader(jwksFilePath);
            }
            return jwksContent != null ? JwksLoaderFactory.createInMemoryLoader(jwksContent) : null;
        }

        /**
         * Returns the loader configuration that carries the configured issuer identifier, so that the
         * issuer advertised by a discovery document is always compared with it.
         *
         * @param loaderConfig     the caller's loader configuration
         * @param configuredIssuer the identifier of this issuer configuration
         * @return {@code loaderConfig} itself when it already carries the identifier, otherwise a copy
         *         carrying it
         * @throws IllegalArgumentException if {@code loaderConfig} carries a different identifier
         */
        private static HttpJwksLoaderConfig propagateIssuerIdentifier(HttpJwksLoaderConfig loaderConfig,
                String configuredIssuer) {
            String loaderIssuer = loaderConfig.getIssuerIdentifier();
            if (loaderIssuer == null) {
                return loaderConfig.withIssuerIdentifier(configuredIssuer);
            }
            if (!loaderIssuer.equals(configuredIssuer)) {
                throw new IllegalArgumentException(
                        "The issuer identifier '%s' of the HttpJwksLoaderConfig differs from the issuer identifier '%s' of the IssuerConfig. Set it once on the IssuerConfig, or set the identical value on both."
                                .formatted(loaderIssuer, configuredIssuer));
            }
            return loaderConfig;
        }

        /**
         * Rejects a pre-built well-known loader that does not carry the configured issuer identifier,
         * because such a loader would skip the comparison with the issuer advertised by the discovery
         * document.
         *
         * @param loader           the pre-built loader
         * @param configuredIssuer the identifier of this issuer configuration
         * @throws IllegalArgumentException if the loader is of type {@link JwksType#WELL_KNOWN} and its
         *                                  identifier is missing or differs
         */
        private static void validatePreBuiltLoader(JwksLoader loader, String configuredIssuer) {
            if (loader.getJwksType() != JwksType.WELL_KNOWN) {
                return;
            }
            Optional<String> loaderIssuer = loader.getIssuerIdentifier();
            if (loaderIssuer.isEmpty() || !loaderIssuer.get().equals(configuredIssuer)) {
                throw new IllegalArgumentException(
                        "The pre-built WELL_KNOWN JwksLoader must carry the issuer identifier '%s' of the IssuerConfig, but carries '%s'. Without it the issuer advertised by the discovery document is not compared."
                                .formatted(configuredIssuer, loaderIssuer.orElse("none")));
            }
        }
    }

    /**
     * Constructor for the validated IssuerConfig.
     * This is called only by the builder after validation.
     */
    @SuppressWarnings("java:S107") // ok for private constructor
    private IssuerConfig(boolean enabled, @Nullable String issuerIdentifier, Set<String> expectedAudience,
            TokenKindSettings tokenKindSettings,
            boolean audienceValidationDisabled, Set<String> expectedClientId,
            boolean claimSubOptional, boolean accessTokenAudienceOptional,
            boolean azpAudienceFallbackEnabled, boolean clientIdFallbackEnabled, @Nullable String expectedTokenType,
            @Nullable DpopConfig dpopConfig, int clockSkewSeconds, @Nullable Integer maxTokenAgeSeconds,
            SignatureAlgorithmPreferences algorithmPreferences,
            Map<String, ClaimMapper> claimMappers, @Nullable JwksLoader jwksLoader) {
        this.enabled = enabled;
        this.issuerIdentifier = issuerIdentifier;
        this.expectedAudience = Set.copyOf(Objects.requireNonNull(expectedAudience, "expectedAudience must not be null (use Set.of() for empty)"));
        this.expectedAccessTokenAudience = Set.copyOf(tokenKindSettings.expectedAccessTokenAudience());
        this.expectedIdTokenAudience = Set.copyOf(tokenKindSettings.expectedIdTokenAudience());
        this.sharedTokenAudienceAllowed = tokenKindSettings.sharedTokenAudienceAllowed();
        this.accessTokenRequiredClaims = Set.copyOf(tokenKindSettings.accessTokenRequiredClaims());
        this.audienceValidationDisabled = audienceValidationDisabled;
        this.expectedClientId = Set.copyOf(Objects.requireNonNull(expectedClientId, "expectedClientId must not be null (use Set.of() for empty)"));
        this.claimSubOptional = claimSubOptional;
        this.accessTokenAudienceOptional = accessTokenAudienceOptional;
        this.azpAudienceFallbackEnabled = azpAudienceFallbackEnabled;
        this.clientIdFallbackEnabled = clientIdFallbackEnabled;
        this.expectedTokenType = expectedTokenType;
        this.dpopConfig = dpopConfig;
        this.clockSkewSeconds = clockSkewSeconds;
        this.maxTokenAgeSeconds = maxTokenAgeSeconds;
        this.algorithmPreferences = Objects.requireNonNull(algorithmPreferences, "algorithmPreferences must not be null");
        this.claimMappers = Map.copyOf(Objects.requireNonNull(claimMappers, "claimMappers must not be null (use Map.of() for empty)"));
        this.jwksLoader = jwksLoader;
    }

    /**
     * The settings that tell the kinds of token apart, as the builder hands them to the constructor.
     *
     * @param expectedAccessTokenAudience the audience values of an access token, empty for none of its own
     * @param expectedIdTokenAudience     the audience values of an ID token, empty for none of its own
     * @param sharedTokenAudienceAllowed  whether one value may be expected of both kinds
     * @param accessTokenRequiredClaims   the names of the claims an access token must carry
     */
    private record TokenKindSettings(Set<String> expectedAccessTokenAudience, Set<String> expectedIdTokenAudience,
    boolean sharedTokenAudienceAllowed, Set<String> accessTokenRequiredClaims) {
    }

}
