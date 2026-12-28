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
package de.cuioss.sheriff.token.integration.client;

import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.DiscoveryResolver;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.AuthorizationRequestOptions;
import de.cuioss.sheriff.token.client.flow.CallbackHandler;
import de.cuioss.sheriff.token.client.flow.CallbackParameters;
import de.cuioss.sheriff.token.client.flow.ParClient;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.tools.logging.CuiLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.CookieManager;
import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * RFC 9470 step-up initiated through an RFC 9126 pushed authorization request against the real Keycloak
 * container ({@code CLIENT-34}).
 * <p>
 * A resource server's {@code insufficient_user_authentication} challenge is parsed with the production
 * {@link StepUpChallengeParser}, the provider metadata of realm {@code integration} is resolved through the
 * production {@link DiscoveryResolver}, and {@link StepUpHandler#initiatePushed} pushes the elevated request
 * to the PAR endpoint. A realm that advertises no {@code pushed_authorization_request_endpoint} fails the
 * spec, as in {@link PushedAuthorizationFlowSpecIT}. It asserts that
 * <ol>
 *   <li>the returned URL targets the advertised authorization endpoint and carries exactly
 *       {@code client_id} and the issued {@code request_uri}, so no step-up parameter reaches the front
 *       channel;</li>
 *   <li>following that URL and logging the integration user in yields, through the production
 *       {@link CallbackHandler}, a code bound to the fresh step-up context.</li>
 * </ol>
 * Keycloak answers a pushed authorization request at the authorization endpoint with a same-origin
 * {@code 302} to its {@code login-actions/authenticate} page, so the browser leg follows same-origin hops
 * before it expects the login form, as {@link PushedAuthorizationFlowSpecIT} does.
 * <p>
 * The spec does not assert a refusal of an {@code acr_values} Keycloak cannot meet: Keycloak treats
 * {@code acr_values} as a voluntary claim and skips a value that is neither a number nor mapped in the
 * realm's ACR-to-LoA mapping (it logs a warning and continues with the browser flow), so no such refusal
 * exists to observe. See the module README.
 * <p>
 * The engine reaches Keycloak over the chain-validating test truststore
 * ({@link RefreshEngineSupport#chainValidatingSslContext()}); the browser leg runs against a trust-all TLS
 * context (integration-test scope only), mirroring {@link StepUpSpecIT}.
 */
@DisplayName("RFC 9470 step-up through a pushed authorization request against real Keycloak")
class PushedStepUpSpecIT extends BaseIntegrationTest {

    private static final CuiLogger LOGGER = new CuiLogger(PushedStepUpSpecIT.class);

    private static final String ISSUER = KeycloakUrlSupport.EXTERNAL_BASE + "/realms/integration";
    private static final String CLIENT_ID = "integration-client";
    private static final String CLIENT_SECRET = "integration-secret";
    private static final String REDIRECT_URI = "https://localhost/callback";
    private static final String USERNAME = "integration-user";
    private static final String PASSWORD = "integration-password";

    /** The level of authentication the realm's browser flow meets, as in {@link StepUpSpecIT}. */
    private static final String MET_ACR = "1";

    /** The RFC 9126 §2.2 URN prefix of a {@code request_uri} the authorization server issues. */
    private static final String REQUEST_URI_PREFIX = "urn:ietf:params:oauth:request_uri:";

    private static final Pattern FORM_ACTION = Pattern.compile("action=\"([^\"]+)\"");

    /** The username input of Keycloak's login form — present only when the login page is served. */
    private static final Pattern LOGIN_FORM_USERNAME = Pattern.compile("name=\"username\"");

    /** The bound on same-origin {@code 3xx} hops one browser-like follow takes before it stops. */
    private static final int MAX_SAME_ORIGIN_HOPS = 5;

    @Test
    @DisplayName("Should push the step-up request and complete it to a code bound to the step-up context")
    void shouldCompletePushedStepUp() throws Exception {
        ClientConfiguration configuration = clientConfiguration();
        ProviderMetadata metadata = resolvePushCapableMetadata(configuration);

        StepUpRequest stepUp = initiatePushed(configuration, metadata, MET_ACR);
        assertFrontChannelCarriesOnlyRequestUri(metadata, stepUp.authorizationUrl());

        HttpClient browser = newBrowser();
        FollowResult loginPage = follow(browser, stepUp.authorizationUrl());
        LOGGER.debug("Pushed step-up redirect follow: %s", loginPage.describe());
        assertAll("Keycloak serves the login form for the pushed step-up request",
                () -> assertEquals(200, loginPage.response().statusCode(),
                        "Keycloak must serve the login page, " + loginPage.describe()),
                () -> assertTrue(LOGIN_FORM_USERNAME.matcher(loginPage.response().body()).find(),
                        "the response must be the login form, not an error page, " + loginPage.describe()));
        HttpResponse<String> loginResult = login(browser, loginPage.response().body());
        assertEquals(200, loginResult.statusCode(),
                "a successful step-up login must return the form_post auto-submit document");
        FormPostSupport.FormPost formPost = FormPostSupport.parse(loginResult.body());
        assertTrue(formPost.action().startsWith(REDIRECT_URI),
                "the form_post target must be the pushed redirect_uri, got " + formPost.action());

        CallbackParameters callback = CallbackParameters.parse(formPost.query());
        String code = new CallbackHandler().handle(stepUp.context(), callback);
        LOGGER.debug("pushed step-up authorization code obtained: present=%s", code != null);

        assertAll("pushed step-up round trip",
                () -> assertTrue(code != null && !code.isBlank(),
                        "the pushed step-up yields an authorization code"),
                () -> assertEquals(stepUp.context().state(), callback.state(),
                        "the callback state must echo the fresh step-up context state"));
    }

    private static StepUpRequest initiatePushed(ClientConfiguration configuration, ProviderMetadata metadata,
            String acrValues) {
        String wwwAuthenticate = "Bearer error=\"insufficient_user_authentication\", acr_values=\""
                + acrValues + "\", max_age=\"0\"";
        StepUpChallenge challenge = new StepUpChallengeParser().parse(wwwAuthenticate)
                .orElseThrow(() -> new AssertionError("the production parser must recognise the step-up challenge"));
        return new StepUpHandler().initiatePushed(configuration, metadata, challenge,
                new ParClient(configuration), new ClientSecretBasicAuth(CLIENT_ID, CLIENT_SECRET),
                AuthorizationRequestOptions.DEFAULTS);
    }

    private static ProviderMetadata resolvePushCapableMetadata(ClientConfiguration configuration) {
        ProviderMetadata metadata = new DiscoveryResolver(configuration).resolve();
        // The Keycloak version of the stack is pinned and advertises the endpoint: a missing one means that
        // discovery lost it, which is a defect and no reason to skip
        assertTrue(metadata.getPushedAuthorizationRequestEndpoint().isPresent(),
                "discovery must read pushed_authorization_request_endpoint of the Keycloak realm");
        return metadata;
    }

    private static void assertFrontChannelCarriesOnlyRequestUri(ProviderMetadata metadata, String authorizationUrl) {
        Map<String, String> query = queryParameters(authorizationUrl);
        assertAll("the pushed step-up URL carries only client_id and request_uri",
                () -> assertTrue(authorizationUrl.startsWith(metadata.getAuthorizationEndpoint().orElseThrow()),
                        "the URL must target the advertised authorization endpoint"),
                () -> assertEquals(List.of("client_id", "request_uri"), List.copyOf(query.keySet()),
                        "no step-up parameter may reach the front channel"),
                () -> assertEquals(CLIENT_ID, query.get("client_id")),
                () -> assertTrue(query.get("request_uri").startsWith(REQUEST_URI_PREFIX),
                        "the request_uri must be the opaque URN Keycloak issued, got " + query.get("request_uri")));
    }

    private static ClientConfiguration clientConfiguration() {
        return ClientConfiguration.builder()
                .issuer(ISSUER)
                .clientId(CLIENT_ID)
                .clientSecret(CLIENT_SECRET)
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI)
                .sslContext(RefreshEngineSupport.chainValidatingSslContext())
                // The host-mapped Keycloak is reached on localhost.
                .allowLoopbackEgress(true)
                .build();
    }

    /** Parses the URL's query into its parameters, in the order they appear. */
    private static Map<String, String> queryParameters(String url) {
        String rawQuery = URI.create(url).getRawQuery();
        Map<String, String> parameters = new LinkedHashMap<>();
        for (String pair : rawQuery.split("&")) {
            int separator = pair.indexOf('=');
            parameters.put(URLDecoder.decode(pair.substring(0, separator), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(separator + 1), StandardCharsets.UTF_8));
        }
        return parameters;
    }

    /**
     * Follows the pushed step-up URL with the given browser. Its cookie jar is kept across hops, and
     * same-origin {@code 3xx} hops (same scheme, host and port as the step-up URL) are followed
     * transparently, up to {@link #MAX_SAME_ORIGIN_HOPS}. A {@code Location} that leaves the origin is never
     * followed: that response is returned so the caller can inspect it.
     */
    private static FollowResult follow(HttpClient browser, String authorizationUrl) throws Exception {
        URI origin = URI.create(authorizationUrl);
        URI current = origin;
        List<String> locations = new ArrayList<>();
        for (int hop = 0; ; hop++) {
            HttpRequest request = HttpRequest.newBuilder().uri(current)
                    .header("Accept", "text/html").GET().build();
            HttpResponse<String> response = browser.send(request, HttpResponse.BodyHandlers.ofString());
            Optional<String> location = isRedirect(response.statusCode())
                    ? response.headers().firstValue("Location")
                    : Optional.empty();
            if (location.isEmpty()) {
                return new FollowResult(response, locations);
            }
            locations.add(location.get());
            URI next = current.resolve(location.get());
            if (!sameOrigin(origin, next) || hop + 1 >= MAX_SAME_ORIGIN_HOPS) {
                return new FollowResult(response, locations);
            }
            current = next;
        }
    }

    private static boolean isRedirect(int status) {
        return status >= 300 && status < 400;
    }

    private static boolean sameOrigin(URI origin, URI candidate) {
        return origin.getScheme().equalsIgnoreCase(String.valueOf(candidate.getScheme()))
                && origin.getHost().equalsIgnoreCase(String.valueOf(candidate.getHost()))
                && effectivePort(origin) == effectivePort(candidate);
    }

    private static int effectivePort(URI uri) {
        if (uri.getPort() != -1) {
            return uri.getPort();
        }
        return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
    }

    /**
     * The final response of one redirect follow together with the {@code Location} of every
     * {@code 3xx} hop seen on the way, so an assertion failure is diagnosable from its message alone.
     */
    private record FollowResult(HttpResponse<String> response, List<String> locations) {

        String describe() {
            return "final status=" + response.statusCode() + ", final Location="
                    + response.headers().firstValue("Location").orElse("<none>")
                    + ", Location chain=" + locations;
        }
    }

    /**
     * Submits the integration user's credentials to the login form with the same browser, so the
     * authentication-session cookies stay valid. Keycloak builds the form action from its static public
     * hostname, so the POST follows it as emitted.
     */
    private static HttpResponse<String> login(HttpClient browser, String loginPage) throws Exception {
        Matcher action = FORM_ACTION.matcher(loginPage);
        assertTrue(action.find(), "the Keycloak login page must expose a form action URL");
        String actionUrl = action.group(1).replace("&amp;", "&");
        String form = param("username", USERNAME) + "&" + param("password", PASSWORD);
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(actionUrl))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build();
        return browser.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static String param(String key, String value) {
        return URLEncoder.encode(key, StandardCharsets.UTF_8) + "=" + URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    /** A fresh browser with its own cookie jar and no automatic redirect handling. */
    private static HttpClient newBrowser() throws Exception {
        return HttpClient.newBuilder()
                .sslContext(trustAllContext())
                .cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    private static SSLContext trustAllContext() throws Exception {
        TrustManager[] trustAll = {new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
                // integration-test trust-all
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
                // integration-test trust-all
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }};
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, trustAll, new SecureRandom());
        return context;
    }
}
