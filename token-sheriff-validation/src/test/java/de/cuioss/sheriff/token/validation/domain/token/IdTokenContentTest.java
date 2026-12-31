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

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.TokenBuilder;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.sheriff.token.validation.test.junit.TestTokenSource;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldHandleObjectContracts;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for {@link IdTokenContent}.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Tests IdTokenContent functionality")
class IdTokenContentTest implements ShouldHandleObjectContracts<IdTokenContent> {

    private static final String SAMPLE_TOKEN = TestTokenGenerators.idTokens().next().getRawToken();
    private static final String TEST_NAME = "Test User";
    private static final String TEST_EMAIL = "test@example.com";
    private static final List<String> TEST_AUDIENCE = List.of("client1", "client2");

    @ParameterizedTest
    @TestTokenSource(value = TokenType.ID_TOKEN, count = 3)
    @DisplayName("Create IdTokenContent with valid parameters")
    void shouldCreateIdTokenContentWithValidParameters(TestTokenHolder tokenHolder) {
        var idTokenContent = new IdTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        assertNotNull(idTokenContent, "IdTokenContent should not be null");
        assertEquals(tokenHolder.getClaims(), idTokenContent.getClaims(), "Claims should match");
        assertEquals(tokenHolder.getRawToken(), idTokenContent.getRawToken(), "Raw token should match");
        assertEquals(TokenType.ID_TOKEN, idTokenContent.getTokenType(), "Token type should be ID_TOKEN");
    }

    @ParameterizedTest
    @TestTokenSource(value = TokenType.ID_TOKEN, count = 2)
    @DisplayName("Return audience correctly when present")
    void shouldReturnAudienceCorrectlyWhenPresent(TestTokenHolder tokenHolder) {
        tokenHolder.withClaim(ClaimName.AUDIENCE.getName(), ClaimValue.forList(TEST_AUDIENCE.toString(), TEST_AUDIENCE));
        var idTokenContent = new IdTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        Set<String> audience = idTokenContent.getAudience();

        assertEquals(new LinkedHashSet<>(TEST_AUDIENCE), audience, "Audience should match");
    }

    @Test
    @DisplayName("Throw exception when audience not present")
    void shouldThrowExceptionWhenAudienceNotPresent() {
        Map<String, ClaimValue> claims = new HashMap<>();
        var idTokenContent = new IdTokenContent(claims, SAMPLE_TOKEN);

        assertThrows(IllegalStateException.class, idTokenContent::getAudience,
                "Should throw IllegalStateException for missing audience claim");
    }

    @ParameterizedTest
    @TestTokenSource(value = TokenType.ID_TOKEN, count = 2)
    @DisplayName("Return name when present")
    void shouldReturnNameWhenPresent(TestTokenHolder tokenHolder) {
        tokenHolder.withClaim(ClaimName.NAME.getName(), ClaimValue.forPlainString(TEST_NAME));
        var idTokenContent = new IdTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        Optional<String> name = idTokenContent.getDisplayName();

        assertTrue(name.isPresent(), "Name should be present");
        assertEquals(TEST_NAME, name.get(), "Name should match");
    }

    @Test
    @DisplayName("Return empty name when not present")
    void shouldReturnEmptyNameWhenNotPresent() {
        Map<String, ClaimValue> claims = new HashMap<>();
        var idTokenContent = new IdTokenContent(claims, SAMPLE_TOKEN);

        Optional<String> name = idTokenContent.getDisplayName();

        assertTrue(name.isEmpty(), "Name should be empty");
    }

    @Test
    @DisplayName("Name no signature algorithm when built without one")
    void shouldNameNoSignatureAlgorithmWhenBuiltWithoutOne() {
        var idTokenContent = new IdTokenContent(new HashMap<>(), SAMPLE_TOKEN);

        assertEquals(Optional.empty(), idTokenContent.getSignatureAlgorithm(),
                "a content nobody verified names no algorithm");
    }

    @Test
    @DisplayName("Return the signature algorithm it was built with, and tell contents of two algorithms apart")
    void shouldReturnSignatureAlgorithm() {
        var ed25519 = new IdTokenContent(new HashMap<>(), SAMPLE_TOKEN, "Ed25519");
        var ed448 = new IdTokenContent(new HashMap<>(), SAMPLE_TOKEN, "Ed448");

        assertEquals(Optional.of("Ed25519"), ed25519.getSignatureAlgorithm());
        assertNotEquals(ed25519, ed448, "the algorithm is part of the value");
    }

