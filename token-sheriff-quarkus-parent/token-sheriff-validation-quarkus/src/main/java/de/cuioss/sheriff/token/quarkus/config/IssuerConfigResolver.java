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

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.quarkus.mapper.ClaimMapperRegistry;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.dpop.DpopConfig;
import de.cuioss.sheriff.token.validation.security.SignatureAlgorithmPreferences;
import de.cuioss.tools.logging.CuiLogger;
import org.eclipse.microprofile.config.Config;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.*;

import static de.cuioss.sheriff.token.quarkus.TokenSheriffQuarkusLogMessages.INFO;

/**
 * Resolver for creating {@link IssuerConfig} instances from Quarkus configuration properties.
 * <p>
 * This class handles the complex logic of discovering issuer configurations from properties,
 * validating mutual exclusivity constraints, and creating properly configured IssuerConfig instances.
 * It uses the template-based property key system for dynamic issuer configuration.
 * </p>
 * <p>
 * The resolver supports all JWKS source types:
 * <ul>
 *   <li>HTTP JWKS URL - Direct JWKS endpoint</li>
 *   <li>Well-known discovery - OpenID Connect discovery</li>
 *   <li>File path - Local JWKS file</li>
 *   <li>Inline content - JWKS content as string</li>
 * </ul>
 * <p>
 * Configuration validation is delegated to the underlying builders, ensuring consistency
 * with the core validation logic without duplication.
 * </p>
 *
 * @since 1.0
 */
public class IssuerConfigResolver {

    private static final CuiLogger LOGGER = new CuiLogger(IssuerConfigResolver.class);

    /**
     * Leaf keys that identify an environment-only issuer, derived from the issuer templates.
     */
    private static final List<String> ISSUER_ANCHOR_LEAF_KEYS = List.of(
            toLeafKey(JwtPropertyKeys.ISSUERS.DPOP_ENABLED),
            toLeafKey(JwtPropertyKeys.ISSUERS.ENABLED));

    private final Config config;
    private final RetryConfig retryConfig;
    private final @Nullable ClaimMapperRegistry claimMapperRegistry;
    private final @Nullable ParserConfig parserConfig;

    /**
     * Creates a new IssuerConfigResolver with the specified configuration, retry config,
     * claim mapper registry, and pre-initialized parser configuration.
     *
     * @param config the configuration instance to use for property resolution
     * @param retryConfig the retry configuration to use for HTTP operations
     * @param claimMapperRegistry the registry of CDI-discovered claim mappers, may be {@code null}
     * @param parserConfig the pre-initialized parser configuration, may be {@code null}
     */
    public IssuerConfigResolver(Config config, RetryConfig retryConfig,
            @Nullable ClaimMapperRegistry claimMapperRegistry, @Nullable ParserConfig parserConfig) {
        this.config = config;
        this.retryConfig = retryConfig;
        this.claimMapperRegistry = claimMapperRegistry;
        this.parserConfig = parserConfig;
    }

    /**
     * Resolves all enabled issuer configurations from properties.
     * <p>
     * This method discovers all configured issuers by scanning properties with the
     * issuer template pattern, validates each configuration, and creates IssuerConfig
     * instances using the appropriate builders.
     * </p>
     * <p>
     * Validation is performed by the underlying builders, ensuring that configuration
     * errors are caught early with appropriate error messages.
     * </p>
     *
     * @return list of valid, enabled IssuerConfig instances
     * @throws IllegalStateException if no enabled issuers are found or configuration is invalid
     */
   
    public List<IssuerConfig> resolveIssuerConfigs() {
        LOGGER.info(INFO.RESOLVING_ISSUER_CONFIGURATIONS);

        Set<String> issuerNames = discoverIssuerNames(config);
        if (issuerNames.isEmpty()) {
            throw new IllegalStateException("No issuer configurations found in properties");
        }

        List<IssuerConfig> enabledIssuers = new ArrayList<>();
        for (String issuerName : issuerNames) {
            LOGGER.debug("Resolving issuer configuration for %s", issuerName);
            if (isIssuerEnabled(config, issuerName)) {
                IssuerConfig issuerConfig = createIssuerConfig(issuerName);
                enabledIssuers.add(issuerConfig);
                LOGGER.info(INFO.RESOLVED_ISSUER_CONFIGURATION, issuerName);
            } else {
                LOGGER.debug("Skipping disabled issuer: %s", issuerName);
            }
        }

        if (enabledIssuers.isEmpty()) {
            throw new IllegalStateException("No enabled issuer configurations found");
        }

        LOGGER.info(INFO.RESOLVED_ENABLED_ISSUER_CONFIGURATIONS, enabledIssuers.size());
        return enabledIssuers;
    }

