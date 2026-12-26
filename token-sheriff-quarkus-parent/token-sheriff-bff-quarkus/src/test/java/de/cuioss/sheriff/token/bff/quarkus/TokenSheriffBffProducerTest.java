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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.auth.PrivateKeyJwtAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.dpop.DpopProofGenerator;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow.AuthenticationResult;
import de.cuioss.sheriff.token.client.flow.CallbackParameters;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.commons.error.TokenSheriffException;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.runtime.StartupEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The beans of the extension over the real client engine, against an identity provider on the loopback
 * interface: the flow defaults of {@code BFF-3} — {@code response_mode=query}, PKCE {@code S256} and PAR — and
 * the opt-ins of ADR-0033 Q9, DPoP and {@code private_key_jwt}.
 */
@EnableTestLogger
@DisplayName("Produced beans over the client engine")
class TokenSheriffBffProducerTest {

    private static final String LOGIN_ENTRY = "main";

    private ProviderStub provider;

    private ProviderStub provider(boolean pushedAuthorizationRequests) {
        provider = new ProviderStub(pushedAuthorizationRequests);
        return provider;
    }

    @AfterEach
    void stopProvider() {
        if (provider != null) {
            provider.close();
        }
    }

    private static String location(BffResponse response) {
        return response.headerValues(BffResponse.LOCATION).getFirst();
    }

    @Nested
    @DisplayName("Flow defaults")
    class FlowDefaults {

        @Test
        @DisplayName("pushes the authorization request with response_mode=query and PKCE S256 when the provider offers PAR")
        void shouldPushRequestWithQueryModeAndS256() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of());

            BffResponse response = bff.endpoints.login(get(null, null));

