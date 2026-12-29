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

import com.dslplatform.json.DslJson;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.HttpStatusFamily;
import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.FormEncoder;
import de.cuioss.sheriff.token.client.internal.JsonResponseMediaType;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.tools.logging.CuiLogger;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pushes an authorization request to the RFC 9126 pushed-authorization-request (PAR) endpoint over
 * the authenticated back channel and returns the opaque {@code request_uri} to carry on the
 * front-channel redirect ({@code CLIENT-10}).
 * <p>
 * Rather than placing the authorization parameters (including PKCE, {@code state}, {@code nonce}) on
 * the front-channel URL where a user agent or network attacker can observe or tamper with them, PAR
 * sends them directly to the AS over TLS with client authentication, and the AS returns a single-use
 * {@code request_uri}. The front-channel redirect then carries only {@code client_id} and that
 * {@code request_uri}, so the raw authorization parameters never traverse the browser
 * ({@code T-PARAM-INTEGRITY}). The request goes through {@code BackChannelHttp}, which applies the
 * egress policy, the timeouts and the size bound of the answer.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9126">RFC 9126 - OAuth 2.0 Pushed Authorization Requests</a>
 */
public class ParClient {

    private static final CuiLogger LOGGER = new CuiLogger(ParClient.class);

    private static final String CONTENT_TYPE = "Content-Type";
    private static final String FORM_URLENCODED = "application/x-www-form-urlencoded";
    private static final String FAILURE_CONTEXT = "PAR request failed";
    private static final String PARAM_RESOURCE = "resource";

    private final ProviderAnswerLimits limits;
    private final DslJson<Object> dslJson;
    private final BackChannelHttp backChannel;
    private final OAuthErrorReader errorReader;

    /**
     * @param configuration the client configuration carrying the TLS policy; must not be {@code null}
     */
    public ParClient(ClientConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        this.limits = ProviderAnswerLimits.of(configuration);
        this.dslJson = limits.dslJson();
        this.backChannel = new BackChannelHttp(configuration, limits.maxBodySize(),
                ProviderAnswerLimits.BODY_ORIGIN);
        this.errorReader = new OAuthErrorReader("PAR endpoint", limits);
    }

    /**
     * Pushes the given authorization parameters and returns the AS-issued {@code request_uri}.
     *
     * @param parEndpoint            the absolute PAR endpoint URL (from discovery); must be TLS unless
     *                               {@link ClientConfiguration#allowInsecureHttp} is set
     * @param authorizationParameters the authorization request parameters to push (for example
     *                                {@code response_type}, {@code redirect_uri}, PKCE, {@code state})
     * @param clientAuthentication    the client authentication strategy to present; must not be
     *                                {@code null}
     * @return the normalized PAR response carrying the {@code request_uri}
     * @throws TransportException if the request fails, the response is not successful, its
     *         {@code Content-Type} lines do not all carry {@code application/json} (parameters such as
     *         {@code charset} allowed), the body cannot be parsed, or the response omits the
     *         {@code request_uri}; the {@link ClientAuthenticationFailedException} subtype when the
     *         authorization server refused the client's own authentication, and the
     *         {@link InvalidTargetException} subtype when it refused a requested resource indicator
     */
    public ParResponse pushAuthorizationRequest(String parEndpoint,
            Map<String, String> authorizationParameters,
            ClientAuthentication clientAuthentication) {
        return pushAuthorizationRequest(parEndpoint, authorizationParameters, List.of(), clientAuthentication);
    }

