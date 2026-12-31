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
package de.cuioss.sheriff.token.validation.pipeline.validator;

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultGroupsMapper;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.TokenBuilder;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * {@link AccessTokenRequiredClaimsValidator} on tokens built from the JSON text of a payload, so that the form of a
 * claim in the payload is the form under test: a member that is absent, one that is JSON {@code null}, one with
 * an empty value, and one its claim mapper reads no value from.
 * <p>
 * Verifies requirement VALIDATION-8.9 (claims required of an access token). The rule is one of the mutually
 * exclusive validation rules of
 * <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725, section 3.12</a>.
 */
@EnableTestLogger
@DisplayName("AccessTokenRequiredClaimsValidator")
class AccessTokenRequiredClaimsValidatorTest {

    private static final String ISSUER = "https://required-claims.example.com";
    private static final String REQUIRED_CLAIM_RECORD = "TokenSheriff-175";
    private static final String GROUPS = "groups";

    private SecurityEventCounter counter;
    private TokenBuilder tokenBuilder;

    @BeforeEach
    void setUp() {
        counter = new SecurityEventCounter();
        tokenBuilder = new TokenBuilder(IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .build(), counter);
    }

    private static DecodedJwt decoded(String furtherMembers) {
        try {
            DslJson<Object> dslJson = ParserConfig.builder().build().getDslJson();
            var emptyHeader = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
            String body = "{\"iss\":\"" + ISSUER + "\",\"sub\":\"subject\"" + furtherMembers + "}";
            return new DecodedJwt(emptyHeader, MapRepresentation.fromJson(dslJson, body), null,
                    new String[]{"", "", ""}, "test-validation");
        } catch (IOException e) {
            throw new AssertionError("Failed to parse the test body", e);
        }
    }

    private AccessTokenContent accessToken(String furtherMembers) {
        return tokenBuilder.createAccessToken(decoded(furtherMembers)).orElseThrow();
    }

    private IdTokenContent idToken(String furtherMembers) {
        return tokenBuilder.createIdToken(decoded(furtherMembers), null).orElseThrow();
    }

    private AccessTokenRequiredClaimsValidator requiring(String... claimNames) {
        return new AccessTokenRequiredClaimsValidator(Set.of(claimNames), counter);
    }

    private void assertRefused(AccessTokenRequiredClaimsValidator validator, AccessTokenContent token,
            String missingClaims) {
        TokenValidationException refused = assertThrows(TokenValidationException.class,
                () -> validator.validateRequiredClaims(token));

        assertEquals(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING, refused.getEventType());
        assertEquals("Access token is missing the claim(s) " + missingClaims
                + " that the issuer configuration requires of an access token (accessTokenRequiredClaims).",
                refused.getMessage());
        assertEquals(1, counter.getCount(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING));
        LogAsserts.assertSingleLogMessagePresent(TestLogLevel.WARN, REQUIRED_CLAIM_RECORD
                + ": Access token is missing the claim(s) " + missingClaims + " required by accessTokenRequiredClaims");
    }

    @Test
    @DisplayName("Without a required claim, an access token without any further claim passes")
    void shouldPassWithoutRequiredClaims() {
        AccessTokenContent token = accessToken("");

        assertDoesNotThrow(() -> requiring().validateRequiredClaims(token));
        assertEquals(0, counter.getCount(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, REQUIRED_CLAIM_RECORD);
    }

    @Test
    @DisplayName("An access token without the required claim is refused")
    void shouldRefuseAbsentClaim() {
        assertRefused(requiring("scope"), accessToken(""), "[scope]");
    }

    @Test
    @DisplayName("A required claim that is JSON null counts as absent")
    void shouldRefuseNullClaim() {
        assertRefused(requiring("scope", "tenant"), accessToken(",\"scope\":null,\"tenant\":null"),
                "[scope, tenant]");
    }

    @Test
    @DisplayName("A member its claim mapper reads no value from is not a claim of the token and counts as absent")
    void shouldRefuseMemberTheMapperDrops() {
        TokenBuilder withGroupsMapper = new TokenBuilder(IssuerConfig.builder()
                .issuerIdentifier(ISSUER)
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true)
                .claimMapper(GROUPS, new KeycloakDefaultGroupsMapper())
                .build(), counter);
        AccessTokenContent unreadable = withGroupsMapper.createAccessToken(decoded(",\"groups\":\"\"")).orElseThrow();
        AccessTokenContent readable = withGroupsMapper.createAccessToken(decoded(",\"groups\":[\"staff\"]"))
                .orElseThrow();
        AccessTokenContent withoutMapper = accessToken(",\"groups\":\"\"");
        AccessTokenRequiredClaimsValidator validator = requiring(GROUPS);

        assertDoesNotThrow(() -> validator.validateRequiredClaims(readable),
                "The member the mapper reads a value from is a claim of the token");
        assertDoesNotThrow(() -> validator.validateRequiredClaims(withoutMapper),
                "Without that mapper the empty string is present");
        assertRefused(validator, unreadable, "[groups]");
    }

    @Test
    @DisplayName("Only the claims that are missing are named")
    void shouldNameOnlyMissingClaims() {
        assertRefused(requiring("scope", "client_id"), accessToken(",\"scope\":\"read\""), "[client_id]");
    }

    @ParameterizedTest
    @ValueSource(strings = {",\"scope\":\"read write\",\"tenant\":\"a\"", ",\"scope\":\"\",\"tenant\":\"\"",
            ",\"scope\":[\"read\"],\"tenant\":{\"id\":1}"})
    @DisplayName("A claim that is present passes whatever its value: the rule judges presence, an ID token carries no such member at all")
    void shouldPassPresentClaimWhateverItsValue(String members) {
        AccessTokenContent token = accessToken(members);

        assertDoesNotThrow(() -> requiring("scope", "tenant").validateRequiredClaims(token));
        assertEquals(0, counter.getCount(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING));
    }

    @Test
    @DisplayName("An ID token is not compared with the list")
    void shouldNotApplyToIdToken() {
        IdTokenContent token = idToken("");

        assertDoesNotThrow(() -> requiring("scope").validateRequiredClaims(token));
        assertEquals(0, counter.getCount(EventType.ACCESS_TOKEN_REQUIRED_CLAIM_MISSING));
    }
}
