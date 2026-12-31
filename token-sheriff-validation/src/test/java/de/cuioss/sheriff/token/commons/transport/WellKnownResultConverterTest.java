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

import com.dslplatform.json.DslJson;
import de.cuioss.http.client.ContentType;
import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import mockwebserver3.Dispatcher;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import okhttp3.HttpUrl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Test for direct String → WellKnownResult converter.
 *
 * @author Oliver Wolff
 */
@EnableTestLogger
@DisplayName("WellKnownConfigurationConverter")
class WellKnownResultConverterTest {

    private static final String VALID_JSON = """
            {
                "issuer": "https://example.com",
                "jwks_uri": "https://example.com/.well-known/jwks.json",
                "authorization_endpoint": "https://example.com/auth",
                "token_endpoint": "https://example.com/token"
            }
            """;

    private static final String MINIMAL_JSON = """
            {
                "issuer": "https://example.com",
                "jwks_uri": "https://example.com/.well-known/jwks.json"
            }
            """;

    /** The knob a well-known bounded-read failure must name as the origin of its ceiling. */
    private static final String BOUND_ORIGIN_KNOB = "WellKnownConfig.parserConfig.maxHttpResponseSize";

    private static final String WELL_KNOWN_PATH = "/.well-known/openid-configuration";

    /** Rendered start of every JSON_PARSE_FAILED record the converter logs: source, then the detail. */
    private static final String RENDERED_PARSE_FAILURE_PREFIX =
            "Failed to parse JSON from well-known discovery document: ";

    private WellKnownConfigurationConverter converter;

    @BeforeEach
    void setUp() {
        ParserConfig config = ParserConfig.builder().build();
        converter = new WellKnownConfigurationConverter(config.getDslJson(), new SecurityEventCounter(), 8 * 1024);
    }

    @Test
    @DisplayName("Should convert valid JSON string to WellKnownResult")
    void shouldConvertValidJsonStringToWellKnownConfiguration() {
        Optional<WellKnownResult> result = converter.convert(VALID_JSON);

        assertTrue(result.isPresent());
        WellKnownResult config = result.get();
        assertEquals("https://example.com", config.issuer);
        assertEquals("https://example.com/.well-known/jwks.json", config.jwksUri);
    }

    @Test
    @DisplayName("Should convert minimal JSON to WellKnownResult")
    void shouldConvertMinimalJsonToWellKnownConfiguration() {
        Optional<WellKnownResult> result = converter.convert(MINIMAL_JSON);

        assertTrue(result.isPresent());
        WellKnownResult config = result.get();
        assertEquals("https://example.com", config.issuer);
        assertEquals("https://example.com/.well-known/jwks.json", config.jwksUri);
    }

