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

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.flow.InvalidScopeException;
import de.cuioss.sheriff.token.client.flow.RedeemedResponseException;
import de.cuioss.sheriff.token.client.flow.TokenEndpointClient;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.validation.test.dispatcher.TokenDispatcher;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ArgumentsSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Valid-JSON adversarial token-endpoint responses (TC-7). Every body below is well-formed JSON served
 * with HTTP 200 and {@code application/json}, so neither the status check nor the JSON syntax rejects
 * it: the response <em>shape</em> is what is hostile. Each case pins the exact typed failure
 * {@link TokenEndpointClient} raises. Because every body arrives after a success status, the grant is
 * already redeemed, and every refusal is a {@link RedeemedResponseException}.
 * <p>
 * The error-path cases serve HTTP 400 instead: an RFC 6749 §5.2 error body that repeats its top-level
 * {@code error} member is ambiguous, so it must stay a plain {@link TransportException} and never be
 * read as a {@link CredentialRejectedException}, with an unambiguous {@code invalid_grant} body as the
 * positive control. The same rule holds for {@code invalid_scope}: a repeated member or an oversize body
 * is an unknown and never an {@code InvalidScopeException}, and the {@code error_description} a
 * recognized scope refusal carries is sanitized and truncated, never raw.
 */
@EnableTestLogger
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("TokenEndpointClient against valid-JSON hostile token responses (TC-7)")
class TokenResponseAdversarialTest {

    /** The secret of every fixture that names a shared-secret method; its value plays no part. */
    private static final String FIXTURE_SECRET = Generators.letterStrings(12, 24).next();

    private static final String VALID_PREFIX = "{\"access_token\":\"token\",\"token_type\":\"Bearer\"";
    private static final String DUPLICATE_MEMBER_REFUSAL = "Token endpoint response repeats the top-level member ";
    private static final String CONTENT_TYPE = "Content-Type";
    private static final String APPLICATION_JSON = "application/json";

    /**
     * The shared token-endpoint dispatcher; {@link TokenDispatcher#respondWith(String)} serves each case's
     * body with HTTP 200 and {@code application/json}, so the response shape — not the status or the
     * media type — is what must be refused.
     */
    @Getter
    private final ScriptedTokenDispatcher moduleDispatcher = new ScriptedTokenDispatcher();

    @BeforeEach
    void resetDispatcher() {
        moduleDispatcher.reset();
        moduleDispatcher.clearScript();
    }

    /**
     * The line-break attack class against the token-endpoint {@code Content-Type}: a valid token body
     * served with HTTP 200 and an {@code application/json} value carrying a separator followed by a
     * smuggled {@code text/html} field line, put on the wire verbatim through the lenient header path.
     * Whichever layer refuses it — the client's HTTP stack as a malformed response, or
     * {@code JsonResponseMediaType} as a conflicting or control-character-carrying line — the body must
     * never be read as a token response. The predicate's own verdict on every variant is pinned in
     * {@code JsonResponseMediaTypeTest}.
     */
    @ParameterizedTest(name = "Content-Type with {0}")
    @ArgumentsSource(HeaderLineBreakAttackDatabase.ArgumentsProvider.class)
    @DisplayName("Should refuse a token response whose Content-Type carries a line break")
    void shouldRefuseLineBreakInContentType(HeaderLineBreakAttackDatabase.HeaderLineBreakAttack attack,
            URIBuilder uriBuilder) {
        moduleDispatcher.script(new MockResponse.Builder().code(200)
                .addHeaderLenient(CONTENT_TYPE, attack.inject(APPLICATION_JSON, CONTENT_TYPE + ": text/html"))
                .body(VALID_PREFIX + ",\"expires_in\":300}")
                .build());
        var client = new TokenEndpointClient(config());
        String tokenEndpoint = tokenEndpoint(uriBuilder);
        Map<String, String> formParameters = Map.of("grant_type", "client_credentials");
        Map<String, String> requestHeaders = Map.of();

        assertThrows(TransportException.class,
                () -> client.requestToken(tokenEndpoint, formParameters, requestHeaders),
                () -> "a Content-Type carrying " + attack.description() + " must be refused");
    }

