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
package de.cuioss.sheriff.token.commons.transport;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.RedirectPolicy;
import de.cuioss.http.client.handler.SecureSSLContextProvider;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import java.net.URI;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests the endpoint settings of {@link HttpJwksLoaderConfig}: the cleartext opt-in, the defaults and
 * the refresh executor, the mutual exclusivity of the endpoint methods, {@code toString}/{@code equals}
 * and the parser configuration. The egress allow-list is covered by
 * {@link HttpJwksLoaderConfigEgressHostTest}, the timeout and TLS settings by
 * {@link HttpJwksLoaderConfigTransportTest}, the opt-in loader settings and the issuer copy by
 * {@link HttpJwksLoaderConfigUnknownKidTest}.
 */
@EnableTestLogger
@DisplayName("Tests HttpJwksLoaderConfig")
@SuppressWarnings("java:S5778")
// owolff: Suppressing because for a builder this is not a problem
class HttpJwksLoaderConfigTest {

    private static final String VALID_URL = "https://example.com/.well-known/jwks.json";
    private static final int REFRESH_INTERVAL = 60;
    private static final String REFRESH_SWITCHED_OFF = TransportLogMessages.WARN.JWKS_REFRESH_SWITCHED_OFF
            .resolveIdentifierString();

    @Test
    @DisplayName("Should reject http:// JWKS URL when allowInsecureHttp(false)")
    void shouldRejectInsecureHttpWhenDisallowed() {
        var builder = HttpJwksLoaderConfig.builder()
                .jwksUrl("http://example.com/.well-known/jwks.json")
                .issuerIdentifier("test-issuer")
                .allowInsecureHttp(false);
        assertThrows(IllegalArgumentException.class, builder::build,
                "http:// JWKS URL must be rejected when insecure HTTP is disallowed");
    }

    @Test
    @DisplayName("Should reject a null JWKS URI at the setter")
    void shouldRejectNullJwksUri() {
        var builder = HttpJwksLoaderConfig.builder();
        assertThrows(NullPointerException.class, () -> builder.jwksUri(null),
                "jwksUri(null) must fail fast because the URI must not be null");
    }

    @Test
    @DisplayName("Should reject a null well-known URI at the setter")
    void shouldRejectNullWellKnownUri() {
        var builder = HttpJwksLoaderConfig.builder();
        assertThrows(NullPointerException.class, () -> builder.wellKnownUri(null),
                "wellKnownUri(null) must fail fast because the URI must not be null");
    }

