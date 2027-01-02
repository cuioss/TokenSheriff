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
package de.cuioss.sheriff.token.integration.bff;

import io.restassured.path.json.JsonPath;
import io.restassured.response.Response;
import io.restassured.specification.RequestSpecification;
import org.jspecify.annotations.Nullable;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

/**
 * One browser of the BFF integration tests: an HTTP client that follows no redirect by itself and keeps two
 * cookie jars, one for the application under test and one for Keycloak, as a browser keeps the cookies of
 * two origins apart.
 * <p>
 * The application is reached through the REST Assured base address {@code BaseIntegrationTest} sets; the
 * addresses Keycloak hands out name its public authority {@code https://localhost:1443}, which the test JVM
 * reaches through the host port mapping, so they are followed as they are.
 * <p>
 * An instance is used by one test thread.
 */
final class BffBrowser {

    /** The name of the session cookie, as {@code sheriff.bff.session-cookie.name} sets it. */
    static final String SESSION_COOKIE = "__Host-sheriff-session";

    /** The name of the pending-login cookie, which is not configurable. */
    static final String PENDING_LOGIN_COOKIE = "__Host-sheriff-login";

    /** The origin of the application, as a browser states it: the origin of the client's redirect URI. */
    static final String ORIGIN = "https://localhost:" + System.getProperty("test.https.port", "10443");

    /** The public origin of Keycloak, which the test JVM reaches through the host port mapping. */
    static final String PROVIDER_ORIGIN = "https://localhost:1443";

    /** The public address of the realm's authorization endpoint. */
    static final String AUTHORIZATION_ENDPOINT =
            PROVIDER_ORIGIN + "/realms/integration/protocol/openid-connect/auth";

    private static final int MAX_PROVIDER_HOPS = 5;

    static final String USERNAME = "bff-user";
    static final String PASSWORD = "bff-password";

    static final String LOGIN_PATH = "/auth/login";
    static final String CALLBACK_PATH = "/auth/callback";
    static final String LOGOUT_PATH = "/auth/logout";
    static final String SESSION_INFO_PATH = "/auth/session";
    static final String ME_PATH = "/bff-app/me";

    static final String LOCATION = "Location";
    static final String SET_COOKIE = "Set-Cookie";
    static final String ORIGIN_HEADER = "Origin";
    static final String SEC_FETCH_SITE = "Sec-Fetch-Site";
    static final String SAME_ORIGIN = "same-origin";
    static final String PROBLEM_JSON = "application/problem+json";

    /** The header the probe of the test application reads the session cookie from. */
    private static final String PROBE_HEADER = "X-Bff-Test-Session";

    private static final Pattern FORM_ACTION = Pattern.compile("action=\"([^\"]+)\"");

    private final Map<String, String> applicationCookies = new LinkedHashMap<>();
    private final Map<String, String> providerCookies = new LinkedHashMap<>();

    /**
     * @param pathAndQuery a path of the application with its query, already encoded
     * @param headers      the request headers, by name
     * @return the answer; its cookies are taken into the application's jar
     */
    Response get(String pathAndQuery, Map<String, String> headers) {
        return remember(application().headers(headers).get(pathAndQuery), applicationCookies);
    }

    /**
     * @param pathAndQuery a path of the application
     * @return the answer of a plain {@code GET} that asks for JSON
     */
    Response get(String pathAndQuery) {
        return get(pathAndQuery, Map.of("Accept", "application/json"));
    }

    /**
     * @param path    a path of the application
     * @param headers the request headers, by name
     * @return the answer of a {@code POST} without a body
     */
    Response post(String path, Map<String, String> headers) {
        return remember(application().headers(headers).post(path), applicationCookies);
    }

    /**
     * Starts a login.
     *
     * @param returnAddress the address to return to, not encoded; {@code null} for none
     * @return the answer of the login start
     */
    Response startLogin(@Nullable String returnAddress) {
        return startLogin(returnAddress, Map.of());
    }

    /**
     * Starts a login with request headers of its own.
     *
     * @param returnAddress the address to return to, not encoded; {@code null} for none
     * @param headers       the request headers, by name
     * @return the answer of the login start
     */
    Response startLogin(@Nullable String returnAddress, Map<String, String> headers) {
        return get(returnAddress == null ? LOGIN_PATH : LOGIN_PATH + "?return=" + encode(returnAddress), headers);
    }

