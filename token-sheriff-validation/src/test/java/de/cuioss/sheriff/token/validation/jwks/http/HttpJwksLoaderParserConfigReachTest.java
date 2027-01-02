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
package de.cuioss.sheriff.token.validation.jwks.http;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.commons.transport.LoaderStatus;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.commons.transport.TransportLogMessages;
import de.cuioss.sheriff.token.validation.test.InMemoryKeyMaterialHandler;
import de.cuioss.sheriff.token.validation.test.dispatcher.JwksResolveDispatcher;
import de.cuioss.sheriff.token.validation.test.dispatcher.StallingKeyServer;
import de.cuioss.sheriff.token.validation.test.dispatcher.WellKnownDispatcher;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.dispatcher.CombinedDispatcher;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The {@link ParserConfig} of a {@link HttpJwksLoaderConfig} reaches both places that parse a
 * document of the key server: the discovery document and the key set. Each test serves a document
 * the default limits accept and sets a string limit below one of its values, so the document is
 * refused only if the configuration was handed on. The parser applies the string limit to a value
 * that outgrows its first buffer, so each value that is to be refused is some hundred characters long.
 */
@EnableTestLogger
@DisplayName("HttpJwksLoader: the parser configuration reaches discovery and key set parsing")
class HttpJwksLoaderParserConfigReachTest {

    /** Above every URL of the dispatcher's discovery document and below the modulus of an RSA key. */
    private static final int BELOW_A_KEY_VALUE = 200;
    /**
     * The record of a key set refused for the string limit. The key set converter counts no event of
     * its own, so the record with the configured limit is what shows that the limit arrived.
     */
    private static final String STRING_LIMIT_REFUSAL = TransportLogMessages.WARN.JWKS_PARSE_IO_ERROR
            .resolveIdentifierString() + ": Failed to parse JWKS content: Maximum string buffer limit exceeded: '"
            + BELOW_A_KEY_VALUE + "'";

    private final WellKnownDispatcher wellKnownDispatcher = new WellKnownDispatcher();
    private final JwksResolveDispatcher jwksDispatcher = new JwksResolveDispatcher();

    private MockWebServer server;
    private SecurityEventCounter counter;

    @BeforeEach
    void setUp() throws IOException {
        server = new MockWebServer();
        server.setDispatcher(new CombinedDispatcher(wellKnownDispatcher, jwksDispatcher));
        server.start();
        counter = new SecurityEventCounter();
    }

    @AfterEach
    void tearDown() {
        server.close();
    }

    private HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder discovery() {
        return HttpJwksLoaderConfig.builder()
                .wellKnownUrl(server.url(WellKnownDispatcher.LOCAL_PATH).toString())
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .refreshIntervalSeconds(0)
                .retryConfig(RetryConfig.builder().maxAttempts(1).build());
    }

    private HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder direct() {
        return HttpJwksLoaderConfig.builder()
                .jwksUrl(server.url(JwksResolveDispatcher.LOCAL_PATH).toString())
                .issuerIdentifier("https://issuer.example.com")
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .refreshIntervalSeconds(0)
                .retryConfig(RetryConfig.builder().maxAttempts(1).build());
    }