    /**
     * Pushes the given authorization parameters together with RFC 8707 resource indicators and returns
     * the AS-issued {@code request_uri}.
     * <p>
     * The body carries the parameters exactly as
     * {@link #pushAuthorizationRequest(String, Map, ClientAuthentication)} sends them, followed by one
     * {@code resource} parameter per entry, in list order. Client authentication decorates the
     * single-valued parameters only. The three-argument form delegates here with an empty list, which
     * yields the unchanged body.
     *
     * @param parEndpoint             the absolute PAR endpoint URL (from discovery); must be TLS unless
     *                                {@link ClientConfiguration#allowInsecureHttp} is set
     * @param authorizationParameters the single-valued authorization request parameters to push
     * @param resources               the already validated resource indicators, in request order; must
     *                                not be {@code null}
     * @param clientAuthentication    the client authentication strategy to present; must not be
     *                                {@code null}
     * @return the normalized PAR response carrying the {@code request_uri}
     * @throws TransportException as {@link #pushAuthorizationRequest(String, Map, ClientAuthentication)}
     * @since 1.0
     */
    public ParResponse pushAuthorizationRequest(String parEndpoint,
            Map<String, String> authorizationParameters, List<String> resources,
            ClientAuthentication clientAuthentication) {
        Objects.requireNonNull(parEndpoint, "parEndpoint must not be null");
        Objects.requireNonNull(authorizationParameters, "authorizationParameters must not be null");
        Objects.requireNonNull(resources, "resources must not be null");
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");

        HttpHandler handler = backChannel.validatedHandler(parEndpoint, FAILURE_CONTEXT, "pushed authorization request endpoint");

        Map<String, String> form = new HashMap<>(authorizationParameters);
        Map<String, String> headers = new HashMap<>();
        clientAuthentication.decorate(form, headers);

        HttpRequest.Builder requestBuilder = handler.requestBuilder()
                .setHeader(CONTENT_TYPE, FORM_URLENCODED)
                .POST(HttpRequest.BodyPublishers.ofString(FormEncoder.encode(form, PARAM_RESOURCE, resources)));
        headers.forEach(requestBuilder::setHeader);

        HttpClient client = backChannel.sharedClient(handler);
        try {
            HttpResponse<String> response = backChannel.send(client, requestBuilder.build(), FAILURE_CONTEXT);
            if (!HttpStatusFamily.isSuccess(response.statusCode())) {
                throw unsuccessfulResponseFailure(response);
            }
            if (!JsonResponseMediaType.isJson(response.headers())) {
                throw new TransportException("PAR endpoint response Content-Type is not application/json");
            }
            return parse(response.body());
        } catch (IOException e) {
            // Remote content: the sanitised replacement is logged and chained, never e itself (ADR-0022).
            IOException failure = BackChannelHttp.sanitised(e);
            LOGGER.debug(failure, "PAR request failed: %s", failure.getMessage());
            throw new TransportException("PAR request failed: " + failure.getMessage(), failure);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransportException("PAR request interrupted", e);
        }
    }

    /**
     * Classifies a non-success answer. Only the two refusals that tell the caller what to correct get a type
     * of their own: the client's authentication and a resource indicator. A PAR request presents no grant, so
     * the token endpoint's other codes have no meaning here.
     */
    private TransportException unsuccessfulResponseFailure(HttpResponse<String> response) {
        if (errorReader.clientAuthenticationFailed(response)) {
            return errorReader.clientAuthenticationRefusal(response);
        }
        if (errorReader.targetRefused(response)) {
            return errorReader.targetRefusal(response);
        }
        return new TransportException("PAR endpoint returned unexpected HTTP status " + response.statusCode());
    }

    // java:S2589 — body is non-null by every current caller/handler wiring, but the guard is kept
    // (consistent with the equivalent parse() entry guards in UserInfoClient / TokenEndpointClient) as
    // defensive resilience against a future change to the shared bounded body-handler.
    @SuppressWarnings("java:S2589")
    private ParResponse parse(String body) {
        if (body == null || body.isBlank()) {
            throw new TransportException("Empty PAR endpoint response");
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > limits.maxBodySize()) {
            throw new TransportException("PAR endpoint response exceeds maximum allowed size of "
                    + limits.maxBodySize() + " bytes (" + ProviderAnswerLimits.BODY_ORIGIN + ")");
        }
        if (limits.nestsTooDeep(bytes)) {
            throw new TransportException("PAR endpoint response " + limits.tooDeep());
        }
        try {
            limits.requireWellFormed(bytes);
            ParResponse parResponse = dslJson.deserialize(ParResponse.class, bytes, bytes.length);
            if (parResponse == null || parResponse.requestUri == null || parResponse.requestUri.isBlank()) {
                throw new TransportException("PAR endpoint response is missing the request_uri");
            }
            return parResponse;
        } catch (IOException | ArrayIndexOutOfBoundsException _) {
            // The catch also covers an ArrayIndexOutOfBoundsException, which is outside the library's
            // declared IOException contract. A body truncated inside a string escape is reported as a
            // ParsingException (an IOException). Both take the same TransportException, as in
            // OAuthErrorReader.deserialize.
            // The parser's message quotes the body around the place of the error: the failure carries a
            // fixed text and no parser exception.
            throw new TransportException("Failed to parse PAR endpoint response: " + limits.unreadable());
        }
    }

}
