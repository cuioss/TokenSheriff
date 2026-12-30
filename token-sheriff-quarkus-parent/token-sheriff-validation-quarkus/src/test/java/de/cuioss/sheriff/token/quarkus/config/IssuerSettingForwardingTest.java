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
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.JwksType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.ISSUERS;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Pins that every setting of an issuer reaches the configuration the validator works with.
 * <p>
 * Each row of {@link #settings()} names one key of {@link ISSUERS}, a value that differs from the default
 * and where that value is read back. The setting is resolved with the key and without it: with it the
 * value is the one of the row, without it another one, so the key is what carried it. A forwarding line
 * removed from {@link IssuerConfigResolver} fails the row of its key.
 * <p>
 * {@link #shouldHoldRowForEverySetting()} compares the rows with the constants of {@link ISSUERS}, so a new
 * key without a row fails as well. The base keys and the lists of the class are no settings.
 */
@DisplayName("Every issuer setting is forwarded")
class IssuerSettingForwardingTest {

    private static final String ISSUER = "forwarded";
    private static final String IDENTIFIER = "https://forwarded.example.com";
    private static final String JWKS = """
            {"keys":[{"kty":"RSA","use":"sig","kid":"forwarded-key","alg":"RS256","n":"0vx7agoebGcQSuuPiLJXZptN9nndrQmbXEps2aiAFbWhM78LhWx4cbbfAAtVT86zwu1RK7aPFFxuhDR1L6tSoc_BJECPebWKRXjBZCiFV4n3oknjhMstn64tZ_2W-5JsGY4Hc5n9yBXArwl93lqt7_RN5w6Cf0h4QyQ5v-65YGjQR0_FDW2QvzqY368QQMicAtaSqzs8KJZgnYb9c7d0zgdAZHzu6qMQvRL5hajrn1n91CbOpbISD08qNLyrdkt-bFTWhAI4vMQFh6WeZu0fM4lFd2NcRwr3XPksINHaQ-G_xBniIqbw0Ls1jF44-csFCur-kEgU8awapJzKnqDKgw","e":"AQAB"}]}""";

    /**
     * One setting: its key, the value given, the other settings the issuer needs, and where the value is read.
     *
     * @param key      the key template of {@link ISSUERS}
     * @param value    the value given, never the default
     * @param others   the settings beside it, by key template
     * @param observed reads the forwarded value from the resolved settings
     * @param expected what {@code observed} returns when the key is forwarded
     */
    record Setting(String key, String value, Map<String, String> others, Function<Map<String, String>, Object> observed,
            Object expected) {

        @Override
        public String toString() {
            return key.formatted("*");
        }
    }

    static List<Setting> settings() {
        Map<String, String> content = Map.of(ISSUERS.ENABLED, "true", ISSUERS.ISSUER_IDENTIFIER, IDENTIFIER,
                ISSUERS.JWKS_CONTENT, JWKS, ISSUERS.AUDIENCE_VALIDATION_DISABLED, "true");
        Map<String, String> http = without(with(content, ISSUERS.JWKS_URL, IDENTIFIER + "/jwks"), ISSUERS.JWKS_CONTENT);
        Map<String, String> dpop = with(content, ISSUERS.DPOP_ENABLED, "true");
        Map<String, String> noSource = without(content, ISSUERS.JWKS_CONTENT);
        Map<String, String> noAudience = without(content, ISSUERS.AUDIENCE_VALIDATION_DISABLED);

        return List.of(
                new Setting(ISSUERS.ENABLED, "true", without(content, ISSUERS.ENABLED),
                        issuer(IssuerConfig::isEnabled), true),
                new Setting(ISSUERS.ISSUER_IDENTIFIER, IDENTIFIER, without(content, ISSUERS.ISSUER_IDENTIFIER),
                        issuer(IssuerConfig::getIssuerIdentifier), IDENTIFIER),
                new Setting(ISSUERS.EXPECTED_AUDIENCE, "api-one,api-two", noAudience,
                        issuer(IssuerConfig::getExpectedAudience), Set.of("api-one", "api-two")),
                new Setting(ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE, "api-access",
                        with(noAudience, ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE, "client"),
                        issuer(IssuerConfig::getExpectedAccessTokenAudience), Set.of("api-access")),
                new Setting(ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE, "client-id",
                        with(noAudience, ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE, "api"),
                        issuer(IssuerConfig::getExpectedIdTokenAudience), Set.of("client-id")),
                new Setting(ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED, "true", content,
                        issuer(IssuerConfig::isSharedTokenAudienceAllowed), true),
                new Setting(ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS, "tenant,region", content,
                        issuer(IssuerConfig::getAccessTokenRequiredClaims), Set.of("tenant", "region")),
                new Setting(ISSUERS.AUDIENCE_VALIDATION_DISABLED, "true", noAudience,
                        issuer(IssuerConfig::isAudienceValidationDisabled), true),
                new Setting(ISSUERS.EXPECTED_CLIENT_ID, "client-a,client-b", content,
                        issuer(IssuerConfig::getExpectedClientId), Set.of("client-a", "client-b")),
                new Setting(ISSUERS.ALGORITHM_PREFERENCES, "ES256,RS256", content,
                        issuer(config -> config.getAlgorithmPreferences().getPreferredAlgorithms()),
                        List.of("ES256", "RS256")),
                new Setting(ISSUERS.CLAIM_SUB_OPTIONAL, "true", content,
                        issuer(IssuerConfig::isClaimSubOptional), true),
                new Setting(ISSUERS.ACCESS_TOKEN_AUDIENCE_OPTIONAL, "true", content,
                        issuer(IssuerConfig::isAccessTokenAudienceOptional), true),
                new Setting(ISSUERS.EXPECTED_TOKEN_TYPE, "at+jwt", content,
                        issuer(IssuerConfig::getExpectedTokenType), "at+jwt"),
                new Setting(ISSUERS.CLOCK_SKEW_SECONDS, "17", content,
                        issuer(IssuerConfig::getClockSkewSeconds), 17),
                new Setting(ISSUERS.MAX_TOKEN_AGE_SECONDS, "900", content,
                        issuer(IssuerConfig::getMaxTokenAgeSeconds), 900),

                new Setting(ISSUERS.DPOP_ENABLED, "true", content,
                        issuer(config -> config.getDpopConfig() != null), true),
                new Setting(ISSUERS.DPOP_REQUIRED, "true", dpop,
                        issuer(config -> config.getDpopConfig().isRequired()), true),
                new Setting(ISSUERS.DPOP_PROOF_MAX_AGE_SECONDS, "120", dpop,
                        issuer(config -> config.getDpopConfig().getProofMaxAgeSeconds()), 120L),
                new Setting(ISSUERS.DPOP_NONCE_CACHE_SIZE, "500", dpop,
                        issuer(config -> config.getDpopConfig().getNonceCacheSize()), 500),
                new Setting(ISSUERS.DPOP_NONCE_CACHE_TTL_SECONDS, "600", dpop,
                        issuer(config -> config.getDpopConfig().getNonceCacheTtlSeconds()), 600L),

                new Setting(ISSUERS.JWKS_URL, IDENTIFIER + "/jwks", noSource,
                        issuer(config -> config.getJwksLoader().getJwksType()), JwksType.HTTP),
                new Setting(ISSUERS.WELL_KNOWN_URL, IDENTIFIER + "/.well-known/openid-configuration", noSource,
                        issuer(config -> config.getJwksLoader().getJwksType()), JwksType.WELL_KNOWN),
                new Setting(ISSUERS.JWKS_FILE_PATH, jwksFile(), noSource,
                        issuer(config -> config.getJwksLoader().getJwksType()), JwksType.FILE),
                new Setting(ISSUERS.JWKS_CONTENT, JWKS, noSource,
                        issuer(config -> config.getJwksLoader().getJwksType()), JwksType.MEMORY),

                new Setting(ISSUERS.REFRESH_INTERVAL_SECONDS, "777", http,
                        loader(HttpJwksLoaderConfig::getRefreshIntervalSeconds), 777),
                new Setting(ISSUERS.MAX_STALENESS_SECONDS, "3600", http,
                        loader(HttpJwksLoaderConfig::getMaxStaleness), Optional.of(Duration.ofSeconds(3600))),
                new Setting(ISSUERS.UNKNOWN_KID_REFRESH_WINDOW_SECONDS, "45", http,
                        loader(HttpJwksLoaderConfig::getUnknownKidRefreshWindow), Optional.of(Duration.ofSeconds(45))),
                new Setting(ISSUERS.INITIAL_LOAD_RETRY, "true", http,
                        loader(HttpJwksLoaderConfig::isInitialLoadRetry), true),
                new Setting(ISSUERS.CONNECT_TIMEOUT_SECONDS, "7", http,
                        loader(config -> config.getHttpHandler().getConnectionTimeoutSeconds()), 7),
                new Setting(ISSUERS.READ_TIMEOUT_SECONDS, "9", http,
                        loader(config -> config.getHttpHandler().getReadTimeoutSeconds()), 9),
                new Setting(ISSUERS.KEY_ROTATION_GRACE_PERIOD_SECONDS, "123", http,
                        loader(HttpJwksLoaderConfig::getKeyRotationGracePeriod), Duration.ofSeconds(123)),
                new Setting(ISSUERS.MAX_RETIRED_KEY_SETS, "4", http,
                        loader(HttpJwksLoaderConfig::getMaxRetiredKeySets), 4),
                new Setting(ISSUERS.ALLOW_INSECURE_HTTP, "true",
                        with(http, ISSUERS.JWKS_URL, "http://forwarded.example.com/jwks"),
                        loader(config -> config.getHttpHandler().isAllowInsecureHttp()), true),
                new Setting(ISSUERS.VERIFY_HOSTNAME, "false", http,
                        loader(config -> config.getHttpHandler().isVerifyHostname()), false),
                new Setting(ISSUERS.ALLOW_LOOPBACK_EGRESS, "true", http,
                        loader(config -> egress(config, "https://127.0.0.1/jwks")), "allowed"),
                new Setting(ISSUERS.ALLOWED_EGRESS_HOSTS, "localhost", http,
                        loader(config -> egress(config, "https://localhost/jwks")), "allowed"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("settings")
    @DisplayName("Should forward the value of the key, and another value without it")
    void shouldForwardSetting(Setting setting) {
        Object withKey = setting.observed().apply(with(setting.others(), setting.key(), setting.value()));
        Object withoutKey = setting.observed().apply(setting.others());

        assertEquals(setting.expected(), withKey, "The value of the key must reach the resolved configuration");
        assertNotEquals(setting.expected(), withoutKey,
                "Without the key the configuration must differ, or the row shows a default and no forwarding");
    }

    @Test
    @DisplayName("Should hold a row for every setting of JwtPropertyKeys.ISSUERS")
    void shouldHoldRowForEverySetting() {
        Set<String> declared = Arrays.stream(ISSUERS.class.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers()) && field.getType() == String.class)
                .filter(field -> !field.getName().endsWith("BASE"))
                .map(IssuerSettingForwardingTest::value)
                .collect(Collectors.toCollection(TreeSet::new));
        Set<String> rows = settings().stream().map(Setting::key).collect(Collectors.toCollection(TreeSet::new));

        assertEquals(declared, rows, "Every setting needs one row, and every row names a setting");
        assertEquals(rows.size(), settings().size(), "No setting has two rows");
    }

    @Test
    @DisplayName("Should hand the parser configuration of the application to the key loader")
    void shouldForwardParserConfigToLoader() {
        ParserConfig parserConfig = ParserConfig.builder().maxHttpResponseSize(4096).build();
        IssuerConfigResolver resolver = new IssuerConfigResolver(new TestConfig(Map.of()), RetryConfig.defaults(), null,
                parserConfig);

        HttpJwksLoaderConfig loaderConfig = resolver.createHttpJwksLoaderConfig(ISSUER, IDENTIFIER + "/jwks", null,
                Optional.of(IDENTIFIER));

        assertSame(parserConfig, loaderConfig.getParserConfig(),
                "The limits of the application bound the key-set answer; without them the defaults would");
    }

    private static String value(Field field) {
        try {
            return (String) field.get(null);
        } catch (IllegalAccessException e) {
            throw new AssertionError("A public constant can be read", e);
        }
    }

    /** Reads from the one issuer the settings resolve to; a refusal is answered with its text. */
    private static Function<Map<String, String>, Object> issuer(Function<IssuerConfig, Object> read) {
        return settings -> {
            try {
                List<IssuerConfig> issuers = resolver(settings).resolveIssuerConfigs();
                return issuers.size() == 1 ? read.apply(issuers.getFirst()) : "issuers: " + issuers.size();
            } catch (IllegalStateException | IllegalArgumentException e) {
                return "refused: " + e.getMessage();
            }
        };
    }

    /** Reads from the HTTP loader configuration of the issuer; a refusal is answered with its text. */
    private static Function<Map<String, String>, Object> loader(Function<HttpJwksLoaderConfig, Object> read) {
        return settings -> {
            try {
                return read.apply(resolver(settings).createHttpJwksLoaderConfig(ISSUER, settings.get(ISSUERS.JWKS_URL),
                        settings.get(ISSUERS.WELL_KNOWN_URL), Optional.of(IDENTIFIER)));
            } catch (IllegalStateException | IllegalArgumentException e) {
                return "refused: " + e.getMessage();
            }
        };
    }

    private static IssuerConfigResolver resolver(Map<String, String> settings) {
        Map<String, String> properties = new HashMap<>();
        settings.forEach((key, value) -> properties.put(key.formatted(ISSUER), value));
        return new IssuerConfigResolver(new TestConfig(properties), RetryConfig.defaults(), null, null);
    }

    private static String egress(HttpJwksLoaderConfig config, String url) {
        try {
            config.getEgressPolicy().check(URI.create(url));
            return "allowed";
        } catch (TransportException e) {
            return "blocked: " + e.getMessage();
        }
    }

    private static Map<String, String> with(Map<String, String> settings, String key, String value) {
        Map<String, String> result = new HashMap<>(settings);
        result.put(key, value);
        return Map.copyOf(result);
    }

    private static Map<String, String> without(Map<String, String> settings, String key) {
        Map<String, String> result = new HashMap<>(settings);
        result.remove(key);
        return Map.copyOf(result);
    }

    private static String jwksFile() {
        try {
            Path file = Files.createTempFile("forwarded-jwks", ".json");
            file.toFile().deleteOnExit();
            Files.writeString(file, JWKS);
            return file.toString();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
