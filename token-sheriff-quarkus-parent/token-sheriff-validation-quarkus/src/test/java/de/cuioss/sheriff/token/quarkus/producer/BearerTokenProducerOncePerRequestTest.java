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

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.quarkus.servlet.HttpRequestResolverMock;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.dpop.DpopConfig;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.security.SignatureAlgorithmPreferences;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import jakarta.ws.rs.core.Response;
import org.easymock.Capture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.AbstractList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static de.cuioss.sheriff.token.quarkus.producer.ProducerTestTokens.createAccessToken;
import static org.easymock.EasyMock.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * One validation per request, the {@code DPoP} scheme and its challenge in {@link BearerTokenProducer}.
 * <p>
 * The validator is a strict mock that expects one call: a second validation of the same request fails
 * the test with the mock's own error. One {@link BearerTokenRequestState} stands for one request.
 */
@EnableTestLogger
@DisplayName("BearerTokenProducer validates a request once")
class BearerTokenProducerOncePerRequestTest {

    private static final String TOKEN = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJ1c2VyIn0.c2lnbmF0dXJl";

    private TokenValidator tokenValidator;
    private HttpRequestResolverMock request;
    private BearerTokenProducer producer;

    @BeforeEach
    void setUp() {
        tokenValidator = createStrictMock(TokenValidator.class);
        request = new HttpRequestResolverMock();
        producer = producerFor(new BearerTokenRequestState(), List.of());
    }

    private BearerTokenProducer producerFor(BearerTokenRequestState state, List<IssuerConfig> issuers) {
        return new BearerTokenProducer(tokenValidator, request, () -> EmptyJsonWebToken.INSTANCE, state, issuers,
                new BearerTokenProducer.Settings("Authorization", "Bearer", Optional.empty()));
    }

    private static AccessTokenContent tokenWithScope(String scope) {
        return createAccessToken(Map.of(ClaimName.SCOPE.getName(), ClaimValue.forList(scope, List.of(scope))));
    }

