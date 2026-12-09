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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * RFC 9470 step-up initiated through an RFC 9126 pushed authorization request against the real Keycloak
 * container ({@code CLIENT-34}).
 * <p>
 * A resource server's {@code insufficient_user_authentication} challenge is parsed with the production
 * {@link StepUpChallengeParser}, the provider metadata of realm {@code integration} is resolved through the
 * production {@link DiscoveryResolver}, and {@link StepUpHandler#initiatePushed} pushes the elevated request
 * to the PAR endpoint. The spec skips when the realm advertises no
 * {@code pushed_authorization_request_endpoint}, like {@link PushedAuthorizationFlowSpecIT}. It asserts that
 * <ol>
 *   <li>the returned URL targets the advertised authorization endpoint and carries exactly
 *       {@code client_id} and the issued {@code request_uri}, so no step-up parameter reaches the front
 *       channel;</li>
 *   <li>following that URL and logging the integration user in yields, through the production
 *       {@link CallbackHandler}, a code bound to the fresh step-up context;</li>
 *   <li>Keycloak honours the pushed {@code acr_values}: a challenge whose {@code acr_values} it cannot meet is
 *       answered with an error and never with a code.</li>
 * </ol>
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

    /** An authentication context class the realm has no mapping and no flow for. */
    private static final String UNMET_ACR = "urn:token-sheriff:test:unmet-acr";

    /** The RFC 9126 §2.2 URN prefix of a {@code request_uri} the authorization server issues. */
    private static final String REQUEST_URI_PREFIX = "urn:ietf:params:oauth:request_uri:";

    private static final Pattern FORM_ACTION = Pattern.compile("action=\"([^\"]+)\"");

    /** The username input of Keycloak's login form — present only when the login page is served. */
    private static final Pattern LOGIN_FORM_USERNAME = Pattern.compile("name=\"username\"");

    /** A hidden {@code code} input of the form_post document. */
    private static final Pattern FORM_POST_CODE = Pattern.compile("name=\"code\"");

    /** A hidden {@code error} input of the form_post document. */
    private static final Pattern FORM_POST_ERROR = Pattern.compile("name=\"error\"");

    @Test
    @DisplayName("Should push the step-up request and complete it to a code bound to the step-up context")
    void shouldCompletePushedStepUp() throws Exception {
        ClientConfiguration configuration = clientConfiguration();
        ProviderMetadata metadata = resolvePushCapableMetadata(configuration);

        StepUpRequest stepUp = initiatePushed(configuration, metadata, MET_ACR);
        assertFrontChannelCarriesOnlyRequestUri(metadata, stepUp.authorizationUrl());

        HttpClient browser = newBrowser();
        HttpResponse<String> loginPage = get(browser, stepUp.authorizationUrl());
        assertEquals(200, loginPage.statusCode(), "Keycloak must serve the login form for the pushed step-up request");
        HttpResponse<String> loginResult = login(browser, loginPage.body());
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

    @Test
    @DisplayName("Should answer a pushed step-up whose acr_values Keycloak cannot meet with an error, never a code")
    void shouldRefusePushedStepUpWithUnmetAcr() throws Exception {
        ClientConfiguration configuration = clientConfiguration();
        ProviderMetadata metadata = resolvePushCapableMetadata(configuration);

        StepUpRequest stepUp = initiatePushed(configuration, metadata, UNMET_ACR);
        assertFrontChannelCarriesOnlyRequestUri(metadata, stepUp.authorizationUrl());

        HttpClient browser = newBrowser();
        HttpResponse<String> first = get(browser, stepUp.authorizationUrl());
        LOGGER.debug("Unmet-acr redirect follow: status=%s", first.statusCode());
        boolean loginServed = first.statusCode() == 200 && LOGIN_FORM_USERNAME.matcher(first.body()).find();
        HttpResponse<String> answer = loginServed ? login(browser, first.body()) : first;
        LOGGER.debug("Unmet-acr answer: status=%s, loginServed=%s", answer.statusCode(), loginServed);

        String body = answer.body();
        boolean carriesCode = FORM_POST_CODE.matcher(body).find()
                || answer.headers().firstValue("Location").filter(location -> location.contains("code=")).isPresent();
        boolean carriesError = FORM_POST_ERROR.matcher(body).find()
                || answer.headers().firstValue("Location").filter(location -> location.contains("error=")).isPresent()
                || answer.statusCode() >= 400;
        assertAll("Keycloak honours the pushed acr_values",
                () -> assertFalse(carriesCode,
                        "an unmet pushed acr_values must never be answered with a code, status " + answer.statusCode()),
                () -> assertTrue(carriesError,
                        "an unmet pushed acr_values must be answered with an error, status " + answer.statusCode()));
    }

    private static StepUpRequest initiatePushed(ClientConfiguration configuration, ProviderMetadata metadata,
            String acrValues) {
        String wwwAuthenticate = "Bearer error=\"insufficient_user_authentication\", acr_values=\""
                + acrValues + "\", max_age=\"0\"";
        StepUpChallenge challenge = new StepUpChallengeParser().parse(wwwAuthenticate)
                .orElseThrow(() -> new AssertionError("the production parser must recognise the step-up challenge"));
        return new StepUpHandler().initiatePushed(configuration, metadata, challenge,
                new ClientSecretBasicAuth(CLIENT_ID, CLIENT_SECRET), AuthorizationRequestOptions.DEFAULTS);
    }

    private static ProviderMetadata resolvePushCapableMetadata(ClientConfiguration configuration) {
        ProviderMetadata metadata = new DiscoveryResolver(configuration).resolve();
        assumeTrue(metadata.getPushedAuthorizationRequestEndpoint().isPresent(),
                "Keycloak realm does not advertise a PAR endpoint — skipping capability-gated pushed step-up spec");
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

    private static HttpResponse<String> get(HttpClient browser, String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder().uri(URI.create(url)).header("Accept", "text/html").GET().build();
        return browser.send(request, HttpResponse.BodyHandlers.ofString());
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
