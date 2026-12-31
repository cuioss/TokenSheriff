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
package de.cuioss.sheriff.token.quarkus.runtime;

import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.quarkus.config.JwtTestProfile;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import jakarta.inject.Inject;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests of the {@link TokenSheriffDevUIRuntimeService} the container wires: the answers the Dev UI
 * receives for the issuers of {@link JwtTestProfile}. The behaviour of the service for each resolver
 * outcome is covered without a container by {@code TokenSheriffDevUIRuntimeServiceUnitTest}.
 */
@QuarkusTest
@Tag("quarkus-boot")
@TestProfile(JwtTestProfile.class)
@EnableTestLogger
@DisplayName("TokenSheriffDevUIRuntimeService in the container")
class TokenSheriffDevUIRuntimeServiceTest {

    private static final String SIZE_REFUSAL = "Token size 10000 exceeds maximum 8192";

    @Inject
    TokenSheriffDevUIRuntimeService service;

    @Inject
    List<IssuerConfig> issuerConfigs;

    @Test
    @DisplayName("Should report the configured validator as active")
    void shouldReportActiveValidator() {
        Map<String, Object> result = service.getValidationStatus();

        assertAll(
                () -> assertEquals(true, result.get("enabled")),
                () -> assertEquals(true, result.get("validatorPresent")),
                () -> assertEquals("ACTIVE", result.get("status")),
                () -> assertEquals("JWT validation is active and ready", result.get("statusMessage")));
    }

    @Test
    @DisplayName("Should list every issuer of the profile with its loader status")
    void shouldListConfiguredIssuers() {
        Map<String, Object> result = service.getJwksStatus();

        @SuppressWarnings("unchecked")
        List<Map<String, Object>> issuers = (List<Map<String, Object>>) result.get("issuers");
        List<String> expectedNames = issuerConfigs.stream().map(IssuerConfig::getIssuerIdentifier).toList();

        assertAll(
                () -> assertEquals("CONFIGURED", result.get("status")),
                () -> assertFalse(expectedNames.isEmpty(), "the profile configures at least one issuer"),
                () -> assertEquals(expectedNames, issuers.stream().map(issuer -> issuer.get("name")).toList()),
                () -> assertEquals(expectedNames, issuers.stream().map(issuer -> issuer.get("issuerUri")).toList()),
                () -> assertEquals(List.of("ok"), issuers.stream().map(issuer -> issuer.get("loaderStatus")).toList(),
                        "the one enabled issuer of the profile holds its keys in the configuration"));
    }

    @Test
    @DisplayName("Should send the parser limits and one entry per issuer")
    void shouldSendConfiguration() {
        Map<String, Object> result = service.getConfiguration();

        @SuppressWarnings("unchecked")
        Map<String, Object> parser = (Map<String, Object>) result.get("parser");
        @SuppressWarnings("unchecked")
        Map<String, Object> httpJwksLoader = (Map<String, Object>) result.get("httpJwksLoader");
        @SuppressWarnings("unchecked")
        Map<String, Object> issuers = (Map<String, Object>) result.get("issuers");

        assertAll(
                () -> assertEquals(Set.of("enabled", "parser", "httpJwksLoader", "issuers"),
                        result.keySet(), "the page shows no field without a source"),
                () -> assertEquals(true, result.get("enabled")),
                () -> assertFalse(parser.containsKey("status"), "the parser configuration is observable"),
                () -> assertEquals(ParserConfig.DEFAULT_MAX_HTTP_RESPONSE_SIZE, httpJwksLoader.get("sizeLimit"),
                        "the profile sets a token size and no response size, so the default of the response size shows"),
                () -> assertEquals(Set.of("sizeLimit"), httpJwksLoader.keySet()),
                () -> assertEquals(
                        issuerConfigs.stream().map(IssuerConfig::getIssuerIdentifier).distinct().toList(),
                        List.copyOf(issuers.keySet())));
    }

    @ParameterizedTest
    @DisplayName("Should refuse a token that is no valid access token")
    @ValueSource(strings = {
            "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIiwibmFtZSI6IkpvaG4gRG9lIiwiYWRtaW4iOnRydWV9.invalid-signature",
            "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.invalid-payload.invalid-signature",
            "!@#$%^&*()_+-=[]{}|;':\",./<>?"})
    void shouldRefuseInvalidToken(String token) {
        Map<String, Object> result = service.validateToken(token);

        assertAll(
                () -> assertEquals(false, result.get("valid"), "the token must be refused"),
                () -> assertNotNull(result.get("error"), "a refusal names its reason"),
                () -> assertNotNull(result.get("details"), "a refusal names its kind"),
                () -> assertNull(result.get("tokenType"), "a refused token has no type"),
                () -> assertNull(result.get("claims"), "a refused token exposes no claims"));
    }

    @Test
    @DisplayName("Should refuse a token above the size limit, and name the size as the reason")
    void shouldRefuseOversizedToken() {
        // Three parts, as a signed token has: without the limit of 8192 bytes of the profile, the token
        // is refused for its content, with another reason
        Map<String, Object> result = service.validateToken(threePartToken(10_000));

        assertAll(
                () -> assertEquals(false, result.get("valid")),
                () -> assertEquals(SIZE_REFUSAL, result.get("error")),
                () -> assertNull(result.get("claims")));
    }

    @Test
    @DisplayName("Should refuse a token of the same form below the size limit for another reason")
    void shouldRefuseTokenBelowSizeLimitForAnotherReason() {
        Map<String, Object> result = service.validateToken(threePartToken(8_000));

        assertAll(
                () -> assertEquals(false, result.get("valid")),
                () -> assertNotNull(result.get("error")),
                () -> assertFalse(String.valueOf(result.get("error")).contains("exceeds maximum"),
                        "below the limit the size is not the reason: " + result.get("error")));
    }

    /** A token of three parts, as a signed one has, whose length is {@code length} characters. */
    private static String threePartToken(int length) {
        String part = "a".repeat((length - 2) / 3);
        return part + "." + part + "." + "a".repeat(length - 2 - 2 * part.length());
    }

    @ParameterizedTest
    @DisplayName("Should ask for a token when none is given")
    @ValueSource(strings = {"", "   \t\n   "})
    void shouldAskForToken(String token) {
        Map<String, Object> result = service.validateToken(token);

        assertAll(
                () -> assertEquals(false, result.get("valid")),
                () -> assertEquals("Token is empty or null", result.get("error")));
    }

    @Test
    @DisplayName("Should derive health from the loader status of the issuers")
    void shouldDeriveHealthFromLoaders() {
        Map<String, Object> result = service.getHealthInfo();

        // The one enabled issuer of the profile holds its keys in the configuration, so its loader is
        // ready. TokenSheriffDevUIRuntimeServiceUnitTest covers an issuer whose loader is not.
        assertAll(
                () -> assertEquals(true, result.get("configurationValid")),
                () -> assertEquals(List.of(), result.get("issues")),
                () -> assertEquals("UP", result.get("healthStatus")));
    }
}
