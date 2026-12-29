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

import com.dslplatform.json.DslJson;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.HttpStatusFamily;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.JsonResponseMediaType;
import de.cuioss.sheriff.token.client.internal.ProviderAnswerLimits;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Fetches the OpenID Connect userinfo document over the authenticated back channel and normalizes it
 * ({@code CLIENT-21}).
 * <p>
 * The client presents the validated access token as an RFC 6750 {@code Bearer} credential to the
 * userinfo endpoint over TLS and normalizes the JSON response into a {@link UserInfoResponse}. The
 * response is transport-authenticated only; its identity is never trusted until
 * {@link SubBindingValidator} binds the {@code sub} back to the validated ID token. The request goes
 * through {@code BackChannelHttp}, which applies the egress policy, the timeouts and the size bound of the
 * answer.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#UserInfo">OIDC Core §5.3</a>
 */
public class UserInfoClient {

    private static final CuiLogger LOGGER = new CuiLogger(UserInfoClient.class);

    private static final String AUTHORIZATION = "Authorization";
    private static final String ACCEPT = "Accept";
    private static final String APPLICATION_JWT = "application/jwt";
    private static final String ACCEPT_JSON_OR_JWT = JsonResponseMediaType.APPLICATION_JSON + ", " + APPLICATION_JWT;
    private static final String HTTP_GET = "GET";
    private static final String BEARER_SCHEME = "Bearer";
    private static final String FAILURE_CONTEXT = "userinfo request failed";

    /**
     * Validation seam for a signed userinfo response (OIDC Core §5.3.2,
     * {@code userinfo_signed_response_alg}, M3). The relying party supplies the implementation that
     * runs the signed JWT through the existing token-validation pipeline (signature via JWKS,
     * {@code iss}, {@code aud}) and returns the normalized claims. Keeping it a seam lets the transport
     * support the signed path without coupling to the validation module or changing the wiring of
     * callers that only ever see plain JSON userinfo.
     */
    @FunctionalInterface
    public interface SignedUserInfoValidator {

        /**
         * @param signedJwt the raw signed userinfo JWT (the response body); never {@code null} or blank
         * @return the validated, normalized userinfo claims
         */
        UserInfoResponse validate(String signedJwt);
    }

    private final ProviderAnswerLimits limits;
    private final DslJson<Object> dslJson;
    private final BackChannelHttp backChannel;

