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

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The framework-free message types of the extension: the central {@code Cache-Control: no-store} of
 * {@code BFF-2}, the parameter reading of a request, the problem bodies of COMMONS-11 and the JSON writer.
 */
@EnableGeneratorController
@DisplayName("BFF request, response and problem types")
class BffMessagesTest {

    @Nested
    @DisplayName("BffResponse")
    class Response {

        @Test
        @DisplayName("adds Cache-Control: no-store to every response that names none")
        void shouldAddNoStoreCentrally() {
            BffResponse response = BffResponse.status(204).cookies(List.of("a=b")).build();

            assertEquals(List.of("no-store"), response.headerValues("cache-control"));
            assertEquals(List.of("a=b"), response.headerValues(BffResponse.SET_COOKIE));
        }

        @ParameterizedTest(name = "{0}")
        @CsvSource(delimiter = '|', value = {"public, max-age=600|public, max-age=600, no-store",
                "private|private, no-store", "no-storey|no-storey, no-store", "private, NO-STORE|private, NO-STORE"})
        @DisplayName("adds no-store to a Cache-Control the caller set without it")
        void shouldAddNoStoreToCallersCacheControl(String callers, String expected) {
            BffResponse response = BffResponse.status(200).header("Cache-Control", callers).build();

            assertEquals(List.of(expected), response.headerValues(BffResponse.CACHE_CONTROL));
        }

        @Test
        @DisplayName("keeps a Cache-Control the caller set, whatever its case")
        void shouldKeepCallersCacheControl() {
            BffResponse response = BffResponse.status(200).header("cache-control", "no-store, private").build();

            assertEquals(List.of("no-store, private"), response.headerValues(BffResponse.CACHE_CONTROL));
        }

        @Test
        @DisplayName("names the content type of a body")
        void shouldNameContentType() {
            BffResponse response = BffResponse.status(200).body("application/json", "{}").build();

            assertEquals(List.of("application/json"), response.headerValues(BffResponse.CONTENT_TYPE));
            assertEquals("{}", response.body());
        }

        @Test
        @DisplayName("keeps header values and the body out of toString")
        void shouldRedactToString() {
            String secret = Generators.letterStrings(12, 24).next();
            BffResponse response = BffResponse.status(302).header(BffResponse.SET_COOKIE, secret).content(secret)
                    .build();

            assertEquals("BffResponse[status=302]", response.toString());
            assertFalse(response.headers().toString().contains(secret), "a header prints its name only");
        }

        @Test
        @DisplayName("refuses a header without a value")
        void shouldRefuseNullHeaderValue() {
            assertThrows(NullPointerException.class, () -> new BffResponse.Header("X-Test", null));
            assertThrows(NullPointerException.class, () -> new BffResponse.Header(null, "value"));
        }
    }

    @Nested
    @DisplayName("BffRequest")
    class Request {