    @Test
    @DisplayName("The check of @BearerAuth and the injected JsonWebToken share one validation")
    void shouldValidateOnceForInterceptorAndJsonWebToken() {
        request.setBearerToken(TOKEN);
        expect(tokenValidator.createAccessToken(anyObject(AccessTokenRequest.class)))
                .andReturn(tokenWithScope("read")).once();
        replay(tokenValidator);

        BearerTokenResult interceptorCheck = producer.getBearerTokenResult(Set.of("read"), Set.of(), Set.of());
        var jsonWebToken = producer.produceJsonWebToken();

        assertAll(
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, interceptorCheck.getStatus()),
                () -> assertEquals("test-subject", jsonWebToken.getSubject(),
                        "the method behind @BearerAuth must see the caller, not the empty token"));
        verify(tokenValidator);
    }

    @Test
    @DisplayName("Each caller's requirements are applied to the held token")
    void shouldApplyEachCallersRequirements() {
        request.setBearerToken(TOKEN);
        expect(tokenValidator.createAccessToken(anyObject(AccessTokenRequest.class)))
                .andReturn(tokenWithScope("read")).once();
        replay(tokenValidator);

        BearerTokenResult outer = producer.getBearerTokenResult(Set.of("read"), Set.of(), Set.of());
        BearerTokenResult nested = producer.getBearerTokenResult(Set.of("read"), Set.of("admin"), Set.of());
        BearerTokenResult plain = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, outer.getStatus()),
                () -> assertEquals(BearerTokenStatus.CONSTRAINT_VIOLATION, nested.getStatus()),
                () -> assertEquals(Set.of("admin"), nested.getMissingRoles()),
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, plain.getStatus()));
        verify(tokenValidator);
    }

    @Test
    @DisplayName("A refusal is held as well and not validated again")
    void shouldHoldRefusal() {
        request.setBearerToken(TOKEN);
        expect(tokenValidator.createAccessToken(anyObject(AccessTokenRequest.class)))
                .andThrow(new TokenValidationException(EventType.DPOP_REPLAY_DETECTED, "replayed")).once();
        replay(tokenValidator);

        BearerTokenResult first = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());
        BearerTokenResult second = producer.getBearerTokenResult(Set.of("read"), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.PARSING_ERROR, first.getStatus()),
                () -> assertEquals(BearerTokenStatus.PARSING_ERROR, second.getStatus()),
                () -> assertEquals(Set.of("read"), second.getRequiredScopes()),
                () -> assertSame(EmptyJsonWebToken.INSTANCE, producer.produceJsonWebToken()));
        verify(tokenValidator);
    }

    @Test
    @DisplayName("A validation that ended with an exception is not run again: a DPoP proof may be used by then")
    void shouldNotValidateAgainAfterAnException() {
        request.setBearerToken(TOKEN);
        expect(tokenValidator.createAccessToken(anyObject(AccessTokenRequest.class)))
                .andThrow(new IllegalArgumentException("a rule of the application failed")).once();
        replay(tokenValidator);
        Set<String> none = Set.of();

        assertThrows(IllegalArgumentException.class, () -> producer.getBearerTokenResult(none, none, none));
        IllegalStateException second = assertThrows(IllegalStateException.class,
                () -> producer.getBearerTokenResult(none, none, none));

        assertTrue(second.getMessage().contains("not run again"), second.getMessage());
        verify(tokenValidator);
    }

    @Test
    @DisplayName("The next request is validated again")
    void shouldValidateEachRequest() {
        request.setBearerToken(TOKEN);
        expect(tokenValidator.createAccessToken(anyObject(AccessTokenRequest.class)))
                .andReturn(tokenWithScope("read"))
                .andThrow(new TokenValidationException(EventType.DPOP_REPLAY_DETECTED, "replayed"));
        replay(tokenValidator);
        BearerTokenProducer nextRequest = producerFor(new BearerTokenRequestState(), List.of());

        BearerTokenResult first = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());
        BearerTokenResult second = nextRequest.getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, first.getStatus()),
                () -> assertEquals(BearerTokenStatus.PARSING_ERROR, second.getStatus()),
                () -> assertEquals(EventType.DPOP_REPLAY_DETECTED, second.getErrorEventType().orElseThrow()));
        verify(tokenValidator);
    }

    @ParameterizedTest(name = "Authorization: {0} <token>")
    @ValueSource(strings = {"DPoP", "dpop", "Bearer"})
    @DisplayName("The token of the DPoP scheme reaches the validator with its headers (RFC 9449 §7.1)")
    void shouldReadDpopScheme(String scheme) {
        request.setHeader("Authorization", scheme + " " + TOKEN);
        request.setHeader("DPoP", "proof");
        Capture<AccessTokenRequest> validated = newCapture();
        expect(tokenValidator.createAccessToken(capture(validated))).andReturn(tokenWithScope("read")).once();
        replay(tokenValidator);

        BearerTokenResult result = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.FULLY_VERIFIED, result.getStatus()),
                () -> assertEquals(TOKEN, validated.getValue().tokenString()),
                () -> assertEquals(List.of(scheme + " " + TOKEN),
                        validated.getValue().httpHeaders().get("Authorization"),
                        "the pipeline judges the scheme by this header"),
                () -> assertEquals(List.of("proof"), validated.getValue().httpHeaders().get("DPoP")));
        verify(tokenValidator);
    }

    @ParameterizedTest(name = "\"{0}\" is refused: {1}")
    @CsvSource({"'DPoP  ', " + BearerTokenProducer.EMPTY_DPOP_TOKEN_MESSAGE,
            "DPoP one two, " + BearerTokenProducer.MALFORMED_DPOP_TOKEN_MESSAGE})
    @DisplayName("Unusable credentials of the DPoP scheme are an invalid request")
    void shouldRefuseMalformedDpopCredentials(String authorization, String reason) {
        request.setHeader("Authorization", authorization);
        replay(tokenValidator);

        BearerTokenResult result = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.INVALID_REQUEST, result.getStatus()),
                () -> assertEquals(reason, result.getErrorMessage().orElseThrow()));
        verify(tokenValidator);
    }

    @Test
    @DisplayName("An application whose issuer list cannot be built answers a request without a token with a plain 401")
    void shouldAnswerWithoutChallengeWhenNoIssuerListExists() {
        List<IssuerConfig> unavailable = new AbstractList<>() {

            @Override
            public IssuerConfig get(int index) {
                throw new IllegalStateException("No issuer configurations found in properties");
            }

            @Override
            public int size() {
                throw new IllegalStateException("No issuer configurations found in properties");
            }
        };
        replay(tokenValidator);
        BearerTokenProducer withoutIssuers = producerFor(new BearerTokenRequestState(), unavailable);

        BearerTokenResult result = withoutIssuers.getBearerTokenResult(Set.of(), Set.of(), Set.of());

        assertAll(
                () -> assertEquals(BearerTokenStatus.NO_TOKEN_GIVEN, result.getStatus()),
                () -> assertEquals(List.of(), result.getDpopAlgorithms()));
    }

    @Test
    @DisplayName("A 401 names the DPoP scheme and its algorithms where an issuer accepts DPoP")
    void shouldChallengeWithDpopWhereAnIssuerAcceptsIt() {
        IssuerConfig dpopIssuer = IssuerConfig.builder()
                .issuerIdentifier("https://dpop.example")
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .algorithmPreferences(new SignatureAlgorithmPreferences(List.of("ES256", "PS256")))
                .dpopConfig(DpopConfig.builder().build())
                .build();
        IssuerConfig plainIssuer = IssuerConfig.builder()
                .issuerIdentifier("https://plain.example")
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .build();
        replay(tokenValidator);
        BearerTokenProducer withDpop =
                producerFor(new BearerTokenRequestState(), List.of(plainIssuer, dpopIssuer));

        Response challenged = withDpop.getBearerTokenResult(Set.of(), Set.of(), Set.of()).createErrorResponse();
        Response plain = producer.getBearerTokenResult(Set.of(), Set.of(), Set.of()).createErrorResponse();

        assertAll(
                () -> assertEquals(401, challenged.getStatus()),
                () -> assertEquals(List.of("DPoP realm=\"protected-resource\", algs=\"ES256 PS256\"",
                                "Bearer realm=\"protected-resource\""),
                        challenged.getStringHeaders().get("WWW-Authenticate")),
                () -> assertEquals(List.of("Bearer realm=\"protected-resource\""),
                        plain.getStringHeaders().get("WWW-Authenticate"),
                        "without an issuer that accepts DPoP the answer is unchanged"));
    }
}