    /**
     * Probes whether the {@code sheriff.token.issuers.*} namespace yields at least one enabled issuer.
     * <p>
     * This reads only MicroProfile {@link Config} — it builds no {@link IssuerConfig} and touches no
     * CDI bean, so callers can ask "is the extension configured at all?" without triggering the
     * fail-fast behavior of {@link #resolveIssuerConfigs()}.
     * </p>
     *
     * @param config the configuration instance to probe
     * @return {@code true} if at least one discovered issuer is enabled, {@code false} otherwise
     */
    public static boolean hasEnabledIssuers(Config config) {
        return discoverIssuerNames(config).stream()
                .anyMatch(issuerName -> isIssuerEnabled(config, issuerName));
    }

    /**
     * Gives the names of the enabled entries of the {@code sheriff.token.issuers.*} namespace: the entries
     * {@link #resolveIssuerConfigs()} builds an {@link IssuerConfig} for.
     * <p>
     * Like {@link #hasEnabledIssuers(Config)} this reads only MicroProfile {@link Config}, so an extension
     * that checks the settings of an entry before the validator is built sees the same entries as the
     * validator, an entry that is configured through environment variables alone included.
     * </p>
     *
     * @param config the configuration instance to probe
     * @return the names of the enabled entries, in the order they are discovered; never {@code null}
     */
    public static Set<String> enabledIssuerNames(Config config) {
        Set<String> enabled = new LinkedHashSet<>();
        for (String issuerName : discoverIssuerNames(config)) {
            if (isIssuerEnabled(config, issuerName)) {
                enabled.add(issuerName);
            }
        }
        return enabled;
    }

    /**
     * Discovers all configured issuer names by scanning properties.
     * <p>
     * The result is the union of the dotted discovery
     * ({@code sheriff.token.issuers.<name>.*}) and the environment-variable discovery
     * ({@code SHERIFF_TOKEN_ISSUERS_<NAME>_ENABLED} or {@code SHERIFF_TOKEN_ISSUERS_<NAME>_DPOP_ENABLED}),
     * so an issuer configured only through environment variables is found as well. Dotted
     * names come first, in encounter order; an environment-only name is reconstructed in
     * lower case and is not reported again when it matches a dotted name.
     * {@link #resolveIssuerConfigs()}, {@link #hasEnabledIssuers(Config)} and
     * {@link #enabledIssuerNames(Config)} use this union.
     * </p>
     *
     * @param config the configuration instance to scan
     * @return set of discovered issuer names
     * @see ConfigValueParser#discoverEnvNameSegments(Config, String, List, java.util.Collection)
     */
    private static Set<String> discoverIssuerNames(Config config) {
        String issuersPrefix = JwtPropertyKeys.PREFIX + ".issuers.";
        Set<String> issuerNames = new LinkedHashSet<>(
                ConfigValueParser.discoverNameSegments(config, issuersPrefix));
        issuerNames.addAll(ConfigValueParser.discoverEnvNameSegments(
                config, issuersPrefix, ISSUER_ANCHOR_LEAF_KEYS, issuerNames));
        LOGGER.debug("Discovered issuer names: %s", issuerNames);
        return issuerNames;
    }

    private static String toLeafKey(String issuerTemplate) {
        return issuerTemplate.substring(JwtPropertyKeys.ISSUERS.BASE.length());
    }

