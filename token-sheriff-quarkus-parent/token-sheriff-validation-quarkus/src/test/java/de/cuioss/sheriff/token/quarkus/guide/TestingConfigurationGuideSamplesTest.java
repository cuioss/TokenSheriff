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
package de.cuioss.sheriff.token.quarkus.guide;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.ClaimControlParameter;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Holds the two refusal samples of {@code doc/configuration/testing-configuration.adoc}: each sample runs
 * here as the guide prints it, and {@link #guidePrintsTheSamples()} fails when the two texts differ.
 * <p>
 * The lines between a {@code sample} and an {@code end} comment are a sample. Indentation aside, the guide
 * prints them unchanged.
 */
@EnableGeneratorController
@DisplayName("The refusal samples of the testing guide refuse")
class TestingConfigurationGuideSamplesTest {

    /** Relative to the module directory, which is the working directory of the tests. */
    private static final Path GUIDE = Path.of("..", "doc", "configuration", "testing-configuration.adoc");

    private static final Path SOURCE = Path.of("src", "test", "java", "de", "cuioss", "sheriff", "token", "quarkus",
            "guide", "TestingConfigurationGuideSamplesTest.java");

    private static final String SAMPLE_START = "// sample: ";

    private static final String SAMPLE_END = "// end";

    // sample: invalid-signature
    @Test
    void shouldRejectInvalidSignature() {
        var claimControl = ClaimControlParameter.builder().build();
        var tokenHolder = new TestTokenHolder(TokenType.ACCESS_TOKEN, claimControl);
        IssuerConfig issuerConfig = tokenHolder.getIssuerConfig();
        TokenValidator tokenValidator = TokenValidator.builder()
            .issuerConfig(issuerConfig)
            .build();

        // Every TestTokenHolder signs with the same key pair, so a second holder is no second key.
        // Keep header and claims, and append the signature of a token with other claims.
        var otherToken = new TestTokenHolder(TokenType.ACCESS_TOKEN, claimControl)
            .withClaim("other", ClaimValue.forPlainString("content"));
        String[] parts = tokenHolder.getRawToken().split("\\.");
        String foreignSignature = otherToken.getRawToken().split("\\.")[2];
        String forgedToken = parts[0] + "." + parts[1] + "." + foreignSignature;

        var refusal = assertThrows(TokenValidationException.class, () ->
            tokenValidator.createAccessToken(AccessTokenRequest.of(forgedToken)));
        assertEquals(SecurityEventCounter.EventType.SIGNATURE_VALIDATION_FAILED, refusal.getEventType());
    }
    // end

    // sample: unknown-issuer
    @Test
    void shouldRejectUnknownIssuer() {
        var claimControl = ClaimControlParameter.builder().build();
        var tokenHolder = new TestTokenHolder(TokenType.ACCESS_TOKEN, claimControl);

        // Take the configuration first: getIssuerConfig() reads the issuer from the claims as they are
        IssuerConfig issuerConfig = tokenHolder.getIssuerConfig();
        TokenValidator tokenValidator = TokenValidator.builder()
            .issuerConfig(issuerConfig)
            .build();

        // Only now give the token an issuer the validator does not know
        tokenHolder.withClaim("iss", ClaimValue.forPlainString("https://unknown-issuer.example.com"));

        var refusal = assertThrows(TokenValidationException.class, () ->
            tokenValidator.createAccessToken(
                AccessTokenRequest.of(tokenHolder.getRawToken())));
        assertEquals(SecurityEventCounter.EventType.NO_ISSUER_CONFIG, refusal.getEventType());
    }
    // end

    @Test
    @DisplayName("The guide prints both samples as they run here")
    void guidePrintsTheSamples() throws IOException {
        String guide = normalized(Files.readAllLines(GUIDE));
        List<String> source = Files.readAllLines(SOURCE);
        int samples = 0;
        for (int index = 0; index < source.size(); index++) {
            String line = source.get(index).strip();
            if (!line.startsWith(SAMPLE_START)) {
                continue;
            }
            int end = index + 1;
            while (!SAMPLE_END.equals(source.get(end).strip())) {
                end++;
            }
            samples++;
            assertTrue(guide.contains(normalized(source.subList(index + 1, end))),
                    "%s must print the sample '%s' as this class holds it".formatted(GUIDE,
                            line.substring(SAMPLE_START.length())));
        }
        assertEquals(2, samples, "This class holds the two samples of the guide");
    }

    /** The lines without their indentation, so that the comparison does not depend on it. */
    private static String normalized(List<String> lines) {
        return String.join("\n", lines.stream().map(String::strip).toList());
    }
}
