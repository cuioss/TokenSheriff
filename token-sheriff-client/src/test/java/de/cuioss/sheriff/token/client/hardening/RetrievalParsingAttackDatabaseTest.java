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
import de.cuioss.sheriff.token.client.token.UserInfoClient;
import de.cuioss.sheriff.token.client.token.UserInfoResponse;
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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;

import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Hardening sweep — drives the {@code http.security} attack corpora through the members of a userinfo
 * answer and asserts that each payload stays inert ({@code CLIENT-25}, {@code CLIENT-29}).
 * <p>
 * A payload that is no JSON is refused before any member is read, so each one is embedded as a JSON
 * string in an otherwise valid answer. {@link UserInfoClient} then stores it exactly as it was sent.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("Userinfo answers carrying http.security attack payloads")
class RetrievalParsingAttackDatabaseTest {

    /** The secret of every fixture that names a shared-secret method; its value plays no part. */
    private static final String FIXTURE_SECRET = Generators.letterStrings(12, 24).next();

    @Getter
    private final AttackUserInfoDispatcher moduleDispatcher = new AttackUserInfoDispatcher();

    @ParameterizedTest
    @ArgumentsSource(OWASPTop10AttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read an OWASP Top 10 payload in a userinfo response as inert text")
    void containsOwaspPayloads(AttackTestCase testCase, URIBuilder uriBuilder) {
        assertPayloadContained(testCase.attackString(), uriBuilder);
    }

    @ParameterizedTest
    @ArgumentsSource(ApacheCVEAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read an Apache CVE payload in a userinfo response as inert text")
    void containsApacheCvePayloads(AttackTestCase testCase, URIBuilder uriBuilder) {
        assertPayloadContained(testCase.attackString(), uriBuilder);
    }

    @ParameterizedTest
    @ArgumentsSource(ModSecurityCRSAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should read a ModSecurity CRS payload in a userinfo response as inert text")
    void containsModSecurityPayloads(AttackTestCase testCase, URIBuilder uriBuilder) {
        assertPayloadContained(testCase.attackString(), uriBuilder);
    }

    @Test
    @DisplayName("Should refuse a body that is no JSON before it is read as a userinfo response")
    void shouldRefuseABodyThatIsNoJson(URIBuilder uriBuilder) {
        moduleDispatcher.serve("<script>" + Generators.letterStrings(5, 20).next() + "</script>");
        String userInfoEndpoint = userInfoEndpoint(uriBuilder);

        var refusal = assertThrows(TransportException.class, () -> fetch(userInfoEndpoint));

        assertTrue(refusal.getMessage().startsWith("Failed to parse userinfo endpoint response: not valid JSON"),
                "the refusal names its reason, but was: " + refusal.getMessage());
    }

    @Test
    @DisplayName("Should name the limit and its setting when rejecting an over-limit userinfo body")
    void shouldNameTheBackChannelLimitAndItsSetting(URIBuilder uriBuilder) {
        // The limit of a back-channel answer is a setting of the client configuration. The failure names
        // it, so a reader does not look for it among the properties of the token parser.
        moduleDispatcher.serve("{\"sub\": \"" + "x".repeat(ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE) + "\"}");
        var client = new UserInfoClient(config());
        String userInfoEndpoint = uriBuilder.addPathSegment("userinfo").buildAsString();
        String accessToken = Generators.letterStrings(20, 40).next();

        var failure = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(userInfoEndpoint, accessToken),
                "an over-limit userinfo response body must fail closed");

        assertAll("the limit and its setting are named",
                () -> assertTrue(failure.getMessage().contains(ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE
                        + " bytes"), "failure must name the limit, but was: " + failure.getMessage()),
                () -> assertTrue(failure.getMessage().contains("ClientConfiguration.backChannelResponseMaxSize"),
                        "failure must name the setting, but was: " + failure.getMessage()));
    }

    /**
     * Places the payload in the members of a userinfo answer that is valid apart from it. The identity
     * values are stored as they were sent, and as the {@code email_verified} a payload verifies nothing.
     */
    private void assertPayloadContained(String payload, URIBuilder uriBuilder) {
        String value = AttackPayloads.asJsonString(payload);
        moduleDispatcher.serve("{\"sub\":" + value + ",\"name\":" + value + ",\"email\":" + value
                + ",\"email_verified\":" + value + "}");

        UserInfoResponse userInfo = fetch(userInfoEndpoint(uriBuilder));

        assertAll("payload " + payload,
                () -> assertEquals(Optional.of(payload), userInfo.getSub(), "the subject is stored as it was sent"),
                () -> assertEquals(Optional.of(payload), userInfo.getName(), "the name is stored as it was sent"),
                () -> assertEquals(Optional.of(payload), userInfo.getEmail(), "the address is stored as it was sent"),
                () -> assertFalse(userInfo.isEmailVerified(), "a payload never verifies an address"));
    }

    private static UserInfoResponse fetch(String userInfoEndpoint) {
        return new UserInfoClient(config()).fetchUserInfo(userInfoEndpoint, Generators.letterStrings(20, 40).next());
    }

    private static String userInfoEndpoint(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegment("userinfo").buildAsString();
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
     * Serves a configurable body at the userinfo endpoint with HTTP 200.
     */
    static final class AttackUserInfoDispatcher implements ModuleDispatcherElement {

        private String body = "";

        void serve(String responseBody) {
            this.body = responseBody;
        }

        @Override
        public String getBaseUrl() {
            return "/userinfo";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            return Optional.of(new MockResponse(200, Headers.of("Content-Type", "application/json"), body));
        }
    }
}