    @ParameterizedTest
    @TestTokenSource(value = TokenType.ID_TOKEN, count = 2)
    @DisplayName("Return email when present")
    void shouldReturnEmailWhenPresent(TestTokenHolder tokenHolder) {
        tokenHolder.withClaim(ClaimName.EMAIL.getName(), ClaimValue.forPlainString(TEST_EMAIL));
        var idTokenContent = new IdTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

        Optional<String> email = idTokenContent.getEmail();

        assertTrue(email.isPresent(), "Email should be present");
        assertEquals(TEST_EMAIL, email.get(), "Email should match");
    }

    @Test
    @DisplayName("Return empty email when not present")
    void shouldReturnEmptyEmailWhenNotPresent() {
        Map<String, ClaimValue> claims = new HashMap<>();
        var idTokenContent = new IdTokenContent(claims, SAMPLE_TOKEN);

        Optional<String> email = idTokenContent.getEmail();

        assertTrue(email.isEmpty(), "Email should be empty");
    }

    @Nested
    @DisplayName("Groups accessor")
    class GroupsTests {

        @Test
        @DisplayName("Return an empty set when the groups claim is absent")
        void shouldReturnEmptyGroupsWhenAbsent() {
            var idTokenContent = new IdTokenContent(new HashMap<>(), SAMPLE_TOKEN);

            Set<String> groups = idTokenContent.getGroups();

            assertTrue(groups.isEmpty(), "Groups should be empty when the claim is absent");
        }

        @Test
        @DisplayName("Return an empty set for an empty groups array")
        void shouldReturnEmptyGroupsForEmptyArray() {
            Map<String, ClaimValue> claims = new HashMap<>();
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList("[]", List.of()));
            var idTokenContent = new IdTokenContent(claims, SAMPLE_TOKEN);

            assertEquals(Set.of(), idTokenContent.getGroups(), "a user without a group is in none");
        }

        @ParameterizedTest
        @TestTokenSource(value = TokenType.ID_TOKEN, count = 2)
        @DisplayName("Return a multi-element groups array in its original order")
        void shouldReturnGroupsInOrder(TestTokenHolder tokenHolder) {
            List<String> expected = List.of("zeta", "alpha", "mid");
            tokenHolder.withClaim(ClaimName.GROUPS.getName(), ClaimValue.forList(expected.toString(), expected));
            var idTokenContent = new IdTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());

            Set<String> groups = idTokenContent.getGroups();

            assertEquals(expected, new ArrayList<>(groups), "Groups should keep the array order");
        }

        @Test
        @DisplayName("Keep group elements containing spaces and commas whole")
        void shouldKeepGroupElementsWhole() {
            List<String> expected = List.of("Domain Admins", "sales,emea", "/org/team a,b");
            Map<String, ClaimValue> claims = new HashMap<>();
            claims.put(ClaimName.GROUPS.getName(), ClaimValue.forList(expected.toString(), expected));
            var idTokenContent = new IdTokenContent(claims, SAMPLE_TOKEN);

            Set<String> groups = idTokenContent.getGroups();

            assertEquals(expected, new ArrayList<>(groups), "Each group element should be kept whole");
        }

        @Test
        @DisplayName("Expose a groups JSON array of an ID token built through TokenBuilder")
        void shouldExposeGroupsOfIdTokenBuiltThroughTokenBuilder() throws Exception {
            String body = """
                    {"iss":"test-issuer","sub":"user-1","aud":["client"],\
                    "groups":["Domain Admins","sales,emea","dev"]}""";
            DslJson<Object> dslJson = ParserConfig.builder().build().getDslJson();
            var header = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
            var decodedJwt = new DecodedJwt(header, MapRepresentation.fromJson(dslJson, body), null,
                    new String[]{"", "", ""}, "raw-id-token");
            var issuerConfig = IssuerConfig.builder()
                    .issuerIdentifier("test-issuer")
                    .jwksContent("{\"keys\":[]}")
                    .audienceValidationDisabled(true)
                    .build();
            var tokenBuilder = new TokenBuilder(issuerConfig, new SecurityEventCounter());

            Optional<IdTokenContent> idToken = tokenBuilder.createIdToken(decodedJwt, null);

            assertTrue(idToken.isPresent(), "TokenBuilder should build the ID token");
            assertEquals(List.of("Domain Admins", "sales,emea", "dev"), new ArrayList<>(idToken.get().getGroups()),
                    "Groups mapped through the default ClaimName.GROUPS mapping should be exposed whole and in order");
        }
    }

    @Override
    public IdTokenContent getUnderTest() {
        var tokenHolder = TestTokenGenerators.idTokens().next();
        return new IdTokenContent(tokenHolder.getClaims(), tokenHolder.getRawToken());
    }
}
