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
package de.cuioss.sheriff.token.quarkus.logging;

import de.cuioss.sheriff.token.quarkus.config.AccessLogFilterConfigResolver;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.TestLoggerFactory;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.vertx.core.http.HttpServerRequest;
import io.vertx.core.net.SocketAddress;
import jakarta.enterprise.inject.Instance;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.core.MultivaluedHashMap;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.UriInfo;
import org.easymock.EasyMock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.LogRecord;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What {@link CustomAccessLogFilter} writes for input a caller chooses: the entry stays one line, a
 * placeholder is filled once, the client address is the one of the connection, and a failure of the filter
 * leaves the response alone.
 */
@EnableTestLogger
@DisplayName("The access log entry for hostile input")
class CustomAccessLogFilterEntryTest {

    private static final String ENTRY_ID = "TokenSheriff_Q-24: ";

    private static final String REMOTE = "10.20.30.40";

    private static final String PATTERN = "{remoteAddr}|{method}|{path}|{status}|{userAgent}";

    private String method = "GET";

    private String path = "/api/test";

    private String userAgent = "TestAgent/1.0";

    private String remoteAddress = REMOTE;

    private final MultivaluedMap<String, String> headers = new MultivaluedHashMap<>();

    private final Map<String, String> settings = new HashMap<>(Map.of(JwtPropertyKeys.ACCESSLOG.ENABLED, "true",
            JwtPropertyKeys.ACCESSLOG.PATTERN, PATTERN));

    static Stream<Arguments> hostileValues() {
        return Stream.of(
                Arguments.of("path", "line\nbreak", "line\\nbreak"),
                Arguments.of("path", "cr\rlf", "cr\\rlf"),
                Arguments.of("path", "bell\u0007", "bell\\u0007"),
                Arguments.of("path", "{status}", "{status}"),
                Arguments.of("path", "{userAgent}", "{userAgent}"),
                Arguments.of("userAgent", "line\nbreak", "line\\nbreak"),
                Arguments.of("userAgent", "bell\u0007", "bell\\u0007"),
                Arguments.of("userAgent", "{status}", "{status}"),
                Arguments.of("method", "GET\nFAKE", "GET\\nFAKE"),
                Arguments.of("method", "{path}", "{path}"),
                Arguments.of("remote", "a\nb", "a\\nb"),
                Arguments.of("remote", "{path}", "{path}"));
    }

    @ParameterizedTest(name = "{0}: {2}")
    @MethodSource("hostileValues")
    @DisplayName("Should write a value of the caller escaped and never expand it again")
    void shouldWriteHostileValueAsOneInertText(String field, String hostile, String written) {
        Map<String, String> expected = new HashMap<>(Map.of("path", "/api/test", "userAgent", "TestAgent/1.0",
                "method", "GET", "remote", REMOTE));
        switch (field) {
            case "path" -> path = "/api/" + hostile;
            case "userAgent" -> userAgent = hostile;
            case "method" -> method = hostile;
            default -> remoteAddress = hostile;
        }
        expected.put(field, "path".equals(field) ? "/api/" + written : written);

        filter().filter(request(), response(500));

        assertEquals(List.of(expected.get("remote") + "|" + expected.get("method") + "|" + expected.get("path")
                + "|500|" + expected.get("userAgent")), entries());
    }

    @Test
    @DisplayName("Should cut an over-long value")
    void shouldBoundTheLengthOfAValue() {
        userAgent = "A".repeat(5000);

        filter().filter(request(), response(500));

        assertEquals(1, entries().size());
        assertTrue(entries().getFirst().length() < 600, "the entry is bounded: " + entries().getFirst().length());
    }

    @ParameterizedTest(name = "{0}: {1}")
    @CsvSource(textBlock = """
            X-Forwarded-For, 6.6.6.6
            X-Forwarded-For, ','
            X-Real-IP,       6.6.6.6
            Forwarded,       for=6.6.6.6
            Forwarded,       For=6.6.6.6
            CF-Connecting-IP, 6.6.6.6
            """)
    @DisplayName("Should write the address of the connection, whatever a forwarding header of the caller says")
    void shouldIgnoreForwardingHeaders(String header, String value) {
        headers.add(header, value);

        assertDoesNotThrow(() -> filter().filter(request(), response(500)));

        assertEquals(List.of(REMOTE + "|GET|/api/test|500|TestAgent/1.0"), entries());
    }

    @Test
    @DisplayName("Should write a dash for an address that cannot be resolved")
    void shouldWriteDashWithoutAddress() {
        CustomAccessLogFilter filter = new CustomAccessLogFilter(resolver(), null);

        filter.filter(request(), response(500));

        assertEquals(List.of("-|GET|/api/test|500|TestAgent/1.0"), entries());
    }

