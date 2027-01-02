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
import de.cuioss.sheriff.token.client.flow.InsufficientScopeChallengeParser.InsufficientScopeChallenge;
import de.cuioss.sheriff.token.client.hardening.AttackPayloads;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase;
import de.cuioss.sheriff.token.client.hardening.HeaderLineBreakAttackDatabase.HeaderLineBreakAttack;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The attack matrix of CLIENT-17 point (f): drives line-break separators, every C0 control character
 * and {@code DEL}, the curated {@code http.security} attack corpora and broken quoting through
 * {@link InsufficientScopeChallengeParser}, asserting it fails closed — a forged or malformed
 * {@code WWW-Authenticate} header never yields an {@code insufficient_scope} challenge and never throws.
 * The corpora run embedded in the realm, the {@code error_description} and the scope of an otherwise
 * valid challenge, where each payload is stored only escaped or refuses the challenge for a reason the
 * test names. Modelled on {@link StepUpChallengeAttackDatabaseTest}.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("InsufficientScopeChallengeParser fail-closed against header attacks")
class InsufficientScopeChallengeAttackDatabaseTest {

    private static final String CHALLENGE_PREFIX = "Bearer error=\"insufficient_scope\"";
    private static final int HORIZONTAL_TAB = 0x09;
    private static final int DELETE = 0x7F;

    private final InsufficientScopeChallengeParser parser = new InsufficientScopeChallengeParser();

    private static String scopeToken() {
        return Generators.letterStrings(3, 10).next();
    }

    /**
     * @return every C0 control character except horizontal tab, plus {@code DEL}, as code points
     */
    static IntStream refusedControlCharacters() {
        return IntStream.concat(IntStream.range(0x00, 0x20).filter(c -> c != HORIZONTAL_TAB), IntStream.of(DELETE));
    }

    @ParameterizedTest(name = "WWW-Authenticate with {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should refuse a challenge carrying a line break between, inside a quoted scope or inside the error")
    void shouldRefuseLineBreak(HeaderLineBreakAttack attack) {
        var scope = scopeToken();

        assertAll(attack.description(),
                () -> assertRefused(attack.inject(CHALLENGE_PREFIX + ",", " scope=\"" + scope + "\""),
                        "between auth-params"),
                () -> assertRefused(attack.inject(CHALLENGE_PREFIX + ", scope=\"" + scope, "admin\""),
                        "inside a quoted scope"),
                () -> assertRefused(attack.inject("Bearer error=\"insufficient", "_scope\""),
                        "inside the error token"));
    }

    @ParameterizedTest(name = "smuggled challenge after {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should never derive a challenge smuggled behind a line break")
    void shouldRefuseSmuggledChallenge(HeaderLineBreakAttack attack) {
        assertRefused(attack.inject("Bearer realm=\"api\"",
                "WWW-Authenticate: " + CHALLENGE_PREFIX + ", scope=\"admin\""), "response splitting");
    }

    @ParameterizedTest(name = "code point {0}")
    @MethodSource("refusedControlCharacters")
    @DisplayName("Should refuse a challenge carrying any C0 control character other than HT, or DEL")
    void shouldRefuseControlCharacter(int codePoint) {
        String control = String.valueOf((char) codePoint);
        var scope = scopeToken();

        assertAll("code point " + codePoint,
                () -> assertRefused(CHALLENGE_PREFIX + "," + control + " scope=\"" + scope + "\"",
                        "between auth-params"),
                () -> assertRefused(CHALLENGE_PREFIX + ", scope=\"" + scope + control + "\"", "inside a quoted scope"),
                () -> assertRefused("Bearer error=\"insufficient" + control + "_scope\"", "inside the error token"),
                () -> assertRefused(CHALLENGE_PREFIX + ", error_description=\"x" + control + "y\"",
                        "inside error_description"));
    }

    @Test
    @DisplayName("Should accept horizontal tab as optional whitespace and escape it in error_description")
    void shouldAcceptHorizontalTab() {
        var scope = scopeToken();
        String header = CHALLENGE_PREFIX + ",\tscope=\"" + scope + "\",\terror_description=\"x\ty\"";

        Optional<InsufficientScopeChallenge> challenge = parser.parse(header);

        assertTrue(challenge.isPresent(), "HT is the one tolerated control character");
        assertAll("tolerated HT",
                () -> assertEquals(List.of(scope), List.copyOf(challenge.get().scopes())),
                () -> assertEquals(Optional.of("x\\ty"), challenge.get().getErrorDescription(),
                        "HT is stored only escaped"));
    }

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should store an OWASP payload only escaped, or refuse it for a control character or the scope grammar")
    void owaspEmbeddedPayloadIsContained(AttackTestCase testCase) {
        assertEmbeddedPayloadContained(testCase.attackString());
    }

