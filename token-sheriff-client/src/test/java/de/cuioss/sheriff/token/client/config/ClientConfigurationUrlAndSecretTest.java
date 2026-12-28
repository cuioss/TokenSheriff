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
package de.cuioss.sheriff.token.client.config;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The checks {@link ClientConfiguration} makes at construction on the issuer, the redirect URI and the
 * client secret: a value the engine could not use, or would use wrongly, is refused when the
 * configuration is built and not at the first login.
 */
@EnableGeneratorController
@DisplayName("ClientConfiguration refuses an unusable issuer, redirect URI or secret at construction")
class ClientConfigurationUrlAndSecretTest {

    private static final String ISSUER = "https://issuer.example.com/realms/main";
    private static final String REDIRECT_URI = "https://rp.example.com/callback";

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"https://issuer.example.com/realms/main?tenant=1",
            "https://issuer.example.com/realms/main#section", "https://user@issuer.example.com/realms/main"})
    @DisplayName("Should refuse an issuer with a query, a fragment or user information (RFC 8414 section 2)")
    void shouldRefuseIssuerWithExtraParts(String issuer) {
        var builder = builder().issuer(issuer);

        var thrown = assertThrows(IllegalArgumentException.class, builder::build,
                "the well-known suffix is appended to the issuer, so a query or fragment would end up before it");

        assertFalse(thrown.getMessage().contains("issuer.example.com"), "the value is not repeated");
    }

    @Test
    @DisplayName("Should not repeat an issuer that holds a password in its refusal")
    void shouldNotRepeatThePasswordOfAnIssuer() {
        String password = "PW" + Generators.letterStrings(12, 20).next();
        var withPassword = builder().issuer("https://admin:" + password + "@issuer.example.com/realms/main");
        var unparseable = builder().issuer("https://admin:" + password + "@issuer.example.com/re alms");

        var refused = assertThrows(IllegalArgumentException.class, withPassword::build);
        var malformed = assertThrows(IllegalArgumentException.class, unparseable::build);

        assertAll("no password in a message or a cause",
                () -> assertFalse(refused.getMessage().contains(password), refused.getMessage()),
                () -> assertFalse(malformed.getMessage().contains(password), malformed.getMessage()),
                () -> assertNull(malformed.getCause(), "the URISyntaxException repeats the input"));
    }

    @ParameterizedTest(name = "[{0}]")
    @ValueSource(strings = {" ", "/callback", "rp.example.com/callback", "https://rp.example.com/callback#state",
            "javascript:alert(1)", "https://rp.example.com/call\nback", "https://rp.example.com/call\u0000back",
            "https:///callback", "http://rp.example.com/callback", "https://user:pw@rp.example.com/callback"})
    @DisplayName("Should refuse a redirect URI that is no absolute https URL without fragment (RFC 6749 section 3.1.2)")
    void shouldRefuseUnusableRedirectUri(String redirectUri) {
        var builder = builder().redirectUri(redirectUri);

        var thrown = assertThrows(IllegalArgumentException.class, builder::build);

        assertAll("the refusal names the field and not the value",
                () -> assertTrue(thrown.getMessage().startsWith("redirectUri must "), thrown.getMessage()),
                () -> assertFalse(thrown.getMessage().contains("rp.example.com"), thrown.getMessage()));
    }

    @Test
    @DisplayName("Should accept an https redirect URI, an http one for local tests, and none at all")
    void shouldAcceptUsableRedirectUri() {
        var https = builder().redirectUri(REDIRECT_URI).build();
        var withQuery = builder().redirectUri(REDIRECT_URI + "?tenant=1").build();
        var http = builder().redirectUri("http://localhost:8080/callback").allowInsecureHttp(true).build();
        var none = builder().build();

        assertAll("usable redirect URIs",
                () -> assertEquals(REDIRECT_URI, https.getRedirectUri()),
                () -> assertEquals(REDIRECT_URI + "?tenant=1", withQuery.getRedirectUri(),
                        "RFC 6749 section 3.1.2 allows a query component"),
                () -> assertEquals("http://localhost:8080/callback", http.getRedirectUri(),
                        "allowInsecureHttp covers the redirect URI of a local test setup"),
                () -> assertNull(none.getRedirectUri(), "a client without interactive flow needs none"));
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(ClientAuthMethod.class)
    @DisplayName("Should refuse exactly the secret-based authentication methods without a secret (RFC 6749 section 2.3.1)")
    void shouldRefuseOnlyASecretMethodWithoutSecret(ClientAuthMethod method) {
        var builder = ClientConfiguration.builder().issuer(ISSUER)
                .clientId(Generators.letterStrings(5, 12).next()).authMethod(method);

        if (method.isSecretBased()) {
            var thrown = assertThrows(IllegalArgumentException.class, builder::build);
            assertTrue(thrown.getMessage().contains("clientSecret"), thrown.getMessage());
        } else {
            assertDoesNotThrow(builder::build, "a method that presents no secret needs none");
        }
    }

    @Test
    @DisplayName("Should take the two methods that present the client secret as secret-based (RFC 6749 section 2.3.1)")
    void shouldNameTheSecretBasedMethods() {
        Set<ClientAuthMethod> secretBased = Arrays.stream(ClientAuthMethod.values())
                .filter(ClientAuthMethod::isSecretBased).collect(Collectors.toSet());

        assertEquals(Set.of(ClientAuthMethod.CLIENT_SECRET_BASIC, ClientAuthMethod.CLIENT_SECRET_POST), secretBased);
    }

    private static ClientConfiguration.ClientConfigurationBuilder builder() {
        return ClientConfiguration.builder()
                .issuer(ISSUER)
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(12, 24).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC);
    }
}