    @Test
    @DisplayName("Should allow https:// JWKS URL when allowInsecureHttp(false)")
    void shouldAllowHttpsWhenInsecureDisallowed() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .allowInsecureHttp(false)
                .build();
        assertTrue(config.getHttpHandler().getUrl().toString().startsWith("https://"),
                "https:// JWKS URL must be accepted when insecure HTTP is disallowed");
    }

    @Test
    @DisplayName("Should reject http:// JWKS URL by default (cleartext is opt-in)")
    void shouldRejectInsecureHttpByDefault() {
        var builder = HttpJwksLoaderConfig.builder()
                .jwksUrl("http://example.com/.well-known/jwks.json")
                .issuerIdentifier("test-issuer");
        assertThrows(IllegalArgumentException.class, builder::build,
                "http:// JWKS URL must be rejected by default without an explicit opt-in");
    }

    @Test
    @DisplayName("Should allow http:// JWKS URL only when allowInsecureHttp(true) is set explicitly")
    void shouldAllowInsecureHttpWhenExplicitlyEnabled() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl("http://example.com/.well-known/jwks.json")
                .issuerIdentifier("test-issuer")
                .allowInsecureHttp(true)
                .build();
        assertTrue(config.getHttpHandler().getUri().toString().startsWith("http://"),
                "http:// JWKS URL must be accepted when insecure HTTP is explicitly enabled");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.INSECURE_HTTP_JWKS.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should warn when creating a handler for a discovered http:// JWKS URL under explicit opt-in")
    void shouldWarnForDiscoveredInsecureJwksUrl() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .allowInsecureHttp(true)
                .build();

        HttpHandler handler = config.getHttpHandler("http://internal.example/jwks.json");
        assertTrue(handler.getUri().toString().startsWith("http://"),
                "Discovered http:// JWKS URL is allowed when insecure HTTP is explicitly enabled");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.INSECURE_HTTP_JWKS.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should name only the host of an advertised http:// JWKS URL in the warning, not its path or query")
    void shouldKeepPathAndQueryOfAdvertisedJwksUrlOutOfTheWarning() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .allowInsecureHttp(true)
                .build();

        config.getHttpHandler("http://internal.example/advertised-path/jwks.json?access_token=query-value-4711");

        var records = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.INSECURE_HTTP_JWKS.resolveIdentifierString());
        assertEquals(1, records.size());
        String message = records.getFirst().getMessage();
        assertTrue(message.contains("internal.example"), "the host is named: " + message);
        assertFalse(message.contains("query-value-4711"), "the query must stay out of the log: " + message);
        assertFalse(message.contains("advertised-path"), "the path must stay out of the log: " + message);
    }

    @Test
    @DisplayName("Should create config with default values")
    void shouldCreateConfigWithDefaultValues() {

        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();
        assertEquals(URI.create(VALID_URL), config.getHttpHandler().getUri());
        assertEquals(REFRESH_INTERVAL, config.getRefreshIntervalSeconds());
        assertNotNull(config.getHttpHandler().getSslContext());
        assertNull(config.getScheduledExecutorService(), "the configuration creates no executor, the loader does");
    }

    @Test
    @DisplayName("Should create config with custom values")
    void shouldCreateConfigWithCustomValues() throws Exception {

        SSLContext sslContext = SSLContext.getDefault();
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .sslContext(sslContext)
                .build();
        assertEquals(URI.create(VALID_URL), config.getHttpHandler().getUri());
        assertEquals(REFRESH_INTERVAL, config.getRefreshIntervalSeconds());
        assertNotNull(config.getHttpHandler().getSslContext());
    }

    @Test
    @DisplayName("Should handle URL without scheme")
    void shouldHandleUrlWithoutScheme() {

        String urlWithoutScheme = "example.com/jwks.json";
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(urlWithoutScheme)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();
        assertEquals(URI.create("https://" + urlWithoutScheme), config.getHttpHandler().getUri());
    }

    @Test
    @DisplayName("Should use SecureSSLContextProvider")
    void shouldUseSecureSSLContextProvider() {

        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .tlsVersions(new SecureSSLContextProvider(SecureSSLContextProvider.TLS_V1_3))
                .build();
        HttpJwksLoaderConfig defaults = HttpJwksLoaderConfig.builder().jwksUrl(VALID_URL).issuerIdentifier("test-issuer").build();

        assertEquals(SecureSSLContextProvider.TLS_V1_3, config.getHttpHandler().getSslContext().getProtocol());
        assertEquals(SecureSSLContextProvider.DEFAULT_TLS_VERSION, defaults.getHttpHandler().getSslContext().getProtocol());
    }

    @Test
    @DisplayName("Should throw exception for negative refresh interval")
    void shouldThrowExceptionForNegativeRefreshInterval() {

        int negativeRefreshInterval = -1;
        assertThrows(IllegalArgumentException.class, () -> HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(negativeRefreshInterval)
                .build());
    }


    @Test
    @DisplayName("Should throw exception for missing JWKS URL")
    void shouldThrowExceptionForMissingJwksUrl() {

        assertThrows(IllegalArgumentException.class, () -> HttpJwksLoaderConfig.builder()
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build());
    }

    @Test
    @DisplayName("Should use custom ScheduledExecutorService")
    void shouldUseCustomScheduledExecutorService() {

        ScheduledExecutorService customExecutorService = Executors.newScheduledThreadPool(2);
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .scheduledExecutorService(customExecutorService)
                .build();
        assertSame(customExecutorService, config.getScheduledExecutorService(),
                "Custom executor service should be used");

        // Clean up
        customExecutorService.shutdown();
    }

    @Test
    @DisplayName("Should create no ScheduledExecutorService of its own, whatever the refresh interval")
    void shouldCreateNoScheduledExecutorService() {
        HttpJwksLoaderConfig refreshing = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();
        HttpJwksLoaderConfig notRefreshing = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(0)
                .build();

        assertNull(refreshing.getScheduledExecutorService(),
                "each loader creates and owns its executor, so that closing one does not stop another");
        assertTrue(refreshing.isBackgroundRefreshEnabled());
        assertNull(notRefreshing.getScheduledExecutorService());
        assertFalse(notRefreshing.isBackgroundRefreshEnabled());
    }


    @Test
    @DisplayName("Should handle URI parameter method")
    void shouldHandleUriParameter() {

        URI testUri = URI.create(VALID_URL);
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUri(testUri)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();
        assertEquals(testUri, config.getHttpHandler().getUri(),
                "URI should be set correctly");
    }

    @Test
    @DisplayName("Should test toString method")
    void shouldTestToStringMethod() {

        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();
        String toString = config.toString();
        assertNotNull(toString, "toString should not return null");
        assertFalse(toString.isEmpty(), "toString should not be empty");
        assertTrue(toString.contains("HttpJwksLoaderConfig"), "toString should contain class name");
    }

    @Test
    @DisplayName("Should test equals and hashCode methods")
    void shouldTestEqualsAndHashCode() {
        // Use same RetryConfig instance for both configs since it's now part of equals/hashCode
        RetryConfig sharedRetryConfig = RetryConfig.defaults();

        HttpJwksLoaderConfig config1 = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .retryConfig(sharedRetryConfig)
                .build();

        HttpJwksLoaderConfig config2 = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .retryConfig(sharedRetryConfig)
                .build();

        HttpJwksLoaderConfig config3 = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(120) // Different value
                .retryConfig(sharedRetryConfig)
                .build();
        assertEquals(config1, config2, "Configs with same values should be equal");
        assertEquals(config1.hashCode(), config2.hashCode(), "Configs with same values should have same hashCode");
        assertNotEquals(config1, config3, "Configs with different values should not be equal");
        assertNotNull(config1, "Config should not equal null");
    }

    @Test
    @DisplayName("Should throw exception when no endpoint configuration is provided")
    void shouldThrowExceptionWhenNoEndpointConfigured() {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                HttpJwksLoaderConfig.builder()
                        .refreshIntervalSeconds(REFRESH_INTERVAL)
                        .build());

        assertTrue(exception.getMessage().contains("No JWKS endpoint configured"));
        assertTrue(exception.getMessage().contains("Must call one of: jwksUri(), jwksUrl(), wellKnownUrl(), or wellKnownUri()"));
    }

    @Test
    @DisplayName("Should throw exception when jwksUri() and jwksUrl() are both used")
    void shouldThrowExceptionWhenJwksUriAndJwksUrlBothUsed() {
        HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder = HttpJwksLoaderConfig.builder()
                .jwksUri(URI.create(VALID_URL));

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                builder.jwksUrl("https://another.example.com/jwks.json"));

        String message = exception.getMessage();
        assertTrue(message.contains("Cannot use jwksurl endpoint configuration when jwksuri was already configured"),
                "Expected message to contain exclusivity info, but was: " + message);
        assertTrue(message.contains("mutually exclusive"),
                "Expected message to contain 'mutually exclusive', but was: " + message);
    }

    @Test
    @DisplayName("Should throw exception when jwksUrl() and jwksUri() are both used")
    void shouldThrowExceptionWhenJwksUrlAndJwksUriBothUsed() {
        HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder builder = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer");

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, () ->
                builder.jwksUri(URI.create("https://another.example.com/jwks.json")));

        String message = exception.getMessage();
        assertTrue(message.contains("Cannot use jwksuri endpoint configuration when jwksurl was already configured"),
                "Expected message to contain exclusivity info, but was: " + message);
        assertTrue(message.contains("mutually exclusive"),
                "Expected message to contain 'mutually exclusive', but was: " + message);
    }

    @Test
    @DisplayName("Should allow multiple calls to same endpoint configuration method")
    void shouldAllowMultipleCallsToSameEndpointMethod() {
        // This should not throw an exception - multiple calls to the same method should be allowed
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .jwksUrl("https://final.example.com/jwks.json") // Override with different URL
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();

        assertEquals(URI.create("https://final.example.com/jwks.json"), config.getHttpHandler().getUri());
    }

    @Test
    @DisplayName("Should throw exception for invalid URL that causes HttpHandler build failure")
    void shouldThrowExceptionForInvalidUrlCausingHttpHandlerFailure() {
        // Test with a malformed URL that would cause HttpHandler.build() to fail
        assertThrows(IllegalArgumentException.class, () ->
                HttpJwksLoaderConfig.builder()
                        .jwksUrl("not-a-valid-url://invalid")
                        .issuerIdentifier("test-issuer")
                        .refreshIntervalSeconds(REFRESH_INTERVAL)
                        .build());

        // Verify the warning was logged
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.INVALID_JWKS_URI.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should guarantee HttpHandler is non-null for HTTP configurations")
    void shouldGuaranteeHttpHandlerNonNullForHttpConfigurations() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();

        // Verify the contract: HttpHandler is guaranteed non-null for HTTP configurations
        assertNotNull(config.getHttpHandler(), "HttpHandler must be non-null for HTTP configurations");
        assertNull(config.getWellKnownConfig(), "WellKnownConfig should be null for HTTP configurations");
    }

    @Test
    @DisplayName("Should guarantee WellKnownConfig is non-null for well-known configurations")
    void shouldGuaranteeWellKnownConfigNonNullForWellKnownConfigurations() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .wellKnownUrl("https://example.com/.well-known/openid-configuration")
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(REFRESH_INTERVAL)
                .build();

        // Verify the contract: WellKnownConfig is guaranteed non-null for well-known configurations
        assertNotNull(config.getWellKnownConfig(), "WellKnownConfig must be non-null for well-known configurations");
        // HttpJwksLoaderConfig now implements HttpHandlerProvider, so getHttpHandler() returns the HttpHandler from WellKnownConfig
        assertNotNull(config.getHttpHandler(), "HttpHandler should be accessible via HttpHandlerProvider interface in well-known mode");
    }

    @Test
    @DisplayName("Should use custom ParserConfig when provided")
    void shouldUseCustomParserConfig() {
        ParserConfig customParserConfig = ParserConfig.builder().build();
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .parserConfig(customParserConfig)
                .build();

        assertSame(customParserConfig, config.getParserConfig(),
                "Custom ParserConfig should be used");
    }

    @Test
    @DisplayName("Should create default ParserConfig when not provided")
    void shouldCreateDefaultParserConfigWhenNotProvided() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .build();

        assertNotNull(config.getParserConfig(),
                "Default ParserConfig should be created when not provided");
    }

    @Test
    @DisplayName("Should use custom ParserConfig in well-known configuration")
    void shouldUseCustomParserConfigInWellKnownConfig() {
        ParserConfig customParserConfig = ParserConfig.builder().build();
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .wellKnownUrl("https://example.com/.well-known/openid-configuration")
                .issuerIdentifier("test-issuer")
                .parserConfig(customParserConfig)
                .build();

        assertSame(customParserConfig, config.getParserConfig(),
                "Custom ParserConfig should be used in well-known config");
        assertNotNull(config.getWellKnownConfig(),
                "WellKnownConfig should be created with the custom ParserConfig");
    }

    @Test
    @DisplayName("Should refresh every 600 seconds by default and warn nothing about it")
    void shouldRefreshEveryTenMinutesByDefault() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .build();

        assertEquals(600, config.getRefreshIntervalSeconds());
        assertEquals(RedirectPolicy.sameOrigin(), config.getHttpHandler().getRedirectPolicy(),
                "a redirect leaves the origin of the configured endpoint in no case");
        assertTrue(config.isBackgroundRefreshEnabled());
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, REFRESH_SWITCHED_OFF);
    }

    @Test
    @DisplayName("Should warn once that a refresh interval of 0 switches the refresh off for good")
    void shouldWarnThatAZeroIntervalSwitchesTheRefreshOff() {
        HttpJwksLoaderConfig config = HttpJwksLoaderConfig.builder()
                .jwksUrl(VALID_URL)
                .issuerIdentifier("test-issuer")
                .refreshIntervalSeconds(0)
                .build();
        config.withIssuerIdentifier("another-issuer");

        assertFalse(config.isBackgroundRefreshEnabled());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, REFRESH_SWITCHED_OFF);
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "example.com");
    }
}