    /**
     * Logs the test user in and returns to the application.
     *
     * @param returnAddress the address to return to, not encoded; {@code null} for none
     * @return the answer of the application's callback: the redirect to the return address
     */
    Response login(@Nullable String returnAddress) {
        Response start = startLogin(returnAddress);
        assertEquals(302, start.statusCode(), "the login start must redirect to the identity provider");
        return get(authenticateAt(start.getHeader(LOCATION)));
    }

    /**
     * Follows an authorization request to Keycloak and authenticates there: with the login form when
     * Keycloak asks for it, or by the session Keycloak already holds for this browser.
     *
     * @param authorizationUrl the address the application redirected to
     * @return the path and query of the application's callback Keycloak redirects back to
     */
    String authenticateAt(String authorizationUrl) {
        return callbackAfter(followToProvider(authorizationUrl));
    }

    /**
     * Follows an authorization request to Keycloak, which must ask for the credentials there although it
     * holds a session for this browser, and authenticates.
     *
     * @param authorizationUrl the address the application redirected to
     * @return the path and query of the application's callback Keycloak redirects back to
     */
    String authenticateAgainAt(String authorizationUrl) {
        Response answer = followToProvider(authorizationUrl);
        assertEquals(200, answer.statusCode(),
                "Keycloak must ask for the credentials, not answer from the session it holds");
        return callbackAfter(answer);
    }

    private Response followToProvider(String authorizationUrl) {
        assertNotNull(authorizationUrl, "the application must name the authorization request");
        assertTrue(authorizationUrl.startsWith(AUTHORIZATION_ENDPOINT),
                "the browser must be sent to the realm's public authorization endpoint");
        return atProvider(authorizationUrl);
    }

    /** Submits the credentials when Keycloak answered with its login page, and expects the way back. */
    private String callbackAfter(Response first) {
        Response answer = first;
        if (answer.statusCode() == 200) {
            answer = withinProvider(submitCredentials(answer));
        }
        String page = answer.getBody().asString();
        assertEquals(302, answer.statusCode(),
                () -> "Keycloak must redirect back to the application, but it answered with the page: " + textOf(page));
        String callback = answer.getHeader(LOCATION);
        assertTrue(callback.startsWith(ORIGIN + CALLBACK_PATH + "?"),
                "Keycloak must redirect to the registered redirect URI, got " + callback);
        return callback.substring(ORIGIN.length());
    }

    /** The visible text of a page, which names the reason Keycloak refused a login for. */
    private static String textOf(String page) {
        String body = page.substring(Math.max(0, page.indexOf("<body")));
        return body.replaceAll("<[^>]*+>", " ").replaceAll("\\s++", " ").strip();
    }

    /** A page of Keycloak, reached through the redirects Keycloak makes within its own origin. */
    private Response atProvider(String url) {
        return withinProvider(remember(provider().header("Accept", "text/html").get(url), providerCookies));
    }

    /**
     * Follows the redirects Keycloak makes within its own origin, as the one from the authorization
     * endpoint to its login page, and stops at a page or at a redirect that leaves Keycloak.
     */
    private Response withinProvider(Response first) {
        Response answer = first;
        for (int hop = 0; hop < MAX_PROVIDER_HOPS && answer.statusCode() == 302
                && answer.getHeader(LOCATION).startsWith(PROVIDER_ORIGIN + "/"); hop++) {
            answer = remember(provider().header("Accept", "text/html").get(answer.getHeader(LOCATION)),
                    providerCookies);
        }
        return answer;
    }

    /**
     * @param authorizationUrl the address the application redirected to
     * @return whether Keycloak asks this browser for its credentials there, instead of redirecting back at
     *         once on a session it holds
     */
    boolean asksForCredentialsAt(String authorizationUrl) {
        return atProvider(authorizationUrl).statusCode() == 200;
    }

    /**
     * @param url an address at Keycloak
     * @return the answer, with Keycloak's cookies of this browser: a page of Keycloak or the redirect
     *         that leaves it
     */
    Response getAtProvider(String url) {
        return atProvider(url);
    }

    private Response submitCredentials(Response loginPage) {
        Matcher action = FORM_ACTION.matcher(loginPage.getBody().asString());
        assertTrue(action.find(), "the Keycloak login page must expose a form action");
        return remember(provider()
                .contentType("application/x-www-form-urlencoded")
                .body("username=" + encode(USERNAME) + "&password=" + encode(PASSWORD))
                .post(action.group(1).replace("&amp;", "&")), providerCookies);
    }

