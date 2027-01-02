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

import de.cuioss.http.security.database.ApacheCVEAttackDatabase;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.ModSecurityCRSAttackDatabase;
import de.cuioss.http.security.database.OWASPTop10AttackDatabase;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives the curated {@code http.security} attack corpora through the authorization-code callback
 * surface: {@link CallbackParameters} decodes each payload as inert data, {@link CallbackHandler} returns
 * it unchanged as a code, refuses it beside the right {@code state}, and reports it only escaped as an
 * error code.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Callback surface fail-closed against http.security attack corpora")
class CallbackParametersAttackDatabaseTest {

    private static final String REDIRECT_URI = "https://rp.example.com/callback";

    private final CallbackHandler handler = new CallbackHandler();

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should return an OWASP Top 10 payload as the code it is, and refuse it beside the right state")
    void containsOwaspPayloads(AttackTestCase testCase) {
        assertPayloadContained(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(ApacheCVEAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should return an Apache CVE payload as the code it is, and refuse it beside the right state")
    void containsApacheCvePayloads(AttackTestCase testCase) {
        assertPayloadContained(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(ModSecurityCRSAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should return a ModSecurity CRS payload as the code it is, and refuse it beside the right state")
    void containsModSecurityPayloads(AttackTestCase testCase) {
        assertPayloadContained(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should reject an error callback whose error code is an attack payload")
    void rejectsAttackErrorCallbacks(AttackTestCase testCase) {
        var context = FlowContext.create(REDIRECT_URI);
        var parameters = new CallbackParameters(Generators.nonBlankStrings().next(),
                context.state(), testCase.attackString(), null, null);

        var refusal = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

        assertEquals("authorization server returned an unrecognized error callback: "
                + ErrorTextSanitizer.sanitize(testCase.attackString()), refusal.getMessage(),
                "the payload is reported as an unknown code, and only escaped");
    }

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should decode an attack payload through the real parse(rawQuery) path as inert data")
    void treatsAttackPayloadAsInertData(AttackTestCase testCase) {
        String payload = testCase.attackString();
        String encoded = URLEncoder.encode(payload, StandardCharsets.UTF_8);
        String rawQuery = "code=" + encoded + "&state=" + encoded + "&iss=" + encoded;

        var parameters = CallbackParameters.parse(rawQuery);

        assertAll("inert payload URL-decoded verbatim on the real parse path",
                () -> assertEquals(payload, parameters.getCode().orElseThrow(),
                        "the code round-trips through URL-decoding as opaque data"),
                () -> assertEquals(payload, parameters.getIssuer().orElseThrow(),
                        "the iss round-trips through URL-decoding as opaque data"),
                () -> assertEquals(payload, parameters.state(),
                        "the state round-trips through URL-decoding as opaque data"));
    }

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should reject a smuggled duplicate state on the real parse path (RFC 9700 §4.7.3)")
    void rejectsSmuggledDuplicateState(AttackTestCase testCase) {
        String encoded = URLEncoder.encode(testCase.attackString(), StandardCharsets.UTF_8);
        String rawQuery = "state=" + encoded + "&state=" + encoded;

        var refusal = assertThrows(IllegalArgumentException.class, () -> CallbackParameters.parse(rawQuery));

        assertTrue(refusal.getMessage().startsWith("duplicate callback parameter rejected"),
                "a second state is refused as a duplicate, but was: " + refusal.getMessage());
    }

    /**
     * The payload as the {@code code} of a callback with the right {@code state} is returned as it was
     * sent. Added to the right {@code state}, in front of it or behind it, it makes a mismatch.
     */
    private void assertPayloadContained(String payload) {
        var accepted = FlowContext.create(REDIRECT_URI);
        var behind = FlowContext.create(REDIRECT_URI);
        var inFront = FlowContext.create(REDIRECT_URI);

        assertAll("payload " + payload,
                () -> assertEquals(payload, handler.handle(accepted,
                                new CallbackParameters(payload, accepted.state(), null, null, null)),
                        "the code is returned as it was sent"),
                () -> assertStateRefused(behind, behind.state() + payload),
                () -> assertStateRefused(inFront, payload + inFront.state()));
    }

    private void assertStateRefused(FlowContext context, String state) {
        var parameters = new CallbackParameters(Generators.letterStrings(10, 20).next(), state, null, null, null);

        var refusal = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

        assertEquals("authorization callback 'state' does not match the flow context", refusal.getMessage());
    }
}
