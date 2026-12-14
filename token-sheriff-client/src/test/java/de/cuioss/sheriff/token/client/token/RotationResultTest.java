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
package de.cuioss.sheriff.token.client.token;

import de.cuioss.sheriff.token.client.token.RotationResult.ScopeDelta;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Fail-closed construction guards of the {@link RotationResult} compact constructor.
 * <p>
 * A rotation result is what the caller feeds into its refresh-token family, so a result carrying an
 * absent or unusable refresh token would silently poison the next refresh. The compact constructor
 * therefore rejects a {@code null} access token, and a {@code null} or blank refresh token, at
 * construction rather than letting the defect surface later on the wire.
 * <p>
 * The {@code toString()} redaction contract is asserted in
 * {@code TokenResponseTest.SecretRedaction}, which covers both arms of the ID-token ternary across
 * {@code StoredToken} and {@code RotationResult} together; it is deliberately not duplicated here.
 */
@EnableGeneratorController
@DisplayName("RotationResult fail-closed construction guards and the granted-scope set")
class RotationResultTest {

    private static AccessTokenContent accessToken() {
        return TestTokenGenerators.accessTokens().next().asAccessTokenContent();
    }

    private static String refreshToken() {
        return Generators.letterStrings(20, 40).next();
    }

    @Test
    @DisplayName("Should reject a blank refresh token so a rotation result can never carry an unusable credential")
    void shouldRejectBlankRefreshToken() {
        AccessTokenContent accessToken = accessToken();

        var empty = assertThrows(IllegalArgumentException.class,
                () -> new RotationResult(accessToken, "", null, 300L, false, null, ScopeDelta.UNDECLARED),
                "an empty refresh token must be rejected");
        var whitespace = assertThrows(IllegalArgumentException.class,
                () -> new RotationResult(accessToken, "   ", null, 300L, false, null, ScopeDelta.UNDECLARED),
                "a whitespace-only refresh token must be rejected");

        assertAll("blank refresh token rejection",
                () -> assertEquals("refreshToken must not be blank", empty.getMessage(),
                        "the rejection must name the offending component"),
                () -> assertEquals("refreshToken must not be blank", whitespace.getMessage(),
                        "a whitespace-only token is blank, not merely empty"));
    }

    @Test
    @DisplayName("Should reject a null access token, a null refresh token or a null scope delta")
    void shouldRejectNullComponents() {
        AccessTokenContent accessToken = accessToken();
        String refreshToken = refreshToken();

        var missingScopeDelta = assertThrows(NullPointerException.class,
                () -> new RotationResult(accessToken, refreshToken, null, 300L, false, null, null),
                "a rotation result without a scope reconciliation outcome must be rejected");

        assertAll("mandatory components",
                () -> assertThrows(NullPointerException.class,
                        () -> new RotationResult(null, refreshToken, null, 300L, false, null, ScopeDelta.UNDECLARED),
                        "a rotation result without a validated access token must be rejected"),
                () -> assertThrows(NullPointerException.class,
                        () -> new RotationResult(accessToken, null, null, 300L, false, null, ScopeDelta.UNDECLARED),
                        "a rotation result without a refresh token must be rejected"),
                () -> assertEquals("scopeDelta must not be null", missingScopeDelta.getMessage(),
                        "the rejection must name the offending component"));
    }

    @Test
    @DisplayName("Should split several granted scopes into an unmodifiable set")
    void shouldSplitSeveralGrantedScopes() {
        String first = Generators.letterStrings(3, 10).next();
        String second = first + "x";
        String third = first + "y";

        Set<String> scopes = withGrantedScope(first + " " + second + " " + third).grantedScopes().orElseThrow();

        assertAll("several scopes",
                () -> assertEquals(Set.of(first, second, third), scopes, "each scope token is one member"),
                () -> assertThrows(UnsupportedOperationException.class, () -> scopes.add("extra"),
                        "the set must be unmodifiable"));
    }

    @Test
    @DisplayName("Should treat runs of whitespace, including leading and trailing, as one delimiter")
    void shouldSplitOnRunsOfWhitespace() {
        String first = Generators.letterStrings(3, 10).next();
        String second = first + "z";

        Optional<Set<String>> scopes = withGrantedScope("  " + first + " \t\n  " + second + "   ").grantedScopes();

        assertEquals(Optional.of(Set.of(first, second)), scopes, "no empty scope token may appear");
    }

    @Test
    @DisplayName("Should yield an empty set for an empty or blank granted scope")
    void shouldYieldEmptySetForEmptyScope() {
        assertAll("present but empty",
                () -> assertEquals(Optional.of(Set.of()), withGrantedScope("").grantedScopes(),
                        "an empty scope string is an empty set"),
                () -> assertEquals(Optional.of(Set.of()), withGrantedScope("  \t ").grantedScopes(),
                        "a blank scope string is an empty set"));
    }

    @Test
    @DisplayName("Should yield empty, not an empty set, when the authorization server omitted the scope")
    void shouldYieldEmptyForAbsentScope() {
        RotationResult result = withGrantedScope(null);

        assertAll("absent scope",
                () -> assertTrue(result.grantedScopes().isEmpty(),
                        "an omitted scope means 'as requested' and must stay distinguishable from no scope"),
                () -> assertNull(result.grantedScope(), "the raw component is unchanged"));
    }

    private static RotationResult withGrantedScope(@Nullable String grantedScope) {
        return new RotationResult(accessToken(), refreshToken(), null, 300L, false, grantedScope,
                grantedScope == null ? ScopeDelta.UNDECLARED : ScopeDelta.EQUAL);
    }
}
