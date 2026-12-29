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

import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The refusals that point at an attack write one {@code WARN} record each, and no record holds a URL, a
 * token or a {@code state}: a refused address, a refused endpoint path, a wrong {@code state}, a wrong
 * {@code nonce} and a wrong {@code at_hash}. Before, an operator saw none of them above {@code DEBUG}.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Refusals that point at an attack are recorded at WARN, without values")
class RefusalRecordsTest {

    private static final String ADDRESS_RECORD =
            ClientLogMessages.WARN.EGRESS_ADDRESS_REFUSED.resolveIdentifierString();
    private static final String PATH_RECORD =
            ClientLogMessages.WARN.EGRESS_PATH_REFUSED.resolveIdentifierString();
    private static final String STATE_RECORD =
            ClientLogMessages.WARN.CALLBACK_STATE_MISMATCH.resolveIdentifierString();
    private static final String NONCE_RECORD =
            ClientLogMessages.WARN.ID_TOKEN_NONCE_MISMATCH.resolveIdentifierString();
    private static final String AT_HASH_RECORD =
            ClientLogMessages.WARN.ID_TOKEN_AT_HASH_MISMATCH.resolveIdentifierString();
    private static final String FAILURE_CONTEXT = "request failed";
    private static final String ENDPOINT_KIND = "token endpoint";

    @BeforeEach
    void allowTheStateRecord() {
        CallbackHandler.LAST_STATE_WARNING.set(null);
    }

    private static BackChannelHttp backChannel() {
        return new BackChannelHttp(ClientFixtures.confidentialClient().build(), 1024, "test bound");
    }

    private static void presentWrongState() {
        var context = FlowContext.create(ClientFixtures.REDIRECT_URI);
        var callback = new CallbackParameters(Generators.letterStrings(20, 40).next(),
                Generators.letterStrings(20, 40).next(), null, null, null);
        var handler = new CallbackHandler();
        assertThrows(ClientProtocolException.class, () -> handler.handle(context, callback));
    }

    @Test
    @DisplayName("Should record a refused address with the issuer and the kind of endpoint, never the URL")
    void shouldRecordTheRefusedAddress() {
        String secretPath = "/secret-" + Generators.letterStrings(8, 12).next();
        String metadataAddress = "https://169.254.169.254" + secretPath;
        var backChannel = backChannel();

        assertThrows(TransportException.class,
                () -> backChannel.validatedHandler(metadataAddress, FAILURE_CONTEXT, ENDPOINT_KIND));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, ADDRESS_RECORD);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                "issuer '" + ClientFixtures.ISSUER + "': the address of the " + ENDPOINT_KIND);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "169.254.169.254");
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, secretPath);
    }

    @Test
    @DisplayName("Should record a refused endpoint path with the issuer and the kind of endpoint, never the path")
    void shouldRecordTheRefusedPath() {
        String marker = "marker-" + Generators.letterStrings(8, 12).next();
        String traversal = ClientFixtures.ISSUER + "/" + marker + "/../../etc/passwd";
        var backChannel = backChannel();

        assertThrows(TransportException.class,
                () -> backChannel.validatedHandler(traversal, FAILURE_CONTEXT, ENDPOINT_KIND));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, PATH_RECORD);
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN,
                "issuer '" + ClientFixtures.ISSUER + "': the path of the " + ENDPOINT_KIND);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, marker);
    }

    @Test
    @DisplayName("Should record a wrong 'state' once a minute and at DEBUG in between")
    void shouldRecordTheWrongStateOnceAMinute() {
        presentWrongState();
        presentWrongState();
        presentWrongState();

        // Three refusals within the minute write one WARN: anyone can cause this refusal.
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, STATE_RECORD);
    }

    @Test
    @DisplayName("Should record a wrong 'state' again once the minute has passed")
    void shouldRecordTheWrongStateAgainAfterTheInterval() {
        presentWrongState();
        CallbackHandler.LAST_STATE_WARNING.set(
                Instant.now().minus(CallbackHandler.STATE_WARN_INTERVAL).minusSeconds(1));

        presentWrongState();

        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, STATE_RECORD);
        // Two records in all: the single-message assertion above would fail here, which is the point.
        assertThrows(AssertionError.class,
                () -> LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, STATE_RECORD),
                "the second refusal after the interval writes a second WARN");
    }

    @Test
    @DisplayName("Should record a wrong 'nonce' without the nonce")
    void shouldRecordTheWrongNonce() {
        String flowNonce = Generators.letterStrings(20, 40).next();
        String tokenNonce = Generators.letterStrings(41, 60).next();
        var idToken = ClientFixtures.idToken().withClaim("nonce", ClaimValue.forPlainString(tokenNonce));
        var bridge = new IdTokenValidationBridge(
                TokenValidator.builder().issuerConfig(idToken.getIssuerConfig()).build());
        String raw = idToken.getRawToken();

        assertThrows(ClientProtocolException.class, () -> bridge.validateIdToken(raw, flowNonce));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, NONCE_RECORD);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, flowNonce);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, tokenNonce);
    }

    @Test
    @DisplayName("Should record an 'at_hash' that does not bind the access token, without a token")
    void shouldRecordTheWrongAtHash() {
        String nonce = Generators.letterStrings(20, 40).next();
        String foreignHash = Generators.letterStrings(22, 22).next();
        var idToken = ClientFixtures.idToken().withClaim("nonce", ClaimValue.forPlainString(nonce))
                .withClaim("at_hash", ClaimValue.forPlainString(foreignHash));
        var bridge = new IdTokenValidationBridge(
                TokenValidator.builder().issuerConfig(idToken.getIssuerConfig()).build());
        String raw = idToken.getRawToken();
        String accessToken = ClientFixtures.accessToken().getRawToken();

        assertThrows(ClientProtocolException.class, () -> bridge.validateIdToken(raw, nonce, accessToken));

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, AT_HASH_RECORD);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, foreignHash);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, accessToken);
    }
}
