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

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import de.cuioss.test.mockwebserver.dispatcher.HttpMethodMapper;
import de.cuioss.test.mockwebserver.dispatcher.ModuleDispatcherElement;
import lombok.Getter;
import mockwebserver3.MockResponse;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * What {@link UserInfoClient} reads from a plain JSON userinfo document and what it refuses before and
 * after the request ({@code CLIENT-21}): the loose reading of {@code email_verified}, the refusal of a
 * repeated top-level member, the refusal of a status that is no success whatever the body holds, and
 * the refusal of an access token that is no header value.
 */
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("UserInfoClient document, status and access token")
class UserInfoClientDocumentTest {

    private static final String SUBJECT = "user-subject";
    private static final String EMAIL = "user@example.com";
    private static final String COMPLETE_DOCUMENT =
            "{\"sub\":\"" + SUBJECT + "\",\"name\":\"A User\",\"email\":\"" + EMAIL + "\",\"email_verified\":true}";

    @Getter
    private final DocumentDispatcher moduleDispatcher = new DocumentDispatcher();

    private UserInfoClient client;
    private String accessToken;

    @BeforeEach
    void setUp() {
        client = new UserInfoClient(ClientConfiguration.builder()
                .issuer("https://idp.example.com/realms/demo")
                .clientId(Generators.letterStrings(8, 16).next())
                .clientSecret(Generators.letterStrings(16, 32).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .build());
        accessToken = Generators.letterStrings(20, 40).next();
    }

    private static String endpoint(URIBuilder uriBuilder) {
        return uriBuilder.addPathSegments("oidc", "userinfo").buildAsString();
    }

    @ParameterizedTest(name = "email_verified {0} reads as {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "true | true",
            "false | false",
            "\"true\" | true",
            "\"false\" | false",
            "null | false",
            "1 | false",
            "0.5e3 | false",
            "\"yes\" | false",
            "\"TRUE\" | false",
            "{\"verified\":[true]} | false",
            "[true] | false",
            "1234567890123456789 | false",
            "-0.12345678901234567890123456789e-123456789 | false",
            "[1234567890123456789,true] | false",
            "{\"n\":1234567890123456789,\"m\":{\"k\":[]}} | false",
            "[] | false",
            "{} | false",
            "[false,null,\"true\",{\"a\":true}] | false",
            "`true ` | true",
            "`\"true\"\t` | true",
            "`1 ` | false"})
    @DisplayName("Should read the document with its subject whatever the type of email_verified is")
    void shouldReadEmailVerifiedLoosely(String emailVerified, boolean expected, URIBuilder uriBuilder) {
        // email_verified comes first, so the members after it show that the value was read to its end.
        moduleDispatcher.answer(200, "{\"email_verified\":" + emailVerified + ",\"sub\":\"" + SUBJECT
                + "\",\"email\":\"" + EMAIL + "\"}");

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken);

