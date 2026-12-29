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
package de.cuioss.sheriff.token.quarkus.producer;

import de.cuioss.sheriff.token.quarkus.servlet.HttpRequestResolverMock;
import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static de.cuioss.sheriff.token.quarkus.producer.ProducerTestTokens.createAccessToken;
import static org.easymock.EasyMock.*;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A token cookie is sent by the browser with a request another site started, so the producer accepts it
 * for a request that can change state only when the request is shown to come from the application's own
 * origin, and refuses a request that holds the cookie twice. The {@code Authorization} header needs
 * neither check.
 */
@EnableTestLogger
@DisplayName("BearerTokenProducer protects the token cookie")
class BearerTokenProducerCookieTest {

    private static final String COOKIE = "__Host-Bearer";
    private static final String TOKEN = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.test.signature";
    private static final String ADDRESS = "https://app.example.com/api/orders";

    private TokenValidator tokenValidator;
    private HttpRequestResolverMock request;
    private BearerTokenProducer producer;

    @BeforeEach
    void setUp() {
        tokenValidator = createMock(TokenValidator.class);
        request = new HttpRequestResolverMock();
        producer = producer(Optional.empty());
    }

    private BearerTokenProducer producer(Optional<String> publicOrigin) {
        return new BearerTokenProducer(tokenValidator, request, () -> EmptyJsonWebToken.INSTANCE,
                new BearerTokenRequestState(), List.of(),
                new BearerTokenProducer.Settings("Cookie", COOKIE, publicOrigin));
    }

    private void expectValidation() {
        expect(tokenValidator.createAccessToken(anyObject(AccessTokenRequest.class)))
                .andReturn(createAccessToken());
        replay(tokenValidator);
    }

