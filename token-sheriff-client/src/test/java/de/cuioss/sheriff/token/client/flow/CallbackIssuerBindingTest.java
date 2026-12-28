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

import de.cuioss.sheriff.token.client.ClientFixtures;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The callback of a login is held against the provider the login was started at (RFC 9207 section 2.4,
 * RFC 9700 section 4.4.2; {@code CLIENT-8}, {@code CLIENT-40}): the flow records the provider in the
 * {@link FlowContext}, and {@link CallbackHandler#handle} checks {@code state}, then {@code iss}, then
 * {@code error}. No test here needs a server: every refusal comes before a request.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("The callback is held against the provider the login was started at")
class CallbackIssuerBindingTest {

    private static final String REDIRECT_URI = "https://rp.example.com/callback";
    private static final String FOREIGN_ISSUER = "https://attacker.example.com";
    private static final String MISSING_ISS = "missing the required RFC 9207 'iss' parameter";

    private static ClientConfiguration config(boolean requireIssuerInCallback) {
        return ClientConfiguration.builder()
                .issuer(ClientFixtures.ISSUER)
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI)
                .requireIssuerInCallback(requireIssuerInCallback)
                .build();
    }

    private static ProviderMetadata metadata(boolean announcesIss) {
        var metadata = new ProviderMetadata();
        metadata.issuer = ClientFixtures.ISSUER;
        metadata.authorizationEndpoint = ClientFixtures.ISSUER + "/authorize";
        metadata.codeChallengeMethodsSupported = List.of("S256");
        metadata.authorizationResponseIssParameterSupported = announcesIss;
        return metadata;
    }

    private static FlowContext started(boolean requireIssuerInCallback, boolean announcesIss) {
        var config = config(requireIssuerInCallback);
        // The bridges are not reached: authorize() mints the context and builds the URL only.
        TokenValidator validator = TokenValidator.builder()
                .issuerConfig(ClientFixtures.accessToken().getIssuerConfig()).build();
        return new AuthorizationCodeFlow(config, new TokenEndpointClient(config),
                new TokenValidationBridge(validator), new IdTokenValidationBridge(validator))
                .authorize(metadata(announcesIss)).context();
    }

    private static CallbackParameters callback(FlowContext context, String issuer) {
        return new CallbackParameters(Generators.letterStrings(20, 40).next(), context.state(), null, null, issuer);
    }

    @Test
    @DisplayName("Should record the provider in a context a flow or a step-up minted, and none in a public one")
    void shouldRecordTheProvider() {
        var config = config(false);
        var stepUp = new StepUpHandler().initiate(config, metadata(false),
                new StepUpChallenge(Generators.letterStrings(3, 8).next(), null));

        assertAll("recorded provider",
                () -> assertEquals(Optional.of(ClientFixtures.ISSUER), started(false, false).issuer(),
                        "the flow records its configured issuer"),
                () -> assertEquals(Optional.of(ClientFixtures.ISSUER), stepUp.context().issuer(),
                        "the step-up handler records it as well"),
                () -> assertEquals(Optional.empty(), FlowContext.create(REDIRECT_URI).issuer(),
                        "a context a caller created names no provider"));
    }

    @Test
    @DisplayName("Should accept the 'iss' of the provider that announces it")
    void shouldAcceptTheMatchingIssuer() {
        var context = started(false, true);
        var callback = callback(context, ClientFixtures.ISSUER);

        assertEquals(callback.code(), new CallbackHandler().handle(context, callback),
                "the code of a callback that names the provider of the login is returned");
    }

    @ParameterizedTest(name = "setting {0}, provider announces 'iss' {1}")
    @CsvSource({"false,true", "true,false", "true,true"})
    @DisplayName("Should refuse a callback without 'iss' when the provider announced it or the setting demands it")
    void shouldRefuseTheMissingIssuer(boolean requireIssuerInCallback, boolean announcesIss) {
        var context = started(requireIssuerInCallback, announcesIss);
        var callback = callback(context, null);
        var handler = new CallbackHandler();

        var refusal = assertThrows(ClientProtocolException.class, () -> handler.handle(context, callback),
                "handle() alone refuses it: the requirement was recorded when the login started");

        assertTrue(refusal.getMessage().contains(MISSING_ISS), refusal.getMessage());
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffClient-105");
    }

    @Test
    @DisplayName("Should accept a callback without 'iss' when neither the provider nor the setting asks for it")
    void shouldAcceptTheMissingIssuerByDefault() {
        var context = started(false, false);
        var callback = callback(context, null);

        // RFC 9207 section 2.4: a client that does not know that the server sends 'iss' accepts its absence.
        assertEquals(callback.code(), new CallbackHandler().handle(context, callback),
                "the setting is off by default and the provider announces nothing");
    }

    @Test
    @DisplayName("Should refuse an 'iss' of another provider although the provider announces nothing")
    void shouldRefuseTheForeignIssuer() {
        var context = started(false, false);
        var callback = callback(context, FOREIGN_ISSUER);
        var handler = new CallbackHandler();

        var refusal = assertThrows(ClientProtocolException.class, () -> handler.handle(context, callback),
                "an 'iss' that is present is always compared");

        assertFalse(refusal.getMessage().contains(FOREIGN_ISSUER), "the refused value is not repeated");
    }

    @Test
    @DisplayName("Should not check 'iss' in handle() for a context a caller created itself")
    void shouldLeaveThePublicContextToTheFlow() {
        var context = FlowContext.create(REDIRECT_URI);
        var callback = callback(context, FOREIGN_ISSUER);

        // Such a context names no provider, so handle() alone has nothing to compare 'iss' with. The
        // comparison is made by AuthorizationCodeFlow.exchange, which binds it to its configured issuer
        // (ProviderBindingTest covers that path).
        assertDoesNotThrow(() -> new CallbackHandler().handle(context, callback),
                "handle() alone cannot know the provider of a context that records none");
    }

    @ParameterizedTest(name = "separator U+{0}")
    @ValueSource(ints = {0x0A, 0x2028})
    @DisplayName("Should write a refused 'iss' with a line separator as one escaped log line (CWE-117)")
    void shouldEscapeTheRefusedIssuer(int separatorCodePoint) {
        String separator = Character.toString(separatorCodePoint);
        String escaped = separatorCodePoint == 0x0A ? "\\n" : "\\u2028";
        var context = started(false, false);
        String forgedTail = "WARN forged-" + Generators.letterStrings(5, 10).next();
        var callback = callback(context, FOREIGN_ISSUER + separator + forgedTail);
        var handler = new CallbackHandler();

        assertThrows(ClientProtocolException.class, () -> handler.handle(context, callback));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                "'" + FOREIGN_ISSUER + escaped + forgedTail + "'");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, FOREIGN_ISSUER + separator);
    }
}