    /**
     * Ends the session of this browser at the application, when it holds one. The session at Keycloak
     * is left to expire.
     */
    void signOut() {
        if (applicationCookies.containsKey(SESSION_COOKIE)) {
            post(LOGOUT_PATH, Map.of(ORIGIN_HEADER, ORIGIN));
        }
    }

    /** @return the session cookie as {@code name=value}; fails when the browser holds none */
    String sessionCookie() {
        return SESSION_COOKIE + "=" + Objects.requireNonNull(applicationCookies.get(SESSION_COOKIE),
                "the browser holds no session cookie");
    }

    /** @return whether the browser holds a cookie of that name for the application */
    boolean holdsApplicationCookie(String name) {
        return applicationCookies.containsKey(name);
    }

    /** Drops the application's cookies, as a browser whose cookies were deleted. */
    void forgetApplicationCookies() {
        applicationCookies.clear();
    }

    /**
     * Asks the probe of the test application what the session store holds for a session cookie. The request
     * carries no {@code Cookie} header, so it is no access to the session.
     *
     * @param sessionCookie the session cookie as {@code name=value}
     * @return the probe's answer: {@code 200} with the session's reference and deadlines, {@code 404} when
     *         the cookie names no live session
     */
    static Response probe(String sessionCookie) {
        return given().header(PROBE_HEADER, sessionCookie).get("/bff-test/session");
    }

    /**
     * @param sessionCookie the session cookie as {@code name=value}
     * @return the probe's answer for a session that must be live
     */
    static JsonPath liveSession(String sessionCookie) {
        Response answer = probe(sessionCookie);
        assertEquals(200, answer.statusCode(), "the session must be live");
        return answer.jsonPath();
    }

    /**
     * Asks the probe of the test application for the tokens a session holds. The request carries no
     * {@code Cookie} header, so it is no access to the session.
     *
     * @param sessionCookie the session cookie as {@code name=value}
     * @return the probe's answer with the members {@code access_token} and {@code id_token}, for a session
     *         that must be live
     */
    static JsonPath tokensOf(String sessionCookie) {
        Response answer = given().header(PROBE_HEADER, sessionCookie).get("/bff-test/tokens");
        assertEquals(200, answer.statusCode(), "the session must be live and hold tokens");
        return answer.jsonPath();
    }

    /**
     * @param cause the name of a {@code SessionEndCause}
     * @return how many sessions ended for that cause since the application started
     */
    static int endedSessions(String cause) {
        Integer count = given().get("/bff-test/ended").then().statusCode(200).extract().jsonPath().get(cause);
        return count == null ? 0 : count;
    }

    /**
     * @param response the answer
     * @param name     a cookie's name
     * @return the {@code Set-Cookie} header of the answer for that cookie, {@code null} when it sets none
     */
    static @Nullable String setCookie(Response response, String name) {
        return response.getHeaders().getValues(SET_COOKIE).stream()
                .filter(header -> header.startsWith(name + "="))
                .findFirst().orElse(null);
    }

    static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private RequestSpecification application() {
        return withCookies(given().redirects().follow(false).urlEncodingEnabled(false), applicationCookies);
    }

    private RequestSpecification provider() {
        return withCookies(given().redirects().follow(false).urlEncodingEnabled(false), providerCookies);
    }

    /** The jar is sent as one header: REST Assured would otherwise quote or encode a value. */
    private static RequestSpecification withCookies(RequestSpecification request, Map<String, String> jar) {
        if (jar.isEmpty()) {
            return request;
        }
        return request.header("Cookie", jar.entrySet().stream()
                .map(cookie -> cookie.getKey() + "=" + cookie.getValue())
                .collect(Collectors.joining("; ")));
    }

    /** Takes the answer's cookies into a jar; a cookie without a value or with {@code Max-Age=0} is dropped. */
    private static Response remember(Response response, Map<String, String> jar) {
        List<String> headers = response.getHeaders().getValues(SET_COOKIE);
        for (String header : headers) {
            String[] parts = header.split(";");
            int separator = parts[0].indexOf('=');
            String name = parts[0].substring(0, separator).strip();
            String value = parts[0].substring(separator + 1).strip();
            boolean cleared = value.isEmpty() || header.toLowerCase().replace(" ", "").contains(";max-age=0");
            if (cleared) {
                jar.remove(name);
            } else {
                jar.put(name, value);
            }
        }
        return response;
    }
}
