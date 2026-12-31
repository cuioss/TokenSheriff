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
package de.cuioss.sheriff.token.validation.domain.token;

import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.tools.logging.CuiLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The three helpers of {@link AccessTokenContent} for scopes, roles and groups give one answer: a claim the
 * token does not carry is an empty list for all of them, so {@code provides} is {@code true} exactly when
 * {@code determineMissing} names nothing, and the debug variant names the missing values.
 */
@EnableTestLogger(debug = TokenContentHelperAgreementTest.class)
@DisplayName("The scope, role and group helpers agree")
class TokenContentHelperAgreementTest {

    private static final CuiLogger LOGGER = new CuiLogger(TokenContentHelperAgreementTest.class);

    @ParameterizedTest
    @EnumSource(value = ClaimName.class, names = {"SCOPE", "ROLES", "GROUPS"})
    @DisplayName("Without the claim, nothing expected is nothing missing")
    void shouldProvideNothingExpectedWithoutTheClaim(ClaimName claim) {
        AccessTokenContent token = new AccessTokenContent(Map.of(), "raw");

        assertTrue(provides(token, claim, List.of()));
        assertEquals(Set.of(), missing(token, claim, List.of()));
        assertTrue(providesWithDebug(token, claim, List.of()));
    }

    @ParameterizedTest
    @EnumSource(value = ClaimName.class, names = {"SCOPE", "ROLES", "GROUPS"})
    @DisplayName("Without the claim, every expected value is missing, and the debug variant names them")
    void shouldMissEveryExpectedValueWithoutTheClaim(ClaimName claim) {
        AccessTokenContent token = new AccessTokenContent(Map.of(), "raw");
        List<String> expected = List.of("needed-b", "needed-a");

        assertFalse(provides(token, claim, expected));
        assertEquals(Set.of("needed-a", "needed-b"), missing(token, claim, expected));
        assertFalse(providesWithDebug(token, claim, expected));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "Missing in claim='[needed-a, needed-b]'");
    }

    @ParameterizedTest
    @EnumSource(value = ClaimName.class, names = {"SCOPE", "ROLES", "GROUPS"})
    @DisplayName("With the claim, the three helpers agree as well")
    void shouldAgreeWithTheClaim(ClaimName claim) {
        AccessTokenContent token = new AccessTokenContent(
                Map.of(claim.getName(), ClaimValue.forList("[held]", List.of("held"))), "raw");

        assertTrue(provides(token, claim, List.of("held")));
        assertEquals(Set.of(), missing(token, claim, List.of("held")));
        assertFalse(provides(token, claim, List.of("held", "other")));
        assertEquals(Set.of("other"), missing(token, claim, List.of("held", "other")));
        assertFalse(providesWithDebug(token, claim, List.of("held", "other")));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.DEBUG, "Missing in claim='[other]'");
    }

    private static boolean provides(AccessTokenContent token, ClaimName claim, Collection<String> expected) {
        return switch (claim) {
            case SCOPE -> token.providesScopes(expected);
            case ROLES -> token.providesRoles(expected);
            default -> token.providesGroups(expected);
        };
    }

    private static Set<String> missing(AccessTokenContent token, ClaimName claim, Collection<String> expected) {
        return switch (claim) {
            case SCOPE -> token.determineMissingScopes(expected);
            case ROLES -> token.determineMissingRoles(expected);
            default -> token.determineMissingGroups(expected);
        };
    }

    private static boolean providesWithDebug(AccessTokenContent token, ClaimName claim, Collection<String> expected) {
        return switch (claim) {
            case SCOPE -> token.providesScopesAndDebugIfScopesAreMissing(expected, "context", LOGGER);
            case ROLES -> token.providesRolesAndDebugIfRolesMissing(expected, "context", LOGGER);
            default -> token.providesGroupsAndDebugIfGroupsMissing(expected, "context", LOGGER);
        };
    }
}
