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
package de.cuioss.sheriff.token.client.lifecycle;

import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.HttpStatusFamily;
import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.FormEncoder;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.client.internal.ProviderBinding;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Revokes a token at the RFC 7009 revocation endpoint over the authenticated back channel
 * ({@code CLIENT-22}).
 * <p>
 * A revocation POST carries the {@code token} and an optional {@code token_type_hint}, authenticated
 * with the configured {@link ClientAuthentication}. Per RFC 7009 §2.2 the AS returns {@code 200} for
 * a successful revocation <em>and</em> for a token it does not recognise, so any {@code 2xx} is
 * treated as success; a non-success status is a transport failure. The request goes through
 * {@code BackChannelHttp}, which applies the egress policy, the timeouts and the size bound of the answer.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7009">RFC 7009 - OAuth 2.0 Token Revocation</a>
 */
public class RevocationClient {

    private static final CuiLogger LOGGER = new CuiLogger(RevocationClient.class);

    private static final String CONTENT_TYPE = "Content-Type";
    private static final String FORM_URLENCODED = "application/x-www-form-urlencoded";
    private static final String PARAM_TOKEN = "token";
    private static final String PARAM_TOKEN_TYPE_HINT = "token_type_hint";
    private static final String FAILURE_CONTEXT = "Revocation request failed";

    private final ClientConfiguration configuration;
    private final BackChannelHttp backChannel;

    /**
     * @param configuration the client configuration carrying the TLS policy; must not be {@code null}
     */
    public RevocationClient(ClientConfiguration configuration) {
        this.configuration = Objects.requireNonNull(configuration, "configuration must not be null");
        this.backChannel = new BackChannelHttp(configuration, configuration.getBackChannelResponseMaxSize(),
                ProviderAnswerLimits.BODY_ORIGIN);
    }

    /**
     * Revokes a token at the revocation endpoint.
     *
     * @param revocationEndpoint   the absolute revocation endpoint URL (from discovery); must be TLS
     *                             unless {@link ClientConfiguration#allowInsecureHttp} is set
     * @param token                the token to revoke; must not be {@code null} or blank
     * @param tokenTypeHint        the RFC 7009 {@code token_type_hint} (e.g. {@code refresh_token}), or
     *                             {@code null} to omit it
     * @param clientAuthentication the client authentication strategy to present; must not be
     *                             {@code null}
     * @throws TransportException if the request fails or the response is not successful
     */
    public void revoke(String revocationEndpoint, String token, @Nullable String tokenTypeHint,
            ClientAuthentication clientAuthentication) {
        Objects.requireNonNull(revocationEndpoint, "revocationEndpoint must not be null");
        Objects.requireNonNull(token, "token must not be null");
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");
        if (token.isBlank()) {
            throw new IllegalArgumentException("token must not be blank");
        }

        HttpHandler handler = backChannel.validatedHandler(revocationEndpoint, FAILURE_CONTEXT, "revocation endpoint");

        Map<String, String> form = new HashMap<>();
        form.put(PARAM_TOKEN, token);
        if (tokenTypeHint != null && !tokenTypeHint.isBlank()) {
            form.put(PARAM_TOKEN_TYPE_HINT, tokenTypeHint);
        }
        Map<String, String> headers = new HashMap<>();
        clientAuthentication.decorate(form, headers);

        HttpRequest.Builder requestBuilder = handler.requestBuilder()
                .setHeader(CONTENT_TYPE, FORM_URLENCODED)
                .POST(HttpRequest.BodyPublishers.ofString(FormEncoder.encode(form)));
        headers.forEach(requestBuilder::setHeader);

        HttpClient client = backChannel.sharedClient(handler);
        try {
            HttpResponse<String> response = backChannel.send(client, requestBuilder.build(), FAILURE_CONTEXT);
            if (!HttpStatusFamily.isSuccess(response.statusCode())) {
                throw new TransportException(
                        "Revocation endpoint returned unexpected HTTP status " + response.statusCode());
            }
        } catch (IOException e) {
            // Remote content: the sanitised replacement is logged and chained, never e itself (ADR-0022).
            IOException failure = BackChannelHttp.sanitised(e);
            LOGGER.debug(failure, "Revocation request failed: %s", failure.getMessage());
            throw new TransportException("Revocation request failed: " + failure.getMessage(), failure);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransportException("Revocation request interrupted", e);
        }
    }

    /**
     * Revokes a token at the revocation endpoint the provider advertises, when it advertises one.
     * <p>
     * RFC 7009 revocation is optional for an authorization server: its discovery document may omit
     * {@code revocation_endpoint}. When {@link ProviderMetadata#getRevocationEndpoint()} is present this
     * method delegates to the overridable {@link #revoke(String, String, String, ClientAuthentication)}
     * and returns {@code true}; when it is absent nothing is sent and {@code false} is returned. The
     * delegation goes through the public, subclassable entry point rather than duplicating its transport
     * (ADR-0006), so a subclass that overrides {@code revoke} observes every revocation this method makes.
     * <p>
     * The arguments are checked up front, before the metadata is consulted, so the contract does not
     * depend on whether the provider advertises an endpoint. A document that names another issuer than
     * the configuration is refused next, also when it advertises no endpoint.
     *
     * @param metadata             the resolved provider metadata; must not be {@code null}
     * @param token                the token to revoke; must not be {@code null} or blank
     * @param tokenTypeHint        the RFC 7009 {@code token_type_hint} (e.g. {@code refresh_token}), or
     *                             {@code null} to omit it
     * @param clientAuthentication the client authentication strategy to present; must not be
     *                             {@code null}
     * @return {@code true} when a revocation endpoint is advertised and the revocation request was sent
     *         successfully, {@code false} when no revocation endpoint is advertised and nothing was sent
     * @throws TransportException if the request fails or the response is not successful, exactly as
     *                            {@link #revoke(String, String, String, ClientAuthentication)} throws
     * @throws de.cuioss.sheriff.token.commons.error.ClientProtocolException if {@code metadata} names
     *                            another issuer than the configuration; nothing is sent
     * @see <a href="https://www.rfc-editor.org/rfc/rfc7009">RFC 7009 - OAuth 2.0 Token Revocation</a>
     */
    public boolean revokeIfSupported(ProviderMetadata metadata, String token, @Nullable String tokenTypeHint,
            ClientAuthentication clientAuthentication) {
        Objects.requireNonNull(metadata, "metadata must not be null");
        Objects.requireNonNull(token, "token must not be null");
        Objects.requireNonNull(clientAuthentication, "clientAuthentication must not be null");
        if (token.isBlank()) {
            throw new IllegalArgumentException("token must not be blank");
        }

        // The token and the client credential go to the configured provider only (CLIENT-16).
        ProviderBinding.requireDocumentOf(configuration, metadata.issuer);
        Optional<String> revocationEndpoint = metadata.getRevocationEndpoint();
        if (revocationEndpoint.isEmpty()) {
            LOGGER.debug("Provider advertises no revocation endpoint; skipping RFC 7009 revocation");
            return false;
        }
        revoke(revocationEndpoint.get(), token, tokenTypeHint, clientAuthentication);
        return true;
    }

}
