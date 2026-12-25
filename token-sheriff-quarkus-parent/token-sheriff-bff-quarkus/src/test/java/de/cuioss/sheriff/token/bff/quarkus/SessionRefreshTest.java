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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.bff.quarkus.SessionGate.Admission;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.token.IdTokenValidationBridge;
import de.cuioss.sheriff.token.client.token.TokenValidationBridge;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The token refresh of an admitted request ({@code BFF-10}) over the beans the producer builds: the session
 * module's coordinator, the client engine's refresh flow, and a token endpoint on the loopback interface, so
 * that a token request is one the engine really sends. Only the signature check of the refreshed ID token is
 * replaced.
 */
@EnableTestLogger
@DisplayName("Token refresh of an admitted request")
class SessionRefreshTest {

    private static final String SUBJECT = "sub-alice";

    private final ProviderStub provider = new ProviderStub(false);
    private final String refreshedAccessToken = BffFixture.jwt("{\"iss\":\"" + provider.issuer()
            + "\",\"sub\":\"" + SUBJECT + "\",\"exp\":4102444800}");
    private ProducedBff bff = bff(Map.of());

    private ProducedBff bff(Map<String, String> properties) {
        return new ProducedBff(provider.issuer(), properties,
                new ProducedBff.Bridges(UnsignedIdTokens::new, UnsignedAccessTokens::new));
    }

    @AfterEach
    void stopProvider() {
        provider.close();
    }

    /** Binds a session with these groups, holding this refresh token, and answers its {@code Cookie} header. */
    private String session(@Nullable String refreshToken, String... groups) {
        SessionRecord sessionRecord = SessionRecord.builder().iss(provider.issuer()).sub(SUBJECT)
                .amr(List.of("pwd")).groups(List.of(groups)).build();
        // No expiry: the identity provider stated no expires_in, so every call is due.
        return GateFixture.cookieOf(bff.sessions.bind(null, sessionRecord,
                new StoredToken("at-1", refreshToken, idToken("g-old"), null, null, SUBJECT)).orElseThrow()
                .setCookieHeaders());
    }

    private String idToken(String... groups) {
        return BffFixture.jwt("{\"iss\":\"" + provider.issuer() + "\",\"sub\":\"" + SUBJECT + "\",\"aud\":\"bff-client\","
                + "\"exp\":4102444800,\"iat\":1767225600,\"groups\":[\"" + String.join("\",\"", groups) + "\"]}");
    }

    private void answerRefreshWith(String... groups) {
        provider.tokenResponse = "{\"access_token\":\"" + refreshedAccessToken + "\",\"token_type\":\"Bearer\",\"refresh_token\":\"rt-2\","
                + "\"id_token\":\"" + idToken(groups) + "\"}";
    }

    @Test
    @DisplayName("refreshes a due session once, and the request already holds the new groups")
    void shouldRefreshDueSessionAndSeeNewGroups() {
        String cookie = session("rt-1", "g-old");
        answerRefreshWith("g-new", "g-admin");

        Admission admission = bff.gate.admit(cookie);

        assertNotNull(admission.session());
        assertAll(
                () -> assertEquals(List.of("g-new", "g-admin"), admission.session().sessionRecord().groups()),
                () -> assertEquals(1, provider.tokenRequests.size()),
                () -> assertEquals("refresh_token", provider.tokenRequests.getFirst().get("grant_type")),
                () -> assertEquals("rt-1", provider.tokenRequests.getFirst().get("refresh_token")),
                () -> assertEquals(refreshedAccessToken,
                        bff.sessions.tokens(admission.session()).orElseThrow().accessToken()));
    }

    @Test
    @DisplayName("refreshes with the private_key_jwt authentication the logins use")
    void shouldRefreshWithPrivateKeyJwt(@TempDir Path directory) throws Exception {
        bff = bff(PrivateKeyJwtProperties.of(directory, "EC", "ES256"));
        String cookie = session("rt-1", "g-old");
        answerRefreshWith("g-new");

        Admission admission = bff.gate.admit(cookie);

        assertNotNull(admission.session());
        assertEquals(List.of("g-new"), admission.session().sessionRecord().groups());
        assertEquals(1, provider.tokenRequests.size());
        Map<String, String> sent = provider.tokenRequests.getFirst();
        assertAll(
                () -> assertEquals("rt-1", sent.get("refresh_token")),
                () -> assertEquals("urn:ietf:params:oauth:client-assertion-type:jwt-bearer",
                        sent.get("client_assertion_type")),
                () -> assertNotNull(sent.get("client_assertion"), "the assertion is sent"));
    }

