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
package de.cuioss.sheriff.token.client.hardening;

import de.cuioss.http.security.database.ApacheCVEAttackDatabase;
import de.cuioss.http.security.database.AttackTestCase;
import de.cuioss.http.security.database.ModSecurityCRSAttackDatabase;
import de.cuioss.http.security.database.OWASPTop10AttackDatabase;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.flow.RedeemedResponseException;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import okhttp3.Headers;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hardening sweep — drives the {@code http.security} attack corpora through the members of a token
 * endpoint answer and asserts that each payload stays inert ({@code CLIENT-25}, {@code CLIENT-29}).
 * <p>
 * A payload that is no JSON is refused before any member is read, so each one is embedded as a JSON
 * string in an otherwise valid answer. {@link TokenEndpointClient} then stores it exactly as it was sent
 * or refuses it with a reason the test names.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Token endpoint answers carrying http.security attack payloads")
class FetchPathAttackDatabaseTest {

    /** The secret of every fixture that names a shared-secret method; its value plays no part. */
    private static final String FIXTURE_SECRET = Generators.letterStrings(12, 24).next();

    @Getter
    private final AttackBodyDispatcher moduleDispatcher = new AttackBodyDispatcher();

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read an OWASP Top 10 payload in a token response as inert text or refuse it by its reason")
    void containsOwaspPayloads(AttackTestCase testCase, URIBuilder uriBuilder) {
        assertPayloadContained(testCase.attackString(), uriBuilder);
    }

    @ParameterizedTest
    @ArgumentsSource(ApacheCVEAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read an Apache CVE payload in a token response as inert text or refuse it by its reason")
    void containsApacheCvePayloads(AttackTestCase testCase, URIBuilder uriBuilder) {
        assertPayloadContained(testCase.attackString(), uriBuilder);
    }

    @ParameterizedTest
    @ArgumentsSource(ModSecurityCRSAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read a ModSecurity CRS payload in a token response as inert text or refuse it by its reason")
    void containsModSecurityPayloads(AttackTestCase testCase, URIBuilder uriBuilder) {
        assertPayloadContained(testCase.attackString(), uriBuilder);
    }

    @Test
    @DisplayName("Should accept the embedding token response around benign values")
    void shouldAcceptTheEmbeddingResponse(URIBuilder uriBuilder) {
        String accessToken = Generators.letterStrings(20, 40).next();
        String refreshToken = Generators.letterStrings(20, 40).next();
        moduleDispatcher.serve(200, tokenResponse(accessToken, "Bearer", refreshToken));

        TokenResponse response = request(tokenEndpoint(uriBuilder));

        assertAll("positive control: the response that carries the payloads is valid",
                () -> assertEquals(accessToken, response.accessToken),
                () -> assertEquals("Bearer", response.tokenType),
                () -> assertEquals(refreshToken, response.refreshToken));
    }

    @Test
    @DisplayName("Should refuse a body that is no JSON before it is read as a token response")
    void shouldRefuseABodyThatIsNoJson(URIBuilder uriBuilder) {
        moduleDispatcher.serve(200, "<script>" + Generators.letterStrings(5, 20).next() + "</script>");
        String tokenEndpoint = tokenEndpoint(uriBuilder);

        var refusal = assertThrows(RedeemedResponseException.class, () -> request(tokenEndpoint));

        assertTrue(refusal.getMessage().startsWith("Failed to parse token endpoint response: not valid JSON"),
                "the refusal names its reason, but was: " + refusal.getMessage());
    }

    /**
     * Places the payload in three members of a token endpoint answer that is valid apart from it. As the
     * tokens it is stored as it was sent, as the {@code token_type} it is refused as unsupported, and as
     * the {@code error} of a {@code 400} it is no code the client acts on.
     */
    private void assertPayloadContained(String payload, URIBuilder uriBuilder) {
        String tokenEndpoint = tokenEndpoint(uriBuilder);

        moduleDispatcher.serve(200, tokenResponse(payload, "Bearer", payload));
        TokenResponse response = request(tokenEndpoint);
        moduleDispatcher.serve(200, tokenResponse("token", payload, null));
        var unsupportedType = assertThrows(RedeemedResponseException.class, () -> request(tokenEndpoint));
        moduleDispatcher.serve(400, "{\"error\":" + AttackPayloads.asJsonString(payload) + "}");
        var unknownError = assertThrows(TransportException.class, () -> request(tokenEndpoint));

        assertAll("payload " + payload,
                () -> assertEquals(payload, response.accessToken, "the access token is stored as it was sent"),
                () -> assertEquals(payload, response.refreshToken, "the refresh token is stored as it was sent"),
                () -> assertEquals("Token endpoint response has an unsupported token_type: "
                        + ErrorTextSanitizer.sanitize(payload), unsupportedType.getMessage(),
                        "the token type is refused by name, and only escaped"),
                () -> assertEquals(TransportException.class, unknownError.getClass(),
                        "a payload is no error code that changes the session"),
                () -> assertEquals("Token endpoint returned unexpected HTTP status 400", unknownError.getMessage(),
                        "the message holds no part of the answer"));
    }

    private static String tokenResponse(String accessToken, String tokenType, @Nullable String refreshToken) {
        return "{\"access_token\":" + AttackPayloads.asJsonString(accessToken)
                + ",\"token_type\":" + AttackPayloads.asJsonString(tokenType)
                + (refreshToken == null ? "" : ",\"refresh_token\":" + AttackPayloads.asJsonString(refreshToken))
                + "}";
    }

    private static TokenResponse request(String tokenEndpoint) {
        return new TokenEndpointClient(config())
                .requestToken(tokenEndpoint, Map.of("grant_type", "client_credentials"), Map.of());
    }

    private static String tokenEndpoint(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegment("token").buildAsString();
    }

    private static ClientConfiguration config() {
        return ClientConfiguration.builder().clientSecret(FIXTURE_SECRET)
                .issuer("https://" + Generators.letterStrings(3, 10).next() + ".example.com")
                .clientId(Generators.nonBlankStrings().next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build();
    }

    /**
     * Serves a configurable status and body at the token endpoint.
     */
    static final class AttackBodyDispatcher implements ModuleDispatcherElement {

        private volatile int status = 200;
        private volatile String body = "";

        void serve(int responseStatus, String responseBody) {
            this.status = responseStatus;
            this.body = responseBody;
        }

        @Override
        public String getBaseUrl() {
            return "/token";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.POST);
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            return Optional.of(new MockResponse(status, Headers.of("Content-Type", "application/json"), body));
        }
    }
}