        assertAll("document with email_verified " + emailVerified,
                () -> assertEquals(Optional.of(SUBJECT), userInfo.getSub()),
                () -> assertEquals(Optional.of(EMAIL), userInfo.getEmail()),
                () -> assertEquals(expected, userInfo.isEmailVerified()));
    }

    @ParameterizedTest(name = "last member email_verified {0} reads as {1}")
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "true | true",
            "\"true\" | true",
            "false | false",
            "null | false",
            "1234567890123456789 | false",
            "[1234567890123456789] | false",
            "{\"n\":0.5e3} | false",
            "`1 ` | false",
            "`true\n` | true"})
    @DisplayName("Should read email_verified loosely when it is the last member of the document")
    void shouldReadEmailVerifiedLooselyAsLastMember(String emailVerified, boolean expected, URIBuilder uriBuilder) {
        // The value is followed by the end of the object: nothing after the value may be consumed with it.
        moduleDispatcher.answer(200, "{\"sub\":\"" + SUBJECT + "\",\"email\":\"" + EMAIL
                + "\",\"email_verified\":" + emailVerified + "}");

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken);

        assertAll("document that ends with email_verified " + emailVerified,
                () -> assertEquals(Optional.of(SUBJECT), userInfo.getSub()),
                () -> assertEquals(Optional.of(EMAIL), userInfo.getEmail()),
                () -> assertEquals(expected, userInfo.isEmailVerified()));
    }

    @Test
    @DisplayName("Should read an absent email_verified as not verified")
    void shouldReadAbsentEmailVerifiedAsFalse(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, "{\"sub\":\"" + SUBJECT + "\"}");

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken);

        assertAll("document without the claim",
                () -> assertEquals(Optional.of(SUBJECT), userInfo.getSub()),
                () -> assertFalse(userInfo.isEmailVerified()));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @DisplayName("Should write email_verified as a JSON boolean")
    void shouldWriteEmailVerifiedAsBoolean(boolean verified) throws Exception {
        UserInfoResponse userInfo = new UserInfoResponse();
        userInfo.sub = SUBJECT;
        userInfo.emailVerified = verified;
        var written = new ByteArrayOutputStream();

        ProviderAnswerLimits.ofDiscovery().dslJson().serialize(userInfo, written);

        String json = written.toString(StandardCharsets.UTF_8);
        assertTrue(json.contains("\"email_verified\":" + verified), json);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"sub\":\"first\",\"sub\":\"second\"}",
            "{\"sub\":\"first\",\"s\\u0075b\":\"second\"}",
            "{\"sub\":\"first\",\"email\":\"a@example.com\",\"email\":\"b@example.com\"}",
            "{\"sub\":\"first\",\"email_verified\":false,\"email_verified\":true}",
            "{\"sub\":\"first\",\"other\":1,\"other\":1}"})
    @DisplayName("Should refuse a document that repeats a top-level member")
    void shouldRefuseRepeatedTopLevelMember(String body, URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, body);
        String endpoint = endpoint(uriBuilder);

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken),
                "which of two members counts is the parser's choice, so the document is refused");

        assertAll("refusal of " + body,
                () -> assertTrue(thrown.getMessage().startsWith(
                        "userinfo endpoint response repeats the top-level member '"), thrown.getMessage()),
                () -> assertNull(thrown.getCause()));
    }

    /**
     * The generated converter binds a member by the 32-bit hash of its name alone, and the last one wins:
     * without the refusal, the first document is read with the subject {@code mallory} and the third as a
     * verified address.
     * <p>
     * The hash is the one of the name with its escapes resolved, and the last four rows hold such names:
     * {@code sub} itself with its first letter escaped, in both orders, and two names that have the hash of
     * {@code sub} only once their escape is resolved, the second one to a line feed. The refusal reports
     * the name with its escapes resolved and the control character escaped.
     */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '`', value = {
            "{\"sub\":\"alice\",\"x_gh2wezx\":\"mallory\"} | x_gh2wezx",
            "{\"x_gh2wezx\":\"mallory\",\"sub\":\"alice\"} | sub",
            "{\"sub\":\"alice\",\"email_verified\":false,\"x_gwm2lf7\":true} | x_gwm2lf7",
            "{\"email\":\"a@example.com\",\"sub\":\"alice\",\"name\":\"A\",\"x_gh2wezx\":\"mallory\"} | x_gh2wezx",
            "{\"sub\":\"alice\",\"\\u0073ub\":\"mallory\"} | sub",
            "{\"\\u0073ub\":\"mallory\",\"sub\":\"alice\"} | sub",
            "{\"sub\":\"alice\",\"x_gh2wez\\u0078\":\"mallory\"} | x_gh2wezx",
            "{\"email\":\"a@example.com\",\"name\":\"A\",\"email_verified\":false,\"sub\":\"alice\","
                    + "\"x\\nwsh21pu\":\"mallory\"} | x\\nwsh21pu"})
    @DisplayName("Should refuse a document with a member whose name has the hash of an earlier member")
    void shouldRefuseMemberNameWithTheHashOfAnEarlierOne(String body, String reported, URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, body);
        String endpoint = endpoint(uriBuilder);

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken),
                "the converter would bind the later member to the field of the earlier one");

        assertAll("refusal of " + body,
                () -> assertEquals("userinfo endpoint response repeats the top-level member '" + reported + "'",
                        thrown.getMessage()),
                () -> assertNull(thrown.getCause()));
    }

    /**
     * A name is read with its escapes resolved. {@code su\b} ends in a backspace and is not {@code sub}, and
     * the bytes of {@code x\nbv6qke7} have the hash of {@code sub} only while the escape is not resolved:
     * neither is bound to the subject.
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"\\u0073ub\":\"alice\"}",
            "{\"sub\":\"alice\",\"su\\b\":\"mallory\"}",
            "{\"su\\b\":\"mallory\",\"sub\":\"alice\"}",
            "{\"email\":\"a@example.com\",\"name\":\"A\",\"email_verified\":false,\"sub\":\"alice\","
                    + "\"x\\nbv6qke7\":\"mallory\"}"})
    @DisplayName("Should read the subject from the member whose name is 'sub' once its escapes are resolved")
    void shouldBindMemberByItsResolvedName(String body, URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, body);

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken);

        assertEquals(Optional.of("alice"), userInfo.getSub(), body);
    }

    @Test
    @DisplayName("Should accept a member name that is repeated below the top level only")
    void shouldAcceptRepeatedNestedMember(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, "{\"sub\":\"" + SUBJECT + "\",\"address\":{\"sub\":\"x\",\"sub\":\"y\"}}");

        UserInfoResponse userInfo = client.fetchUserInfo(endpoint(uriBuilder), accessToken);

        assertEquals(Optional.of(SUBJECT), userInfo.getSub(), "only the members the client reads from are checked");
    }

    @ParameterizedTest
    @ValueSource(ints = {401, 500})
    @DisplayName("Should refuse a status that is no success even when the body is a complete userinfo document")
    void shouldRefuseNonSuccessStatusWithCompleteDocument(int status, URIBuilder uriBuilder) {
        moduleDispatcher.answer(status, COMPLETE_DOCUMENT);
        String endpoint = endpoint(uriBuilder);

        TransportException thrown = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken),
                "the body of an error answer must not be read as userinfo");

        assertEquals("userinfo endpoint returned unexpected HTTP status " + status, thrown.getMessage());
    }

    @ParameterizedTest(name = "character U+{0}")
    @CsvSource({"000D, 'accessToken must not carry CR, LF or NUL'",
            "000A, 'accessToken must not carry CR, LF or NUL'",
            "0000, 'accessToken must not carry CR, LF or NUL'",
            "0001, accessToken is not a valid HTTP header value",
            "007F, accessToken is not a valid HTTP header value",
            "0100, accessToken is not a valid HTTP header value",
            "20AC, accessToken is not a valid HTTP header value"})
    @DisplayName("Should refuse an access token that is no header value with a fixed text and send nothing")
    void shouldRefuseAccessTokenThatIsNoHeaderValue(String codePoint, String expectedMessage,
            URIBuilder uriBuilder) {
        String secretPart = "secret-token-part";
        String token = secretPart + (char) Integer.parseInt(codePoint, 16) + "injected: value";
        String endpoint = endpoint(uriBuilder);

        IllegalArgumentException thrown = assertThrows(IllegalArgumentException.class,
                () -> client.fetchUserInfo(endpoint, token));

        assertAll("refusal before the request",
                () -> assertEquals(expectedMessage, thrown.getMessage(),
                        "the text is fixed and holds no part of the token"),
                () -> assertNull(thrown.getCause(), "no cause that could hold the header value"),
                () -> assertEquals(0, moduleDispatcher.requestCount(), "no request is sent"));
    }

    /** Answers every userinfo request with one status and one {@code application/json} body. */
    static final class DocumentDispatcher implements ModuleDispatcherElement {

        private final AtomicInteger requests = new AtomicInteger();
        private volatile int status = 200;
        private volatile String body = COMPLETE_DOCUMENT;

        void answer(int newStatus, String newBody) {
            status = newStatus;
            body = newBody;
        }

        int requestCount() {
            return requests.get();
        }

        @Override
        public String getBaseUrl() {
            return "/oidc/userinfo";
        }

        @Override
        public Set<HttpMethodMapper> supportedMethods() {
            return Set.of(HttpMethodMapper.GET);
        }

        @Override
        public Optional<MockResponse> handleGet(RecordedRequest request) {
            requests.incrementAndGet();
            return Optional.of(new MockResponse.Builder().code(status)
                    .addHeader("Content-Type", "application/json")
                    .body(body)
                    .build());
        }
    }
}
