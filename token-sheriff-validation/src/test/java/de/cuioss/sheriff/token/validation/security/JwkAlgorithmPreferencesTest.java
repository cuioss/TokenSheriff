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
package de.cuioss.sheriff.token.validation.security;

import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link JwkAlgorithmPreferences}.
 *
 * @author Oliver Wolff
 */
@EnableTestLogger
class JwkAlgorithmPreferencesTest {

    @Test
    void defaultConstructor() {
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences();

        assertNotNull(preferences.getSupportedAlgorithms());
        assertFalse(preferences.getSupportedAlgorithms().isEmpty());

        // Verify default algorithms are supported
        assertTrue(preferences.isSupported("RS256"));
        assertTrue(preferences.isSupported("ES256"));
        assertTrue(preferences.isSupported("PS256"));
    }

    @Test
    void customConstructor() {
        List<String> customAlgorithms = List.of("RS256", "ES256");
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences(customAlgorithms);

        assertEquals(customAlgorithms, preferences.getSupportedAlgorithms());
        assertTrue(preferences.isSupported("RS256"));
        assertTrue(preferences.isSupported("ES256"));
        assertFalse(preferences.isSupported("PS256"));
    }

    @Test
    void getDefaultSupportedAlgorithms() {
        List<String> defaultAlgorithms = new JwkAlgorithmPreferences().getSupportedAlgorithms();

        assertNotNull(defaultAlgorithms);
        assertFalse(defaultAlgorithms.isEmpty());

        // Verify expected algorithms are included
        assertTrue(defaultAlgorithms.contains("RS256"));
        assertTrue(defaultAlgorithms.contains("RS384"));
        assertTrue(defaultAlgorithms.contains("RS512"));
        assertTrue(defaultAlgorithms.contains("ES256"));
        assertTrue(defaultAlgorithms.contains("ES384"));
        assertTrue(defaultAlgorithms.contains("ES512"));
        assertTrue(defaultAlgorithms.contains("PS256"));
        assertTrue(defaultAlgorithms.contains("PS384"));
        assertTrue(defaultAlgorithms.contains("PS512"));

        assertTrue(defaultAlgorithms.contains("EdDSA"));

        // JWE key management algorithms verify no signature
        assertFalse(defaultAlgorithms.contains("RSA-OAEP"));
        assertFalse(defaultAlgorithms.contains("RSA-OAEP-256"));
        assertFalse(defaultAlgorithms.contains("ECDH-ES"));

        // Verify total count
        assertEquals(10, defaultAlgorithms.size());
    }

    @Test
    void isSupportedWithValidAlgorithms() {
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences();

        // Test all default supported algorithms
        assertTrue(preferences.isSupported("RS256"));
        assertTrue(preferences.isSupported("RS384"));
        assertTrue(preferences.isSupported("RS512"));
        assertTrue(preferences.isSupported("ES256"));
        assertTrue(preferences.isSupported("ES384"));
        assertTrue(preferences.isSupported("ES512"));
        assertTrue(preferences.isSupported("EdDSA"));
        assertTrue(preferences.isSupported("PS256"));
        assertTrue(preferences.isSupported("PS384"));
        assertTrue(preferences.isSupported("PS512"));
    }

    @Test
    void isSupportedWithInvalidAlgorithms() {
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences();

        // Every member of the shared rejection list, plus two names that are simply not in the
        // supported catalog. The rejection cases are derived so a member added to the shared list
        // is exercised here without a second hand-maintained copy; the two non-members stay
        // explicit because they are not part of that list and would otherwise go untested.
        List<Executable> assertions = new ArrayList<>();
        for (String rejected : RejectedAlgorithms.VALUES) {
            assertions.add(() -> assertFalse(preferences.isSupported(rejected),
                    "Rejected algorithm should not be supported for JWK parsing: " + rejected));
        }
        assertions.add(() -> assertFalse(preferences.isSupported("unknown"),
                "An algorithm outside the supported catalog should not be supported: unknown"));
        assertions.add(() -> assertFalse(preferences.isSupported("invalid"),
                "An algorithm outside the supported catalog should not be supported: invalid"));

        assertAll("no rejected or unknown algorithm is supported for JWK parsing", assertions);
    }

    @Test
    void sharedRejectionListIsExercisedByTheInvalidAlgorithmCases() {
        assertEquals(RejectedAlgorithms.VALUES, List.of("HS256", "HS384", "HS512", "none"),
                "The rejection cases above are derived from this list, so emptying it would silently "
                        + "reduce them to nothing");
    }

    @Test
    void isSupportedWithNullAndEmpty() {
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences();

        assertFalse(preferences.isSupported(null));
        assertFalse(preferences.isSupported(""));
    }

    @Test
    void customPreferencesImmutability() {
        List<String> mutableList = List.of("RS256", "ES256");
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences(mutableList);

        List<String> supportedAlgorithms = preferences.getSupportedAlgorithms();

        // Verify the returned list is immutable
        assertThrows(UnsupportedOperationException.class, () ->
                supportedAlgorithms.add("PS256"));
    }

    @Test
    void caseSensitivity() {
        JwkAlgorithmPreferences preferences = new JwkAlgorithmPreferences();

        // Algorithms should be case-sensitive
        assertTrue(preferences.isSupported("RS256"));
        assertFalse(preferences.isSupported("rs256"));
        assertFalse(preferences.isSupported("Rs256"));
        assertFalse(preferences.isSupported("RS256 "));
        assertFalse(preferences.isSupported(" RS256"));
    }

    @Test
    void shouldNotChangeWithTheListOfTheCaller() {
        List<String> algorithms = new ArrayList<>(List.of("RS256"));
        var preferences = new JwkAlgorithmPreferences(algorithms);

        algorithms.add("ES256");

        assertEquals(List.of("RS256"), preferences.getSupportedAlgorithms());
    }
}
