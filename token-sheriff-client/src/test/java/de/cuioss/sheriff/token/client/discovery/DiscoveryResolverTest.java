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
package de.cuioss.sheriff.token.client.discovery;

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.test.dispatcher.WellKnownDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.*;

@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("DiscoveryResolver against a mocked well-known endpoint")
class DiscoveryResolverTest {

    private static final String MALFORMED_CONTENT_LENGTH = "12raw34remote56";

    @Getter
    private final DiscoveryTestDispatcher moduleDispatcher = new DiscoveryTestDispatcher();

    @BeforeEach
    void resetDispatcher() {
        moduleDispatcher.setCallCounter(0);
        moduleDispatcher.returnDefault();
    }

    private static ClientConfiguration configFor(String issuer) {
        return ClientConfiguration.builder()
                .issuer(issuer)
                .clientId(Generators.nonBlankStrings().next())
                .clientSecret(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }

    /** Refused at the issuer-scheme check before any egress, so it needs no loopback opt-in. */
    private static ClientConfiguration secureConfigFor(String issuer) {
        return ClientConfiguration.builder()
                .issuer(issuer)
                .clientId(Generators.nonBlankStrings().next())
                .clientSecret(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(false)
                .build();
    }

    @Test
    @DisplayName("Should resolve the advertised endpoints from the discovery document")
    void shouldResolveEndpoints(URIBuilder uriBuilder) {
        var issuer = uriBuilder.buildAsString();

        var metadata = new DiscoveryResolver(configFor(issuer)).resolve();

        assertAll("resolved metadata",
                () -> assertEquals(issuer, metadata.getIssuer().orElseThrow()),
                () -> assertTrue(metadata.getTokenEndpoint().isPresent(), "token endpoint"),
                () -> assertTrue(metadata.getAuthorizationEndpoint().isPresent(), "authorization endpoint"),
                () -> assertTrue(metadata.getUserinfoEndpoint().isPresent(), "userinfo endpoint"),
                () -> assertTrue(metadata.getJwksUri().isPresent(), "jwks uri"));
        assertEquals(1, moduleDispatcher.getCallCounter(), "well-known endpoint should be called once");
    }

    @Test
    @DisplayName("Should refuse a document whose issuer differs by a trailing slash, and name the slash (CLIENT-16)")
    void shouldRefuseTrailingSlashIssuer(URIBuilder uriBuilder) {
        // OpenID Connect Discovery 1.0 section 4.3: the document issuer must be identical to the configured
        // one. The callback 'iss' (RFC 9207 section 2.4) and the token 'iss' are compared exactly as well, so
        // a slash discovery tolerated would refuse every login later. The well-known URL is still built
        // without the slash, so the request reaches the provider and the document is the one compared.
        var base = uriBuilder.buildAsString();
        var resolver = new DiscoveryResolver(configFor(base.endsWith("/") ? base : base + "/"));

        var refusal = assertThrows(TransportException.class, resolver::resolve,
                "an issuer that differs by a trailing slash is another issuer");

        assertAll("the refusal names the slash",
                () -> assertTrue(refusal.getMessage().contains("TokenSheriffClient-103"),
                        "the issuer-mismatch record: " + refusal.getMessage()),
                () -> assertTrue(refusal.getMessage().contains("differ by a trailing slash only"),
                        "the operator is told what to correct: " + refusal.getMessage()));
        assertEquals(1, moduleDispatcher.getCallCounter(), "well-known endpoint should be called once");
    }

    @ParameterizedTest(name = "document member: [{0}] -> announced {1}")
    @CsvSource(delimiter = '|', value = {
            ", \"authorization_response_iss_parameter_supported\": true | true",
            ", \"authorization_response_iss_parameter_supported\": false | false",
            "'' | false"})
    @DisplayName("Should read whether the provider sends 'iss' with the authorization response (RFC 9207 section 3)")
    void shouldReadTheIssParameterFlag(String member, boolean announced, URIBuilder uriBuilder) {
        var issuer = uriBuilder.buildAsString();
        moduleDispatcher.returnBody("{\"issuer\": \"%s\", \"authorization_endpoint\": \"%s/authorize\","
                .formatted(issuer, issuer)
                + " \"token_endpoint\": \"%s/token\", \"jwks_uri\": \"%s/jwks\"%s}"
                        .formatted(issuer, issuer, member));

        var metadata = new DiscoveryResolver(configFor(issuer)).resolve();

        assertEquals(announced, metadata.supportsAuthorizationResponseIssParameter(),
                "an absent member means the provider announces nothing, so a callback without 'iss' is accepted");
    }

    @Test
    @DisplayName("Should warn but not fail when the AS does not advertise PKCE S256")
    void shouldWarnWhenS256NotAdvertised(URIBuilder uriBuilder) {
        var metadata = new DiscoveryResolver(configFor(uriBuilder.buildAsString())).resolve();

        assertFalse(metadata.supportsS256(), "default discovery document advertises no code_challenge_methods");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "does not advertise PKCE 'S256'");
    }

    @Test
    @DisplayName("Should refuse a non-TLS (http) issuer as a TransportException (SSRF/scheme control, M9)")
    void shouldRefuseNonTlsIssuerAsTransportException(URIBuilder uriBuilder) {
        // The mock server is cleartext http://; with allowInsecureHttp=false the discovery-advertised
        // channel must be refused before any credential-bearing fetch, and the failure MUST be the
        // declared TransportException — never a raw IllegalArgumentException.
        var resolver = new DiscoveryResolver(secureConfigFor(uriBuilder.buildAsString()));

        assertThrows(TransportException.class, resolver::resolve,
                "a non-TLS advertised discovery endpoint must be refused as a TransportException");
        assertEquals(0, moduleDispatcher.getCallCounter(),
                "the non-TLS endpoint must be refused before any network call is made");
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "Rejecting non-TLS issuer");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"issuer\":\"abc\\",
            "{\"issuer\":\"\\u12"
    })
    @DisplayName("Should reject a discovery document that ends inside a string escape as a TransportException")
    void shouldRejectTruncatedEscape(String truncatedBody, URIBuilder uriBuilder) {
        moduleDispatcher.returnBody(truncatedBody);
        var resolver = new DiscoveryResolver(configFor(uriBuilder.buildAsString()));

        var failure = assertThrows(TransportException.class, resolver::resolve,
                "a truncated escape must be the declared TransportException, not an unchecked exception");

        assertAll("declared discovery failure",
                () -> assertEquals(1, moduleDispatcher.getCallCounter(), "the document must have been fetched"),
                () -> assertTrue(failure.getMessage().contains("not valid JSON"), failure.getMessage()),
                () -> assertNull(failure.getCause(), "the parser's exception quotes the document and is not attached"));
    }

    @Test
    @DisplayName("Should report a Content-Length that is not a number as the fixed malformed-response failure")
    void shouldReportMalformedContentLengthAsFixedFailure(URIBuilder uriBuilder) {
        moduleDispatcher.returnRewrittenContentLength(real -> MALFORMED_CONTENT_LENGTH);
        var issuer = uriBuilder.buildAsString();
        var resolver = new DiscoveryResolver(configFor(issuer));

        var failure = assertThrows(TransportException.class, resolver::resolve);

        assertAll("fixed malformed-response failure",
                () -> assertEquals(ClientLogMessages.ERROR.DISCOVERY_FAILED.format(issuer, "discovery request failed")
                        + ": " + BackChannelHttp.MALFORMED_RESPONSE, failure.getMessage(),
                        "the discovery resolver reports the fixed text"),
                () -> assertFalse(failure.getMessage().contains(MALFORMED_CONTENT_LENGTH),
                        "the raw header value must not reach the caller"),
                () -> assertNull(failure.getCause(), "the JDK exception carrying the raw value is not chained"));
    }

    @Test
    @DisplayName("positive control: the document with its numeric Content-Length written verbatim resolves")
    void shouldResolveWithVerbatimNumericContentLength(URIBuilder uriBuilder) {
        moduleDispatcher.returnRewrittenContentLength(UnaryOperator.identity());

        var metadata = new DiscoveryResolver(configFor(uriBuilder.buildAsString())).resolve();

        assertTrue(metadata.getTokenEndpoint().isPresent(), "a numeric Content-Length resolves the document");
    }

    /**
     * Serves the {@link WellKnownDispatcher} strategies and, on demand, a fixed response body, so a
     * malformed discovery document can be fed to the parser.
     */
    static final class DiscoveryTestDispatcher implements ModuleDispatcherElement {

        private static final String CONTENT_LENGTH = "Content-Length";

        private final WellKnownDispatcher delegate = new WellKnownDispatcher();
        private @Nullable String fixedBody;
        private @Nullable UnaryOperator<String> contentLengthRewrite;

        void returnDefault() {
            fixedBody = null;
            contentLengthRewrite = null;
            delegate.returnDefault();
        }

        void returnBody(String body) {
            fixedBody = body;
        }

        /**
         * Serves the default document with its {@code Content-Length} value replaced by {@code rewrite} of
         * the real value and written to the wire verbatim, so it may be a value that is not a number.
         */
        void returnRewrittenContentLength(UnaryOperator<String> rewrite) {
            contentLengthRewrite = rewrite;
        }

        void setCallCounter(int callCounter) {
            delegate.setCallCounter(callCounter);
        }

        int getCallCounter() {
            return delegate.getCallCounter();
        }

        @Override
        public String getBaseUrl() {
            return delegate.getBaseUrl();
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return delegate.supportedMethods();
        }

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            if (fixedBody != null) {
                delegate.setCallCounter(delegate.getCallCounter() + 1);
                return Optional.of(new MockResponse(200, Headers.of("Content-Type", "application/json"), fixedBody));
            }
            UnaryOperator<String> rewrite = contentLengthRewrite;
            if (rewrite != null) {
                return delegate.handleGet(request).map(response -> response.newBuilder()
                        .removeHeader(CONTENT_LENGTH)
                        .addHeaderLenient(CONTENT_LENGTH,
                                rewrite.apply(String.valueOf(response.getHeaders().get(CONTENT_LENGTH))))
                        .build());
            }
            return delegate.handleGet(request);
        }
    }
}

