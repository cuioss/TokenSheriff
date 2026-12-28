/*
 * Copyright © 2025 CUI-OpenSource-Software (info@cuioss.de)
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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.client.token.UserInfoClient;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Stream;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bound on the nesting of an answer ({@code CLIENT-41}): the JSON parser descends once per level,
 * so a text nested deep enough ends in a {@link StackOverflowError}. The scan before the parser refuses
 * such a text on every path that reads an answer, also one that hides its brackets behind a quote the
 * parser does not read as the start of a string.
 */
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("The client refuses an answer nested too deep before the parser reads it")
class ProviderAnswerNestingTest {

    private static final int LIMIT = 10;
    private static final String REFUSAL = "deeper than " + LIMIT + " levels";

    /**
     * A quote after a digit is no string start for the parser, which reads on and descends into every
     * bracket behind it.
     */
    private static final String HIDDEN_NESTING = "{\"a\":[1\"," + "[".repeat(30_000);

    @Getter
    private final ProviderAnswerHandlingTest.AnswerDispatcher moduleDispatcher =
            new ProviderAnswerHandlingTest.AnswerDispatcher();

    @BeforeEach
    void resetDispatcher() {
        moduleDispatcher.reset();
    }

    static Stream<Arguments> texts() {
        return Stream.of(
                Arguments.of("as deep as the limit", "[".repeat(LIMIT) + "]".repeat(LIMIT), false),
                Arguments.of("one level deeper", "[".repeat(LIMIT + 1) + "]".repeat(LIMIT + 1), true),
                Arguments.of("objects and arrays mixed", "{\"a\":[".repeat(6) + "1" + "]}".repeat(6), true),
                Arguments.of("levels closed before the next open",
                        "[" + "[[[[[1]]]]],".repeat(50) + "1]", false),
                Arguments.of("brackets inside a string", "{\"a\":\"" + "[".repeat(50) + "\"}", false),
                Arguments.of("an escaped quote inside a string",
                        "{\"a\":\"\\\"" + "[".repeat(50) + "\"}", false),
                Arguments.of("an escaped backslash that ends a string",
                        "{\"a\":\"\\\\\",\"b\":" + "[".repeat(LIMIT + 1) + "}", true),
                Arguments.of("a string that never ends", "{\"a\":\"" + "[".repeat(50), false),
                Arguments.of("a quote after a digit", "{\"a\":1\"}", true),
                Arguments.of("nesting behind a quote after a digit", HIDDEN_NESTING, true),
                Arguments.of("a quote after a closed string", "{\"a\":\"b\"\"" + "[".repeat(50) + "\"}", true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("texts")
    @DisplayName("Should count the levels a parser would descend into")
    void shouldCountTheLevels(String name, String text, boolean refused) {
        ProviderAnswerLimits limits = ProviderAnswerLimits.ofDiscovery();

        assertEquals(refused, limits.nestsTooDeep(text.getBytes(StandardCharsets.UTF_8)), name);
    }

    @Test
    @DisplayName("Should refuse a token answer with hidden nesting")
    void shouldRefuseTheTokenAnswer(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, HIDDEN_NESTING);
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        RedeemedResponseException refused = assertThrows(RedeemedResponseException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertTrue(refused.getMessage().contains(REFUSAL), refused.getMessage());
    }

    @Test
    @DisplayName("Should report the status of a token error answer with hidden nesting, without reading it")
    void shouldNotReadTheTokenErrorAnswer(URIBuilder uriBuilder) {
        moduleDispatcher.answer(400, HIDDEN_NESTING);
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        TransportException refused = assertThrows(TransportException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertTrue(refused.getMessage().contains("400"), refused.getMessage());
    }

    @Test
    @DisplayName("Should refuse a pushed authorization answer with hidden nesting")
    void shouldRefuseThePushedAuthorizationAnswer(URIBuilder uriBuilder) {
        moduleDispatcher.answer(201, HIDDEN_NESTING);
        var client = new ParClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "par");
        Map<String, String> parameters = Map.of("state", Generators.letterStrings(8, 16).next());
        var authentication = new ClientSecretBasicAuth(Generators.letterStrings(8, 16).next(),
                Generators.letterStrings(8, 16).next());

        TransportException refused = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, parameters, authentication));

        assertTrue(refused.getMessage().contains(REFUSAL), refused.getMessage());
    }

    @Test
    @DisplayName("Should refuse a userinfo answer with hidden nesting")
    void shouldRefuseTheUserInfoAnswer(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, HIDDEN_NESTING);
        var client = new UserInfoClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "userinfo");
        String accessToken = Generators.letterStrings(20, 40).next();

        TransportException refused = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken));

        assertTrue(refused.getMessage().contains(REFUSAL), refused.getMessage());
    }

    @Test
    @DisplayName("Should refuse a discovery document with hidden nesting")
    void shouldRefuseTheDiscoveryDocument(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, HIDDEN_NESTING);
        var resolver = new DiscoveryResolver(config(uriBuilder));

        TransportException refused = assertThrows(TransportException.class, resolver::resolve);

        assertTrue(refused.getMessage().contains(REFUSAL), refused.getMessage());
    }

    private static String endpoint(URIBuilder uriBuilder, String segment) {
        return uriBuilder.addPathSegment(segment).buildAsString();
    }

    private static ClientConfiguration config(URIBuilder uriBuilder) {
        String issuer = uriBuilder.buildAsString();
        return ClientConfiguration.builder()
                .issuer(issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer)
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(12, 24).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }
}
