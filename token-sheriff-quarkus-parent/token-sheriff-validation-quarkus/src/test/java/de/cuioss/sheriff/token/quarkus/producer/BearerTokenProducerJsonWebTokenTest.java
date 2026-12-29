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
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The {@link JsonWebToken} the producer hands out reads the JSON values of the token it validated:
 * a signed token goes through a real {@link TokenValidator}, and no value is supplied by the test.
 */
@DisplayName("The injected JsonWebToken returns the JSON values of the validated token")
class BearerTokenProducerJsonWebTokenTest {

    private static final OffsetDateTime AUTH_TIME = OffsetDateTime.of(2026, 1, 2, 3, 4, 5, 0, ZoneOffset.UTC);

    private TestTokenHolder holder;
    private TokenValidator validator;
    private HttpRequestResolverMock request;
    private BearerTokenProducer producer;

    @BeforeEach
    void setUp() {
        holder = TestTokenGenerators.accessTokens().next();
        holder.withClaim("auth_time", ClaimValue.forDateTime(String.valueOf(AUTH_TIME.toEpochSecond()), AUTH_TIME));
        holder.withClaim("amr", ClaimValue.forList("[pwd, otp]", List.of("pwd", "otp")));
        holder.withClaim("tenant", ClaimValue.forPlainString("blue"));
        validator = TokenValidator.builder().issuerConfig(holder.getIssuerConfig()).build();
        request = new HttpRequestResolverMock();
        producer = new BearerTokenProducer(validator, request, () -> EmptyJsonWebToken.INSTANCE,
                new BearerTokenRequestState(), List.of(),
                new BearerTokenProducer.Settings("Authorization", "__Host-Bearer", Optional.empty()));
    }

    @AfterEach
    void closeValidator() {
        validator.close();
    }

    @Test
    @DisplayName("a number claim and an array claim without a known type come back as JSON values, a text as text")
    void shouldReturnJsonValuesOfTheToken() {
        request.setBearerToken(holder.getRawToken());

        JsonWebToken token = producer.produceJsonWebToken();
        Number authTime = token.getClaim("auth_time");
        List<String> methods = token.getClaim("amr");
        String tenant = token.getClaim("tenant");

        assertAll(
                () -> assertEquals(holder.getSubject().orElseThrow(), token.getSubject(),
                        "non-vacuity: the token of the request was validated"),
                () -> assertEquals(AUTH_TIME.toInstant().toEpochMilli(), authTime.longValue(),
                        "a JSON number is a Number; the test token writes this date in milliseconds"),
                () -> assertEquals(List.of("pwd", "otp"), methods, "a JSON array is a List"),
                () -> assertEquals("blue", tenant));
    }

    @Test
    @DisplayName("without a token the empty JsonWebToken is handed out")
    void shouldHandOutEmptyTokenWithoutCredentials() {
        assertSame(EmptyJsonWebToken.INSTANCE, producer.produceJsonWebToken());
    }
}
