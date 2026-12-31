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
package de.cuioss.sheriff.token.validation.domain.context;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The text form of the three request records names what a request carries and prints none of it: the
 * token, the {@code Authorization} and {@code DPoP} header values and the request URI stay out of a log
 * line that prints a request.
 */
@DisplayName("Text form of the request records")
class RequestTextFormTest {

    private static final String TOKEN = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiJzZWNyZXQifQ.c2lnbmF0dXJl";
    private static final String AUTHORIZATION_VALUE = "DPoP " + TOKEN;
    private static final String PROOF = "eyJ0eXAiOiJkcG9wK2p3dCJ9.eyJqdGkiOiJwcm9vZiJ9.cHJvb2Y";
    private static final String URI = "https://api.example.org/orders?access_token=in-the-query";
    private static final Map<String, List<String>> HEADERS = Map.of(
            "Authorization", List.of(AUTHORIZATION_VALUE),
            "DPoP", List.of(PROOF));

    @Test
    @DisplayName("An access-token request prints the token length, the header names and the method")
    void shouldPrintAccessTokenRequestWithoutCredentials() {
        String text = new AccessTokenRequest(TOKEN, HEADERS, URI, "GET").toString();

        assertAll(
                () -> assertFreeOfCredentials(text),
                () -> assertFalse(text.contains("in-the-query"), "the request URI can carry a credential"),
                () -> assertTrue(text.contains("tokenLength=" + TOKEN.length()), text),
                () -> assertTrue(text.contains("Authorization") && text.contains("DPoP"), text),
                () -> assertTrue(text.contains("requestMethod=GET"), text),
                () -> assertTrue(text.startsWith("AccessTokenRequest["), text));
    }

    @Test
    @DisplayName("An ID-token request prints the token length and the header names")
    void shouldPrintIdTokenRequestWithoutCredentials() {
        String text = new IdTokenRequest(TOKEN, HEADERS).toString();

        assertAll(
                () -> assertFreeOfCredentials(text),
                () -> assertTrue(text.contains("tokenLength=" + TOKEN.length()), text),
                () -> assertTrue(text.contains("Authorization") && text.contains("DPoP"), text),
                () -> assertTrue(text.startsWith("IdTokenRequest["), text));
    }

    @Test
    @DisplayName("A refresh-token request prints the token length and the header names")
    void shouldPrintRefreshTokenRequestWithoutCredentials() {
        String text = new RefreshTokenRequest(TOKEN, HEADERS).toString();

        assertAll(
                () -> assertFreeOfCredentials(text),
                () -> assertTrue(text.contains("tokenLength=" + TOKEN.length()), text),
                () -> assertTrue(text.contains("Authorization") && text.contains("DPoP"), text),
                () -> assertTrue(text.startsWith("RefreshTokenRequest["), text));
    }

    @Test
    @DisplayName("A header name is printed sanitised, and of many names only the number of the others")
    void shouldSanitiseAndBoundTheHeaderNames() {
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("A\r\nWARN forged line", List.of("x"));
        for (int i = 0; i < 20; i++) {
            headers.put("X-Header-%02d".formatted(i), List.of("x"));
        }

        String text = new IdTokenRequest(TOKEN, headers).toString();

        assertAll(
                () -> assertFalse(text.contains("\r") || text.contains("\n"), text),
                () -> assertTrue(text.contains("X-Header-14"), text),
                () -> assertFalse(text.contains("X-Header-15"), text),
                () -> assertTrue(text.contains(" and 5 more"), text));
    }

    private static void assertFreeOfCredentials(String text) {
        assertAll(
                () -> assertFalse(text.contains(TOKEN), "the token"),
                () -> assertFalse(text.contains("c2lnbmF0dXJl"), "the signature of the token"),
                () -> assertFalse(text.contains(PROOF), "the DPoP proof"));
    }
}
