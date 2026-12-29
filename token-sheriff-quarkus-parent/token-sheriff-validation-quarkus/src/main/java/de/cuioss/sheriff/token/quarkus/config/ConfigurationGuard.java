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

import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.SmallRyeConfig;
import lombok.experimental.UtilityClass;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.config.spi.ConfigSource;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.*;

/**
 * Refuses, when the application starts, a configuration the extension would otherwise read differently
 * from what was written.
 * <ul>
 *   <li><strong>Unknown key.</strong> A property below {@code sheriff.token.} that names no key of the
 *       extension, such as {@code dpop.requird} for {@code dpop.required}, is read by nobody: the check
 *       it was meant to switch on stays off. Every key the extension reads is listed in
 *       {@link #GLOBAL_KEYS}, {@link #ISSUER_KEYS} and the {@code path} of a
 *       {@value JwtPropertyKeys.JWE#MULTI_KEY_PREFIX}{@code <kid>} entry. A key that a later change adds
 *       to {@link JwtPropertyKeys} is added here as well; a test compares the two.</li>
 *   <li><strong>Quoted name.</strong> The name of an issuer and the id of a decryption key are one
 *       segment of the property name and hold no dot. A quoted segment, as in
 *       {@code sheriff.token.issuers."idp.example".enabled}, is not supported: it was cut at the first
 *       dot, and the issuer was dropped.</li>
 *   <li><strong>Boolean.</strong> Every boolean of the extension is {@code true} or {@code false}
 *       ({@link ConfigValueParser#readBoolean(Config, String)}). The ones a bean reads only when it is
 *       first used are read here, so a mistyped value stops the start and not the first request.</li>
 * </ul>
 * <p>
 * A key given as an environment variable ({@code SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS}) can reach the list of
 * property names with a dot in place of every dash ({@code sheriff.token.retry.max.attempts}). Such a name
 * is accepted when a variable of that spelling exists and the name, read that way, is a known key. The
 * variables are those of the process and those of every configuration source that spells its names like
 * the environment ({@link EnvConfigSource}): SmallRye reads a {@code .env} file with such a source. A
 * variable of a profile ({@code _PROD_SHERIFF_TOKEN_RETRY_MAX_ATTEMPTS}) is listed without the profile
 * while that profile is active, and is accepted in the same way; a variable of a profile that is not active
 * vouches for no name. A variable below {@code SHERIFF_TOKEN_}
 * that names no key is refused like any other unknown key, wherever it is set.
 * </p>
 * <p>
 * A source that keeps the names of its entries as they are, as the one for a directory of secret files
 * does, lists no dotted name: nothing of it is refused wrongly, and nothing of it is checked.
 * </p>
 *
 * @since 1.0
 */
@UtilityClass
public final class ConfigurationGuard {

    private static final String NAMESPACE = JwtPropertyKeys.PREFIX + ".";

    private static final String ISSUERS_PREFIX = JwtPropertyKeys.PREFIX + ".issuers.";

    private static final String MULTI_KEY_PATH_LEAF = "path";

    /** The keys that are no part of an issuer and of no list of decryption keys. */
    public static final Set<String> GLOBAL_KEYS = Set.of(
            JwtPropertyKeys.PARSER.MAX_TOKEN_SIZE,
            JwtPropertyKeys.PARSER.MAX_PAYLOAD_SIZE,
            JwtPropertyKeys.PARSER.MAX_STRING_LENGTH,
            JwtPropertyKeys.TOKEN.HEADER,
            JwtPropertyKeys.TOKEN.COOKIE_NAME,
            JwtPropertyKeys.DPOP.PUBLIC_ORIGIN,
            JwtPropertyKeys.KEYCLOAK.DEFAULT_ROLES_MAPPER_ENABLED,
            JwtPropertyKeys.KEYCLOAK.DEFAULT_GROUPS_MAPPER_ENABLED,
            JwtPropertyKeys.HEALTH.JWKS.CACHE_SECONDS,
            JwtPropertyKeys.HEALTH.JWKS.REPORT_EXTERNAL_VALIDATOR,
            JwtPropertyKeys.HEALTH.JWKS.DISCLOSE_ISSUER,
            JwtPropertyKeys.METRICS_COLLECTION_INTERVAL,
            JwtPropertyKeys.JWE.DECRYPTION_KEY_PATH,
            JwtPropertyKeys.JWE.DECRYPTION_KEY_ID,
            JwtPropertyKeys.JWE.KEYSTORE_PATH,
            JwtPropertyKeys.JWE.KEYSTORE_PASSWORD,
            JwtPropertyKeys.JWE.KEY_ALIAS,
            JwtPropertyKeys.JWE.KEY_PASSWORD,
            JwtPropertyKeys.JWE.DEFAULT_KEY_ID,
            JwtPropertyKeys.JWE.KEY_MANAGEMENT_ALGORITHMS,
            JwtPropertyKeys.JWE.CONTENT_ENCRYPTION_ALGORITHMS,
            JwtPropertyKeys.JWE.MAX_ENCRYPTED_TOKEN_SIZE,
            JwtPropertyKeys.RETRY.ENABLED,
            JwtPropertyKeys.RETRY.MAX_ATTEMPTS,
            JwtPropertyKeys.RETRY.INITIAL_DELAY_MS,
            JwtPropertyKeys.RETRY.MAX_DELAY_MS,
            JwtPropertyKeys.RETRY.BACKOFF_MULTIPLIER,
            JwtPropertyKeys.RETRY.JITTER_FACTOR,
            JwtPropertyKeys.CACHE.MAX_SIZE,
            JwtPropertyKeys.CACHE.EVICTION_INTERVAL_SECONDS);

