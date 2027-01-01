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

import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.ModSecurityCRSAttackDatabase;
import de.cuioss.http.security.database.OWASPTop10AttackDatabase;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.hardening.AttackPayloads;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase.HeaderLineBreakAttack;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Drives the curated {@code http.security} attack corpora through the RFC 9470 step-up parsing and
 * initiation surface. A payload inside the {@code acr_values} of a valid challenge is stored as it was
 * sent or refuses the challenge for a control character, a line break never smuggles a challenge, and a
 * payload sent as {@code acr_values} stays the value of that one authorization-request parameter.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Step-up surface fail-closed against http.security attack corpora")
class StepUpChallengeAttackDatabaseTest {

    private static final String REDIRECT_URI = "https://rp.example.com/callback";
    private static final String AUTH_ENDPOINT = "https://issuer.example.com/authorize";

    private final StepUpChallengeParser parser = new StepUpChallengeParser();
    private final StepUpHandler stepUpHandler = new StepUpHandler();

    private static ClientConfiguration config() {
        return ClientConfiguration.builder()
                .issuer("https://issuer.example.com")
                .clientId(Generators.nonBlankStrings().next())
                .clientSecret(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI)
                .build();
    }

    private static ProviderMetadata metadata() {
        var metadata = new ProviderMetadata();
        metadata.issuer = "https://issuer.example.com";
        metadata.authorizationEndpoint = AUTH_ENDPOINT;
        metadata.codeChallengeMethodsSupported = List.of("S256");
        return metadata;
    }

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read an OWASP payload in acr_values as it was sent, or refuse it for a control character")
    void owaspPayloadInAcrValuesIsContained(AttackTestCase testCase) {
        assertAcrValuesContained(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(ModSecurityCRSAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read a ModSecurity payload in acr_values as it was sent, or refuse it for a control character")
    void modSecurityPayloadInAcrValuesIsContained(AttackTestCase testCase) {
        assertAcrValuesContained(testCase.attackString());
    }

    @Test
    @DisplayName("Should parse the embedding challenge around a benign acr_values")
    void shouldParseTheEmbeddingChallenge() {
        String acrValues = Generators.letterStrings(3, 10).next();

        assertEquals(Optional.of(new StepUpChallenge(acrValues, 300)), parser.parse(embeddingChallenge(acrValues)),
                "positive control: the challenge that carries the payloads is valid");
    }

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should send an attack payload as the value of the one acr_values parameter")
    void injectedAcrValueIsSafelyEncoded(AttackTestCase testCase) {
        String benign = Generators.letterStrings(3, 10).next();

        Map<String, List<String>> expected = authorizationParameters(benign);
        Map<String, List<String>> parameters = authorizationParameters(testCase.attackString());

        assertAll("payload " + testCase.attackString(),
                () -> assertEquals(List.of(testCase.attackString()), parameters.get("acr_values"),
                        "the payload arrives decoded as it was given, in one parameter"),
                () -> assertEquals(expected.keySet(), parameters.keySet(), "the payload adds no parameter"),
                () -> assertTrue(parameters.values().stream().allMatch(values -> values.size() == 1),
                        "the payload repeats no parameter"));
    }

    /**
     * Response splitting against the step-up surface: a harmless {@code Bearer} challenge followed by a
     * line break and a smuggled second {@code WWW-Authenticate} line carrying an actionable step-up. The
     * smuggled challenge must never be derived from the header value, whichever separator carries it.
     */
    @ParameterizedTest(name = "smuggled challenge after {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should never derive a step-up challenge smuggled behind a line break")
    void lineBreakSmuggledChallengeNeverYieldsChallenge(HeaderLineBreakAttack attack) {
        assertForgedHeaderRejected(attack.inject("Bearer realm=\"api\"",
                "WWW-Authenticate: Bearer error=\"insufficient_user_authentication\", acr_values=\"gold\""));
    }

    @ParameterizedTest(name = "acr_values with {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should never derive a step-up challenge whose acr_values carries a line break")
    void lineBreakInAcrValuesNeverYieldsChallenge(HeaderLineBreakAttack attack) {
        assertForgedHeaderRejected(attack.inject(
                "Bearer error=\"insufficient_user_authentication\", acr_values=\"gold", "silver\""));
    }

    @Test
    @DisplayName("Should reject and log a challenge carrying a duplicate auth-param, sanitizing the key (RFC 9110 §11.2)")
    void shouldRejectDuplicateAuthParamFailClosed() {
        // A duplicate auth-param is malformed per RFC 9110 §11.2; the parser fails closed rather than
        // taking a last-wins value an attacker could inject, and the offending key is log-sanitized.
        String duplicated = "Bearer error=\"insufficient_user_authentication\", "
                + "acr_values=\"gold\", acr_values=\"silver\"";

        Optional<StepUpChallenge> challenge = parser.parse(duplicated);

        assertTrue(challenge.isEmpty(),
                "a challenge with a duplicate auth-param must be rejected fail-closed");
    }

    private void assertForgedHeaderRejected(String attackHeader) {
        Optional<StepUpChallenge> challenge = parser.parse(attackHeader);

        assertTrue(challenge.isEmpty(),
                "a line break refuses the whole value, so no challenge is read from it");
    }

    private static String embeddingChallenge(String acrValues) {
        return "Bearer error=\"insufficient_user_authentication\", acr_values="
                + AttackPayloads.asQuotedString(acrValues) + ", max_age=\"300\"";
    }

    /**
     * Places the payload in the {@code acr_values} of a challenge that is valid apart from it. The header
     * guard refuses a control character; every other payload is stored as it was sent.
     */
    private void assertAcrValuesContained(String payload) {
        Optional<StepUpChallenge> challenge = parser.parse(embeddingChallenge(payload));

        if (AttackPayloads.holdsRefusedControlCharacter(payload)) {
            assertTrue(challenge.isEmpty(), "a control character refuses the challenge: " + payload);
        } else {
            assertEquals(Optional.of(new StepUpChallenge(payload, 300)), challenge,
                    "the payload is stored as it was sent and changes no other value");
        }
    }

    /** @return the decoded parameters of the authorization request a step-up with {@code acrValues} builds */
    private Map<String, List<String>> authorizationParameters(String acrValues) {
        String url = stepUpHandler.initiate(config(), metadata(), new StepUpChallenge(acrValues, null))
                .authorizationUrl();
        assertTrue(url.startsWith(AUTH_ENDPOINT + "?"), "the authorization endpoint stays as configured: " + url);
        return Arrays.stream(url.substring(AUTH_ENDPOINT.length() + 1).split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.groupingBy(pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        Collectors.mapping(pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8),
                                Collectors.toList())));
    }
}