            assertEquals(302, response.status());
            assertEquals(1, provider.pushedRequests.size(), "the request is pushed");
            Map<String, String> pushed = provider.pushedRequests.getFirst();
            assertAll(
                    () -> assertEquals("query", pushed.get("response_mode"),
                            "the engine's default form_post is overridden"),
                    () -> assertEquals("S256", pushed.get("code_challenge_method")),
                    () -> assertNotNull(pushed.get("code_challenge")),
                    () -> assertEquals("code", pushed.get("response_type")),
                    () -> assertEquals(BffFixture.REDIRECT_URI, pushed.get("redirect_uri")),
                    () -> assertFalse(pushed.containsKey("client_assertion"),
                            "private_key_jwt is not a default"),
                    () -> assertEquals(List.of(), provider.dpopProofs, "DPoP is not a default"),
                    () -> assertTrue(location(response).startsWith(provider.issuer() + "/authorize?"),
                            location(response)),
                    () -> assertTrue(location(response).contains("request_uri="), location(response)),
                    () -> assertFalse(location(response).contains("code_challenge"),
                            "a pushed request leaves its parameters out of the browser's address"));
        }

        @Test
        @DisplayName("asks for response_mode=query and PKCE S256 in the address when the provider offers no PAR")
        void shouldUseQueryModeWithoutPar() {
            ProducedBff bff = new ProducedBff(provider(false).issuer(), Map.of());

            String location = location(bff.endpoints.login(get(null, null)));

            assertAll(
                    () -> assertTrue(location.contains("response_mode=query"), location),
                    () -> assertTrue(location.contains("code_challenge_method=S256"), location),
                    () -> assertTrue(location.contains("code_challenge="), location),
                    () -> assertEquals(List.of(), provider.pushedRequests));
        }

        @Test
        @DisplayName("does not push when PAR is switched off although the provider offers it")
        void shouldNotPushWhenParIsDisabled() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of(BffRuntimeConfig.PAR, "disabled"));

            String location = location(bff.endpoints.login(get(null, null)));

            assertTrue(location.contains("response_mode=query"), location);
            assertEquals(List.of(), provider.pushedRequests);
        }

        @Test
        @DisplayName("answers 502 when PAR is required and the provider offers none")
        void shouldAnswer502WhenRequiredParIsMissing() {
            ProducedBff bff = new ProducedBff(provider(false).issuer(), Map.of(BffRuntimeConfig.PAR, "required"));

            assertEquals(502, bff.endpoints.login(get(null, null)).status());
        }

        @Test
        @DisplayName("answers 502 when the provider cannot be reached")
        void shouldAnswer502WhenProviderIsUnreachable() {
            ProducedBff bff = new ProducedBff("http://127.0.0.1:1", Map.of());

            assertEquals(502, bff.endpoints.login(get(null, null)).status());
        }

        @Test
        @DisplayName("reads the provider's metadata once for several logins")
        void shouldCacheProviderMetadata() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of());

            bff.endpoints.login(get(null, null));
            bff.endpoints.login(get(null, null));

            assertEquals(1, provider.discoveryRequests.get());
            assertEquals(2, provider.pushedRequests.size());
        }

        @Test
        @DisplayName("uses the client's discovery-cache settings when the cache is configured")
        void shouldUseConfiguredDiscoveryCache() {
            ProducedBff bff = new ProducedBff(provider(false).issuer(), Map.of(
                    ClientRuntimeConfig.DISCOVERY_CACHE_ENABLED, "true", ClientRuntimeConfig.DISCOVERY_CACHE_TTL, "PT10M"));

            bff.endpoints.login(get(null, null));
            bff.endpoints.login(get(null, null));

            assertEquals(1, provider.discoveryRequests.get());
        }

        @Test
        @DisplayName("starts a step-up with the same defaults")
        void shouldStartStepUpWithSameDefaults() {
            ProducedBff pushing = new ProducedBff(provider(true).issuer(), ProducedBff.everythingOn());

            StepUpRequest pushed = pushing.engine.initiateStepUp(new StepUpChallenge("acr-high", null));

            Map<String, String> request = provider.pushedRequests.getFirst();
            assertAll(
                    () -> assertEquals("query", request.get("response_mode")),
                    () -> assertEquals("S256", request.get("code_challenge_method")),
                    () -> assertEquals("acr-high", request.get("acr_values")),
                    () -> assertTrue(pushed.authorizationUrl().contains("request_uri="), pushed.authorizationUrl()));
        }

        @Test
        @DisplayName("starts a step-up in the address when the provider offers no PAR")
        void shouldStartStepUpWithoutPar() {
            ProducedBff bff = new ProducedBff(provider(false).issuer(), ProducedBff.everythingOn());

            String url = bff.engine.initiateStepUp(new StepUpChallenge("acr-high", null)).authorizationUrl();

            assertTrue(url.contains("response_mode=query"), url);
            assertTrue(url.contains("acr_values=acr-high"), url);
        }
    }

    @Nested
    @DisplayName("Opt-ins")
    class OptIns {

        @TempDir
        Path directory;

        private Path keyFile() throws IOException, GeneralSecurityException {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            Base64.Encoder encoder = Base64.getMimeEncoder(64, new byte[]{'\n'});
            Path file = directory.resolve("client-key.pem");
            Files.writeString(file, "-----BEGIN PRIVATE KEY-----\n"
                    + encoder.encodeToString(keyPair.getPrivate().getEncoded()) + "\n-----END PRIVATE KEY-----\n"
                    + "-----BEGIN PUBLIC KEY-----\n" + encoder.encodeToString(keyPair.getPublic().getEncoded())
                    + "\n-----END PUBLIC KEY-----\n");
            return file;
        }

        private Map<String, String> privateKeyJwt(Path keyFile) {
            return Map.of(ClientRuntimeConfig.AUTH_METHOD, "private_key_jwt",
                    ClientRuntimeConfig.CLIENT_SECRET, "",
                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, keyFile.toString(),
                    BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID, "client-key-1");
        }

        @Test
        @DisplayName("authenticates with the shared secret and binds no token by default")
        void shouldUseSharedSecretAndNoBindingByDefault() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of());

            assertEquals(ClientAuthMethod.CLIENT_SECRET_BASIC, bff.flow.clientAuthentication().method());
            assertNull(bff.flow.tokenBinding());
        }

        @Test
        @DisplayName("binds the tokens to a DPoP key when DPoP is switched on")
        void shouldBindTokensWithDpop() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of(BffRuntimeConfig.DPOP_ENABLED, "true"));

            assertNotNull(bff.flow.tokenBinding());
            assertEquals(302, bff.endpoints.login(get(null, null)).status());
        }

        @Test
        @DisplayName("proves possession of the DPoP key to the token endpoint when DPoP is switched on")
        void shouldSendDpopProofToTokenEndpoint() {
            ProducedBff bff = new ProducedBff(provider(false).issuer(), Map.of(BffRuntimeConfig.DPOP_ENABLED, "true"));
            FlowContext context = bff.engine.authorize(_ -> {
            }).context();
            CallbackParameters parameters = CallbackParameters.parse("code=c1&state=" + context.state());

            assertThrows(TokenSheriffException.class, () -> bff.engine.redeem(context, parameters));

            assertFalse(provider.tokenProofs.isEmpty(), "the token request carries a DPoP header");
            String header = new String(Base64.getUrlDecoder().decode(provider.tokenProofs.getFirst().split("\\.")[0]),
                    StandardCharsets.UTF_8);
            assertTrue(header.contains("\"typ\":\"dpop+jwt\""), header);
            assertTrue(header.contains("\"alg\":\"ES256\""), header);
        }

        @Test
        @DisplayName("authenticates with a signed assertion when the client uses private_key_jwt")
        void shouldAuthenticateWithPrivateKeyJwt() throws Exception {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), privateKeyJwt(keyFile()));

            BffResponse response = bff.endpoints.login(get(null, null));

            Map<String, String> pushed = provider.pushedRequests.getFirst();
            assertAll(
                    () -> assertEquals(302, response.status()),
                    () -> assertInstanceOf(PrivateKeyJwtAuth.class, bff.flow.clientAuthentication()),
                    () -> assertEquals("urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
                            pushed.get("client_assertion_type")),
                    () -> assertEquals(3, pushed.get("client_assertion").split("\\.").length,
                            "the assertion is a signed JWT"));
        }

        @Test
        @DisplayName("refuses a key file that is no key pair, naming the keys to check")
        void shouldRefuseUnusableKeyFile() throws Exception {
            Path file = directory.resolve("not-a-key.pem");
            Files.writeString(file, "not a key");
            String issuer = provider(true).issuer();
            Map<String, String> properties = privateKeyJwt(file);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> new ProducedBff(issuer, properties));

            assertTrue(failure.getMessage().contains(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE), failure.getMessage());
            assertFalse(failure.getMessage().contains("not a key"), "the file's content is not quoted");
        }
    }

    @Nested
    @DisplayName("Session and logout wiring")
    class SessionWiring {

        private static String bind(ProducedBff bff) {
            IdTokenContent idToken = BffFixture.idToken("{\"iss\":\"" + bff.client.getIssuer() + "\",\"sub\":\"sub-alice\","
                    + "\"sid\":\"sid-1\"}");
            SessionRecord sessionRecord = bff.engine.loginRecord(idToken);
            BoundSession bound = bff.sessions.bind(null, sessionRecord, new StoredToken("at-1", null,
                    idToken.getRawToken(), null, null, "sub-alice")).orElseThrow();
            String setCookie = bound.setCookieHeaders().getFirst();
            return setCookie.substring(0, setCookie.indexOf(';'));
        }

        @Test
        @DisplayName("reads the login record from the ID token's raw claims")
        void shouldReadLoginRecord() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of());

            SessionRecord sessionRecord = bff.engine.loginRecord(BffFixture.idToken("{\"iss\":\"" + bff.client.getIssuer()
                    + "\",\"sub\":\"sub-alice\",\"sid\":\"sid-7\",\"amr\":[\"pwd\"]}"));

            assertEquals("sid-7", sessionRecord.sid());
            assertEquals(List.of("pwd"), sessionRecord.amr());
        }

        @Test
        @DisplayName("tells the session-ended listeners of the container about an ended session")
        void shouldNotifySessionEndedListeners() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of());
            String session = bind(bff);

            BffResponse response = bff.endpoints.logout(BffFixture.post(session, null));

            assertEquals(204, response.status(), "no post-logout redirect URI is configured, so no redirect is built");
            assertEquals(1, bff.endedSessions.size());
            assertEquals(401, bff.endpoints.sessionInfo(get(session, null)).status());
        }

        @Test
        @DisplayName("builds the end-session redirect when a post-logout redirect URI is configured")
        void shouldBuildEndSessionRedirect() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of(
                    BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, "https://app.example.com/bye"));

            LogoutResult result = bff.engine.logout(bind(bff));

            String redirect = result.redirect();
            assertNotNull(redirect);
            assertTrue(redirect.startsWith(provider.issuer() + "/logout?"), redirect);
            assertTrue(redirect.contains("post_logout_redirect_uri=https%3A%2F%2Fapp.example.com%2Fbye"), redirect);
        }

        @Test
        @DisplayName("asks the provider nothing when the request carries no session")
        void shouldNotResolveMetadataWithoutSession() {
            ProducedBff bff = new ProducedBff(provider(true).issuer(), Map.of());

            LogoutResult result = bff.engine.logout(null);

            assertNull(result.redirect());
            assertEquals(0, provider.discoveryRequests.get());
        }

        @Test
        @DisplayName("wires the step-up and the back-channel logout when they are switched on")
        void shouldWireOptionalEndpoints() {
            ProducedBff off = new ProducedBff(provider(true).issuer(), Map.of());
            ProducedBff on = new ProducedBff(provider.issuer(), ProducedBff.everythingOn());

            assertAll(
                    () -> assertEquals(404, off.endpoints.stepUp(BffFixture.sameOriginGet(null, "max_age=5")).status()),
                    () -> assertEquals(404, off.endpoints.backChannelLogout(BffFixture.post(null, "x=1")).status()),
                    () -> assertEquals(401, on.endpoints.stepUp(BffFixture.sameOriginGet(null, "max_age=5")).status()),
                    () -> assertEquals(400, on.endpoints.backChannelLogout(BffFixture.post(null, "x=1")).status()));
        }

        @Test
        @DisplayName("surfaces a failed code exchange as the engine's exception")
        void shouldSurfaceFailedExchange() {
            ProducedBff bff = new ProducedBff(provider(false).issuer(), Map.of());
            FlowContext context = bff.engine.authorize(_ -> {
            }).context();
            CallbackParameters parameters = CallbackParameters.parse("code=c1&state=" + context.state());

            assertThrows(TokenSheriffException.class, () -> bff.engine.redeem(context, parameters));

            Map<String, String> tokenRequest = provider.tokenRequests.getFirst();
            assertAll(
                    () -> assertEquals("c1", tokenRequest.get("code")),
                    () -> assertNotNull(tokenRequest.get("code_verifier"), "the PKCE verifier of the S256 challenge"),
                    () -> assertTrue(provider.tokenProofs.isEmpty(), "no DPoP proof without the opt-in"));
        }
    }

    @Nested
    @DisplayName("Grant of a redeemed code")
    class Grants {

        @Test
        @DisplayName("stores the tokens as issued, with the expiry, the subject, the sender constraint and the resources")
        void shouldMapAuthenticationResult() throws Exception {
            OffsetDateTime expiry = OffsetDateTime.of(2030, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
            AccessTokenContent accessToken = new AccessTokenContent(Map.of(ClaimName.EXPIRATION.getName(),
                    ClaimValue.forDateTime(String.valueOf(expiry.toEpochSecond()), expiry)), "raw-access-token");
            IdTokenContent idToken = BffFixture.idToken("{\"iss\":\"" + BffFixture.ISSUER + "\",\"sub\":\"sub-alice\"}");
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            SenderConstraint constraint = SenderConstraint.dpop(
                    new DpopProofGenerator(generator.generateKeyPair(), "ES256"));

            SessionStepUp.Grant grant = ClientEngine.grant(new AuthenticationResult(accessToken, idToken, "raw-refresh",
                    List.of("https://api.example.com")), constraint.binding());

            StoredToken tokens = grant.tokens();
            assertAll(
                    () -> assertEquals(idToken, grant.idToken()),
                    () -> assertEquals("raw-access-token", tokens.accessToken()),
                    () -> assertEquals("raw-refresh", tokens.refreshToken()),
                    () -> assertEquals(idToken.getRawToken(), tokens.idToken()),
                    () -> assertEquals(expiry.toInstant(), tokens.expiresAt()),
                    () -> assertEquals("sub-alice", tokens.subject()),
                    () -> assertEquals(List.of("https://api.example.com"), tokens.resources(),
                            "a refresh names the resources of this login"),
                    () -> assertEquals(constraint.binding(), tokens.constraintBinding()));
        }
    }

    @Nested
    @DisplayName("Start-up")
    class StartUp {

        @Test
        @DisplayName("produces no settings while the extension is not switched on")
        void shouldProduceNoSettingsWhenOff() {
            TokenSheriffBffProducer producer = new TokenSheriffBffProducer(BffFixture.rawConfigOf(Map.of()));

            IllegalStateException failure = assertThrows(IllegalStateException.class, producer::bffSettings);

            assertTrue(failure.getMessage().contains(BffRuntimeConfig.ENABLED), failure.getMessage());
        }

        @Test
        @DisplayName("starts without the extension's keys and with a valid configuration")
        void shouldStartWithValidConfiguration() {
            TokenSheriffBffProducer off = new TokenSheriffBffProducer(BffFixture.rawConfigOf(Map.of()));
            TokenSheriffBffProducer on = new TokenSheriffBffProducer(BffFixture.configOf(Map.of()));

            assertDoesNotThrow(() -> off.validateConfigurationOnStartup(new StartupEvent()));
            assertDoesNotThrow(() -> on.validateConfigurationOnStartup(new StartupEvent()));
        }

        @Test
        @DisplayName("fails the start for a key the extension does not know")
        void shouldFailStartForUnknownKey() {
            TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                    BffFixture.configOf(Map.of("sheriff.bff.sesion.lifetime", "PT1H")));
            StartupEvent event = new StartupEvent();

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> producer.validateConfigurationOnStartup(event));

            assertTrue(failure.getMessage().contains("sheriff.bff.sesion.lifetime"), failure.getMessage());
        }

        /** The issuer entry {@code main} of the login, with {@code audiences} expected of every token. */
        private static Map<String, String> loginIssuerExpecting(String audiences) {
            Map<String, String> properties = new HashMap<>();
            properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted(LOGIN_ENTRY), "true");
            properties.put(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(LOGIN_ENTRY), BffFixture.ISSUER);
            properties.put(JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(LOGIN_ENTRY), audiences);
            return properties;
        }

        @Test
        @DisplayName("fails the start, and produces no settings, for the client id as an audience of access tokens")
        void shouldFailStartForClientIdAsBearerAudience() {
            TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                    BffFixture.configOf(loginIssuerExpecting(BffFixture.CLIENT_ID + ",https://api")));
            StartupEvent event = new StartupEvent();
            String listKey = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(LOGIN_ENTRY);

            IllegalStateException atStart = assertThrows(IllegalStateException.class,
                    () -> producer.validateConfigurationOnStartup(event));
            IllegalStateException atRouteSetup = assertThrows(IllegalStateException.class, producer::bffSettings);

            assertAll(
                    () -> assertTrue(atStart.getMessage().contains(listKey), atStart.getMessage()),
                    () -> assertTrue(atRouteSetup.getMessage().contains(listKey), atRouteSetup.getMessage()));
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-112");
        }

        @Test
        @DisplayName("starts with the switch set, and warns of the entry that accepts the client id")
        void shouldWarnOfAcceptedClientId() {
            Map<String, String> properties = loginIssuerExpecting(BffFixture.CLIENT_ID + ",https://api");
            String switchKey = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(LOGIN_ENTRY);
            properties.put(switchKey, "true");
            TokenSheriffBffProducer producer = new TokenSheriffBffProducer(BffFixture.configOf(properties));

            assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent()));

            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "TokenSheriffBff-112: Issuer entry '" + LOGIN_ENTRY
                            + "' accepts the client id as an audience of access tokens ('" + switchKey + "' is true)");
        }

        @Test
        @DisplayName("starts without a warning when the list names the API alone")
        void shouldNotWarnForApiAlone() {
            TokenSheriffBffProducer producer = new TokenSheriffBffProducer(
                    BffFixture.configOf(loginIssuerExpecting("https://api")));

            assertDoesNotThrow(() -> producer.validateConfigurationOnStartup(new StartupEvent()));

            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffBff-112");
        }
    }
}