    /** The key templates of an issuer, each with {@code %s} for the name of the issuer. */
    public static final Set<String> ISSUER_KEYS = Set.of(
            JwtPropertyKeys.ISSUERS.ENABLED,
            JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER,
            JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE,
            JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE,
            JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE,
            JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED,
            JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS,
            JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED,
            JwtPropertyKeys.ISSUERS.EXPECTED_CLIENT_ID,
            JwtPropertyKeys.ISSUERS.ALGORITHM_PREFERENCES,
            JwtPropertyKeys.ISSUERS.CLAIM_SUB_OPTIONAL,
            JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_AUDIENCE_OPTIONAL,
            JwtPropertyKeys.ISSUERS.EXPECTED_TOKEN_TYPE,
            JwtPropertyKeys.ISSUERS.CLOCK_SKEW_SECONDS,
            JwtPropertyKeys.ISSUERS.MAX_TOKEN_AGE_SECONDS,
            JwtPropertyKeys.ISSUERS.DPOP_ENABLED,
            JwtPropertyKeys.ISSUERS.DPOP_REQUIRED,
            JwtPropertyKeys.ISSUERS.DPOP_PROOF_MAX_AGE_SECONDS,
            JwtPropertyKeys.ISSUERS.DPOP_NONCE_CACHE_SIZE,
            JwtPropertyKeys.ISSUERS.DPOP_NONCE_CACHE_TTL_SECONDS,
            JwtPropertyKeys.ISSUERS.JWKS_URL,
            JwtPropertyKeys.ISSUERS.WELL_KNOWN_URL,
            JwtPropertyKeys.ISSUERS.JWKS_FILE_PATH,
            JwtPropertyKeys.ISSUERS.JWKS_CONTENT,
            JwtPropertyKeys.ISSUERS.REFRESH_INTERVAL_SECONDS,
            JwtPropertyKeys.ISSUERS.MAX_STALENESS_SECONDS,
            JwtPropertyKeys.ISSUERS.UNKNOWN_KID_REFRESH_WINDOW_SECONDS,
            JwtPropertyKeys.ISSUERS.INITIAL_LOAD_RETRY,
            JwtPropertyKeys.ISSUERS.CONNECT_TIMEOUT_SECONDS,
            JwtPropertyKeys.ISSUERS.READ_TIMEOUT_SECONDS,
            JwtPropertyKeys.ISSUERS.KEY_ROTATION_GRACE_PERIOD_SECONDS,
            JwtPropertyKeys.ISSUERS.MAX_RETIRED_KEY_SETS,
            JwtPropertyKeys.ISSUERS.ALLOW_INSECURE_HTTP,
            JwtPropertyKeys.ISSUERS.VERIFY_HOSTNAME,
            JwtPropertyKeys.ISSUERS.ALLOW_LOOPBACK_EGRESS,
            JwtPropertyKeys.ISSUERS.ALLOWED_EGRESS_HOSTS);