    /**
     * Checks if an issuer is enabled in the configuration.
     *
     * @param config the configuration instance to read
     * @param issuerName the issuer name
     * @return true if the issuer is enabled, false otherwise
     */
    private static boolean isIssuerEnabled(Config config, String issuerName) {
        return ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.ENABLED.formatted(issuerName)).orElse(false); // Default to disabled — require explicit enabled=true
    }

    /**
     * Creates an IssuerConfig for the specified issuer name.
     * <p>
     * This method builds the IssuerConfig using the builder pattern, allowing
     * the builder to perform all validation logic. Configuration errors are
     * wrapped in more descriptive exceptions for Quarkus context.
     * </p>
     *
     * @param issuerName the issuer name
     * @return configured IssuerConfig instance
     * @throws IllegalArgumentException if configuration is invalid
     */
    private IssuerConfig createIssuerConfig(String issuerName) {
        IssuerConfig.IssuerConfigBuilder builder = IssuerConfig.builder()
                .enabled(true);

        // Configure core properties
        Optional<String> resolvedIssuerIdentifier = configureIssuerIdentifier(builder, issuerName);
        configureAudience(builder, issuerName);
        configureClientId(builder, issuerName);
        configureAlgorithmPreferences(builder, issuerName);
        configureClaimSubOptional(builder, issuerName);
        configureAccessTokenAudienceOptional(builder, issuerName);
        configureAccessTokenRequiredClaims(builder, issuerName);
        configureExpectedTokenType(builder, issuerName);
        configureClockSkew(builder, issuerName);
        configureMaxTokenAge(builder, issuerName);
        configureDpop(builder, issuerName);

        // Configure JWKS source (mutually exclusive)
        configureJwksSource(builder, issuerName, resolvedIssuerIdentifier);

        // Configure discovered claim mappers (applied globally to all issuers)
        configureDiscoveredClaimMappers(builder);

        // Let the builder validate and create the instance
        return builder.build();
    }

    /**
     * Configures the issuer identifier from properties.
     * <p>
     * The issuer identifier is required for every enabled issuer, including well-known discovery.
     * The requirement is enforced by the builder and by {@code createHttpJwksLoaderConfig}.
     * </p>
     */
    private Optional<String> configureIssuerIdentifier(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<String> issuerIdentifier = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(issuerName),
                String.class
        );

        if (issuerIdentifier.isPresent()) {
            builder.issuerIdentifier(issuerIdentifier.get());
            LOGGER.debug("Set issuer identifier for %s: %s", issuerName, issuerIdentifier.get());
        }
        return issuerIdentifier;
    }

    /**
     * Configures expected audience values from properties: the list for every kind of token, the
     * list per kind, and the switch that accepts one value for both kinds.
     */
    private void configureAudience(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        List<String> audiences = readCsv(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE, issuerName);
        if (!audiences.isEmpty()) {
            audiences.forEach(builder::expectedAudience);
            LOGGER.debug("Set expected audiences for %s: %s", issuerName, audiences);
        }

        List<String> accessTokenAudiences = readCsvWithValues(JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE,
                issuerName);
        if (!accessTokenAudiences.isEmpty()) {
            accessTokenAudiences.forEach(builder::expectedAccessTokenAudience);
            LOGGER.debug("Set expected access token audiences for %s: %s", issuerName, accessTokenAudiences);
        }

        List<String> idTokenAudiences = readCsvWithValues(JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE, issuerName);
        if (!idTokenAudiences.isEmpty()) {
            idTokenAudiences.forEach(builder::expectedIdTokenAudience);
            LOGGER.debug("Set expected ID token audiences for %s: %s", issuerName, idTokenAudiences);
        }

        Optional<Boolean> sharedTokenAudienceAllowed = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(issuerName));
        if (sharedTokenAudienceAllowed.isPresent()) {
            builder.sharedTokenAudienceAllowed(sharedTokenAudienceAllowed.get());
            LOGGER.debug("Set shared token audience allowed for %s: %s", issuerName, sharedTokenAudienceAllowed.get());
        }

        // Allow explicit opt-out of audience validation
        String disabledKey = JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(issuerName);
        Optional<Boolean> audienceValidationDisabled = ConfigValueParser.readBoolean(config, disabledKey);
        if (audienceValidationDisabled.orElse(false) && !audiences.isEmpty()) {
            // The list would still be applied: the two settings say the opposite of each other.
            throw new IllegalStateException(
                    ("Property '%s' is 'true' but '%s' names an audience, which is checked all the same. "
                            + "Remove one of the two.")
                            .formatted(disabledKey, JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(issuerName)));
        }
        audienceValidationDisabled.ifPresent(builder::audienceValidationDisabled);
    }

    /**
     * Configures the claims an access token must carry from properties.
     */
    private void configureAccessTokenRequiredClaims(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        List<String> requiredClaims = readCsvWithValues(JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS, issuerName);
        if (!requiredClaims.isEmpty()) {
            requiredClaims.forEach(builder::accessTokenRequiredClaim);
            LOGGER.debug("Set access token required claims for %s: %s", issuerName, requiredClaims);
        }
    }

    /**
     * @param keyTemplate the issuer property template
     * @param issuerName  the issuer name
     * @return the comma-separated values of the property, empty when it is not set
     */
    private List<String> readCsv(String keyTemplate, String issuerName) {
        return config.getOptionalValue(keyTemplate.formatted(issuerName), String.class)
                .map(ConfigValueParser::splitCsv)
                .orElseGet(List::of);
    }

    /**
     * Reads a list property that switches a check on. A property that is set and names no value, such as
     * {@code ", ,"}, would leave the check off without a trace, so it fails the start. An empty value does
     * not reach this method: MicroProfile Config reads it as not set.
     *
     * @param keyTemplate the issuer property template
     * @param issuerName  the issuer name
     * @return the comma-separated values of the property, empty when it is not set
     * @throws IllegalStateException if the property is set and names no value
     */
    private List<String> readCsvWithValues(String keyTemplate, String issuerName) {
        String key = keyTemplate.formatted(issuerName);
        Optional<String> configured = config.getOptionalValue(key, String.class);
        if (configured.isEmpty()) {
            return List.of();
        }
        List<String> values = ConfigValueParser.splitCsv(configured.get());
        if (values.isEmpty()) {
            throw new IllegalStateException(
                    "Property '%s' is set and names no value. Name at least one value, or remove the property."
                            .formatted(key));
        }
        return values;
    }

    /**
     * Configures expected client ID values from properties. A property that is set and names no client,
     * such as {@code ","}, would skip the {@code azp} check, so it fails the start.
     */
    private void configureClientId(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        List<String> clientIds = readCsvWithValues(JwtPropertyKeys.ISSUERS.EXPECTED_CLIENT_ID, issuerName);
        if (!clientIds.isEmpty()) {
            clientIds.forEach(builder::expectedClientId);
            LOGGER.debug("Set expected client IDs for %s: %s", issuerName, clientIds);
        }
    }

    /**
     * Configures algorithm preferences from properties.
     */
    private void configureAlgorithmPreferences(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<String> algorithmsString = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.ALGORITHM_PREFERENCES.formatted(issuerName),
                String.class
        );

        if (algorithmsString.isPresent()) {
            List<String> algorithms = ConfigValueParser.splitCsv(algorithmsString.get());

            SignatureAlgorithmPreferences preferences = new SignatureAlgorithmPreferences(algorithms);

            builder.algorithmPreferences(preferences);
            LOGGER.debug("Set algorithm preferences for %s: %s", issuerName, algorithms);
        }
    }

    /**
     * Configures claim subject optional flag from properties.
     */
    private void configureClaimSubOptional(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<Boolean> claimSubOptional = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.CLAIM_SUB_OPTIONAL.formatted(issuerName));

        if (claimSubOptional.isPresent()) {
            builder.claimSubOptional(claimSubOptional.get());
            LOGGER.debug("Set claim subject optional for %s: %s", issuerName, claimSubOptional.get());
        }
    }

    /**
     * Configures access token audience optional flag from properties.
     */
    private void configureAccessTokenAudienceOptional(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<Boolean> accessTokenAudienceOptional = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_AUDIENCE_OPTIONAL.formatted(issuerName));

        if (accessTokenAudienceOptional.isPresent()) {
            builder.accessTokenAudienceOptional(accessTokenAudienceOptional.get());
            LOGGER.debug("Set access token audience optional for %s: %s", issuerName, accessTokenAudienceOptional.get());
        }
    }

    /**
     * Configures the expected token type from properties.
     */
    private void configureExpectedTokenType(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<String> expectedTokenType = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.EXPECTED_TOKEN_TYPE.formatted(issuerName),
                String.class
        );

        if (expectedTokenType.isPresent()) {
            builder.expectedTokenType(expectedTokenType.get());
            LOGGER.debug("Set expected token type for %s: %s", issuerName, expectedTokenType.get());
        }
    }

    /**
     * Configures clock skew tolerance from properties.
     */
    private void configureClockSkew(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<Integer> clockSkewSeconds = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.CLOCK_SKEW_SECONDS.formatted(issuerName),
                Integer.class
        );

        if (clockSkewSeconds.isPresent()) {
            builder.clockSkewSeconds(clockSkewSeconds.get());
            LOGGER.debug("Set clock skew seconds for %s: %s", issuerName, clockSkewSeconds.get());
        }
    }

    /**
     * Configures maximum token age from properties.
     */
    private void configureMaxTokenAge(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        Optional<Integer> maxTokenAgeSeconds = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.MAX_TOKEN_AGE_SECONDS.formatted(issuerName),
                Integer.class
        );

        if (maxTokenAgeSeconds.isPresent()) {
            builder.maxTokenAgeSeconds(maxTokenAgeSeconds.get());
            LOGGER.debug("Set max token age seconds for %s: %s", issuerName, maxTokenAgeSeconds.get());
        }
    }

    /**
     * Configures DPoP (Demonstrating Proof of Possession) settings per RFC 9449.
     * <p>
     * DPoP is only activated when {@code dpop.enabled=true}. If any other
     * {@code dpop.*} sub-property is configured without {@code dpop.enabled=true},
     * an {@link IllegalStateException} is thrown at startup to prevent silently
     * disabled DPoP validation.
     * </p>
     *
     * @throws IllegalStateException if a dpop sub-property is configured while DPoP is not enabled
     */
    private void configureDpop(IssuerConfig.IssuerConfigBuilder builder, String issuerName) {
        boolean dpopEnabled = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.DPOP_ENABLED.formatted(issuerName)).orElse(false);

        if (!dpopEnabled) {
            validateNoOrphanedDpopProperties(issuerName);
            return;
        }

        DpopConfig.DpopConfigBuilder dpopBuilder = DpopConfig.builder();

        ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.DPOP_REQUIRED.formatted(issuerName)).ifPresent(dpopBuilder::required);

        config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.DPOP_PROOF_MAX_AGE_SECONDS.formatted(issuerName),
                Long.class
        ).ifPresent(dpopBuilder::proofMaxAgeSeconds);

        config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.DPOP_NONCE_CACHE_SIZE.formatted(issuerName),
                Integer.class
        ).ifPresent(dpopBuilder::nonceCacheSize);

        config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.DPOP_NONCE_CACHE_TTL_SECONDS.formatted(issuerName),
                Long.class
        ).ifPresent(dpopBuilder::nonceCacheTtlSeconds);

        var dpopConfig = dpopBuilder.build();
        builder.dpopConfig(dpopConfig);
        LOGGER.debug("Configured DPoP for %s: required=%s", issuerName,
                dpopConfig.isRequired());
    }

    /**
     * Fails fast when any {@code dpop.*} sub-property is configured while DPoP is
     * not enabled for the issuer. Without this check, such a configuration would
     * silently disable DPoP validation.
     * <p>
     * The sub-properties are checked in the order of
     * {@link JwtPropertyKeys.ISSUERS#DPOP_SUB_PROPERTIES}, the natural {@link String} sort of their
     * templates. When several of them are configured, the startup failure names only the first in that
     * order; for example, with both {@code dpop.required} and {@code dpop.proof-max-age-seconds} set,
     * it names {@code dpop.proof-max-age-seconds}.
     * </p>
     *
     * @param issuerName the issuer name
     * @throws IllegalStateException naming the offending property when a dpop sub-property is present,
     *                               the first in natural sort order of
     *                               {@link JwtPropertyKeys.ISSUERS#DPOP_SUB_PROPERTIES} when several are
     */
    private void validateNoOrphanedDpopProperties(String issuerName) {
        for (String template : JwtPropertyKeys.ISSUERS.DPOP_SUB_PROPERTIES) {
            String property = template.formatted(issuerName);
            if (config.getOptionalValue(property, String.class).isPresent()) {
                throw new IllegalStateException(
                        ("Property '%s' is configured but DPoP validation is not enabled for issuer '%s'. "
                                + "Set '%s' to 'true' to activate DPoP validation, or remove the dpop.* properties.")
                                .formatted(property, issuerName,
                                        JwtPropertyKeys.ISSUERS.DPOP_ENABLED.formatted(issuerName)));
            }
        }
    }

    /**
     * Configures the JWKS source for the issuer.
     * <p>
     * This method handles the mutually exclusive JWKS sources:
     * HTTP URL, well-known discovery, file path, and inline content.
     * More than one of them is refused, see {@link #refuseSeveralKeySources(String)}.
     * </p>
     */
    private void configureJwksSource(IssuerConfig.IssuerConfigBuilder builder, String issuerName, Optional<String> resolvedIssuerIdentifier) {
        // HTTP JWKS URL
        Optional<String> jwksUrl = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.JWKS_URL.formatted(issuerName),
                String.class
        );

        // Well-known discovery
        Optional<String> wellKnownUrl = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.WELL_KNOWN_URL.formatted(issuerName),
                String.class
        );

        // File path
        Optional<String> filePath = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.JWKS_FILE_PATH.formatted(issuerName),
                String.class
        );

        // Inline content
        Optional<String> content = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.JWKS_CONTENT.formatted(issuerName),
                String.class
        );

        refuseSeveralKeySources(issuerName);

        // Check for HTTP-based JWKS sources (mutually exclusive)
        if (jwksUrl.isPresent() || wellKnownUrl.isPresent()) {
            HttpJwksLoaderConfig httpConfig = createHttpJwksLoaderConfig(
                    issuerName,
                    jwksUrl.orElse(null),
                    wellKnownUrl.orElse(null),
                    resolvedIssuerIdentifier
            );
            builder.httpJwksLoaderConfig(httpConfig);

            if (jwksUrl.isPresent()) {
                LOGGER.debug("Configured HTTP JWKS URL for %s: %s", issuerName, jwksUrl.get());
            } else {
                LOGGER.debug("Configured well-known discovery for %s: %s", issuerName, wellKnownUrl.get());
            }

        } else {
            validateNoOrphanedHttpProperties(issuerName);
            if (filePath.isPresent()) {
                builder.jwksFilePath(filePath.get());
                LOGGER.debug("Configured JWKS file path for %s: %s", issuerName, filePath.get());
            } else if (content.isPresent()) {
                builder.jwksContent(content.get());
                LOGGER.debug("Configured inline JWKS content for %s", issuerName);
            }
        }
    }

    /**
     * Fails fast when an issuer names more than one source of its keys. Only one of them would be used,
     * and nothing would say which: an HTTP source won over a file, and a file over inline content.
     *
     * @param issuerName the issuer name
     * @throws IllegalStateException naming every key source that is set, when more than one is
     */
    private void refuseSeveralKeySources(String issuerName) {
        List<String> configured = JwtPropertyKeys.ISSUERS.KEY_SOURCES.stream()
                .map(template -> template.formatted(issuerName))
                .filter(property -> config.getOptionalValue(property, String.class).isPresent())
                .toList();
        if (configured.size() > 1) {
            throw new IllegalStateException(
                    "Issuer '%s' names more than one source of its keys: %s. Keep exactly one of them."
                            .formatted(issuerName, configured));
        }
    }

    /**
     * Fails fast when a property that only an HTTP-based JWKS loader honours is configured for an issuer
     * without HTTP JWKS loading. The properties checked are those of
     * {@link JwtPropertyKeys.ISSUERS#HTTP_ONLY_PROPERTIES}, the single definition of that set. Only an
     * HTTP-based loader refreshes its keys, so such a value would otherwise be silently ignored (ADR-0026).
     *
     * @param issuerName the issuer name
     * @throws IllegalStateException naming the first offending property that is present
     */
    private void validateNoOrphanedHttpProperties(String issuerName) {
        for (String template : JwtPropertyKeys.ISSUERS.HTTP_ONLY_PROPERTIES) {
            String property = template.formatted(issuerName);
            if (config.getOptionalValue(property, String.class).isPresent()) {
                throw new IllegalStateException(
                        ("Property '%s' is configured but issuer '%s' does not load its JWKS over HTTP. "
                                + "Configure '%s' or '%s', or remove the property.")
                                .formatted(property, issuerName,
                                        JwtPropertyKeys.ISSUERS.JWKS_URL.formatted(issuerName),
                                        JwtPropertyKeys.ISSUERS.WELL_KNOWN_URL.formatted(issuerName)));
            }
        }
    }

    /**
     * Maps the explicit egress host allow-list onto the loader configuration — needed to reach
     * Docker-internal service names (site-local bridge addresses) that {@code allow-loopback-egress}
     * does not cover.
     * <p>
     * Blank CSV elements are dropped by {@link ConfigValueParser#splitCsv(String)}. Every remaining
     * element must be a bare host without a port; the builder refuses any other entry, and that refusal
     * fails startup with the property named. The failure text never contains the refused entry.
     * </p>
     *
     * @throws IllegalStateException naming the property if an element is not a bare host
     */
    private void configureAllowedEgressHosts(HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder,
            String issuerName) {
        String property = JwtPropertyKeys.ISSUERS.ALLOWED_EGRESS_HOSTS.formatted(issuerName);
        config.getOptionalValue(property, String.class).ifPresent(hostsCsv -> {
            List<String> hosts = ConfigValueParser.splitCsv(hostsCsv);
            for (String host : hosts) {
                try {
                    builder.allowedEgressHost(host);
                } catch (IllegalArgumentException e) {
                    // The builder's refusal is a fixed text that never echoes the entry, so it may be chained.
                    throw new IllegalStateException(
                            "Property '%s' must list bare host names without a port, but an entry was refused"
                                    .formatted(property), e);
                }
            }
            if (!hosts.isEmpty()) {
                LOGGER.debug("Allow-listed egress hosts for %s: %s", issuerName, hosts);
            }
        });
    }

    /**
     * Maps the opt-in maximum key staleness onto the loader configuration.
     * <p>
     * The builder is only called when the property is present, so the default stays off: installed keys
     * are served while refreshes fail. A value that is not a whole number or not positive fails startup
     * with the property named.
     * </p>
     *
     * @throws IllegalStateException if the configured value is unparseable or not positive
     */
    private void configureMaxStaleness(HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder, String issuerName) {
        String property = JwtPropertyKeys.ISSUERS.MAX_STALENESS_SECONDS.formatted(issuerName);
        readPositiveSeconds(property).ifPresent(seconds -> {
            builder.maxStaleness(Duration.ofSeconds(seconds));
            LOGGER.debug("Set max key staleness for %s: %s seconds", issuerName, seconds);
        });
    }

    /**
     * Maps the opt-in unknown-{@code kid} refresh window onto the loader configuration.
     * <p>
     * The builder is only called when the property is present, so the default stays off: an unknown
     * {@code kid} never causes a fetch. Every misconfiguration fails startup with the property named:
     * a value that is not a whole number or not positive, a value outside the range the builder accepts
     * ({@link HttpJwksLoaderConfig#MIN_UNKNOWN_KID_REFRESH_WINDOW} to
     * {@link HttpJwksLoaderConfig#MAX_UNKNOWN_KID_REFRESH_WINDOW} inclusive), and the combination with a
     * configured refresh interval of {@code 0}, which disables the background refresh the window needs.
     * These are checked here, before the builder sees the value, so the failure names the Quarkus key
     * rather than the builder method.
     * </p>
     *
     * @throws IllegalStateException if the configured value is unparseable, not positive, outside the
     *                               accepted range, or combined with a refresh interval of {@code 0}
     */
    private void configureUnknownKidRefreshWindow(HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder,
            String issuerName) {
        String property = JwtPropertyKeys.ISSUERS.UNKNOWN_KID_REFRESH_WINDOW_SECONDS.formatted(issuerName);
        readPositiveSeconds(property).ifPresent(seconds -> {
            Duration window = Duration.ofSeconds(seconds);
            Duration min = HttpJwksLoaderConfig.MIN_UNKNOWN_KID_REFRESH_WINDOW;
            Duration max = HttpJwksLoaderConfig.MAX_UNKNOWN_KID_REFRESH_WINDOW;
            if (window.compareTo(min) < 0 || window.compareTo(max) > 0) {
                throw new IllegalStateException(
                        "Property '%s' must be between %s and %s seconds inclusive, but was %s"
                                .formatted(property, min.toSeconds(), max.toSeconds(), seconds));
            }
            String refreshProperty = JwtPropertyKeys.ISSUERS.REFRESH_INTERVAL_SECONDS.formatted(issuerName);
            if (config.getOptionalValue(refreshProperty, Integer.class).filter(interval -> interval == 0).isPresent()) {
                throw new IllegalStateException(
                        ("Property '%s' requires the background refresh, but '%s' is 0. "
                                + "Set a positive refresh interval, or remove '%s'.")
                                .formatted(property, refreshProperty, property));
            }
            builder.unknownKidRefreshWindow(window);
            LOGGER.debug("Set unknown-kid refresh window for %s: %s seconds", issuerName, seconds);
        });
    }

    /**
     * Maps the opt-in initial-load retry onto the loader configuration.
     * <p>
     * The builder is only called for an explicit {@code true}, so the default path keeps the builder
     * default (off). The value must be {@code true} or {@code false}, ignoring case and surrounding
     * whitespace; anything else fails startup with the property named rather than being read as
     * {@code false}.
     * </p>
     * <p>
     * The retries run on the loader's background refresh executor, so {@code true} combined with a
     * configured refresh interval of {@code 0} is refused at startup: {@link HttpJwksLoaderConfig}'s
     * builder rejects that combination with an {@link IllegalArgumentException} when
     * {@link #createHttpJwksLoaderConfig} builds the configuration (ADR-0030, ADR-0026). {@code false} is
     * accepted with any refresh interval, including {@code 0}, because it never reaches the builder.
     * </p>
     *
     * @throws IllegalStateException if the configured value is not a boolean
     */
    private void configureInitialLoadRetry(HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder,
            String issuerName) {
        String property = JwtPropertyKeys.ISSUERS.INITIAL_LOAD_RETRY.formatted(issuerName);
        if (ConfigValueParser.readBoolean(config, property).orElse(false)) {
            builder.initialLoadRetry(true);
            LOGGER.debug("Enabled initial-load retry for %s", issuerName);
        }
    }

    /**
     * Reads an optional property holding a positive whole number of seconds.
     *
     * @param property the fully qualified property name
     * @return the value, empty when the property is not set
     * @throws IllegalStateException naming the property if the value is unparseable or not positive
     */
    private Optional<Long> readPositiveSeconds(String property) {
        Optional<String> rawValue = config.getOptionalValue(property, String.class);
        if (rawValue.isEmpty()) {
            return Optional.empty();
        }
        long seconds;
        try {
            seconds = Long.parseLong(rawValue.get().trim());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(
                    "Property '%s' must be a positive whole number of seconds, but was '%s'"
                            .formatted(property, rawValue.get()), e);
        }
        if (seconds <= 0) {
            throw new IllegalStateException(
                    "Property '%s' must be a positive whole number of seconds, but was %s"
                            .formatted(property, seconds));
        }
        return Optional.of(seconds);
    }

    /**
     * Creates an HttpJwksLoaderConfig for HTTP-based JWKS loading.
     * <p>
     * Uses builder defaults for optional values, letting the builder handle validation.
     * </p>
     * <p>
     * Package-private rather than private so tests can assert the transport settings on the
     * returned configuration directly: {@link IssuerConfig} keeps no accessor for the
     * {@link HttpJwksLoaderConfig} it is built from, so the settings threaded in here are not
     * observable through {@link #resolveIssuerConfigs()}.
     * </p>
     *
     * @throws IllegalStateException    naming the property, for a misconfiguration this resolver checks
     *                                  itself, among them an unknown-{@code kid} refresh window combined with
     *                                  a refresh interval of {@code 0}
     * @throws IllegalArgumentException if {@link HttpJwksLoaderConfig}'s builder refuses the configuration,
     *                                  among them an initial-load retry of {@code true} combined with a
     *                                  refresh interval of {@code 0}
     */
    HttpJwksLoaderConfig createHttpJwksLoaderConfig(String issuerName, @Nullable String jwksUrl,
            @Nullable String wellKnownUrl, Optional<String> resolvedIssuerIdentifier) {
        HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder = HttpJwksLoaderConfig.builder();

        // Use the already-resolved issuer identifier (required for HTTP JWKS configuration)
        builder.issuerIdentifier(resolvedIssuerIdentifier.orElseThrow(() -> new IllegalStateException(
                "Issuer '%s' requires explicit 'issuer-identifier' when using HTTP JWKS or well-known discovery. Configure '%s' in application properties."
                        .formatted(issuerName, JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(issuerName)))));

        // Configure URLs - let the builder handle mutual exclusivity validation
        if (jwksUrl != null) {
            builder.jwksUrl(jwksUrl);
        }
        if (wellKnownUrl != null) {
            builder.wellKnownUrl(wellKnownUrl);
        }

        // Secure-by-default transport opt-ins (default false when unset).
        // The builder threads both flags into the internal WellKnownConfig (discovery fetch)
        // AND the JWKS HttpHandler / EgressPolicy (advertised jwks_uri), so a single opt-in
        // covers both the well-known discovery fetch and the JWKS URI.
        boolean allowInsecureHttp = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.ALLOW_INSECURE_HTTP.formatted(issuerName)).orElse(false);
        if (allowInsecureHttp) {
            builder.allowInsecureHttp(true);
            LOGGER.debug("Enabled cleartext HTTP for %s (allow-insecure-http=true)", issuerName);
        }

        // Inverted polarity relative to the opt-ins above: hostname verification is ON by default,
        // so this is an opt-OUT. Only an explicit "false" touches the builder — leaving it untouched
        // on the default path keeps the upstream HttpJwksLoaderConfigBuilder default authoritative.
        boolean verifyHostname = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.VERIFY_HOSTNAME.formatted(issuerName)).orElse(true);
        if (!verifyHostname) {
            builder.verifyHostname(false);
            LOGGER.debug("Disabled TLS hostname verification for %s (verify-hostname=false)", issuerName);
        }

        boolean allowLoopbackEgress = ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.ALLOW_LOOPBACK_EGRESS.formatted(issuerName)).orElse(false);
        if (allowLoopbackEgress) {
            builder.allowLoopbackEgress(true);
            LOGGER.debug("Enabled loopback egress for %s (allow-loopback-egress=true)", issuerName);
        }

        configureAllowedEgressHosts(builder, issuerName);

        // Configure HTTP timeouts (use builder defaults if not specified)
        config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.REFRESH_INTERVAL_SECONDS.formatted(issuerName),
                Integer.class
        ).ifPresent(builder::refreshIntervalSeconds);

        config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.CONNECT_TIMEOUT_SECONDS.formatted(issuerName),
                Integer.class
        ).ifPresent(builder::connectTimeoutSeconds);

        config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.READ_TIMEOUT_SECONDS.formatted(issuerName),
                Integer.class
        ).ifPresent(builder::readTimeoutSeconds);

        // Configure key rotation grace period (Issue #110)
        Optional<Integer> gracePeriodSeconds = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.KEY_ROTATION_GRACE_PERIOD_SECONDS.formatted(issuerName),
                Integer.class
        );
        if (gracePeriodSeconds.isPresent()) {
            builder.keyRotationGracePeriod(Duration.ofSeconds(gracePeriodSeconds.get()));
            LOGGER.debug("Set key rotation grace period for %s: %s seconds", issuerName, gracePeriodSeconds.get());
        }

        Optional<Integer> maxRetiredSets = config.getOptionalValue(
                JwtPropertyKeys.ISSUERS.MAX_RETIRED_KEY_SETS.formatted(issuerName),
                Integer.class
        );
        if (maxRetiredSets.isPresent()) {
            builder.maxRetiredKeySets(maxRetiredSets.get());
            LOGGER.debug("Set max retired key sets for %s: %s", issuerName, maxRetiredSets.get());
        }

        // Opt-in maximum key staleness (ADR-0017) - off unless the property is set
        configureMaxStaleness(builder, issuerName);

        // Opt-in unknown-kid refresh window and initial-load retry (ADR-0030) - off unless set
        configureUnknownKidRefreshWindow(builder, issuerName);
        configureInitialLoadRetry(builder, issuerName);

        // Set the retry configuration
        builder.retryConfig(retryConfig);

        // Forward pre-initialized ParserConfig if available
        if (parserConfig != null) {
            builder.parserConfig(parserConfig);
        }

        // Let the builder validate and create the instance
        return builder.build();
    }

    /**
     * Configures discovered claim mappers from the registry.
     * <p>
     * Adds all enabled CDI-discovered claim mappers to the issuer configuration.
     * These mappers are applied globally to all configured issuers.
     * </p>
     */
    private void configureDiscoveredClaimMappers(IssuerConfig.IssuerConfigBuilder builder) {
        if (claimMapperRegistry == null) {
            return;
        }
        for (String claimName : claimMapperRegistry.getRegisteredClaimNames()) {
            claimMapperRegistry.getMapper(claimName).ifPresent(mapper -> {
                builder.claimMapper(claimName, mapper);
                LOGGER.debug("Added discovered claim mapper for claim: %s", claimName);
            });
        }
    }
}