    @Test
    @DisplayName("Should leave status and body alone and report once when writing the entry fails")
    void shouldLeaveResponseUnchangedWhenEntryFails() {
        ContainerRequestContext failing = EasyMock.niceMock(ContainerRequestContext.class);
        UriInfo uriInfo = EasyMock.niceMock(UriInfo.class);
        EasyMock.expect(uriInfo.getPath()).andReturn(path).anyTimes();
        EasyMock.expect(failing.getUriInfo()).andReturn(uriInfo).anyTimes();
        EasyMock.expect(failing.getMethod()).andThrow(new UnsupportedOperationException("no method")).anyTimes();
        // A strict mock: any call that changes the response fails the test
        ContainerResponseContext response = EasyMock.strictMock(ContainerResponseContext.class);
        EasyMock.expect(response.getStatus()).andReturn(500).anyTimes();
        EasyMock.replay(failing, uriInfo, response);
        CustomAccessLogFilter filter = filter();

        assertDoesNotThrow(() -> filter.filter(failing, response));
        assertDoesNotThrow(() -> filter.filter(failing, response));

        EasyMock.verify(response);
        assertEquals(List.of(), entries());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriff_Q-105");
    }

    @Test
    @DisplayName("Should log a path beyond the matched length although its first characters end like an excluded pattern")
    void shouldLogOverlongPathThatStartsLikeAnExcludedOne() {
        settings.put(JwtPropertyKeys.ACCESSLOG.EXCLUDE_PATHS, "/**/*.css");
        String start = "/jwt/" + "a".repeat(2048 - "/jwt/".length() - ".css".length()) + ".css";
        path = start + "/delete";

        filter().filter(request(), response(500));

        assertEquals(1, entries().size(), "the request must not escape the log");
    }

    @Test
    @DisplayName("Should not log a path of the matched length that an exclude pattern covers")
    void shouldExcludePathOfMatchedLength() {
        settings.put(JwtPropertyKeys.ACCESSLOG.EXCLUDE_PATHS, "/**/*.css");
        path = "/jwt/" + "a".repeat(2048 - "/jwt/".length() - ".css".length()) + ".css";

        filter().filter(request(), response(500));

        assertEquals(List.of(), entries());
    }

    @Test
    @DisplayName("Should log a path with a line break that an include pattern covers")
    void shouldMatchPathWithLineBreak() {
        settings.put(JwtPropertyKeys.ACCESSLOG.INCLUDE_PATHS, "/jwt/**");
        path = "/jwt/a\nb";

        filter().filter(request(), response(500));

        assertEquals(List.of(REMOTE + "|GET|/jwt/a\\nb|500|TestAgent/1.0"), entries());
    }

    @Test
    @DisplayName("Should decide a path of the matched length that matches no pattern of many wildcards within a second")
    void shouldMatchInBoundedTime() {
        settings.put(JwtPropertyKeys.ACCESSLOG.INCLUDE_PATHS, "/**a**a**a**a**a**a**a**a/end");
        path = "/" + "a".repeat(2047);
        CustomAccessLogFilter filter = filter();
        ContainerRequestContext request = request();
        ContainerResponseContext response = response(500);

        assertTimeoutPreemptively(Duration.ofSeconds(1), () -> filter.filter(request, response));

        assertEquals(List.of(), entries());
    }

    private AccessLogFilterConfigResolver resolver() {
        return new AccessLogFilterConfigResolver(new TestConfig(settings));
    }

    /** A filter whose connection reports {@link #remoteAddress}. */
    private CustomAccessLogFilter filter() {
        SocketAddress socketAddress = EasyMock.niceMock(SocketAddress.class);
        EasyMock.expect(socketAddress.host()).andReturn(remoteAddress).anyTimes();
        HttpServerRequest vertxRequest = EasyMock.niceMock(HttpServerRequest.class);
        EasyMock.expect(vertxRequest.remoteAddress()).andReturn(socketAddress).anyTimes();
        @SuppressWarnings("unchecked")
        Instance<HttpServerRequest> vertxInstance = EasyMock.niceMock(Instance.class);
        EasyMock.expect(vertxInstance.isUnsatisfied()).andReturn(false).anyTimes();
        EasyMock.expect(vertxInstance.get()).andReturn(vertxRequest).anyTimes();
        EasyMock.replay(socketAddress, vertxRequest, vertxInstance);
        return new CustomAccessLogFilter(resolver(), vertxInstance);
    }

    private ContainerRequestContext request() {
        ContainerRequestContext request = EasyMock.niceMock(ContainerRequestContext.class);
        UriInfo uriInfo = EasyMock.niceMock(UriInfo.class);
        EasyMock.expect(uriInfo.getPath()).andReturn(path).anyTimes();
        EasyMock.expect(request.getUriInfo()).andReturn(uriInfo).anyTimes();
        EasyMock.expect(request.getMethod()).andReturn(method).anyTimes();
        EasyMock.expect(request.getHeaders()).andReturn(headers).anyTimes();
        EasyMock.expect(request.getHeaderString("User-Agent")).andReturn(userAgent).anyTimes();
        EasyMock.replay(request, uriInfo);
        return request;
    }

    private static ContainerResponseContext response(int status) {
        ContainerResponseContext response = EasyMock.niceMock(ContainerResponseContext.class);
        EasyMock.expect(response.getStatus()).andReturn(status).anyTimes();
        EasyMock.replay(response);
        return response;
    }

    /** The access log entries written so far, without the identifier of the record. */
    private static List<String> entries() {
        return List.copyOf(TestLoggerFactory.getTestHandler().resolveLogMessagesContaining(TestLogLevel.INFO, ENTRY_ID))
                .stream().map(LogRecord::getMessage).map(message -> message.substring(ENTRY_ID.length())).toList();
    }
}