    /**
     * A discovery document whose issuer is longer than {@link #BELOW_A_KEY_VALUE}, as a complete HTTP answer. The
     * server gives this answer to every request, so the document is a key set as well.
     */
    private static byte[] discoveryAnswerWithALongIssuer(StallingKeyServer keyServer) {
        String body = "{\"issuer\":\"" + keyServer.url("/" + "x".repeat(300)) + "\",\"jwks_uri\":\""
                + keyServer.url("/jwks") + "\"," + InMemoryKeyMaterialHandler.createDefaultJwks().strip().substring(1);
        return ("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                + body.getBytes(StandardCharsets.UTF_8).length + "\r\nConnection: close\r\n\r\n" + body)
                .getBytes(StandardCharsets.UTF_8);
    }

    private static HttpJwksLoaderConfig.HttpJwksLoaderConfigBuilder discoveryOn(StallingKeyServer keyServer) {
        return HttpJwksLoaderConfig.builder()
                .wellKnownUrl(keyServer.url("/.well-known/openid-configuration"))
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .refreshIntervalSeconds(0)
                .retryConfig(RetryConfig.builder().maxAttempts(1).build());
    }

    @Test
    @DisplayName("Control: with the default limits the key sets are loaded, directly and behind discovery")
    void shouldLoadWithTheDefaultLimits() {
        try (HttpJwksLoader viaDiscovery = new HttpJwksLoader(discovery().build());
             HttpJwksLoader directly = new HttpJwksLoader(direct().build())) {
            assertEquals(LoaderStatus.OK, viaDiscovery.initJWKSLoader(counter).join());
            assertEquals(LoaderStatus.OK, directly.initJWKSLoader(counter).join());
            assertFalse(directly.getKeyIds().isEmpty());
            assertEquals(0, counter.getCount(EventType.JWKS_JSON_PARSE_FAILED));
        }
    }

    @Test
    @DisplayName("Control: with the default limits the discovery document with the long issuer is accepted")
    void shouldAcceptTheLongIssuerWithTheDefaultLimits() {
        try (StallingKeyServer keyServer = new StallingKeyServer("{}")) {
            keyServer.answerWith(discoveryAnswerWithALongIssuer(keyServer));
            try (HttpJwksLoader loader = new HttpJwksLoader(discoveryOn(keyServer).build())) {
                loader.initJWKSLoader(counter).join();

                assertEquals(2, keyServer.requests(), "the document was accepted, so its jwks_uri was fetched");
                assertEquals(0, counter.getCount(EventType.JWKS_JSON_PARSE_FAILED));
            }
        }
    }

    @Test
    @DisplayName("A string limit below the issuer of the discovery document refuses it, counted once, and no key set is fetched")
    void shouldApplyTheStringLimitToTheDiscoveryDocument() {
        ParserConfig small = ParserConfig.builder().maxStringLength(BELOW_A_KEY_VALUE).build();

        try (StallingKeyServer keyServer = new StallingKeyServer("{}")) {
            keyServer.answerWith(discoveryAnswerWithALongIssuer(keyServer));
            try (HttpJwksLoader loader = new HttpJwksLoader(discoveryOn(keyServer).parserConfig(small).build())) {
                LoaderStatus status = loader.initJWKSLoader(counter).join();

                assertEquals(LoaderStatus.ERROR, status);
                assertTrue(loader.getKeyIds().isEmpty());
                assertEquals(1, counter.getCount(EventType.JWKS_JSON_PARSE_FAILED));
                assertEquals(1, keyServer.requests(), "the jwks_uri of a refused document is not fetched");
            }
        }
    }

    @Test
    @DisplayName("A string limit below a key value refuses the key set behind discovery, the discovery document passes")
    void shouldApplyTheStringLimitToTheKeySetBehindDiscovery() {
        ParserConfig small = ParserConfig.builder().maxStringLength(BELOW_A_KEY_VALUE).build();

        try (HttpJwksLoader loader = new HttpJwksLoader(discovery().parserConfig(small).build())) {
            LoaderStatus status = loader.initJWKSLoader(counter).join();

            assertEquals(LoaderStatus.ERROR, status);
            assertTrue(loader.getKeyIds().isEmpty());
            assertEquals(1, jwksDispatcher.getCallCounter(), "the discovery document was accepted");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, STRING_LIMIT_REFUSAL);
        }
    }

    @Test
    @DisplayName("A string limit below a key value refuses a key set that is configured directly")
    void shouldApplyTheStringLimitToADirectKeySet() {
        ParserConfig small = ParserConfig.builder().maxStringLength(BELOW_A_KEY_VALUE).build();

        try (HttpJwksLoader loader = new HttpJwksLoader(direct().parserConfig(small).build())) {
            LoaderStatus status = loader.initJWKSLoader(counter).join();

            assertEquals(LoaderStatus.ERROR, status);
            assertTrue(loader.getKeyIds().isEmpty());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, STRING_LIMIT_REFUSAL);
        }
    }
}
