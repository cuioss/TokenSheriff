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

import de.cuioss.http.client.handler.SecureSSLContextProvider;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import javax.net.ssl.SSLContext;
import java.net.URI;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@DisplayName("Tests WellKnownConfig")
class WellKnownConfigTest {

    private static final String TEST_WELL_KNOWN_URL = "https://example.com/.well-known/openid-configuration";
    private static final URI TEST_WELL_KNOWN_URI = URI.create(TEST_WELL_KNOWN_URL);
    private static final String INSECURE_WELL_KNOWN_URL = "http://example.com/.well-known/openid-configuration";

    @Test
    @DisplayName("Should reject insecure HTTP well-known URL by default (cleartext is opt-in)")
    void shouldRejectInsecureHttpWellKnownUrlByDefault() {
        var builder = WellKnownConfig.builder()
                .wellKnownUrl(INSECURE_WELL_KNOWN_URL);
        assertThrows(IllegalArgumentException.class, builder::build,
                "http:// well-known URL must be rejected by default without an explicit opt-in");
    }

    @Test
    @DisplayName("Should warn about insecure HTTP well-known discovery URL under explicit opt-in")
    void shouldWarnAboutInsecureHttpWellKnownUrl() {
        WellKnownConfig config = WellKnownConfig.builder()
                .allowInsecureHttp(true)
                .wellKnownUrl(INSECURE_WELL_KNOWN_URL)
                .build();

        assertTrue(config.getHttpHandler().getUri().toString().startsWith("http://"),
                "Insecure HTTP well-known URL is allowed when insecure HTTP is explicitly enabled");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.INSECURE_HTTP_WELLKNOWN.resolveIdentifierString());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, INSECURE_WELL_KNOWN_URL);
    }

    @Test
    @DisplayName("Should reject insecure HTTP well-known URL when allowInsecureHttp(false)")
    void shouldRejectInsecureHttpWellKnownUrlWhenDisallowed() {
        var builder = WellKnownConfig.builder()
                .allowInsecureHttp(false)
                .wellKnownUrl(INSECURE_WELL_KNOWN_URL);
        assertThrows(IllegalArgumentException.class, builder::build,
                "http:// well-known URL must be rejected when insecure HTTP is disallowed");
    }

    @Test
    @DisplayName("Should allow https well-known URL when allowInsecureHttp(false)")
    void shouldAllowHttpsWellKnownUrlWhenInsecureDisallowed() {
        WellKnownConfig config = WellKnownConfig.builder()
                .allowInsecureHttp(false)
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .build();

        assertNotNull(config.getHttpHandler());
        assertTrue(config.getHttpHandler().getUri().toString().startsWith("https://"));
    }

    @Test
    @DisplayName("Should reject a discovery host resolving to a blocked range when no egress opt-in is set")
    void shouldRejectBlockedDiscoveryHostWithoutEgressOptIn() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .build();
        var egressPolicy = config.getEgressPolicy();
        // "localhost" resolves to a loopback address, which the secure-default egress guard blocks.
        URI loopbackDiscoveryUri = URI.create("https://localhost:8443/.well-known/openid-configuration");
        assertThrows(TransportException.class,
                () -> egressPolicy.check(loopbackDiscoveryUri),
                "A loopback-resolving discovery host must be blocked when no egress opt-in is configured");
    }

    @Test
    @DisplayName("Should permit a discovery host that is on the explicit egress allow-list")
    void shouldPermitAllowedEgressDiscoveryHost() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .allowedEgressHost("localhost")
                .build();
        var egressPolicy = config.getEgressPolicy();
        URI loopbackDiscoveryUri = URI.create("https://localhost:8443/.well-known/openid-configuration");
        assertDoesNotThrow(
                () -> egressPolicy.check(loopbackDiscoveryUri),
                "An allow-listed discovery host must bypass the egress address-range checks");
    }

    @Test
    @DisplayName("Should refuse a null egress allow-list entry at the setter")
    void shouldRefuseNullAllowedEgressHost() {
        var builder = WellKnownConfig.builder().wellKnownUrl(TEST_WELL_KNOWN_URL);

        var exception = assertThrows(IllegalArgumentException.class, () -> builder.allowedEgressHost(null),
                "a null entry must be refused at the setter instead of being ignored");
        assertEquals(EgressHostValidator.Refusal.NULL_ENTRY.text(), exception.getMessage());
    }

    @ParameterizedTest(name = "refuses [{0}]")
    @ValueSource(strings = {"", "   ", "localhost:8443", "[::1]:8443"})
    @DisplayName("Should refuse a blank or port-carrying egress allow-list entry at the setter")
    void shouldRefuseMalformedAllowedEgressHost(String entry) {
        var builder = WellKnownConfig.builder().wellKnownUrl(TEST_WELL_KNOWN_URL);

        var exception = assertThrows(IllegalArgumentException.class, () -> builder.allowedEgressHost(entry),
                "a malformed entry must be refused at the setter, before build()");
        assertEquals(EgressHostValidator.refusal(entry).orElseThrow(), exception.getMessage());
        if (!entry.isBlank()) {
            assertCauseChainDoesNotContain(exception, entry);
        }
    }

    @ParameterizedTest(name = "refuses [{0}] with its fixed text")
    @MethodSource("de.cuioss.sheriff.token.commons.transport.EgressHostValidatorTest#builderRefusalClasses")
    @DisplayName("Should refuse every refusal class of the validator at the setter, never echoing the entry")
    void shouldRefuseEveryRefusalClass(@Nullable String entry, String expectedRefusal) {
        var builder = WellKnownConfig.builder().wellKnownUrl(TEST_WELL_KNOWN_URL);

        var exception = assertThrows(IllegalArgumentException.class, () -> builder.allowedEgressHost(entry),
                "the allow-list setter must refuse the entry before build()");
        EgressHostValidatorTest.assertFixedRefusal(exception, entry, expectedRefusal);
    }

    @Test
    @DisplayName("Should store a bare IPv6 egress allow-list entry so it matches the bracketed URL host")
    void shouldMatchBareIpv6AllowedEgressHost() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .allowedEgressHost("::1")
                .build();
        var egressPolicy = config.getEgressPolicy();
        URI loopbackDiscoveryUri = URI.create("https://[::1]:8443/.well-known/openid-configuration");

        assertDoesNotThrow(() -> egressPolicy.check(loopbackDiscoveryUri),
                "a bare ::1 entry must match the [::1] host URI.getHost() reports");
    }

    private static void assertCauseChainDoesNotContain(Throwable thrown, String entry) {
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            String message = current.getMessage();
            assertFalse(message != null && message.contains(entry),
                    "no exception in the cause chain may echo the entry, but found: " + message);
        }
    }

    @Test
    @DisplayName("Should reject a null well-known URI at the setter")
    void shouldRejectNullWellKnownUri() {
        var builder = WellKnownConfig.builder();
        assertThrows(NullPointerException.class, () -> builder.wellKnownUri(null),
                "wellKnownUri(null) must fail fast because the URI must not be null");
    }

    @Test
    @DisplayName("Should create config with URL string")
    void shouldCreateConfigWithUrl() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .build();

        assertNotNull(config.getHttpHandler());
        assertEquals(TEST_WELL_KNOWN_URI.toString(), config.getHttpHandler().getUri().toString());
    }

    @Test
    @DisplayName("Should create config with URI")
    void shouldCreateConfigWithUri() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUri(TEST_WELL_KNOWN_URI)
                .build();

        assertNotNull(config.getHttpHandler());
        assertEquals(TEST_WELL_KNOWN_URI, config.getHttpHandler().getUri());
    }

    @Test
    @DisplayName("Should create config with custom timeouts")
    void shouldCreateConfigWithCustomTimeouts() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .connectTimeoutSeconds(5)
                .readTimeoutSeconds(10)
                .build();

        assertNotNull(config.getHttpHandler());
        // HTTP handler should be created with the custom timeouts (can't directly verify timeouts from HttpHandler)
    }

    @Test
    @DisplayName("Should fail when no well-known URI configured")
    void shouldFailWhenNoWellKnownUri() {
        WellKnownConfig.WellKnownConfigBuilder builder = WellKnownConfig.builder();

        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, builder::build);
        assertTrue(exception.getMessage().contains("Invalid well-known endpoint configuration"));
    }

    @Test
    @DisplayName("Should use default exponential backoff when RetryConfig not specified")
    void shouldUseDefaultRetryConfig() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .build();

        assertNotNull(config.getRetryConfig());
        // Should be exponential backoff strategy by default
        assertNotNull(config.getHttpHandler());
    }

    @Test
    @DisplayName("Should fail with invalid timeout values")
    void shouldFailWithInvalidTimeouts() {
        // Test invalid connect timeout
        var builderWithInvalidConnectTimeout = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .connectTimeoutSeconds(0);

        assertThrows(IllegalArgumentException.class, builderWithInvalidConnectTimeout::build);

        // Test invalid read timeout
        var builderWithInvalidReadTimeout = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .readTimeoutSeconds(-1);

        assertThrows(IllegalArgumentException.class, builderWithInvalidReadTimeout::build);
    }

    @Test
    @DisplayName("Should create config with custom SSL context")
    void shouldCreateConfigWithCustomSslContext() throws Exception {
        // Create a custom SSL context
        SSLContext customSslContext = SSLContext.getDefault();

        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .sslContext(customSslContext)
                .build();

        assertNotNull(config.getHttpHandler());
        // The SSL context is set on the underlying HTTP handler
        // We can't directly verify it but the builder method should work without exceptions
    }

    @Test
    @DisplayName("Should support sslContext() method in builder API")
    void shouldSupportSslContextBuilderMethod() throws Exception {
        // API test: verify sslContext() method exists and returns builder for chaining
        SSLContext sslContext = SSLContext.getDefault();

        WellKnownConfig.WellKnownConfigBuilder builder = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .sslContext(sslContext);

        // Verify the method returns the builder instance for chaining
        assertNotNull(builder);
        assertInstanceOf(WellKnownConfig.WellKnownConfigBuilder.class, builder);

        // Verify the builder can still build successfully
        WellKnownConfig config = builder.build();
        assertNotNull(config);
    }

    @Test
    @DisplayName("Should support tlsVersions() method in builder API")
    void shouldSupportTlsVersionsBuilderMethod() {
        // API test: verify tlsVersions() method exists and returns builder for chaining
        // Using the existing SecureSSLContextProvider with its constants
        SecureSSLContextProvider tlsProvider = new SecureSSLContextProvider(SecureSSLContextProvider.TLS_V1_3);

        WellKnownConfig.WellKnownConfigBuilder builder = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .tlsVersions(tlsProvider);

        WellKnownConfig config = builder.build();
        WellKnownConfig defaults = WellKnownConfig.builder().wellKnownUrl(TEST_WELL_KNOWN_URL).build();

        assertEquals(SecureSSLContextProvider.TLS_V1_3, config.getHttpHandler().getSslContext().getProtocol(),
                "the configured TLS version reaches the context of the handler");
        assertEquals(SecureSSLContextProvider.DEFAULT_TLS_VERSION, defaults.getHttpHandler().getSslContext().getProtocol(),
                "without the setting the handler has the default of cui-http");
    }

    @Test
    @DisplayName("Should allow chaining of sslContext() and tlsVersions() methods")
    void shouldAllowChainingOfSslContextAndTlsVersionsMethods() throws Exception {
        // API test: verify both methods can be chained together
        SSLContext sslContext = SSLContext.getDefault();
        SecureSSLContextProvider tlsProvider = new SecureSSLContextProvider(SecureSSLContextProvider.TLS_V1_2);

        // Test method chaining
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .sslContext(sslContext)           // First method
                .tlsVersions(tlsProvider)         // Second method
                .connectTimeoutSeconds(10)        // Other methods still work
                .readTimeoutSeconds(20)
                .build();

        assertSame(sslContext, config.getHttpHandler().getSslContext(), "the supplied context is the one used");
        assertEquals(10, config.getHttpHandler().getConnectionTimeoutSeconds());
        assertEquals(20, config.getHttpHandler().getReadTimeoutSeconds());
    }

    @Test
    @DisplayName("Should enable hostname verification by default")
    void shouldEnableHostnameVerificationByDefault() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .build();

        assertTrue(config.getHttpHandler().isVerifyHostname(),
                "hostname verification must stay enabled when the knob is never called");
    }

    @Test
    @DisplayName("Should forward verifyHostname(false) to the built handler")
    void shouldForwardExplicitVerifyHostname() {
        WellKnownConfig config = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .verifyHostname(false)
                .build();

        assertFalse(config.getHttpHandler().isVerifyHostname(),
                "an explicit verifyHostname(false) must reach the built discovery handler");
    }

    @Test
    @DisplayName("Should reject verifyHostname(false) combined with sslContext(...) naming the conflict")
    void shouldRejectVerifyHostnameFalseWithSslContext() throws Exception {
        var builder = WellKnownConfig.builder()
                .wellKnownUrl(TEST_WELL_KNOWN_URL)
                .verifyHostname(false)
                .sslContext(SSLContext.getDefault());

        var exception = assertThrows(IllegalArgumentException.class, builder::build,
                "the incompatible trust-material combination must be rejected at build()");

        assertTrue(exception.getMessage().contains("verifyHostname(false) cannot be combined with sslContext(...)"),
                "the guard's own message must name the conflict, but was: " + exception.getMessage());
        assertFalse(exception.getMessage().contains("Invalid well-known endpoint configuration"),
                "a trust-material conflict must not be reported as a malformed-endpoint problem");
        assertNull(exception.getCause(),
                "the conflict must be raised first-class, not rewrapped around a nested cause");
    }

    @Test
    @DisplayName("Should build a cleartext discovery handler despite TLS-only settings")
    void shouldBuildCleartextHandlerDespiteTlsSettings() throws Exception {
        String cleartextUrl = "http://example.com/.well-known/openid-configuration";
        var relaxed = WellKnownConfig.builder()
                .wellKnownUrl(cleartextUrl)
                .allowInsecureHttp(true)
                .verifyHostname(false)
                .tlsVersions(new SecureSSLContextProvider());
        var pinned = WellKnownConfig.builder()
                .wellKnownUri(URI.create(cleartextUrl))
                .allowInsecureHttp(true)
                .sslContext(SSLContext.getDefault());

        assertAll("cui-http refuses TLS-only settings on http://, so they must not reach a cleartext handler",
                () -> assertDoesNotThrow(relaxed::build),
                () -> assertDoesNotThrow(pinned::build));
    }
}