    /**
     * The booleans that a bean reads only when it is first used, or that the container converts: they
     * are read at the start so that a mistyped value is refused there.
     */
    private static final List<String> BOOLEANS_READ_LATE = List.of(
            JwtPropertyKeys.KEYCLOAK.DEFAULT_ROLES_MAPPER_ENABLED,
            JwtPropertyKeys.KEYCLOAK.DEFAULT_GROUPS_MAPPER_ENABLED,
            JwtPropertyKeys.HEALTH.JWKS.REPORT_EXTERNAL_VALIDATOR,
            JwtPropertyKeys.HEALTH.JWKS.DISCLOSE_ISSUER,
            JwtPropertyKeys.RETRY.ENABLED,
            JwtPropertyKeys.ACCESSLOG.ENABLED);

    private static final Set<String> ISSUER_LEAF_KEYS = issuerLeafKeys();

    /**
     * Checks the configuration and refuses what the class comment names.
     *
     * @param config the configuration of the application
     * @throws IllegalStateException naming the properties, for an unknown key, a quoted name segment or
     *                               a boolean that is neither {@code true} nor {@code false}
     */
    public static void check(Config config) {
        Set<String> variables = new TreeSet<>(System.getenv().keySet());
        for (ConfigSource source : config.getConfigSources()) {
            if (source instanceof EnvConfigSource) {
                variables.addAll(source.getPropertyNames());
            }
        }
        List<String> profiles = config instanceof SmallRyeConfig smallRye ? smallRye.getProfiles() : List.of();
        check(config, withoutActiveProfile(variables, profiles));
    }

    /**
     * Adds, for each variable of an active profile ({@code _PROD_SHERIFF_TOKEN_...}), its spelling without
     * the profile: the configuration lists it that way while the profile is active. A variable of another
     * profile, or with any other text before the namespace, adds nothing: it sets no key of the extension.
     */
    private static Set<String> withoutActiveProfile(Set<String> variables, List<String> profiles) {
        Set<String> spellings = new TreeSet<>(variables);
        for (String profile : profiles) {
            String prefix = "." + canonical(profile) + ".";
            variables.stream().map(ConfigurationGuard::canonical)
                    .filter(spelling -> spelling.startsWith(prefix + NAMESPACE))
                    .forEach(spelling -> spellings.add(spelling.substring(prefix.length())));
        }
        return spellings;
    }