    @Test
    @DisplayName("Should read a token response scripted with a plain application/json Content-Type")
    void shouldReadScriptedPlainContentType(URIBuilder uriBuilder) {
        // Positive control for the scripted path above: the same body and header path, without a separator.
        moduleDispatcher.script(new MockResponse.Builder().code(200)
                .addHeaderLenient(CONTENT_TYPE, APPLICATION_JSON)
                .body(VALID_PREFIX + ",\"expires_in\":300}")
                .build());

        TokenResponse response = new TokenEndpointClient(config())
                .requestToken(tokenEndpoint(uriBuilder), Map.of("grant_type", "client_credentials"), Map.of());

        assertEquals("token", response.getAccessToken().orElseThrow());
    }

    @Test
    @DisplayName("Should refuse a response without access_token")
    void shouldRefuseMissingAccessToken(URIBuilder uriBuilder) {
        RedeemedResponseException refusal =
                assertRedeemedFailure("{\"token_type\":\"Bearer\",\"expires_in\":300}", uriBuilder);

        assertEquals("Token endpoint response is missing the access_token", refusal.getMessage());
    }

    /** The last value is 2 to the power of 65 plus 3600: cut to 64 bits, it would read as one hour. */
    @ParameterizedTest(name = "expires_in = {0}")
    @ValueSource(strings = {"\"soon\"", "300.5", "true", "{\"seconds\":300}", "[300]", "99999999999999999999",
            "36893488147419106832"})
    @DisplayName("Should refuse a wrong-typed or out-of-range expires_in")
    void shouldRefuseWrongTypedExpiresIn(String expiresIn, URIBuilder uriBuilder) {
        RedeemedResponseException refusal =
                assertRedeemedFailure(VALID_PREFIX + ",\"expires_in\":" + expiresIn + "}", uriBuilder);

        assertTrue(refusal.getMessage().startsWith("Failed to parse token endpoint response"),
                "the refusal names its reason, but was: " + refusal.getMessage());
    }

    @ParameterizedTest(name = "expires_in = {0}")
    @ValueSource(strings = {"\"300\"", "\"0\"", "\"-1\""})
    @DisplayName("Should refuse a quoted numeric expires_in through the malformed-response path")
    void shouldRefuseQuotedNumericExpiresIn(String expiresIn, URIBuilder uriBuilder) {
        // Inverts the earlier pin that accepted a quoted integer as observed lenient behaviour:
        // RFC 6749 §5.1 types expires_in as a number, so a JSON string is a malformed response.
        RedeemedResponseException thrown =
                assertRedeemedFailure(VALID_PREFIX + ",\"expires_in\":" + expiresIn + "}", uriBuilder);

        assertTrue(thrown.getMessage().startsWith("Failed to parse token endpoint response"),
                "the refusal must take the existing parse-failure path, but was: " + thrown.getMessage());
    }

    @Test
    @DisplayName("Should read an unquoted numeric expires_in")
    void shouldReadNumericExpiresIn(URIBuilder uriBuilder) {
        TokenResponse response = request(VALID_PREFIX + ",\"expires_in\":300}", uriBuilder);

        assertEquals(300L, response.getExpiresIn(), "a JSON number is read as its value");
    }