    @ParameterizedTest
    @ArgumentsSource(ModSecurityCRSAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should store a ModSecurity payload only escaped, or refuse it for a control character or the scope grammar")
    void modSecurityEmbeddedPayloadIsContained(AttackTestCase testCase) {
        assertEmbeddedPayloadContained(testCase.attackString());
    }

    @Test
    @DisplayName("Should parse the embedding challenge around a benign value")
    void shouldParseEmbeddingChallengeAroundBenignValue() {
        var value = scopeToken();
        Optional<InsufficientScopeChallenge> challenge = parser.parse(embeddingChallenge(value, "read " + value));

        assertTrue(challenge.isPresent(), "positive control: the embedding challenge itself is valid");
        assertAll("benign embedded value",
                () -> assertEquals(Optional.of(value), challenge.get().getRealm()),
                () -> assertEquals(Optional.of(value), challenge.get().getErrorDescription()),
                () -> assertEquals(List.of("read", value), List.copyOf(challenge.get().scopes())));
    }

    @ParameterizedTest(name = "code point {0}")
    @MethodSource("bidirectionalControls")
    @DisplayName("Should store a bidirectional control in realm and error_description only escaped when the scope is valid")
    void shouldEscapeBidirectionalControlBesideValidScope(int codePoint) {
        var scope = scopeToken();
        String value = "x" + (char) codePoint + "y";
        String escaped = "x" + String.format("\\u%04x", codePoint) + "y";
        String header = "Bearer realm=\"" + value + "\", error=\"insufficient_scope\", error_description=\""
                + value + "\", scope=\"" + scope + "\"";

        Optional<InsufficientScopeChallenge> challenge = parser.parse(header);

        assertTrue(challenge.isPresent(), "a valid scope keeps the challenge, so the sanitised fields are reached");
        assertAll("code point " + codePoint,
                () -> assertEquals(Optional.of(escaped), challenge.get().getRealm(),
                        "realm stores the bidirectional control only escaped"),
                () -> assertEquals(Optional.of(escaped), challenge.get().getErrorDescription(),
                        "error_description stores the bidirectional control only escaped"));
    }

    /**
     * @return the bidirectional embedding and override controls U+202A to U+202E and the isolate controls
     *         U+2066 to U+2069, as code points
     */
    static IntStream bidirectionalControls() {
        return IntStream.concat(IntStream.rangeClosed(0x202A, 0x202E), IntStream.rangeClosed(0x2066, 0x2069));
    }

    @ParameterizedTest(name = "scope part [{0}]")
    @ValueSource(strings = {
            ", scope=\"read",
            ", scope=\"read\\",
            ", scope=\"read\\\"",
            ", scope=\"read\"write\"",
            ", scope=read\\",
            ", scope=re\"ad"})
    @DisplayName("Should yield empty without an exception for an unterminated quote or a stray backslash")
    void shouldRefuseBrokenQuoting(String scopePart) {
        String header = CHALLENGE_PREFIX + scopePart;

        Optional<InsufficientScopeChallenge> challenge = assertDoesNotThrow(() -> parser.parse(header));

        assertTrue(challenge.isEmpty(), "broken quoting is refused in strict mode: " + header);
    }

    private static String embeddingChallenge(String text, String scope) {
        return "Bearer realm=" + AttackPayloads.asQuotedString(text) + ", error=\"insufficient_scope\", error_description="
                + AttackPayloads.asQuotedString(text) + ", scope=" + AttackPayloads.asQuotedString(scope);
    }

    /**
     * Places the payload in the quoted values of a challenge that is valid apart from it, beside a valid
     * scope and as the scope. The header guard refuses a control character. Every other payload is stored
     * escaped in the realm and the error_description; as the scope it is stored when each of its parts is
     * a scope-token of RFC 6749 §3.3 and refuses the challenge otherwise.
     */
    private void assertEmbeddedPayloadContained(String payload) {
        Optional<InsufficientScopeChallenge> besideScope = parser.parse(embeddingChallenge(payload, "read"));
        Optional<InsufficientScopeChallenge> asScope = parser.parse(embeddingChallenge("text", "read " + payload));

        if (AttackPayloads.holdsRefusedControlCharacter(payload)) {
            assertAll("a control character refuses the challenge: " + payload,
                    () -> assertTrue(besideScope.isEmpty(), "in the realm and the error_description"),
                    () -> assertTrue(asScope.isEmpty(), "in the scope"));
            return;
        }
        String escaped = ErrorTextSanitizer.sanitize(payload);
        assertEquals(Optional.of(new InsufficientScopeChallenge(Set.of("read"), escaped, escaped)), besideScope,
                "realm and error_description are stored only escaped, and the scope stays as it was");
        List<String> parts = Arrays.stream(payload.split(" ")).filter(part -> !part.isEmpty()).toList();
        if (parts.stream().allMatch(InsufficientScopeChallengeAttackDatabaseTest::isScopeToken)) {
            Set<String> scopes = new LinkedHashSet<>(List.of("read"));
            scopes.addAll(parts);
            assertEquals(Optional.of(new InsufficientScopeChallenge(scopes, "text", "text")), asScope,
                    "each scope token is stored as it was sent");
        } else {
            assertTrue(asScope.isEmpty(), "a part outside the scope-token grammar refuses the challenge: " + payload);
        }
    }

    private static boolean isScopeToken(String token) {
        return !token.isEmpty() && token.chars().allMatch(c -> c == 0x21 || (c >= 0x23 && c <= 0x5B)
                || (c >= 0x5D && c <= 0x7E));
    }

    private void assertRefused(String header, String reason) {
        Optional<InsufficientScopeChallenge> challenge = assertDoesNotThrow(() -> parser.parse(header),
                reason + " must not throw");
        assertTrue(challenge.isEmpty(), reason + " must not yield an insufficient_scope challenge");
    }
}
