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
package de.cuioss.sheriff.token.client.flow;

import com.dslplatform.json.JsonReader;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.client.token.UserInfoClient;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.mockwebserver.EnableMockWebServer;
import de.cuioss.test.mockwebserver.URIBuilder;
import lombok.Getter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The check in front of the JSON parser ({@code CLIENT-41}). The parser descends once per level, so a text
 * nested deep enough ends in a {@link StackOverflowError}; and it is lenient, so on a text that is not
 * well-formed it descends into brackets a count of the levels takes for the content of a string. Every
 * path that reads an answer therefore refuses a text nested too deep and a text that is not well-formed
 * JSON (RFC 8259) before the parser reads it.
 */
@EnableGeneratorController
@EnableMockWebServer
@DisplayName("The client refuses an answer nested too deep or not well-formed before the parser reads it")
class ProviderAnswerNestingTest {

    private static final int LIMIT = 10;
    private static final String TOO_DEEP = "deeper than " + LIMIT + " levels";
    private static final String NOT_JSON = "not valid JSON";
    private static final String BRACKETS = "[".repeat(30_000);

    @Getter
    private final ProviderAnswerHandlingTest.AnswerDispatcher moduleDispatcher =
            new ProviderAnswerHandlingTest.AnswerDispatcher();

    @BeforeEach
    void resetDispatcher() {
        moduleDispatcher.reset();
    }