    /**
     * The generated converter binds a member by the 32-bit FNV-1a hash of its name with its escapes
     * resolved. The third row writes {@code access_token} with an escape. The last two rows repeat no name:
     * {@code x_a4pl3de} and {@code x\n4bdae39}, with the line feed, have the hash of {@code access_token},
     * so each would be read as the access token.
     */
    @ParameterizedTest(name = "{1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"access_token\":\"first\",\"token_type\":\"Bearer\",\"access_token\":\"second\"} | access_token",
            "{\"access_token\":\"token\",\"token_type\":\"Bearer\",\"token_type\":\"DPoP\"} | token_type",
            "{\"access_token\":\"first\",\"token_type\":\"Bearer\",\"\\u0061ccess_token\":\"second\"} | access_token",
            "{\"access_token\":\"first\",\"token_type\":\"Bearer\",\"x_a4pl3de\":\"second\"} | x_a4pl3de",
            "{\"access_token\":\"first\",\"token_type\":\"Bearer\",\"x\\n4bdae39\":\"second\"} | x\\n4bdae39"})
    @DisplayName("Should refuse a response that repeats a member, by its name or by the hash of its name")
    void shouldRefuseRepeatedMember(String body, String reported, URIBuilder uriBuilder) {
        RedeemedResponseException thrown = assertRedeemedFailure(body, uriBuilder);

        assertEquals(DUPLICATE_MEMBER_REFUSAL + "'" + reported + "'", thrown.getMessage(),
                "the refusal must name the repeated member");
    }

    @Test
    @DisplayName("Should refuse an access_token longer than the parser string bound")
    void shouldRefuseOversizeAccessToken(URIBuilder uriBuilder) {
        String oversizeToken = "a".repeat(ClientConfiguration.DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH + 1);

        RedeemedResponseException refusal = assertRedeemedFailure(
                "{\"access_token\":\"" + oversizeToken + "\",\"token_type\":\"Bearer\"}", uriBuilder);

        assertTrue(refusal.getMessage().contains("it holds a string above "
                        + ClientConfiguration.DEFAULT_BACK_CHANNEL_STRING_MAX_LENGTH + " characters"),
                "the refusal names the bound, but was: " + refusal.getMessage());
    }

    @Test
    @DisplayName("Should refuse a body larger than the configured answer size")
    void shouldRefuseOversizeBody(URIBuilder uriBuilder) {
        String padding = "p".repeat(ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE);

        RedeemedResponseException refusal =
                assertRedeemedFailure(VALID_PREFIX + ",\"padding\":\"" + padding + "\"}", uriBuilder);

        assertTrue(refusal.getMessage().contains(ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE + " bytes"),
                "the refusal names the bound, but was: " + refusal.getMessage());
    }

    @ParameterizedTest(name = "token_type = \"{0}\"")
    @ValueSource(strings = {"mac", "", "bearerx"})
    @DisplayName("Should refuse an unknown token_type")
    void shouldRefuseUnknownTokenType(String tokenType, URIBuilder uriBuilder) {
        RedeemedResponseException refusal = assertRedeemedFailure(
                "{\"access_token\":\"token\",\"token_type\":\"" + tokenType + "\"}", uriBuilder);

        assertEquals("Token endpoint response has an unsupported token_type: " + tokenType, refusal.getMessage());
    }

    /**
     * The third row writes the second {@code error} with an escape. The last two rows repeat no name:
     * {@code x_l3ugev1} and {@code x\nh4oplsz}, with the line feed, have the hash of {@code error}, by which
     * the generated converter binds a member. Without the refusal the converter reads {@code invalid_grant}
     * from each of the three, and the answer is a rejected credential.
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "{\"error\":\"temporarily_unavailable\",\"error\":\"invalid_grant\"}",
            "{\"error\":\"invalid_grant\",\"error\":\"temporarily_unavailable\"}",
            "{\"error\":\"temporarily_unavailable\",\"\\u0065rror\":\"invalid_grant\"}",
            "{\"error\":\"temporarily_unavailable\",\"x_l3ugev1\":\"invalid_grant\"}",
            "{\"error\":\"temporarily_unavailable\",\"x\\nh4oplsz\":\"invalid_grant\"}"})
    @DisplayName("Should not read a 4xx error body repeating the error member as a rejected credential")
    void shouldNotRejectCredentialOnDuplicateErrorMember(String body, URIBuilder uriBuilder) {
        moduleDispatcher.respondWith(400, body);
        var client = new TokenEndpointClient(config());
        String tokenEndpoint = tokenEndpoint(uriBuilder);
        Map<String, String> formParameters = Map.of("grant_type", "client_credentials");
        Map<String, String> requestHeaders = Map.of();

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.requestToken(tokenEndpoint, formParameters, requestHeaders));

        assertEquals(TransportException.class, thrown.getClass(),
                "an ambiguous error body must stay a plain transport failure, never a CredentialRejectedException");
        assertEquals("Token endpoint returned unexpected HTTP status 400", thrown.getMessage());
    }

    @Test
    @DisplayName("Should read a 4xx error body with a single invalid_grant member as a rejected credential")
    void shouldRejectCredentialOnSingleInvalidGrant(URIBuilder uriBuilder) {
        moduleDispatcher.respondWith(400, "{\"error\":\"invalid_grant\",\"error_description\":\"expired\"}");
        var client = new TokenEndpointClient(config());
        String tokenEndpoint = tokenEndpoint(uriBuilder);
        Map<String, String> formParameters = Map.of("grant_type", "client_credentials");
        Map<String, String> requestHeaders = Map.of();

        CredentialRejectedException thrown = assertThrows(CredentialRejectedException.class,
                () -> client.requestToken(tokenEndpoint, formParameters, requestHeaders),
                "the positive control: an unambiguous invalid_grant body is a rejected credential");

        assertEquals("Token endpoint rejected the presented credential with HTTP 400 (RFC 6749 §5.2 'invalid_grant')",
                thrown.getMessage());
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {
            "{\"error\":\"invalid_scope\",\"error\":\"invalid_scope\"}",
            "{\"error\":\"temporarily_unavailable\",\"error\":\"invalid_scope\"}",
            "{\"error\":\"invalid_scope\",\"error_description\":\"a\",\"error_description\":\"b\"}"})
    @DisplayName("Should not read a 4xx invalid_scope body repeating a top-level member as a scope refusal")
    void shouldNotRefuseScopeOnDuplicateMember(String body, URIBuilder uriBuilder) {
        TransportException thrown = requestFailing(400, body, uriBuilder);

        assertEquals(TransportException.class, thrown.getClass(),
                "an ambiguous error body must stay a plain transport failure, never an InvalidScopeException");
        assertEquals("Token endpoint returned unexpected HTTP status 400", thrown.getMessage());
    }

    @Test
    @DisplayName("Should not read an oversize 4xx invalid_scope body as a scope refusal")
    void shouldNotRefuseScopeOnOversizeBody(URIBuilder uriBuilder) {
        String padding = "p".repeat(ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE);

        TransportException thrown = requestFailing(400,
                "{\"error\":\"invalid_scope\",\"padding\":\"" + padding + "\"}", uriBuilder);

        assertAll("a body past the answer size limit is an unknown, never a scope refusal",
                () -> assertEquals(TransportException.class, thrown.getClass()),
                () -> assertTrue(thrown.getMessage().startsWith("Token endpoint request failed: Response body "
                                + "exceeds maximum allowed size of "
                                + ClientConfiguration.DEFAULT_BACK_CHANNEL_RESPONSE_MAX_SIZE + " bytes"),
                        "the refusal names the size limit, but was: " + thrown.getMessage()));
    }

    @Test
    @DisplayName("Should carry an invalid_scope error_description with control characters only in escaped form")
    void shouldSanitizeControlCharactersInScopeDescription(URIBuilder uriBuilder) {
        // JSON escapes: the decoded description holds a real CR, LF, NUL and U+2028.
        TransportException thrown = requestFailing(400,
                "{\"error\":\"invalid_scope\",\"error_description\":\"bad\\r\\nINFO forged\\u0000\\u2028x\"}",
                uriBuilder);

        InvalidScopeException scopeRefusal = assertInstanceOf(InvalidScopeException.class, thrown);
        String description = scopeRefusal.getErrorDescription().orElseThrow();
        assertAll("sanitized error_description",
                () -> assertFalse(description.chars().anyMatch(c -> c < 0x20 || c == 0x2028),
                        "no raw control character or line separator may survive, but was: " + description),
                () -> assertEquals("bad\\r\\nINFO forged\\u0000\\u2028x", description,
                        "each unsafe character must survive in escaped form"));
    }

    @Test
    @DisplayName("Should truncate an over-long invalid_scope error_description")
    void shouldTruncateLongScopeDescription(URIBuilder uriBuilder) {
        String longDescription = "d".repeat(ErrorTextSanitizer.MAX_LENGTH + 50);

        TransportException thrown = requestFailing(400,
                "{\"error\":\"invalid_scope\",\"error_description\":\"" + longDescription + "\"}", uriBuilder);

        InvalidScopeException scopeRefusal = assertInstanceOf(InvalidScopeException.class, thrown);
        assertEquals("d".repeat(ErrorTextSanitizer.MAX_LENGTH) + ErrorTextSanitizer.TRUNCATION_MARKER,
                scopeRefusal.getErrorDescription().orElseThrow());
    }

    @ParameterizedTest(name = "error_description = {0}")
    @ValueSource(strings = {"null", "42", "{\"text\":\"x\"}", "[\"x\"]"})
    @DisplayName("Should keep the scope refusal but carry no description when error_description is not a string")
    void shouldDropNonStringScopeDescription(String descriptionValue, URIBuilder uriBuilder) {
        TransportException thrown = requestFailing(400,
                "{\"error_description\":" + descriptionValue + ",\"error\":\"invalid_scope\"}", uriBuilder);

        InvalidScopeException scopeRefusal = assertInstanceOf(InvalidScopeException.class, thrown);
        assertTrue(scopeRefusal.getErrorDescription().isEmpty(),
                "a non-string error_description must not be carried");
    }

    private TransportException requestFailing(int status, String body, URIBuilder uriBuilder) {
        moduleDispatcher.respondWith(status, body);
        var client = new TokenEndpointClient(config());
        String tokenEndpoint = tokenEndpoint(uriBuilder);
        Map<String, String> formParameters = Map.of("grant_type", "refresh_token");
        Map<String, String> requestHeaders = Map.of();

        return assertThrows(TransportException.class,
                () -> client.requestToken(tokenEndpoint, formParameters, requestHeaders));
    }

    private RedeemedResponseException assertRedeemedFailure(String body, URIBuilder uriBuilder) {
        moduleDispatcher.respondWith(body);
        var client = new TokenEndpointClient(config());
        String tokenEndpoint = tokenEndpoint(uriBuilder);
        Map<String, String> formParameters = Map.of("grant_type", "client_credentials");
        Map<String, String> requestHeaders = Map.of();

        return assertThrows(RedeemedResponseException.class,
                () -> client.requestToken(tokenEndpoint, formParameters, requestHeaders),
                "a hostile token response must be refused after the grant was redeemed");
    }

    private TokenResponse request(String body, URIBuilder uriBuilder) {
        moduleDispatcher.respondWith(body);
        var client = new TokenEndpointClient(config());
        return client.requestToken(tokenEndpoint(uriBuilder), Map.of("grant_type", "client_credentials"), Map.of());
    }

    /** The mock token endpoint, at the shared {@link TokenDispatcher#LOCAL_PATH}. */
    private static String tokenEndpoint(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegments("oidc", "token").buildAsString();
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
     * The shared token-endpoint dispatcher, extended by a scripted response that, when set, answers
     * every token request with exactly the headers it carries — the shared dispatcher always sends a
     * well-formed {@code application/json}.
     */
    static final class ScriptedTokenDispatcher extends TokenDispatcher {

        private volatile @Nullable MockResponse scripted;

        void script(MockResponse response) {
            this.scripted = response;
        }

        void clearScript() {
            this.scripted = null;
        }

        @Override
        public Optional<MockResponse> handlePost(RecordedRequest request) {
            MockResponse response = scripted;
            if (response == null) {
                return super.handlePost(request);
            }
            return Optional.of(response);
        }
    }
}