    private BearerTokenResult result() {
        return producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());
    }

    private void assertRefusedWithoutValidation(String message) {
        replay(tokenValidator);

        BearerTokenResult result = result();

        assertAll(
                () -> assertEquals(BearerTokenStatus.INVALID_REQUEST, result.getStatus()),
                () -> assertEquals(message, result.getErrorMessage().orElse(null)),
                () -> assertEquals(400, BearerTokenResponseFactory.createResponse(result).getStatus()));
        verify(tokenValidator);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
    @DisplayName("refuses a state-changing request with the cookie that another site sent")
    void shouldRefuseCrossSiteStateChange(String method) {
        request.setMethod(method).setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Origin", "https://evil.example.net").setHeader("Sec-Fetch-Site", "cross-site");

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriff_Q-107");
    }

    @Test
    @DisplayName("refuses a state-changing request with the cookie and neither Origin nor Sec-Fetch-Site")
    void shouldRefuseStateChangeWithoutEvidence() {
        request.setMethod("POST").setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN);

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
    }

    @Test
    @DisplayName("accepts the same-origin POST the browser marks with Sec-Fetch-Site")
    void shouldAcceptSameOriginPostByFetchSite() {
        request.setMethod("POST").setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Sec-Fetch-Site", "same-origin");
        expectValidation();

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result().getStatus());
        verify(tokenValidator);
    }

    @Test
    @DisplayName("accepts the same-origin POST whose Origin names the address of the request")
    void shouldAcceptSameOriginPostByOrigin() {
        request.setMethod("POST").setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Origin", "https://app.example.com");
        expectValidation();

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result().getStatus());
        verify(tokenValidator);
    }

    @Test
    @DisplayName("compares Origin with the configured public origin where one is set")
    void shouldCompareWithPublicOrigin() {
        producer = producer(Optional.of("https://public.example.com"));
        request.setMethod("POST").setRequestURI("http://10.0.0.7:8080/api/orders")
                .setHeader("Cookie", COOKIE + "=" + TOKEN).setHeader("Origin", "https://public.example.com");
        expectValidation();

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result().getStatus());
        verify(tokenValidator);
    }

    @Test
    @DisplayName("with a public origin set, an Origin that names the internal address is refused")
    void shouldRefuseInternalAddressWithPublicOrigin() {
        producer = producer(Optional.of("https://public.example.com"));
        request.setMethod("POST").setRequestURI("http://10.0.0.7:8080/api/orders")
                .setHeader("Cookie", COOKIE + "=" + TOKEN).setHeader("Origin", "http://10.0.0.7:8080");

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS"})
    @DisplayName("accepts the cross-site request of a safe method: it changes no state")
    void shouldAcceptCrossSiteSafeMethod(String method) {
        request.setMethod(method).setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Origin", "https://evil.example.net").setHeader("Sec-Fetch-Site", "cross-site");
        expectValidation();

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result().getStatus());
        verify(tokenValidator);
    }

    @ParameterizedTest
    @ValueSource(strings = {"cross-site", "same-site", "none"})
    @DisplayName("refuses a POST whose Origin matches when the browser says it is not same-origin")
    void shouldRefuseWhenFetchSiteContradictsOrigin(String fetchSite) {
        request.setMethod("POST").setRequestURI("http://app.example.com/api/orders")
                .setHeader("Cookie", COOKIE + "=" + TOKEN).setHeader("Origin", "http://app.example.com")
                .setHeader("Sec-Fetch-Site", fetchSite);

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
    }

    @Test
    @DisplayName("refuses the WebSocket handshake of another site: it is a GET that opens a channel")
    void shouldRefuseCrossSiteWebSocketHandshake() {
        request.setMethod("GET").setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Upgrade", "websocket").setHeader("Origin", "https://evil.example.com")
                .setHeader("Sec-Fetch-Site", "same-site");

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
    }

    @Test
    @DisplayName("accepts the WebSocket handshake of the application's own page")
    void shouldAcceptOwnWebSocketHandshake() {
        request.setMethod("GET").setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Upgrade", "websocket").setHeader("Origin", "https://app.example.com");
        expectValidation();

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result().getStatus());
        verify(tokenValidator);
    }

    @Test
    @DisplayName("refuses the cookie when the method of the request cannot be read, and says so in the log")
    void shouldRefuseWhenMethodIsUnreadable() {
        request = new HttpRequestResolverMock() {
            @Override
            public String resolveRequestMethod() {
                throw new IllegalStateException("no request");
            }
        };
        request.setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Origin", "https://evil.example.net");
        producer = producer(Optional.empty());

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "for a unreadable request");
    }

    @Test
    @DisplayName("VALIDATION-11.6: an unreadable method is refused also when the request says same-origin")
    void shouldRefuseUnreadableMethodFromOwnOrigin() {
        request = new HttpRequestResolverMock() {
            @Override
            public String resolveRequestMethod() {
                throw new IllegalStateException("no request");
            }
        };
        request.setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Sec-Fetch-Site", "same-origin").setHeader("Origin", "https://app.example.com");
        producer = producer(Optional.empty());

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
    }

    @Test
    @DisplayName("when the address cannot be read, only Sec-Fetch-Site can show the own origin")
    void shouldRefuseOriginWhenAddressIsUnreadable() {
        request = new HttpRequestResolverMock() {
            @Override
            public String resolveRequestUri() {
                throw new IllegalStateException("no request");
            }
        };
        request.setMethod("POST").setHeader("Cookie", COOKIE + "=" + TOKEN)
                .setHeader("Origin", "https://app.example.com");
        producer = producer(Optional.empty());

        assertRefusedWithoutValidation(BearerTokenProducer.CROSS_SITE_COOKIE_MESSAGE);
    }

    @Test
    @DisplayName("without the property the cookie name is the one with the __Host- prefix")
    void shouldReadDefaultNameFromConfiguration() {
        var settings = BearerTokenProducer.Settings.from(new TestConfig(Map.of()));

        assertEquals("__Host-Bearer", settings.tokenCookieName());
    }

    @Test
    @DisplayName("refuses a request that holds the cookie twice, also for a safe method")
    void shouldRefuseDoubledCookie() {
        request.setMethod("GET").setRequestURI(ADDRESS)
                .setHeader("Cookie", COOKIE + "=attacker.set.this; " + COOKIE + "=" + TOKEN);

        assertRefusedWithoutValidation(BearerTokenProducer.DOUBLED_COOKIE_MESSAGE);
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriff_Q-108");
    }

    @Test
    @DisplayName("refuses the cookie doubled over two Cookie headers")
    void shouldRefuseCookieDoubledOverHeaders() {
        request.setMethod("GET").setRequestURI(ADDRESS).setHeader("Cookie", COOKIE + "=first")
                .addHeader("Cookie", COOKIE + "=" + TOKEN);

        assertRefusedWithoutValidation(BearerTokenProducer.DOUBLED_COOKIE_MESSAGE);
    }

    @Test
    @DisplayName("the Authorization header is unchanged: a cross-site POST with a bearer token is validated")
    void shouldNotJudgeAuthorizationHeader() {
        request.setMethod("POST").setRequestURI(ADDRESS).setHeader("Authorization", "Bearer " + TOKEN)
                .setHeader("Origin", "https://evil.example.net").setHeader("Sec-Fetch-Site", "cross-site")
                .setHeader("Cookie", COOKIE + "=a; " + COOKIE + "=b");
        expectValidation();

        assertEquals(BearerTokenStatus.FULLY_VERIFIED, result().getStatus(),
                "a token in the header was set by the application's code; the cookies are not read");
        verify(tokenValidator);
    }

    @Test
    @DisplayName("a cross-site POST without the cookie is a request without a token, not a refused cookie")
    void shouldReportNoTokenWithoutCookie() {
        request.setMethod("POST").setRequestURI(ADDRESS).setHeader("Origin", "https://evil.example.net");
        replay(tokenValidator);

        assertEquals(BearerTokenStatus.NO_TOKEN_GIVEN, result().getStatus());
    }
}
