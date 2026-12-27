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
package de.cuioss.sheriff.token.bff.quarkus.config;

import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import io.quarkus.arc.SyntheticCreationalContext;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * An application whose bearer endpoints cannot tell an access token from the ID token of a login does not
 * start ({@code BFF-12}; RFC 8725, section 3.12: the rules of two kinds of token must exclude each other).
 * The issuer entry of the login separates the kinds by the audience of access tokens, by
 * {@code access-token-required-claims} or by an {@code expected-token-type} that names a kind; an endpoint
 * separates them by a required scope.
 */
@DisplayName("Bearer endpoints that cannot tell an access token from the ID token of a login")
class BearerTokenKindSeparationTest {

    private static final String ISSUER = "https://idp.example.com/realms/main";
    private static final String ENTRY = "main";
    private static final String ENDPOINT = "@BearerAuth on method org.example.Orders#list";
    private static final BearerEndpointsWithoutScope ONE_ENDPOINT = new BearerEndpointsWithoutScope(List.of(ENDPOINT));

    private static final String ENABLED = JwtPropertyKeys.ISSUERS.ENABLED.formatted(ENTRY);
    private static final String ISSUER_IDENTIFIER = JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(ENTRY);
    private static final String EXPECTED_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ENTRY);
    private static final String ACCESS_TOKEN_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE
            .formatted(ENTRY);
    private static final String ID_TOKEN_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_ID_TOKEN_AUDIENCE.formatted(ENTRY);
    private static final String REQUIRED_CLAIMS = JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS.formatted(ENTRY);
    private static final String EXPECTED_TYPE = JwtPropertyKeys.ISSUERS.EXPECTED_TOKEN_TYPE.formatted(ENTRY);
    private static final String SHARED_ALLOWED = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED
            .formatted(ENTRY);
    private static final String AUDIENCE_DISABLED = JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED
            .formatted(ENTRY);

    /**
     * A switched-on extension whose login issuer has the entry {@code main}, which checks no audience, plus
     * {@code more}; an empty value removes a key.
     */
    private static Config config(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, ISSUER);
        properties.put(ClientRuntimeConfig.CLIENT_ID, "my-client");
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "bff-client-secret-for-tests");
        properties.put(ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback");
        properties.put(ClientRuntimeConfig.SCOPES, "openid");
        properties.put(ENABLED, "true");
        properties.put(ISSUER_IDENTIFIER, ISSUER);
        properties.put(AUDIENCE_DISABLED, "true");
        properties.putAll(more);
        properties.values().removeIf(String::isEmpty);
        return new SmallRyeConfigBuilder().addDefaultInterceptors().addDiscoveredInterceptors()
                .withDefaultValues(properties).build();
    }

    private static String refusal(Config config, BearerEndpointsWithoutScope endpoints) {
        return assertThrows(IllegalStateException.class,
                () -> BffConfigMapper.entriesAcceptingIdTokenAsBearerToken(config, endpoints)).getMessage();
    }

    @Nested
    @DisplayName("fails the start")
    class Refused {

        @Test
        @DisplayName("naming the entry, the endpoint and the four ways out")
        void shouldNameEntryEndpointAndWaysOut() {
            String message = refusal(config(Map.of()), ONE_ENDPOINT);

            assertAll(
                    () -> assertTrue(message.startsWith("Issuer entry '" + ENTRY + "' of the login cannot tell an"
                            + " access token from the ID token of a login"), message),
                    () -> assertTrue(message.contains(ENDPOINT + " takes a bearer token without a required scope."),
                            message),
                    () -> assertTrue(message.contains("Name the audience of your API in '" + EXPECTED_AUDIENCE + "'"),
                            message),
                    () -> assertTrue(message.contains("or require a scope at every place that takes a bearer token"),
                            message),
                    () -> assertTrue(message.contains("or set '" + REQUIRED_CLAIMS + "' to a claim only an access"
                            + " token carries, or '" + EXPECTED_TYPE + "' to the type of the access tokens"), message),
                    () -> assertTrue(message.contains("accept it with '" + SHARED_ALLOWED + "=true'"), message));
        }

        @Test
        @DisplayName("naming the qualifier that requires a scope for an injected JsonWebToken")
        void shouldNameWayOutOfInjectedJsonWebToken() {
            String message = refusal(config(Map.of()), new BearerEndpointsWithoutScope(
                    List.of(ENDPOINT, "an injected JsonWebToken at field org.example.Orders#token")));

            assertAll(
                    () -> assertTrue(message.contains("such as at+jwt (JWT names no kind). Where a JsonWebToken or a"
                            + " Principal is injected, inject @BearerToken(requiredScopes = ...) instead, which"
                            + " requires a scope. If the ID token of a login is to pass"), message),
                    () -> assertFalse(message.contains("SecurityIdentity"), message));
        }

        @Test
        @DisplayName("naming the SecurityIdentity too for an injected Principal")
        void shouldNameWaysOutOfInjectedPrincipal() {
            String message = refusal(config(Map.of()), new BearerEndpointsWithoutScope(
                    List.of("an injected Principal at parameter 0 of method org.example.Orders#<init>")));

            assertTrue(message.contains("inject @BearerToken(requiredScopes = ...) instead, which requires a scope."
                    + " An injected Principal is the one of the bearer token and not the logged-in user: an"
                    + " application that only logs users in injects the SecurityIdentity of Quarkus. If the ID"
                    + " token of a login is to pass"), message);
        }

        @Test
        @DisplayName("naming no way out of an injected token where the annotations are the only places")
        void shouldNotNameInjectionForAnnotations() {
            String message = refusal(config(Map.of()), ONE_ENDPOINT);

            assertAll(
                    () -> assertTrue(message.contains("such as at+jwt (JWT names no kind). If the ID token of a"
                            + " login is to pass"), message),
                    () -> assertEquals("", BffConfigMapper.waysOutOfInjectedTokens(ONE_ENDPOINT)));
        }

        @Test
        @DisplayName("naming the first of several endpoints and their number")
        void shouldNameFirstOfSeveralEndpoints() {
            BearerEndpointsWithoutScope three = new BearerEndpointsWithoutScope(
                    List.of(ENDPOINT, "@BearerAuth on method org.example.Orders#one", "@BearerToken on field x.Y#z"));

            String message = refusal(config(Map.of()), three);

            assertTrue(message.contains(ENDPOINT + " takes a bearer token without a required scope (3 such places"
                    + " in all)."), message);
        }

        @ParameterizedTest
        @ValueSource(strings = {"JWT", "jwt", "application/jwt", " Application/JWT ", "application/ jwt"})
        @DisplayName("for an expected-token-type that names no kind, which an ID token carries as well")
        void shouldRefuseGeneralTokenType(String type) {
            assertTrue(refusal(config(Map.of(EXPECTED_TYPE, type)), ONE_ENDPOINT).contains("JWT names no kind"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"sub", "iss", "aud", "exp", "iat", "sub,iss", " sub , aud ,exp,iat,iss"})
        @DisplayName("for required claims every ID token carries (OpenID Connect Core 1.0, section 2)")
        void shouldRefuseRequiredClaimsOfEveryIdToken(String claims) {
            assertTrue(refusal(config(Map.of(REQUIRED_CLAIMS, claims)), ONE_ENDPOINT)
                    .contains("a claim only an access token carries"));
        }

        @ParameterizedTest
        @ValueSource(strings = {"false", "FALSE", ""})
        @DisplayName("when the switch is not true, or not set")
        void shouldRefuseSwitchThatIsNotTrue(String value) {
            assertTrue(refusal(config(Map.of(SHARED_ALLOWED, value)), ONE_ENDPOINT).contains(SHARED_ALLOWED));
        }

        @Test
        @DisplayName("when the entry names an audience of ID tokens only")
        void shouldRefuseAudienceOfIdTokensOnly() {
            assertTrue(refusal(config(Map.of(ID_TOKEN_AUDIENCE, "my-client")), ONE_ENDPOINT).contains(ENTRY));
        }

        @Test
        @DisplayName("when the lists of the entry hold separators only")
        void shouldRefuseListsOfSeparatorsOnly() {
            Config config = config(Map.of(EXPECTED_AUDIENCE, " , ", ACCESS_TOKEN_AUDIENCE, ",", REQUIRED_CLAIMS, ", ,"));

            assertTrue(refusal(config, ONE_ENDPOINT).contains(ENTRY));
        }

        @Test
        @DisplayName("for the entry of the login among entries of other issuers")
        void shouldRefuseLoginEntryAmongOthers() {
            Config config = config(Map.of(
                    JwtPropertyKeys.ISSUERS.ENABLED.formatted("partner"), "true",
                    JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted("partner"), "https://partner.example.com",
                    JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted("partner"), "true"));

            assertTrue(refusal(config, ONE_ENDPOINT).startsWith("Issuer entry '" + ENTRY + "'"));
        }
    }

    @Nested
    @DisplayName("lets the application start")
    class Started {

        private static List<String> accepted(Config config, BearerEndpointsWithoutScope endpoints) {
            return BffConfigMapper.entriesAcceptingIdTokenAsBearerToken(config, endpoints);
        }

        @Test
        @DisplayName("and names the entry when the switch accepts the ID token")
        void shouldNameEntryAcceptedWithSwitch() {
            assertEquals(List.of(ENTRY), accepted(config(Map.of(SHARED_ALLOWED, "true")), ONE_ENDPOINT));
        }

        @Test
        @DisplayName("when no endpoint takes a bearer token without a required scope")
        void shouldStartWithoutUnscopedEndpoint() {
            assertEquals(List.of(), accepted(config(Map.of()), BearerEndpointsWithoutScope.none()));
        }

        @ParameterizedTest(name = "{0}={1}")
        @CsvSource({
                "expected-audience, https://api",
                "expected-access-token-audience, https://api",
                "access-token-required-claims, scope",
                "access-token-required-claims, 'scope,client_id'",
                "access-token-required-claims, 'sub,scope'",
                "access-token-required-claims, Sub",
                "expected-token-type, at+jwt",
                "expected-token-type, application/at+jwt",
                "expected-token-type, x-provider+jwt"})
        @DisplayName("when the entry separates the kinds")
        void shouldStartWhenEntrySeparatesKinds(String key, String value) {
            Config config = config(Map.of(JwtPropertyKeys.ISSUERS.BASE.formatted(ENTRY) + key, value));

            assertEquals(List.of(), accepted(config, ONE_ENDPOINT));
        }

        @Test
        @DisplayName("when the extension is not switched on")
        void shouldStartWhenSwitchedOff() {
            Config config = new SmallRyeConfigBuilder().withDefaultValues(Map.of(ENABLED, "true",
                    ISSUER_IDENTIFIER, ISSUER, AUDIENCE_DISABLED, "true")).build();

            assertEquals(List.of(), accepted(config, ONE_ENDPOINT));
        }

        @Test
        @DisplayName("when the entry without a separating check is that of another issuer, or disabled")
        void shouldLeaveOtherEntriesAlone() {
            Config otherIssuer = config(Map.of(ISSUER_IDENTIFIER, "https://partner.example.com"));
            Config disabled = config(Map.of(ENABLED, "false"));

            assertAll(
                    () -> assertEquals(List.of(), accepted(otherIssuer, ONE_ENDPOINT)),
                    () -> assertEquals(List.of(), accepted(disabled, ONE_ENDPOINT)));
        }
    }

    /** The context ArC hands a creator, of which the creator reads the parameters alone. */
    @SuppressWarnings("unchecked")
    private static SyntheticCreationalContext<BearerEndpointsWithoutScope> contextWith(Map<String, Object> params) {
        return (SyntheticCreationalContext<BearerEndpointsWithoutScope>) Proxy.newProxyInstance(
                SyntheticCreationalContext.class.getClassLoader(), new Class<?>[]{SyntheticCreationalContext.class},
                (_, method, _) -> {
                    if ("getParams".equals(method.getName())) {
                        return params;
                    }
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    @Test
    @DisplayName("The bean of the endpoints is created from the parameter the build wrote")
    void shouldCreateBeanFromParameter() {
        BearerEndpointsWithoutScopeCreator creator = new BearerEndpointsWithoutScopeCreator();
        Map<String, Object> written = Map.of(BearerEndpointsWithoutScopeCreator.ENDPOINTS, new String[]{ENDPOINT});

        assertEquals(List.of(ENDPOINT), creator.create(contextWith(written)).endpoints());
    }

    static Stream<Arguments> parametersTheBuildNeverWrites() {
        return Stream.of(
                Arguments.of("no parameter", Map.of()),
                Arguments.of("a parameter of another type",
                        Map.of(BearerEndpointsWithoutScopeCreator.ENDPOINTS, List.of(ENDPOINT))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("parametersTheBuildNeverWrites")
    @DisplayName("The bean is not created without the parameter: no endpoints would pass the check at start")
    void shouldRefuseToCreateBeanWithoutParameter(String name, Map<String, Object> written) {
        BearerEndpointsWithoutScopeCreator creator = new BearerEndpointsWithoutScopeCreator();
        SyntheticCreationalContext<BearerEndpointsWithoutScope> context = contextWith(written);

        IllegalStateException refused = assertThrows(IllegalStateException.class, () -> creator.create(context),
                name);

        assertTrue(refused.getMessage().contains(BearerEndpointsWithoutScopeCreator.ENDPOINTS),
                refused.getMessage());
    }

    @Test
    @DisplayName("The holder of the endpoints keeps a copy and answers an application without one")
    void shouldKeepCopyOfEndpoints() {
        List<String> source = new ArrayList<>(List.of(ENDPOINT));
        BearerEndpointsWithoutScope endpoints = new BearerEndpointsWithoutScope(source);
        source.clear();

        assertAll(
                () -> assertEquals(List.of(ENDPOINT), endpoints.endpoints()),
                () -> assertEquals(List.of(), BearerEndpointsWithoutScope.none().endpoints()));
    }
}