/**
 * Verifies the discovery document's own size ceiling
 * ({@link ClientConfiguration#getDiscoveryDocumentMaxSize()}): a document larger than the 8&nbsp;KiB
 * JWT payload bound the resolver used to borrow now resolves (issue #628), the ceiling is settable per
 * client, and a document beyond the configured ceiling is still rejected as a
 * {@link TransportException} <em>during</em> the read rather than being buffered whole (M7).
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("DiscoveryResolver bounds the discovery document by its own configured ceiling")
class DiscoveryResolverSizeCapTest {

    /** Larger than the 8 KiB JWT payload ceiling, smaller than the discovery-document default. */
    private static final int OVER_PAYLOAD_CEILING_PADDING = 9 * 1024;

    @Getter
    private final PaddedWellKnownDispatcher moduleDispatcher =
            new PaddedWellKnownDispatcher(OVER_PAYLOAD_CEILING_PADDING);

    private static ClientConfiguration.ClientConfigurationBuilder builderFor(String issuer) {
        return ClientConfiguration.builder()
                .issuer(issuer)
                .clientId(Generators.nonBlankStrings().next())
                .clientSecret(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true);
    }

    @Test
    @DisplayName("Should resolve a document larger than the JWT payload ceiling at the default setting (#628)")
    void shouldResolveDocumentLargerThanPayloadCeiling(URIBuilder uriBuilder) {
        // Regression: a stock Keycloak realm publishes a document a few hundred bytes past 8 KiB, which
        // the borrowed JWT payload ceiling rejected outright, taking every confidential-client flow down.
        var resolver = new DiscoveryResolver(builderFor(uriBuilder.buildAsString()).build());

        var metadata = resolver.resolve();

        assertTrue(metadata.getTokenEndpoint().isPresent(),
                "a discovery document above the JWT payload ceiling must resolve at the default setting");
    }

    @Test
    @DisplayName("Should reject a document beyond the configured ceiling as a TransportException (M7)")
    void shouldRejectDocumentBeyondConfiguredCeiling(URIBuilder uriBuilder) {
        var configuration = builderFor(uriBuilder.buildAsString())
                .discoveryDocumentMaxSize(4 * 1024)
                .build();
        var resolver = new DiscoveryResolver(configuration);

        var failure = assertThrows(TransportException.class, resolver::resolve,
                "a discovery document exceeding the configured ceiling must be refused, not buffered whole");

        // The reader must be able to tell WHICH knob produced the ceiling and that it is tunable,
        // rather than chasing sheriff.token.parser.max-payload-size, which feeds a different graph.
        assertAll("bound origin is named and declared settable",
                () -> assertTrue(failure.getMessage().contains("ClientConfiguration.discoveryDocumentMaxSize"),
                        "failure must name the originating knob, but was: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("settable via ClientConfiguration.builder()"),
                        "failure must report the knob as settable, but was: " + failure.getMessage()));
    }

    /**
     * Serves a syntactically-valid well-known document padded by a configurable number of bytes, so a
     * test can place it either side of a given ceiling.
     */
    record PaddedWellKnownDispatcher(int paddingBytes) implements ModuleDispatcherElement {

        @Override
        public String getBaseUrl() {
            return WellKnownDispatcher.LOCAL_PATH;
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            String issuer = request.getUrl().toString();
            issuer = issuer.substring(0, issuer.indexOf(WellKnownDispatcher.LOCAL_PATH));
            String body = "{\n"
                    + "  \"issuer\": \"" + issuer + "\",\n"
                    + "  \"token_endpoint\": \"" + issuer + "/token\",\n"
                    + "  \"jwks_uri\": \"" + issuer + "/jwks\",\n"
                    + "  \"token_endpoint_auth_methods_supported\": [" + paddingEntries() + "]\n"
                    + "}";
            return Optional.of(new MockResponse(200, Headers.of("Content-Type", "application/json"), body));
        }

        /**
         * Pads through a real, list-valued metadata member (as an over-sized document does in the
         * field) and with many short entries rather than one long string: the shared
         * {@code ParserConfig} DSL-JSON instance caps an individual string buffer, so a single
         * multi-KiB string would trip that unrelated limit instead of the size ceiling under test.
         */
        private String paddingEntries() {
            int entryLength = 64;
            String entry = "\"" + "x".repeat(entryLength) + "\"";
            int count = paddingBytes / (entryLength + 3);
            return String.join(",", Collections.nCopies(count, entry));
        }
    }
}