        private static BffRequest withQuery(String rawQuery) {
            return new BffRequest("GET", null, rawQuery, "192.0.2.1", null, BffRequest.Proof.NONE, "");
        }

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource({"return=%2Fapp%3Fa%3Db, /app?a=b", "x=1&return=%2Fb&y=2, /b", "return=a+b, a b", "return=, ''",
                "return, ''", "flag&return=%2Fb, /b"})
        @DisplayName("decodes the one value of a query parameter")
        void shouldDecodeQueryParameter(String rawQuery, String expected) {
            assertEquals(Optional.of(expected), withQuery(rawQuery).queryParameter("return"));
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"other=1", "return=a&return=b", "return=%zz", "%72eturn=a&return=b",
                "return=%2Fa&return=%zz", "return=%zz&return=%2Fa", "%zz=1"})
        @DisplayName("answers nothing for a parameter that is absent, repeated or undecodable")
        void shouldAnswerNothingForUnusableParameter(String rawQuery) {
            assertEquals(Optional.empty(), withQuery(rawQuery).queryParameter("return"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @DisplayName("answers nothing without a query")
        void shouldAnswerNothingWithoutQuery(String rawQuery) {
            assertEquals(Optional.empty(), withQuery(rawQuery).queryParameter("return"));
        }

        @Test
        @DisplayName("reads a form parameter from the body")
        void shouldReadFormParameter() {
            String token = Generators.letterStrings(20, 40).next() + "." + Generators.letterStrings(20, 40).next();
            BffRequest request = new BffRequest("POST", null, null, "192.0.2.1",
                    "logout_token=" + URLEncoder.encode(token, StandardCharsets.UTF_8), BffRequest.Proof.NONE, "");

            assertEquals(Optional.of(token), request.formParameter("logout_token"));
            assertEquals(Optional.empty(), request.queryParameter("logout_token"));
        }

        @ParameterizedTest(name = "Sec-Fetch-Site: {0} -> {1}")
        @CsvSource(value = {"same-origin, true", "same-site, false", "cross-site, false", "none, false",
                "SAME-ORIGIN, false", "NIL, false"}, nullValues = "NIL")
        @DisplayName("takes only Sec-Fetch-Site: same-origin as a same-origin request")
        void shouldRecogniseSameOrigin(String fetchSite, boolean expected) {
            assertEquals(expected, new BffRequest("GET", null, null, "192.0.2.1", null,
                    new BffRequest.Proof(null, fetchSite, null), "").isSameOrigin());
        }

        @Test
        @DisplayName("keeps cookie, query and body out of toString")
        void shouldRedactToString() {
            String secret = Generators.letterStrings(12, 24).next();

            assertEquals("BffRequest[method=POST]",
                    new BffRequest("POST", secret, secret, "192.0.2.1", secret, BffRequest.Proof.NONE, "").toString());
        }

        @Test
        @DisplayName("refuses a request without a method, a source key or a mount point")
        void shouldRefuseMissingComponents() {
            assertThrows(NullPointerException.class, () -> new BffRequest(null, null, null, "s", null, BffRequest.Proof.NONE, ""));
            assertThrows(NullPointerException.class, () -> new BffRequest("GET", null, null, null, null, BffRequest.Proof.NONE, ""));
            assertThrows(NullPointerException.class, () -> new BffRequest("GET", null, null, "s", null, BffRequest.Proof.NONE, null));
        }
    }

    @Nested
    @DisplayName("BffProblem")
    class Problem {

        @Test
        @DisplayName("renders an RFC 9457 problem document from constants")
        void shouldRenderProblemDocument() {
            BffResponse response = BffProblem.PROVIDER_UNUSABLE.response().build();

            assertAll(
                    () -> assertEquals(502, response.status()),
                    () -> assertEquals(List.of("application/problem+json"),
                            response.headerValues(BffResponse.CONTENT_TYPE)),
                    () -> assertEquals("{\"type\":\"https://cuioss.github.io/TokenSheriff/problems/idp-communication\","
                            + "\"title\":\"Upstream identity provider error\",\"status\":502,\"detail\":\"The identity"
                            + " provider could not be reached or returned an invalid response.\"}", response.body()),
                    () -> assertEquals(List.of("no-store"), response.headerValues(BffResponse.CACHE_CONTROL)),
                    () -> assertEquals(List.of("no-referrer"), response.headerValues("Referrer-Policy")));
        }

        @Test
        @DisplayName("gives every problem a body that names its own status")
        void shouldNameOwnStatusInEveryBody() {
            assertAll(Arrays.stream(BffProblem.values()).map(problem -> () -> {
                assertTrue(problem.body().contains("\"status\":" + problem.status() + ","), problem.name());
                assertTrue(problem.body().startsWith("{\"type\":\"" + BffProblem.TYPE_BASE), problem.name());
                assertEquals(problem.status(), problem.response().build().status(), problem.name());
            }));
        }

        @Test
        @DisplayName("adds Retry-After to the capacity problem and Allow to the method problem, and to no other")
        void shouldAddProblemSpecificHeaders() {
            assertAll(Arrays.stream(BffProblem.values()).map(problem -> () -> {
                BffResponse response = problem.response().build();
                assertEquals(problem == BffProblem.CAPACITY_REACHED ? List.of("60") : List.of(),
                        response.headerValues("Retry-After"), problem.name());
                assertEquals(problem == BffProblem.METHOD_NOT_ALLOWED ? List.of("POST") : List.of(),
                        response.headerValues("Allow"), problem.name());
            }));
        }
    }

    @Nested
    @DisplayName("JsonWriter")
    class Json {

        @Test
        @DisplayName("writes strings, numbers, booleans, null, arrays and objects in their JSON types")
        void shouldWriteJsonTypes() {
            Map<String, Object> members = new LinkedHashMap<>();
            members.put("name", "Alice");
            members.put("age", 42);
            members.put("ratio", 0.5d);
            members.put("float", 1.5f);
            members.put("active", true);
            members.put("nothing", null);
            members.put("groups", List.of("a", "b"));
            members.put("address", Map.of("city", "Berlin"));
            members.put("empty", List.of());

            assertEquals("{\"name\":\"Alice\",\"age\":42,\"ratio\":0.5,\"float\":1.5,\"active\":true,\"nothing\":null,"
                    + "\"groups\":[\"a\",\"b\"],\"address\":{\"city\":\"Berlin\"},\"empty\":[]}",
                    JsonWriter.write(members));
        }

        @Test
        @DisplayName("escapes quotes, backslashes, control characters and angle brackets")
        void shouldEscapeStrings() {
            assertEquals("{\"k\":\"a\\\"b\\\\c\\nd\\re\\tf\\u0001g\\u003c/script\\u003e\"}",
                    JsonWriter.write(Map.of("k", "a\"b\\c\nd\re\tf\u0001g</script>")));
        }

        @Test
        @DisplayName("writes a number JSON cannot hold as null")
        void shouldWriteNonFiniteNumbersAsNull() {
            Map<String, Object> members = new LinkedHashMap<>();
            members.put("nan", Double.NaN);
            members.put("infinite", Float.POSITIVE_INFINITY);

            assertEquals("{\"nan\":null,\"infinite\":null}", JsonWriter.write(members));
        }

        @Test
        @DisplayName("writes a value of another type as its string")
        void shouldWriteOtherTypesAsString() {
            assertEquals("{\"k\":\"PT5M\"}", JsonWriter.write(Map.of("k", Duration.ofMinutes(5))));
        }

        @Test
        @DisplayName("writes an empty object")
        void shouldWriteEmptyObject() {
            assertEquals("{}", JsonWriter.write(Map.of()));
        }
    }
}