    /**
     * {@link #check(Config)} with the names of the environment variables given.
     *
     * @param config               the configuration of the application
     * @param environmentVariables the names of the variables of the environment, and of every other source
     *                             that spells its names like the environment
     */
    static void check(Config config, Set<String> environmentVariables) {
        Set<String> environmentSpellings = new TreeSet<>();
        for (String variable : environmentVariables) {
            environmentSpellings.add(canonical(variable));
        }
        Set<String> quoted = new TreeSet<>();
        Set<String> unknown = new TreeSet<>();
        Set<String> issuerNames = new TreeSet<>();
        for (String name : config.getPropertyNames()) {
            if (!name.startsWith(NAMESPACE)) {
                continue;
            }
            if (name.indexOf('"') >= 0) {
                quoted.add(name);
            } else if (!isKnown(name, issuerNames) && !(environmentSpellings.contains(canonical(name))
                    && isKnownInEnvironmentSpelling(canonical(name)))) {
                unknown.add(name);
            }
        }
        if (!quoted.isEmpty()) {
            throw new IllegalStateException("Token-Sheriff " + propertyOrProperties(quoted) + quoted
                    + " with a quoted name segment. The name of an issuer and the id of a decryption key are"
                    + " one segment without a dot and without quotes. Rename it; the identifier of the issuer"
                    + " is set with 'issuer-identifier'.");
        }
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("Unknown Token-Sheriff " + propertyOrProperties(unknown) + unknown
                    + ". The extension knows no such key, so the value would be ignored."
                    + " Correct the spelling or remove it.");
        }
        BOOLEANS_READ_LATE.forEach(key -> ConfigValueParser.readBoolean(config, key));
        config.getOptionalValue(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN, String.class)
                .ifPresent(ConfigurationGuard::checkedPublicOrigin);
        for (String issuerName : issuerNames) {
            ConfigValueParser.readBoolean(config, JwtPropertyKeys.ISSUERS.ENABLED.formatted(issuerName));
        }
    }

    /**
     * Checks a value of {@link JwtPropertyKeys.DPOP#PUBLIC_ORIGIN}: {@code http} or {@code https}, a host,
     * an optional port from 1 to 65535, and nothing else. Surrounding blanks and one trailing slash are dropped.
     *
     * @param configured the value of the property
     * @return the origin without a trailing slash, or empty for a blank value
     * @throws IllegalStateException if the value is no origin. The message names the property and not the
     *                               value, which may hold user information.
     */
    public static Optional<String> checkedPublicOrigin(String configured) {
        String trimmed = configured.trim();
        if (trimmed.isEmpty()) {
            return Optional.empty();
        }
        String origin = trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
        if (!isOrigin(origin)) {
            throw new IllegalStateException(
                    "Invalid value for property '%s'. Expected an origin such as 'https://api.example.com' or 'https://api.example.com:8443', without user information, path, query or fragment."
                            .formatted(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN));
        }
        return Optional.of(origin);
    }

    private static boolean isOrigin(String origin) {
        URI parsed;
        try {
            parsed = new URI(origin);
        } catch (URISyntaxException _) {
            return false;
        }
        boolean web = "https".equalsIgnoreCase(parsed.getScheme()) || "http".equalsIgnoreCase(parsed.getScheme());
        boolean pathless = parsed.getRawPath() == null || parsed.getRawPath().isEmpty();
        // -1 stands for no port; port 0 is one no request arrives at, so no proof could match it
        boolean portInRange = parsed.getPort() == -1 || parsed.getPort() >= 1 && parsed.getPort() <= 65_535;
        return web && parsed.getHost() != null && portInRange && parsed.getRawUserInfo() == null && pathless
                && parsed.getRawQuery() == null && parsed.getRawFragment() == null;
    }

    private static boolean isKnown(String name, Set<String> issuerNames) {
        if (name.startsWith(ISSUERS_PREFIX)) {
            String remainder = name.substring(ISSUERS_PREFIX.length());
            int firstDot = remainder.indexOf('.');
            if (firstDot <= 0 || !ISSUER_LEAF_KEYS.contains(remainder.substring(firstDot + 1))) {
                return false;
            }
            issuerNames.add(remainder.substring(0, firstDot));
            return true;
        }
        if (name.startsWith(JwtPropertyKeys.JWE.MULTI_KEY_PREFIX)) {
            String remainder = name.substring(JwtPropertyKeys.JWE.MULTI_KEY_PREFIX.length());
            int firstDot = remainder.indexOf('.');
            return firstDot > 0 && MULTI_KEY_PATH_LEAF.equals(remainder.substring(firstDot + 1));
        }
        return GLOBAL_KEYS.contains(name);
    }

    /** A name in lower case with a dot for every other character than a letter or a digit. */
    private static String canonical(String name) {
        StringBuilder canonical = new StringBuilder(name.length());
        for (char character : name.toLowerCase(Locale.ROOT).toCharArray()) {
            boolean kept = character >= 'a' && character <= 'z' || character >= '0' && character <= '9';
            canonical.append(kept ? character : '.');
        }
        return canonical.toString();
    }

    /**
     * Whether a name in the spelling of {@link #canonical(String)} is a known key in that spelling. The
     * name of an issuer and the id of a decryption key may hold a dot there, where the variable held an
     * underscore.
     */
    private static boolean isKnownInEnvironmentSpelling(String name) {
        if (name.startsWith(ISSUERS_PREFIX)) {
            return endsWithLeaf(name.substring(ISSUERS_PREFIX.length()), ISSUER_LEAF_KEYS);
        }
        String multiKeyPrefix = canonical(JwtPropertyKeys.JWE.MULTI_KEY_PREFIX);
        if (name.startsWith(multiKeyPrefix)) {
            return endsWithLeaf(name.substring(multiKeyPrefix.length()), Set.of(MULTI_KEY_PATH_LEAF));
        }
        return GLOBAL_KEYS.stream().map(ConfigurationGuard::canonical).anyMatch(name::equals);
    }

    private static boolean endsWithLeaf(String remainder, Set<String> leafKeys) {
        for (String leafKey : leafKeys) {
            String suffix = "." + canonical(leafKey);
            if (remainder.length() > suffix.length() && remainder.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static Set<String> issuerLeafKeys() {
        Set<String> leafKeys = new TreeSet<>();
        for (String template : ISSUER_KEYS) {
            leafKeys.add(template.substring(JwtPropertyKeys.ISSUERS.BASE.length()));
        }
        return Set.copyOf(leafKeys);
    }

    private static String propertyOrProperties(Set<String> names) {
        return names.size() == 1 ? "property " : "properties ";
    }
}