    static Stream<Arguments> wellFormedTexts() {
        return Stream.of(
                Arguments.of("as deep as the limit", "[".repeat(LIMIT) + "]".repeat(LIMIT), false),
                Arguments.of("one level deeper", "[".repeat(LIMIT + 1) + "]".repeat(LIMIT + 1), true),
                Arguments.of("objects and arrays mixed", "{\"a\":[".repeat(6) + "1" + "]}".repeat(6), true),
                Arguments.of("levels closed before the next open", "[" + "[[[[[1]]]]],".repeat(50) + "1]", false),
                Arguments.of("brackets inside a string", "{\"a\":\"" + "[".repeat(50) + "\"}", false),
                Arguments.of("an escaped quote inside a string", "{\"a\":\"\\\"" + "[".repeat(50) + "\"}", false),
                Arguments.of("an escaped backslash that ends a string",
                        "{\"a\":\"\\\\\",\"b\":" + "[".repeat(LIMIT) + "1" + "]".repeat(LIMIT) + "}", true),
                Arguments.of("every kind of value, with whitespace and a two-byte character",
                        " {\"a\" : [ 1 , true , false , null , -1.5e+3 , \"\\u00e9\u00e9\" ] ,\n\"b\" : {} } ", false),
                Arguments.of("every form of a number", "[0,-0,1e2,1E-2,0.5,-1.5e+3]", false),
                Arguments.of("the first and the last character of each UTF-8 length",
                        "[\"\u0080\u07FF\u0800\uD7FF\uE000\uFFFF\uD800\uDC00\uDBFF\uDFFF\"]", false),
                Arguments.of("a number alone", "1", false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("wellFormedTexts")
    @DisplayName("Should count the levels of a well-formed text")
    void shouldCountTheLevels(String name, String text, boolean tooDeep) {
        ProviderAnswerLimits limits = ProviderAnswerLimits.ofDiscovery();
        byte[] json = text.getBytes(StandardCharsets.UTF_8);

        assertAll(name,
                () -> assertEquals(tooDeep, limits.nestsTooDeep(json)),
                () -> assertEquals(tooDeep, "JSON nested too deep".equals(refusalOf(limits, json)),
                        "the check in front of the parser refuses a text nested too deep on its own"),
                () -> assertEquals(!tooDeep, refusalOf(limits, json).isEmpty(), "and no other well-formed text"));
    }

    /** Texts the lenient parser reads on from, each with a way to hide brackets from a count of the levels. */
    static Stream<Arguments> malformedTexts() {
        return Stream.of(
                Arguments.of("a quote after a digit", bytes("{\"a\":[1\"," + BRACKETS)),
                Arguments.of("a colon after a digit", bytes("{\"x\":1:\",\"y,\":" + BRACKETS)),
                Arguments.of("a colon where a value is due", bytes("{\"x\":[:\"],\"y,\":" + BRACKETS)),
                Arguments.of("a two-byte character cut short",
                        latin1("{\"access_token\":\"\u00C3\",\",\"k,\":" + BRACKETS)),
                Arguments.of("a four-byte character cut short",
                        latin1("{\"access_token\":\"\u00F0a\",\",\"k,\":" + BRACKETS)),
                Arguments.of("a quote after a closed string", bytes("{\"a\":\"b\"\"" + BRACKETS + "\"}")),
                Arguments.of("a string that never ends", bytes("{\"a\":\"" + "[".repeat(50))),
                Arguments.of("a character above U+10FFFF", latin1("[\"\u00F4\u0090\u0080\u0080\"]")),
                Arguments.of("a lead byte above F4", latin1("[\"\u00F5\u0080\u0080\u0080\"]")),
                Arguments.of("an overlong form of two bytes", latin1("[\"\u00C0\u0080\"]")),
                Arguments.of("an overlong form of three bytes", latin1("[\"\u00E0\u0080\u0080\"]")),
                Arguments.of("an overlong form of four bytes", latin1("[\"\u00F0\u0080\u0080\u0080\"]")),
                Arguments.of("an encoded surrogate", latin1("[\"\u00ED\u00A0\u0080\"]")),
                Arguments.of("a control character in a string", bytes("[\"\u0001\"]")),
                Arguments.of("an escape JSON does not have", bytes("[\"\\x\"]")),
                Arguments.of("a comma before the end", bytes("{\"a\":1,}")),
                Arguments.of("two values without a comma", bytes("[1 2]")),
                Arguments.of("a name without quotes", bytes("{a:1}")),
                Arguments.of("text behind the value", bytes("{\"a\":1}x")),
                Arguments.of("a closing bracket of the other kind", bytes("[1}")),
                Arguments.of("a word cut short", bytes("[tru]")),
                Arguments.of("a sign without a digit", bytes("{\"a\":-}")),
                Arguments.of("an exponent without a digit", bytes("{\"a\":1e}")),
                Arguments.of("two numbers joined by a sign", bytes("{\"a\":1+2}")),
                Arguments.of("a number with a leading zero", bytes("[01]")),
                Arguments.of("a fraction without a digit", bytes("[1.]")),
                Arguments.of("a number that starts with the point", bytes("[.5]")),
                Arguments.of("whitespace JSON does not have", latin1("{\"a\":\u00A0\"b\"}")),
                Arguments.of("nothing", bytes("")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("malformedTexts")
    @DisplayName("Should refuse a text that is not well-formed JSON (RFC 8259)")
    void shouldRefuseAMalformedText(String name, byte[] json) {
        ProviderAnswerLimits limits = ProviderAnswerLimits.ofDiscovery();

        IOException refused = assertThrows(IOException.class, () -> limits.requireWellFormed(json), name);

        assertEquals("not well-formed JSON", refused.getMessage(), "a fixed text, nothing of the answer");
    }

    /** Strings around a limit of eight characters, counted as a Java string counts them. */
    static Stream<Arguments> stringsAroundTheLimit() {
        return Stream.of(
                Arguments.of("a value at the limit", "[\"12345678\"]", false),
                Arguments.of("a value above the limit", "[\"123456789\"]", true),
                Arguments.of("a member name above the limit", "{\"123456789\":1}", true),
                Arguments.of("a value nobody reads above the limit", "{\"other\":[{\"x\":\"123456789\"}]}", true),
                Arguments.of("escapes, one character each", "[\"" + "\\u00e9".repeat(8) + "\"]", false),
                Arguments.of("two-byte characters at the limit", "[\"" + "\u00e9".repeat(8) + "\"]", false),
                Arguments.of("four-byte characters, two each, at the limit", "[\"" + "\uD83D\uDE00".repeat(4) + "\"]", false),
                Arguments.of("four-byte characters above the limit", "[\"" + "\uD83D\uDE00".repeat(4) + "1\"]", true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("stringsAroundTheLimit")
    @DisplayName("Should hold the string limit for every string and every value of the setting")
    void shouldHoldTheStringLimit(String name, String text, boolean tooLong) {
        ProviderAnswerLimits limits = ProviderAnswerLimits.of(builder("https://provider.example.com")
                .backChannelStringMaxLength(8).build());

        assertEquals(tooLong ? "JSON string above the limit" : "", refusalOf(limits, bytes(text)), name);
    }

    @ParameterizedTest(name = "a limit of {0} characters")
    @ValueSource(ints = {8, 57, 64, 100, 128, 32_768})
    @DisplayName("Should read every string up to the limit, whatever its last character")
    void shouldReadAStringUpToTheLimit(int limit) throws Exception {
        ProviderAnswerLimits limits = ProviderAnswerLimits.of(builder("https://provider.example.com")
                .backChannelStringMaxLength(limit).build());
        // A letter, an escape, a two-byte character and a four-byte one, which is two characters.
        Map<String, Integer> endings = Map.of("a", 1, "\\n", 1, "\u00e9", 1, "\uD83D\uDE00", 2);

        for (int length = Math.max(2, limit - 8); length <= limit; length++) {
            for (Map.Entry<String, Integer> ending : endings.entrySet()) {
                byte[] json = bytes("\"" + "a".repeat(length - ending.getValue()) + ending.getKey() + "\"");
                JsonReader<Object> reader = limits.dslJson().newReader(json, json.length);
                reader.getNextToken();

                assertEquals("", refusalOf(limits, json), "the check, at " + length + " characters");
                assertEquals(length, reader.readString().length(), "the parser, at " + length + " characters");
            }
        }
    }

    @Test
    @DisplayName("Should read a discovery document with a long member the client does not read (RFC 8414 signed_metadata)")
    void shouldNotBoundAnUnreadDiscoveryMember() {
        ProviderAnswerLimits limits = ProviderAnswerLimits.ofDiscovery();
        byte[] json = bytes("{\"signed_metadata\":\"" + "a".repeat(10_000) + "\"}");

        assertEquals("", refusalOf(limits, json));
    }

    @Test
    @DisplayName("Should refuse a string above a limit that lies below the first buffer of the parser")
    void shouldRefuseAStringAboveASmallLimit(URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, "{\"sub\":\"" + Generators.letterStrings(40, 40).next() + "\"}");
        var client = new UserInfoClient(builder(issuerOf(uriBuilder)).backChannelStringMaxLength(32).build());
        String endpoint = endpoint(uriBuilder, "userinfo");
        String accessToken = Generators.letterStrings(20, 40).next();

        TransportException refused = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken));

        assertTrue(refused.getMessage().contains("a string above 32 characters"), refused.getMessage());
    }

    @Test
    @DisplayName("Should read a string below a limit that lies between two buffer sizes of the parser")
    void shouldReadAStringBelowALimitBetweenTwoBufferSizes(URIBuilder uriBuilder) {
        String subject = Generators.letterStrings(99, 99).next();
        moduleDispatcher.answer(200, "{\"sub\":\"" + subject + "\"}");
        var client = new UserInfoClient(builder(issuerOf(uriBuilder)).backChannelStringMaxLength(100).build());

        var userInfo = client.fetchUserInfo(endpoint(uriBuilder, "userinfo"), Generators.letterStrings(20, 40).next());

        assertEquals(subject, userInfo.sub);
    }

    /** One body the count refuses and one that hides its brackets from a count, with the text of the refusal. */
    static Stream<Arguments> hostileBodies() {
        return Stream.of(
                Arguments.of("{\"a\":" + "[".repeat(LIMIT) + "1" + "]".repeat(LIMIT) + "}", TOO_DEEP),
                Arguments.of("{\"x\":1:\",\"y,\":" + BRACKETS, NOT_JSON));
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("hostileBodies")
    @DisplayName("Should refuse a hostile token answer")
    void shouldRefuseTheTokenAnswer(String body, String refusal, URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, body);
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        RedeemedResponseException refused = assertThrows(RedeemedResponseException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertTrue(refused.getMessage().contains(refusal), refused.getMessage());
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("hostileBodies")
    @DisplayName("Should report the status of a hostile token error answer, without reading it")
    void shouldNotReadTheTokenErrorAnswer(String body, String refusal, URIBuilder uriBuilder) {
        moduleDispatcher.answer(400, body);
        var client = new TokenEndpointClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "token");
        Map<String, String> form = Map.of("grant_type", "refresh_token");
        Map<String, String> headers = Map.of();

        TransportException refused = assertThrows(TransportException.class,
                () -> client.requestToken(endpoint, form, headers));

        assertTrue(refused.getMessage().contains("400"), refusal + ": " + refused.getMessage());
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("hostileBodies")
    @DisplayName("Should refuse a hostile pushed authorization answer")
    void shouldRefuseThePushedAuthorizationAnswer(String body, String refusal, URIBuilder uriBuilder) {
        moduleDispatcher.answer(201, body);
        var client = new ParClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "par");
        Map<String, String> parameters = Map.of("state", Generators.letterStrings(8, 16).next());
        var authentication = new ClientSecretBasicAuth(Generators.letterStrings(8, 16).next(),
                Generators.letterStrings(8, 16).next());

        TransportException refused = assertThrows(TransportException.class,
                () -> client.pushAuthorizationRequest(endpoint, parameters, authentication));

        assertTrue(refused.getMessage().contains(refusal), refused.getMessage());
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("hostileBodies")
    @DisplayName("Should refuse a hostile userinfo answer")
    void shouldRefuseTheUserInfoAnswer(String body, String refusal, URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, body);
        var client = new UserInfoClient(config(uriBuilder));
        String endpoint = endpoint(uriBuilder, "userinfo");
        String accessToken = Generators.letterStrings(20, 40).next();

        TransportException refused = assertThrows(TransportException.class,
                () -> client.fetchUserInfo(endpoint, accessToken));

        assertTrue(refused.getMessage().contains(refusal), refused.getMessage());
    }

    @ParameterizedTest(name = "{1}")
    @MethodSource("hostileBodies")
    @DisplayName("Should refuse a hostile discovery document")
    void shouldRefuseTheDiscoveryDocument(String body, String refusal, URIBuilder uriBuilder) {
        moduleDispatcher.answer(200, body);
        var resolver = new DiscoveryResolver(config(uriBuilder));

        TransportException refused = assertThrows(TransportException.class, resolver::resolve);

        assertTrue(refused.getMessage().contains(refusal), refused.getMessage());
    }

    /**
     * Holds the check against the parser it guards: every text of up to five bytes over the bytes that
     * carry structure. What the check accepts as one JSON value, the parser must read as that one value,
     * no byte more and no byte less. A text the two read differently is where brackets hide from the
     * count of the levels, so a new version of the parser is compared here before it is used.
     */
    @Test
    @DisplayName("Should accept only a text the parser reads as the same single value")
    void shouldAgreeWithTheParser() {
        ProviderAnswerLimits limits = ProviderAnswerLimits.ofDiscovery();
        byte[] alphabet = {'[', ']', '{', '}', '"', ',', ':', '\\', '1', 'u', (byte) 0xC3, (byte) 0xA9, ' '};
        int accepted = 0;
        List<String> readDifferently = new ArrayList<>();

        for (int length = 1; length <= 5; length++) {
            int[] digits = new int[length];
            int position = 0;
            while (position >= 0) {
                byte[] value = new byte[length];
                for (int i = 0; i < length; i++) {
                    value[i] = alphabet[digits[i]];
                }
                if (refusalOf(limits, value).isEmpty()) {
                    accepted++;
                    if (!parserReadsOneValue(limits, value)) {
                        readDifferently.add(new String(value, StandardCharsets.ISO_8859_1));
                    }
                }
                position = next(digits, alphabet.length);
            }
        }

        assertEquals(List.of(), readDifferently, "texts the check accepts and the parser reads differently");
        assertEquals(1223, accepted, "the texts the check accepts, of 402233");
    }

    /** Counts {@code digits} up by one; answers -1 after the last combination. */
    private static int next(int[] digits, int base) {
        int position = digits.length - 1;
        while (position >= 0 && digits[position] == base - 1) {
            digits[position] = 0;
            position--;
        }
        if (position >= 0) {
            digits[position]++;
        }
        return position;
    }

    /** Reads {@code [<value>,0]} with the parser: skipping the value must end at the comma behind it. */
    private static boolean parserReadsOneValue(ProviderAnswerLimits limits, byte[] value) {
        byte[] text = new byte[value.length + 4];
        text[0] = '[';
        System.arraycopy(value, 0, text, 1, value.length);
        text[value.length + 1] = ',';
        text[value.length + 2] = '0';
        text[value.length + 3] = ']';
        JsonReader<Object> reader = limits.dslJson().newReader(text, text.length);
        try {
            reader.getNextToken();
            reader.getNextToken();
            return reader.skip() == ',' && reader.getCurrentIndex() == value.length + 2;
        } catch (IOException | ArrayIndexOutOfBoundsException _) {
            // The parser reports a text it cannot read with either of the two.
            return false;
        }
    }

    /** The fixed text the check in front of the parser refuses a text with; empty when it passes. */
    private static String refusalOf(ProviderAnswerLimits limits, byte[] json) {
        try {
            limits.requireWellFormed(json);
            return "";
        } catch (IOException e) {
            return e.getMessage();
        }
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    /** One byte per character, for a text that is to hold a byte sequence UTF-8 does not allow. */
    private static byte[] latin1(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static String endpoint(URIBuilder uriBuilder, String segment) {
        return uriBuilder.addPathSegment(segment).buildAsString();
    }

    private static ClientConfiguration config(URIBuilder uriBuilder) {
        return builder(issuerOf(uriBuilder)).build();
    }

    private static String issuerOf(URIBuilder uriBuilder) {
        String issuer = uriBuilder.buildAsString();
        return issuer.endsWith("/") ? issuer.substring(0, issuer.length() - 1) : issuer;
    }

    private static ClientConfiguration.ClientConfigurationBuilder builder(String issuer) {
        return ClientConfiguration.builder()
                .issuer(issuer)
                .clientId(Generators.letterStrings(5, 12).next())
                .clientSecret(Generators.letterStrings(12, 24).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true);
    }
}
