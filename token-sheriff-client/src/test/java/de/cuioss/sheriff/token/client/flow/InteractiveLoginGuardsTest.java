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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import mockwebserver3.MockWebServer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * What an interactive login refuses before the user is sent to the provider, and what its results show
 * of themselves: a login without the scope {@code openid} is refused in every form that starts one
 * (OpenID Connect Core 1.0 section 3.1.2.1), and the text form of a redirect shows the endpoint only.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("An interactive login is refused without 'openid' and its redirect hides state and nonce")
class InteractiveLoginGuardsTest {

    private static final String OPENID_REFUSAL = "must request the scope 'openid'";

    @Getter
    private final TokenDispatcher moduleDispatcher = new TokenDispatcher();

    private static ClientConfiguration withScopes(String... scopes) {
        // Not ClientFixtures.confidentialClient(): its scope 'openid' is what these tests leave out.
        var builder = ClientConfiguration.builder()
                .issuer(ClientFixtures.ISSUER)
                .clientId(Generators.letterStrings(4, 16).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .redirectUri(ClientFixtures.REDIRECT_URI)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true);
        for (String scope : scopes) {
            builder.scope(scope);
        }
        return builder.build();
    }

    private static ProviderMetadata metadata(URIBuilder uriBuilder) {
        var metadata = new ProviderMetadata();
        metadata.issuer = ClientFixtures.ISSUER;
        metadata.authorizationEndpoint = ClientFixtures.AUTHORIZATION_ENDPOINT;
        metadata.codeChallengeMethodsSupported = List.of("S256");
        metadata.pushedAuthorizationRequestEndpoint = uriBuilder.setPath("/oidc/par").buildAsString();
        return metadata;
    }

    private static AuthorizationCodeFlow flow(ClientConfiguration config) {
        TokenValidator validator = TokenValidator.builder()
                .issuerConfig(ClientFixtures.accessToken().getIssuerConfig()).build();
        return new AuthorizationCodeFlow(config, new TokenEndpointClient(config),
                new TokenValidationBridge(validator), new IdTokenValidationBridge(validator));
    }

    private static ClientSecretBasicAuth auth(ClientConfiguration config) {
        return new ClientSecretBasicAuth(config.getClientId(), config.getClientSecret());
    }

    private static AuthorizationRequestOptions scopeOverride(String... scopes) {
        return AuthorizationRequestOptions.builder().scopes(List.of(scopes)).build();
    }

    @Test
    @DisplayName("Should refuse authorize() when the configured scopes do not hold 'openid'")
    void shouldRefuseAuthorizeWithoutOpenid(URIBuilder uriBuilder) {
        var flow = flow(withScopes("profile"));
        var metadata = metadata(uriBuilder);

        var plain = assertThrows(IllegalArgumentException.class, () -> flow.authorize(metadata));
        var withOptions = assertThrows(IllegalArgumentException.class,
                () -> flow.authorize(metadata, AuthorizationRequestOptions.DEFAULTS));

        assertAll("both forms name the scope",
                () -> assertTrue(plain.getMessage().contains(OPENID_REFUSAL), plain.getMessage()),
                () -> assertTrue(withOptions.getMessage().contains(OPENID_REFUSAL), withOptions.getMessage()));
    }

    @Test
    @DisplayName("Should refuse authorize() when no scope is configured at all")
    void shouldRefuseAuthorizeWithoutAnyScope(URIBuilder uriBuilder) {
        var flow = flow(withScopes());
        var metadata = metadata(uriBuilder);

        assertThrows(IllegalArgumentException.class, () -> flow.authorize(metadata),
                "an empty scope list holds no 'openid' either");
    }

    @Test
    @DisplayName("Should apply the check to the scopes a per-call override sends")
    void shouldCheckThePerCallOverride(URIBuilder uriBuilder) {
        var metadata = metadata(uriBuilder);
        var configured = flow(withScopes("openid", "profile"));
        var notConfigured = flow(withScopes("profile"));
        var withoutOpenid = scopeOverride("profile");
        var withOpenid = scopeOverride("openid", "email");

        assertAll("the override decides, not the configuration",
                () -> assertThrows(IllegalArgumentException.class, () -> configured.authorize(metadata, withoutOpenid),
                        "an override without 'openid' is refused although the configuration holds it"),
                () -> assertDoesNotThrow(() -> notConfigured.authorize(metadata, withOpenid),
                        "an override with 'openid' is what the request sends, so it is accepted"));
    }

    @Test
    @DisplayName("Should refuse the pushed forms without 'openid' and send no pushed request")
    void shouldRefuseThePushedFormsBeforeTheRequest(URIBuilder uriBuilder, MockWebServer server) {
        var config = withScopes("profile");
        var flow = flow(config);
        var metadata = metadata(uriBuilder);
        var clientAuth = auth(config);
        var parClient = new ParClient(config);
        var stepUp = new StepUpHandler();
        var challenge = new StepUpChallenge(Generators.letterStrings(3, 8).next(), null);

        assertAll("flow and step-up",
                () -> assertThrows(IllegalArgumentException.class,
                        () -> flow.authorizePushed(metadata, clientAuth, AuthorizationRequestOptions.DEFAULTS)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> stepUp.initiatePushed(config, metadata, challenge, parClient, clientAuth,
                                AuthorizationRequestOptions.DEFAULTS)));

        assertEquals(0, server.getRequestCount(), "the refusal comes before the authenticated request");
    }

    @Test
    @DisplayName("Should refuse the step-up forms without 'openid'")
    void shouldRefuseTheStepUpForms(URIBuilder uriBuilder) {
        var config = withScopes("profile");
        var metadata = metadata(uriBuilder);
        var stepUp = new StepUpHandler();
        var challenge = new StepUpChallenge(Generators.letterStrings(3, 8).next(), null);

        assertAll("with and without options",
                () -> assertThrows(IllegalArgumentException.class, () -> stepUp.initiate(config, metadata, challenge)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> stepUp.initiate(config, metadata, challenge, AuthorizationRequestOptions.DEFAULTS)));
    }

    @Test
    @DisplayName("Should show only the endpoint in the text form of a redirect and of a step-up request")
    void shouldHideStateAndNonceInToString(URIBuilder uriBuilder) {
        var config = withScopes("openid");
        var metadata = metadata(uriBuilder);
        var redirect = flow(config).authorize(metadata);
        var stepUp = new StepUpHandler().initiate(config, metadata,
                new StepUpChallenge(Generators.letterStrings(3, 8).next(), null));

        assertAll("no value that binds the login",
                () -> assertEquals("AuthorizationRedirect[authorizationUrl=" + ClientFixtures.AUTHORIZATION_ENDPOINT
                        + ", context=<redacted>]", redirect.toString()),
                () -> assertEquals("StepUpRequest[authorizationUrl=" + ClientFixtures.AUTHORIZATION_ENDPOINT
                        + ", context=<redacted>]", stepUp.toString()),
                () -> assertFalse(redirect.toString().contains(redirect.context().state()), "state"),
                () -> assertFalse(redirect.toString().contains(redirect.context().nonce()), "nonce"),
                () -> assertFalse(stepUp.toString().contains(stepUp.context().state()), "step-up state"),
                () -> assertFalse(stepUp.toString().contains(stepUp.context().nonce()), "step-up nonce"),
                () -> assertTrue(redirect.authorizationUrl().contains("state=" + redirect.context().state()),
                        "the URL itself still carries the state: only its text form is cut"));
    }
}