    @Test
    @DisplayName("Should handle empty JSON response")
    void shouldHandleEmptyJsonResponse() {
        Optional<WellKnownResult> result = converter.convert("");

        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("Should handle null input")
    void shouldHandleNullInput() {
        Optional<WellKnownResult> result = converter.convert(null);

        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("Should render the non-String rejection as source and detail of JSON_PARSE_FAILED")
    void shouldRenderNonStringRejectionAsSourceAndDetail() {
        Optional<WellKnownResult> result = converter.convert(12345);

        assertFalse(result.isPresent());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.ERROR,
                RENDERED_PARSE_FAILURE_PREFIX + "Expected String content, got: Integer");
        assertNoUnfilledPlaceholderLogged();
    }

    @Test
    @DisplayName("Should handle malformed JSON")
    void shouldHandleMalformedJson() {
        String malformedJson = "{invalid json}";

        Optional<WellKnownResult> result = converter.convert(malformedJson);

        assertFalse(result.isPresent());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.ERROR,
                TransportLogMessages.ERROR.JSON_PARSE_FAILED.resolveIdentifierString());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.ERROR, RENDERED_PARSE_FAILURE_PREFIX);
        assertNoUnfilledPlaceholderLogged();
    }

    @Test
    @DisplayName("Should render an invalid configuration as source and detail of JSON_PARSE_FAILED")
    void shouldRenderInvalidConfigurationAsSourceAndDetail() {
        DslJson<Object> rejectingDslJson = new DslJson<>(new DslJson.Settings<>()) {
            @Override
            public <T> T deserialize(Class<T> manifest, byte[] body, int size) {
                throw new IllegalArgumentException("issuer is malformed");
            }
        };
        WellKnownConfigurationConverter rejectingConverter =
                new WellKnownConfigurationConverter(rejectingDslJson, new SecurityEventCounter(), 8 * 1024);

        Optional<WellKnownResult> result = rejectingConverter.convert(MINIMAL_JSON);

        assertFalse(result.isPresent());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.ERROR,
                RENDERED_PARSE_FAILURE_PREFIX + "Invalid well-known configuration: issuer is malformed");
        assertNoUnfilledPlaceholderLogged();
    }

    @Test
    @DisplayName("Should neutralize CR and LF of the remote document in the JSON_PARSE_FAILED detail")
    void shouldNeutralizeLineBreaksOfMalformedDocumentInParseFailure() {
        // Malformed discovery document whose offending text carries a raw CR and LF
        String malformedJson = "{\"issuer\": \"https://example.com\", \"jwks_uri\": tru\r\nFORGED-RECORD x}";

        Optional<WellKnownResult> result = converter.convert(malformedJson);

        assertFalse(result.isPresent());
        var parseFailures = TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.ERROR,
                TransportLogMessages.ERROR.JSON_PARSE_FAILED.resolveIdentifierString());
        assertEquals(1, parseFailures.size(), "JSON_PARSE_FAILED is logged once");
        String rendered = parseFailures.getFirst().getMessage();
        assertAll("the remote document cannot forge a log line: " + rendered,
                () -> assertTrue(rendered.startsWith(TransportLogMessages.ERROR.JSON_PARSE_FAILED
                        .resolveIdentifierString() + ": " + RENDERED_PARSE_FAILURE_PREFIX)),
                () -> assertFalse(rendered.contains("\r"), "no raw CR may be rendered"),
                () -> assertFalse(rendered.contains("\n"), "no raw LF may be rendered"),
                () -> assertNull(parseFailures.getFirst().getThrown(),
                        "the parse exception is not logged, as its stack trace would print the raw remote text"));
    }

    private static void assertNoUnfilledPlaceholderLogged() {
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.ERROR, "%s");
    }

    @Test
    @DisplayName("Should refuse a complete document above the size limit, and count it")
    void shouldRefuseOversizedContent() {
        // A complete document, so that its size is the one reason to refuse it
        SecurityEventCounter counter = new SecurityEventCounter();
        WellKnownConfigurationConverter restrictedConverter = new WellKnownConfigurationConverter(
                ParserConfig.builder().build().getDslJson(), counter, 150);
        String largeJson = "{\"issuer\": \"https://example.com/" + "x".repeat(100)
                + "\", \"jwks_uri\": \"https://example.com/.well-known/jwks.json\"}";
        String fittingJson = "{\"issuer\": \"https://example.com\", \"jwks_uri\": \"https://example.com/.well-known/jwks.json\"}";

        assertTrue(restrictedConverter.convert(fittingJson).isPresent(), "a document below the limit is converted");
        TransportException refused = assertThrows(TransportException.class, () -> restrictedConverter.convert(largeJson));

        assertTrue(refused.getMessage().contains("Well-known response size exceeds maximum allowed size of 150 bytes"),
                refused.getMessage());
        assertEquals(1, counter.getCount(SecurityEventCounter.EventType.JWKS_JSON_PARSE_FAILED));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.JWKS_JSON_PARSE_FAILED.resolveIdentifierString());
    }

    @Test
    @DisplayName("Should convert a document with a jwks_uri but no issuer, leaving the issuer absent")
    void shouldConvertIssuerlessDocumentWithAbsentIssuer() {
        String issuerlessJson = """
                {
                    "jwks_uri": "https://example.com/.well-known/jwks.json"
                }
                """;

        Optional<WellKnownResult> result = converter.convert(issuerlessJson);

        assertTrue(result.isPresent(), "the resolver, not the converter, rejects an issuer-less document");
        assertAll("the issuer is absent and the jwks_uri is kept for the resolver's decision",
                () -> assertEquals(Optional.empty(), result.get().getIssuer()),
                () -> assertEquals(Optional.of("https://example.com/.well-known/jwks.json"), result.get().getJwksUri()));
    }

    @Test
    @DisplayName("Should treat a blank issuer as absent")
    void shouldTreatBlankIssuerAsAbsent() {
        String blankIssuerJson = """
                {
                    "issuer": "   ",
                    "jwks_uri": "https://example.com/.well-known/jwks.json"
                }
                """;

        Optional<WellKnownResult> result = converter.convert(blankIssuerJson);

        assertTrue(result.isPresent());
        assertEquals(Optional.empty(), result.get().getIssuer(), "a blank issuer must not count as an issuer");
    }

    @Test
    @DisplayName("Should reject a document lacking both issuer and jwks_uri as a missing jwks_uri")
    void shouldRejectDocumentWithoutIssuerAndJwksUri() {
        String emptyDocument = """
                {
                    "authorization_endpoint": "https://example.com/auth"
                }
                """;

        Optional<WellKnownResult> result = converter.convert(emptyDocument);

        assertFalse(result.isPresent());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.ERROR, "Missing required field: jwks_uri");
    }

    @Test
    @DisplayName("Should handle missing required jwks_uri field")
    void shouldHandleMissingRequiredJwksUriField() {
        String invalidJson = """
                {
                    "issuer": "https://example.com"
                }
                """;

        Optional<WellKnownResult> result = converter.convert(invalidJson);

        assertFalse(result.isPresent());
    }

    @Test
    @DisplayName("Should throw TransportException for content size violations")
    void shouldThrowTransportExceptionForContentSizeViolations() {
        ParserConfig config = ParserConfig.builder().build();
        SecurityEventCounter securityEventCounter = new SecurityEventCounter();
        int maxContentSize = 10; // Very small limit
        WellKnownConfigurationConverter restrictiveConverter =
                new WellKnownConfigurationConverter(config.getDslJson(), securityEventCounter, maxContentSize);

        String largeJson = """
                {
                    "issuer": "https://example.com/with/very/long/path/that/exceeds/limit",
                    "jwks_uri": "https://example.com/.well-known/jwks.json"
                }
                """;

        TransportException thrown = assertThrows(TransportException.class, () ->
                restrictiveConverter.convert(largeJson));

        assertTrue(thrown.getMessage().contains(BOUND_ORIGIN_KNOB),
                "Rejection must name the knob that set the ceiling, but was: " + thrown.getMessage());
        assertTrue(thrown.getMessage().contains(String.valueOf(maxContentSize)),
                "Rejection must report the enforced ceiling, but was: " + thrown.getMessage());
        assertTrue(securityEventCounter.getCount(SecurityEventCounter.EventType.JWKS_JSON_PARSE_FAILED) > 0);

        // Verify the log message was written, and that it carries the same origin as the exception
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                TransportLogMessages.WARN.JWKS_JSON_PARSE_FAILED.resolveIdentifierString());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, BOUND_ORIGIN_KNOB);
    }

    @Test
    @DisplayName("Should name the bound origin when rejecting an over-limit body during streaming")
    void shouldNameBoundOriginWhenRejectingOverLimitBodyDuringStreaming() {
        ParserConfig config = ParserConfig.builder().build();
        int maxContentSize = 64;
        WellKnownConfigurationConverter restrictiveConverter =
                new WellKnownConfigurationConverter(config.getDslJson(), new SecurityEventCounter(), maxContentSize);
        byte[] overLimit = "x".repeat(maxContentSize + 40).getBytes(StandardCharsets.UTF_8);

        var result = BoundedBodyHandlerTestSupport.drive(restrictiveConverter.getBodyHandler(), overLimit, null);

        assertFalse(result.succeeded(), "Over-limit well-known body must fail closed during streaming");
        assertNotNull(result.failure());
        assertTrue(result.failure().getMessage().contains(BOUND_ORIGIN_KNOB),
                "Streaming rejection must name the same knob as the post-materialization rejection, but was: "
                        + result.failure().getMessage());
        assertTrue(result.failure().getMessage().contains(String.valueOf(maxContentSize)),
                "Streaming rejection must report the enforced ceiling, but was: " + result.failure().getMessage());
    }

    @Test
    @DisplayName("Should accept a discovery document above 8 KiB, bounded by maxHttpResponseSize and not maxPayloadSize")
    void shouldBoundDiscoveryDocumentByHttpResponseCeiling() throws Exception {
        try (MockWebServer server = new MockWebServer()) {
            server.setDispatcher(new LargeDiscoveryDispatcher());
            server.start();
            String wellKnownUrl = server.url(WELL_KNOWN_PATH).toString();

            Optional<String> withDefaults = resolverFor(wellKnownUrl, ParserConfig.builder().build()).getJwksUri();
            Optional<String> withSmallPayloadBound = resolverFor(wellKnownUrl,
                    ParserConfig.builder().maxPayloadSize(1024).build()).getJwksUri();
            Optional<String> withSmallHttpBound = resolverFor(wellKnownUrl,
                    ParserConfig.builder().maxHttpResponseSize(1024).build()).getJwksUri();

            assertAll("the discovery response is bounded by maxHttpResponseSize alone",
                    () -> assertTrue(withDefaults.isPresent(), "a document above 8 KiB passes the default ceiling"),
                    () -> assertTrue(withSmallPayloadBound.isPresent(), "maxPayloadSize must not bound the response"),
                    () -> assertTrue(withSmallHttpBound.isEmpty(), "a small maxHttpResponseSize rejects the document"));
        }
    }

    private static HttpWellKnownResolver resolverFor(String wellKnownUrl, ParserConfig parserConfig) {
        return WellKnownConfig.builder().allowLoopbackEgress(true).allowInsecureHttp(true)
                .wellKnownUrl(wellKnownUrl)
                .parserConfig(parserConfig)
                .retryConfig(RetryConfig.builder().maxAttempts(1).build())
                .build()
                .createResolver(new SecurityEventCounter());
    }

    /**
     * Serves a discovery document larger than the 8 KiB JWT-part bound: a valid issuer and
     * {@code jwks_uri} followed by a long {@code scopes_supported} array.
     */
    private static final class LargeDiscoveryDispatcher extends Dispatcher {

        @Override
        public MockResponse dispatch(RecordedRequest request) {
            HttpUrl url = request.getUrl();
            if (!WELL_KNOWN_PATH.equals(url.encodedPath())) {
                return new MockResponse(404, Headers.of(), "");
            }
            String issuer = url.newBuilder().encodedPath("/").build().toString();
            String scopes = IntStream.range(0, 1500)
                    .mapToObj("\"scope-%04d\""::formatted)
                    .collect(Collectors.joining(","));
            String document = """
                    {"issuer": "%s", "jwks_uri": "%sjwks.json", "scopes_supported": [%s]}
                    """.formatted(issuer, issuer, scopes);
            assertTrue(document.length() > 16 * 1024, "the served document must exceed 16 KiB");
            return new MockResponse(200, Headers.of("Content-Type", "application/json"), document);
        }
    }

    @Test
    @DisplayName("Should provide a bounded String BodyHandler")
    void shouldProvideAppropriateBodyHandler() {
        var bodyHandler = converter.getBodyHandler();

        assertNotNull(bodyHandler, "getBodyHandler must return a non-null body handler");

        // H2 (a0e4f81e) wraps the discovery body in a BoundedBodyHandler streaming size ceiling, so
        // the handler is deliberately no longer the plain HttpResponse.BodyHandlers.ofString. Assert
        // it still functions as a String body handler (produces a subscriber for a 200 response)
        // rather than pinning its now-bounded implementation class.
        HttpResponse.ResponseInfo responseInfo = BoundedBodyHandlerTestSupport.responseInfo(null);
        assertNotNull(bodyHandler.apply(responseInfo),
                "The bounded body handler must produce a subscriber for a successful response");
    }

    @Test
    @DisplayName("Should return APPLICATION_JSON content type")
    void shouldReturnApplicationJsonContentType() {
        var contentType = converter.contentType();

        assertNotNull(contentType);
        assertEquals(ContentType.APPLICATION_JSON, contentType);
    }
}
