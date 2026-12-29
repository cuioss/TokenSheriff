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
package de.cuioss.sheriff.token.quarkus.producer;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TokenCookieGuard: the checks for a token that came from a cookie")
class TokenCookieGuardTest {

    private static final String APPLICATION = "https://app.example.com";

    @ParameterizedTest(name = "[{index}] {0} -> {1}")
    @CsvSource(delimiter = '|', value = {
            "tok=a | 1",
            "tok=a; tok=b | 2",
            "other=1; tok=a ; tok = b; tok=c | 3",
            "tok= | 1",
            "tok | 0",
            "tokx=a; xtok=b; TOK=c | 0",
            "=a | 0"})
    @DisplayName("counts the cookies of the name, whatever their value")
    void shouldCountCookiesOfTheName(String header, int expected) {
        assertEquals(expected, TokenCookieGuard.count(Map.of("cookie", List.of(header)), "tok"));
    }

    @Test
    @DisplayName("counts over several Cookie headers and skips a header without a value")
    void shouldCountOverSeveralHeaders() {
        assertEquals(2, TokenCookieGuard.count(Map.of("cookie", Arrays.asList("tok=a", null, "x=1; tok=b")), "tok"));
        assertEquals(0, TokenCookieGuard.count(Map.of(), "tok"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"GET", "HEAD", "OPTIONS", "TRACE"})
    @DisplayName("RFC 9110 §9.2.1: the safe methods change no state")
    void shouldKnowSafeMethods(String method) {
        assertTrue(TokenCookieGuard.isSafeMethod(method));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE", "CONNECT", "", "GETX", "get", "Head"})
    @DisplayName("every other method can change state; RFC 9110 §9.1: a method name is case-sensitive")
    void shouldTreatOtherMethodsAsUnsafe(String method) {
        assertFalse(TokenCookieGuard.isSafeMethod(method));
    }

    @Test
    @DisplayName("a request that asks for another protocol (a WebSocket handshake) is not safe, whatever its method")
    void shouldTreatUpgradeAsUnsafe() {
        assertAll(
                () -> assertTrue(TokenCookieGuard.isSafeRequest("GET", Map.of())),
                () -> assertFalse(TokenCookieGuard.isSafeRequest("GET", Map.of("upgrade", List.of("websocket")))),
                () -> assertFalse(TokenCookieGuard.isSafeRequest("GET", Map.of("upgrade", List.of("")))),
                () -> assertFalse(TokenCookieGuard.isSafeRequest("POST", Map.of())),
                () -> assertFalse(TokenCookieGuard.isSafeRequest(null, Map.of())));
    }

    @ParameterizedTest
    @ValueSource(strings = {"same-site", "cross-site", "none", "", "same-origin, cross-site"})
    @DisplayName("a Sec-Fetch-Site that does not say same-origin is not overruled by a matching Origin")
    void shouldNotLetOriginOverruleFetchSite(String value) {
        assertFalse(TokenCookieGuard.isFromOwnOrigin(
                Map.of("sec-fetch-site", List.of(value), "origin", List.of(APPLICATION)), APPLICATION));
    }

    @Test
    @DisplayName("two Sec-Fetch-Site values are not overruled by a matching Origin either")
    void shouldNotLetOriginOverruleDoubledFetchSite() {
        assertFalse(TokenCookieGuard.isFromOwnOrigin(Map.of("sec-fetch-site",
                List.of("same-origin", "same-origin"), "origin", List.of(APPLICATION)), APPLICATION));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://app.example.com/api?q=a|b", "https://app.example.com/a b/{x}^",
            "https://app.example.com?x=[1]", "https://app.example.com#frag ment", "https://app.example.com"})
    @DisplayName("the application's origin is read from scheme and authority: the rest of the address plays no part")
    void shouldReadOriginWhateverPathAndQuery(String address) {
        assertTrue(TokenCookieGuard.isFromOwnOrigin(Map.of("origin", List.of(APPLICATION)), address));
    }

    @Test
    @DisplayName("a method that cannot be read is not safe")
    void shouldTreatUnreadableMethodAsUnsafe() {
        assertFalse(TokenCookieGuard.isSafeMethod(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"same-origin", "Same-Origin", " same-origin "})
    @DisplayName("Sec-Fetch-Site: same-origin shows the application's own origin, with no Origin header at all")
    void shouldAcceptSameOriginFetchSite(String value) {
        assertTrue(TokenCookieGuard.isFromOwnOrigin(Map.of("sec-fetch-site", List.of(value)), null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"same-site", "cross-site", "none", "", "same-origin, cross-site"})
    @DisplayName("every other Sec-Fetch-Site value shows nothing")
    void shouldRefuseOtherFetchSites(String value) {
        assertFalse(TokenCookieGuard.isFromOwnOrigin(Map.of("sec-fetch-site", List.of(value)), APPLICATION));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://app.example.com", "HTTPS://APP.EXAMPLE.COM", "https://app.example.com:443"})
    @DisplayName("an Origin header that names the application's origin is accepted in each spelling")
    void shouldAcceptMatchingOrigin(String origin) {
        assertTrue(TokenCookieGuard.isFromOwnOrigin(Map.of("origin", List.of(origin)),
                APPLICATION + "/api/orders?x=1"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://evil.example.com", "http://app.example.com", "https://app.example.com:8443",
            "https://app.example.com.evil.test", "https://sub.app.example.com", "null", "", "app.example.com",
            "https://", "https://user@app.example.com", "https://app.example.com:443@app.example.com"})
    @DisplayName("an Origin header that names another origin, or none, is refused")
    void shouldRefuseOtherOrigin(String origin) {
        assertFalse(TokenCookieGuard.isFromOwnOrigin(Map.of("origin", List.of(origin)), APPLICATION));
    }

    @Test
    @DisplayName("neither header, a doubled header, or an unknown application origin show nothing")
    void shouldRefuseWithoutEvidence() {
        assertAll(
                () -> assertFalse(TokenCookieGuard.isFromOwnOrigin(Map.of(), APPLICATION), "no header"),
                () -> assertFalse(TokenCookieGuard.isFromOwnOrigin(
                        Map.of("origin", List.of(APPLICATION, APPLICATION)), APPLICATION), "two Origin values"),
                () -> assertFalse(TokenCookieGuard.isFromOwnOrigin(
                                Map.of("sec-fetch-site", List.of("same-origin", "same-origin")), APPLICATION),
                        "two Sec-Fetch-Site values"),
                () -> assertFalse(TokenCookieGuard.isFromOwnOrigin(Map.of("origin", List.of(APPLICATION)), null),
                        "application origin unknown"),
                () -> assertFalse(TokenCookieGuard.isFromOwnOrigin(Map.of("origin", List.of(APPLICATION)),
                        "not a uri at all %%"), "application address unreadable"));
    }

    @Test
    @DisplayName("an origin is scheme, host and port in one spelling")
    void shouldNormaliseOrigin() {
        assertAll(
                () -> assertEquals(Optional.of("http://localhost:8080"),
                        TokenCookieGuard.originOf("http://LOCALHOST:8080/a/b")),
                () -> assertEquals(Optional.of("http://localhost"), TokenCookieGuard.originOf("HTTP://localhost:80")),
                () -> assertEquals(Optional.of("https://h:80"), TokenCookieGuard.originOf("https://h:80")),
                () -> assertEquals(Optional.empty(), TokenCookieGuard.originOf("/relative")),
                () -> assertEquals(Optional.empty(), TokenCookieGuard.originOf(null)));
    }
}