    /**
     * @param configuration the client configuration carrying the TLS policy; must not be {@code null}
     */
    public UserInfoClient(ClientConfiguration configuration) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        this.limits = ProviderAnswerLimits.of(configuration);
        this.dslJson = limits.dslJson();
        this.backChannel = new BackChannelHttp(configuration, limits.maxBodySize(),
                ProviderAnswerLimits.BODY_ORIGIN);
    }

    /**
     * Fetches the userinfo document, presenting the access token as a plain RFC 6750 {@code Bearer}
     * credential.
     *
     * @param userInfoEndpoint the absolute userinfo endpoint URL (from discovery); must be TLS unless
     *                         {@link ClientConfiguration#allowInsecureHttp} is set
     * @param accessToken      the validated access token to present as a Bearer credential; must not
     *                         be {@code null}
     * @return the normalized userinfo response
     * @throws TransportException if the request fails, the response is not successful, its
     *         {@code Content-Type} is not accepted (see
     *         {@link #fetchUserInfo(String, String, SenderConstraint, SignedUserInfoValidator)}), the
     *         body cannot be parsed, or the response omits the {@code sub}
     */
    public UserInfoResponse fetchUserInfo(String userInfoEndpoint, String accessToken) {
        return fetchUserInfo(userInfoEndpoint, accessToken, null);
    }

    /**
     * Fetches the userinfo document, presenting the access token under the scheme its sender-constraint
     * requires.
     * <p>
     * When {@code senderConstraint} is a DPoP constraint, the token is presented as an
     * {@code Authorization: DPoP <token>} credential (RFC 9449 §7.1) accompanied by a fresh
     * protected-resource DPoP proof whose {@code ath} claim binds the proof to this exact token
     * (RFC 9449 §4.3) and whose {@code htu} names the URL actually contacted — {@code userInfoEndpoint}
     * itself or, when {@link ClientConfiguration#backChannelOrigin} applied, its back-channel rewrite
     * (RFC 9449 §4.2). Otherwise — no constraint, or an mTLS constraint that binds at the TLS layer —
     * the token is presented as a plain {@code Bearer} credential.
     *
     * @param userInfoEndpoint the absolute userinfo endpoint URL (from discovery); must be TLS unless
     *                         {@link ClientConfiguration#allowInsecureHttp} is set
     * @param accessToken      the validated access token to present; must not be {@code null}
     * @param senderConstraint the DPoP/mTLS sender-constraint the token was bound under, or
     *                         {@code null} for a plain bearer token
     * @return the normalized userinfo response
     * @throws TransportException if the request fails, the response is not successful, its
     *         {@code Content-Type} is not accepted (see
     *         {@link #fetchUserInfo(String, String, SenderConstraint, SignedUserInfoValidator)}), the
     *         body cannot be parsed, or the response omits the {@code sub}
     */
    public UserInfoResponse fetchUserInfo(String userInfoEndpoint, String accessToken,
            @Nullable SenderConstraint senderConstraint) {
        return fetchUserInfo(userInfoEndpoint, accessToken, senderConstraint, null);
    }

    /**
     * Fetches the userinfo document, supporting both a plain JSON response and a signed JWT response
     * (OIDC Core §5.3.2, {@code userinfo_signed_response_alg}, M3).
     * <p>
     * The request advertises {@code Accept: application/json, application/jwt}, and the response is
     * accepted in exactly those two forms. When every {@code Content-Type} line carries
     * {@code application/json} the body is parsed as JSON. When every line carries
     * {@code application/jwt} the response is a signed JWT, and the body is validated through the
     * supplied {@code signedResponseValidator} — which runs it through the existing token-validation
     * pipeline — rather than parsed as JSON; a signed response with no validator supplied fails closed
     * rather than being mis-parsed. Parameters such as {@code charset} are allowed in either form.
     * Anything else — an absent {@code Content-Type}, another media type, a mix of the two, or a value
     * carrying {@code CR}, {@code LF} or {@code NUL} — is refused.
     *
     * @param userInfoEndpoint         the absolute userinfo endpoint URL (from discovery); must be TLS
     *                                 unless {@link ClientConfiguration#allowInsecureHttp} is set
     * @param accessToken              the validated access token to present; must not be {@code null}
     * @param senderConstraint         the DPoP/mTLS sender-constraint the token was bound under, or
     *                                 {@code null} for a plain bearer token
     * @param signedResponseValidator  the validator for a signed JWT userinfo response, or {@code null}
     *                                 when only a plain JSON response is expected
     * @return the normalized userinfo response
     * @throws TransportException if the request fails, the response is not successful, its
     *         {@code Content-Type} is neither form described above, the body cannot be parsed or
     *         validated, the response is a signed JWT but no validator was supplied, or the response
     *         omits the {@code sub}
     */
    public UserInfoResponse fetchUserInfo(String userInfoEndpoint, String accessToken,
            @Nullable SenderConstraint senderConstraint,
            @Nullable SignedUserInfoValidator signedResponseValidator) {
        Objects.requireNonNull(userInfoEndpoint, "userInfoEndpoint must not be null");
        Objects.requireNonNull(accessToken, "accessToken must not be null");

        HttpHandler handler = backChannel.validatedHandler(userInfoEndpoint, FAILURE_CONTEXT, "userinfo endpoint");

        HttpRequest.Builder requestBuilder = handler.requestBuilder()
                .setHeader(ACCEPT, ACCEPT_JSON_OR_JWT)
                .GET();
        authorize(requestBuilder, handler.getUri().toString(), accessToken, senderConstraint);
        HttpRequest request = requestBuilder.build();

        HttpClient client = backChannel.sharedClient(handler);
        try {
            HttpResponse<String> response = backChannel.send(client, request, FAILURE_CONTEXT);
            if (!HttpStatusFamily.isSuccess(response.statusCode())) {
                throw new TransportException(
                        "userinfo endpoint returned unexpected HTTP status " + response.statusCode());
            }
            return handleResponse(response, signedResponseValidator);
        } catch (IOException e) {
            // Remote content: the sanitised replacement is logged and chained, never e itself (ADR-0022).
            IOException failure = BackChannelHttp.sanitised(e);
            LOGGER.debug(failure, "userinfo request failed: %s", failure.getMessage());
            throw new TransportException("userinfo request failed: " + failure.getMessage(), failure);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransportException("userinfo request interrupted", e);
        }
    }

    private UserInfoResponse handleResponse(HttpResponse<String> response,
            @Nullable SignedUserInfoValidator signedResponseValidator) {
        if (JsonResponseMediaType.isJson(response.headers())) {
            return parse(response.body());
        }
        if (!JsonResponseMediaType.carriesOnly(response.headers(), APPLICATION_JWT)) {
            throw new TransportException(
                    "userinfo endpoint response Content-Type is neither application/json nor application/jwt");
        }
        if (signedResponseValidator == null) {
            throw new TransportException("userinfo endpoint returned a signed JWT "
                    + "(userinfo_signed_response_alg) but no signed-response validator is configured");
        }
        String body = response.body();
        if (body == null || body.isBlank()) {
            throw new TransportException("Empty userinfo endpoint response");
        }
        UserInfoResponse userInfo = signedResponseValidator.validate(body);
        // java:S2589 — the SignedUserInfoValidator functional interface and UserInfoResponse.sub are
        // declared non-null under @NullMarked, but a caller-supplied validator implementation can
        // still violate that contract; kept as a defensive guard against a misbehaving validator.
        @SuppressWarnings("java:S2589")
        boolean missingSub = userInfo == null || userInfo.sub == null || userInfo.sub.isBlank();
        if (missingSub) {
            throw new TransportException("signed userinfo response is missing the 'sub' claim");
        }
        return userInfo;
    }

    /**
     * Sets the {@code Authorization} header under the scheme the sender-constraint requires, and — for
     * a DPoP constraint — adds the accompanying {@code ath}-bound protected-resource proof header, whose
     * {@code htu} is {@code targetUri}: the URL actually contacted, after any back-channel mapping
     * (RFC 9449 §4.2).
     */
    private static void authorize(HttpRequest.Builder requestBuilder, String targetUri,
            String accessToken, @Nullable SenderConstraint senderConstraint) {
        String scheme = senderConstraint == null ? BEARER_SCHEME : senderConstraint.authorizationScheme();
        requestBuilder.setHeader(AUTHORIZATION, scheme + " " + accessToken);
        if (senderConstraint != null) {
            Map<String, String> proofHeaders = new HashMap<>();
            senderConstraint.applyProtectedResource(HTTP_GET, targetUri, accessToken, null, proofHeaders);
            proofHeaders.forEach(requestBuilder::setHeader);
        }
    }

    // java:S2589 — body is non-null by every current caller/handler wiring, but the guard is kept
    // (consistent with the equivalent parse() entry guards in ParClient / TokenEndpointClient) as
    // defensive resilience against a future change to the shared bounded body-handler.
    @SuppressWarnings("java:S2589")
    private UserInfoResponse parse(String body) {
        if (body == null || body.isBlank()) {
            throw new TransportException("Empty userinfo endpoint response");
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > limits.maxBodySize()) {
            throw new TransportException("userinfo endpoint response exceeds maximum allowed size of "
                    + limits.maxBodySize() + " bytes (" + ProviderAnswerLimits.BODY_ORIGIN + ")");
        }
        if (limits.nestsTooDeep(bytes)) {
            throw new TransportException("userinfo endpoint response " + limits.tooDeep());
        }
        try {
            limits.requireWellFormed(bytes);
            UserInfoResponse userInfo = dslJson.deserialize(UserInfoResponse.class, bytes, bytes.length);
            if (userInfo == null || userInfo.sub == null || userInfo.sub.isBlank()) {
                throw new TransportException("userinfo endpoint response is missing the 'sub' claim");
            }
            return userInfo;
        } catch (IOException | ArrayIndexOutOfBoundsException e) {
            // The catch also covers an ArrayIndexOutOfBoundsException, which is outside the library's
            // declared IOException contract. A body truncated inside a string escape is reported as a
            // ParsingException (an IOException). Both take the same TransportException, as in
            // OAuthErrorReader.deserialize.
            // The parser's message quotes the body around the place of the error: the failure carries a
            // fixed text and no parser exception.
            // The one reason that is told apart is the client's own: a 'sub' that is no JSON string. Its
            // constant text is used, not the message that carries it.
            String nonStringSub = UserInfoResponse.StrictSubjectConverter.NON_STRING_SUB_MESSAGE;
            String message = e.getMessage();
            String reason = message != null && message.startsWith(nonStringSub) ? nonStringSub : limits.unreadable();
            throw new TransportException("Failed to parse userinfo endpoint response: " + reason);
        }
    }
}