    @Test
    @DisplayName("sends one token request for several requests in a row when no expires_in makes every call due")
    void shouldSendOneTokenRequestForRequestsInARow() {
        String cookie = session("rt-1", "g-old");
        answerRefreshWith("g-new");

        boolean first = bff.gate.admit(cookie).isAdmitted();
        boolean second = bff.gate.admit(cookie).isAdmitted();
        boolean third = bff.gate.admit(cookie).isAdmitted();

        assertTrue(first && second && third);
        assertEquals(1, provider.tokenRequests.size());
    }

    @Test
    @DisplayName("sends no token request for a session without a refresh token, and admits it")
    void shouldAdmitSessionThatIsNotRefreshable() {
        String cookie = session(null, "g-old");

        Admission admission = bff.gate.admit(cookie);

        assertTrue(admission.isAdmitted());
        assertEquals(0, provider.tokenRequests.size());
    }

    @Test
    @DisplayName("answers the request as without a session when the refusal of a refreshed token ended the session")
    void shouldNotAdmitWhenRefusalEndsSession() {
        String cookie = session("rt-1", "g-old");
        // The refresh token is spent and the access token that came back cannot be validated: nothing usable
        // is left, so the session module ends the session.
        provider.tokenResponse = "{\"access_token\":\"not-a-jwt\",\"token_type\":\"Bearer\",\"refresh_token\":\"rt-2\"}";

        Admission admission = bff.gate.admit(cookie);

        assertAll(
                () -> assertFalse(admission.isAdmitted()),
                () -> assertEquals(List.of(), admission.setCookieHeaders()),
                () -> assertEquals("refresh_token", provider.tokenRequests.getFirst().get("grant_type")),
                () -> assertTrue(bff.sessions.resolve(cookie).isEmpty(), "the session is ended"),
                () -> assertFalse(bff.endedSessions.isEmpty(), "and its end is announced"));
    }

    @Test
    @DisplayName("keeps the session when the provider cannot be used, and lets the request go on")
    void shouldAdmitWhenRefusalKeepsSession() {
        String cookie = session("rt-1", "g-old");
        provider.tokenStatus = 503;
        provider.tokenError = "temporarily_unavailable";

        Admission first = bff.gate.admit(cookie);
        Admission second = bff.gate.admit(cookie);

        assertAll(
                () -> assertTrue(first.isAdmitted()),
                () -> assertEquals(List.of("g-old"), first.session().sessionRecord().groups()),
                () -> assertTrue(second.isAdmitted(), "the coordinator backs off, the session stays usable"),
                () -> assertEquals(1, provider.tokenRequests.size(), "no second token request during the back-off"));
        LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-109:");
    }

    @Test
    @DisplayName("lets the request go on without a refresh while the provider's metadata is unavailable")
    void shouldAdmitWithoutMetadata() {
        String cookie = session("rt-1", "g-old");
        provider.close();

        Admission first = bff.gate.admit(cookie);
        Admission second = bff.gate.admit(cookie);

        assertTrue(first.isAdmitted() && second.isAdmitted());
        assertEquals(0, provider.tokenRequests.size());
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-110:");
    }

    /** Reads a refreshed access token without checking its signature: the stub signs nothing. */
    private static final class UnsignedAccessTokens extends TokenValidationBridge {

        UnsignedAccessTokens(TokenValidator tokenValidator) {
            super(tokenValidator);
        }

        @Override
        public AccessTokenContent validateAccessToken(String accessToken) {
            String[] parts = accessToken.split("\\.");
            if (parts.length != 3) {
                // Not a token of the stub's: refused as the pipeline refuses it.
                return super.validateAccessToken(accessToken);
            }
            return BffFixture.accessToken(new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8));
        }
    }

    /** Reads a refreshed ID token without checking its signature: the stub signs nothing. */
    private static final class UnsignedIdTokens extends IdTokenValidationBridge {

        UnsignedIdTokens(TokenValidator tokenValidator) {
            super(tokenValidator);
        }

        @Override
        public IdTokenContent validateRefreshedIdToken(String idToken) {
            return BffFixture.idToken(new String(Base64.getUrlDecoder().decode(idToken.split("\\.")[1]),
                    StandardCharsets.UTF_8));
        }
    }
}
