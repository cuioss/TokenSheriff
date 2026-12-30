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
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.ChallengeLexer;
import de.cuioss.sheriff.token.client.internal.DpopNonceStore;
import de.cuioss.sheriff.token.client.internal.HeaderValues;
import de.cuioss.sheriff.token.client.internal.JsonResponseMediaType;
import de.cuioss.sheriff.token.client.internal.LogSanitizer;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
 * <p>
 * A userinfo endpoint can ask for a nonce in the DPoP proof (RFC 9449 section 9): it answers
 * {@code 401} with a {@code WWW-Authenticate} challenge of the {@code DPoP} scheme whose {@code error} is
 * {@code use_dpop_nonce}, and names the nonce in the {@code DPoP-Nonce} header. The client answers such a
 * challenge once, with a second request whose new proof carries the nonce; the answer to the second
 * request is final. The client keeps the last {@code DPoP-Nonce} each userinfo endpoint supplied, from
 * success and error answers alike, and sends it in the first proof of the next request to that endpoint
 * (RFC 9449 section 8.2). The nonces are kept in this instance, in memory, for at most
 * {@value DpopNonceStore#MAX_ENDPOINTS} endpoints; they are separate from the nonces of the token
 * endpoint, which {@code TokenEndpointClient} keeps.
 * <p>
 * Thread safe: an instance can be shared, and the kept nonces are guarded by the {@link DpopNonceStore}.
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
    private static final String WWW_AUTHENTICATE = "WWW-Authenticate";
    private static final String DPOP_NONCE_HEADER = "DPoP-Nonce";
    private static final String CHALLENGE_ERROR = "error";
    private static final String ERROR_USE_DPOP_NONCE = "use_dpop_nonce";
    private static final int HTTP_UNAUTHORIZED = 401;
    private static final String TOKEN_WITH_LINE_BREAK = "accessToken must not carry CR, LF or NUL";
    private static final String TOKEN_NO_HEADER_VALUE = "accessToken is not a valid HTTP header value";

    /** The most {@code WWW-Authenticate} field values of one answer that are read for a nonce challenge. */
    private static final int MAX_CHALLENGE_FIELD_VALUES = 16;

    /** The most challenges, of any scheme, in all field values of one answer. */
    private static final int MAX_CHALLENGES = 32;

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
    private final DpopNonceStore dpopNonces = new DpopNonceStore();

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
     *         body cannot be parsed, repeats a top-level member, or the response omits the {@code sub}
     * @throws IllegalArgumentException if {@code accessToken} is no HTTP header value (see
     *         {@link #fetchUserInfo(String, String, SenderConstraint, SignedUserInfoValidator)})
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
     * the token is presented as a plain {@code Bearer} credential. A DPoP nonce challenge of the endpoint
     * is answered once, as described on the class.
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
     *         body cannot be parsed, repeats a top-level member, or the response omits the {@code sub}
     * @throws IllegalArgumentException if {@code accessToken} is no HTTP header value, or is blank
     *         while {@code senderConstraint} is given (see
     *         {@link #fetchUserInfo(String, String, SenderConstraint, SignedUserInfoValidator)})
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
     * <p>
     * A plain JSON document is read strictly where identity is concerned and loosely where it is not: a
     * document that repeats a top-level member is refused, because which of the two values counts would
     * be the parser's choice, and so is a {@code sub} that is no JSON string. {@code email_verified} is
     * read as {@link UserInfoResponse#isEmailVerified()} describes, whatever its JSON type.
     * <p>
     * For a DPoP constraint, a {@code 401} answer that asks for a nonce is answered with one second
     * request, as described on the class. An endpoint that asks again gets no third request: the call
     * ends with the {@link TransportException} of the status. A nonce that
     * {@link DpopNonceStore#isEchoable(String)} refuses is never sent, and such an answer starts no
     * second request.
     * <p>
     * The access token is checked before anything is sent. One that carries {@code CR}, {@code LF} or
     * {@code NUL}, or that the HTTP client refuses as a header value for another reason (another control
     * character, a character above {@code U+00FF}), is refused with a fixed text: neither the message nor
     * a cause holds a part of the token.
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
     *         validated, a plain JSON body repeats a top-level member, the response is a signed JWT but
     *         no validator was supplied, or the response omits the {@code sub}
     * @throws IllegalArgumentException if {@code accessToken} is no HTTP header value as described
     *         above, or is blank while {@code senderConstraint} is given; no request is sent then
     */
    public UserInfoResponse fetchUserInfo(String userInfoEndpoint, String accessToken,
            @Nullable SenderConstraint senderConstraint,
            @Nullable SignedUserInfoValidator signedResponseValidator) {
        Objects.requireNonNull(userInfoEndpoint, "userInfoEndpoint must not be null");
        Objects.requireNonNull(accessToken, "accessToken must not be null");

        if (HeaderValues.containsLineBreakOrNul(accessToken)) {
            throw new IllegalArgumentException(TOKEN_WITH_LINE_BREAK);
        }

        HttpHandler handler = backChannel.validatedHandler(userInfoEndpoint, FAILURE_CONTEXT, "userinfo endpoint");
        HttpClient client = backChannel.sharedClient(handler);
        String targetUri = handler.getUri().toString();
        boolean dpop = senderConstraint != null && senderConstraint.method() == ConstraintBinding.Method.DPOP;
        Exchange exchange = new Exchange(handler, client, dpop ? targetUri : null);

        String keptNonce = dpop ? dpopNonces.lastNonce(targetUri).orElse(null) : null;
        HttpResponse<String> response = send(exchange, accessToken, senderConstraint, keptNonce);
        Optional<String> challengedNonce = dpop ? dpopNonceChallenge(response) : Optional.empty();
        if (challengedNonce.isPresent()) {
            // One retry (RFC 9449 section 9): the answer to it is final, whatever it is.
            response = send(exchange, accessToken, senderConstraint, challengedNonce.get());
        }
        if (!HttpStatusFamily.isSuccess(response.statusCode())) {
            throw new TransportException(
                    "userinfo endpoint returned unexpected HTTP status " + response.statusCode());
        }
        return handleResponse(response, signedResponseValidator);
    }

    /**
     * Where one call sends its requests.
     *
     * @param handler        the handler of the endpoint
     * @param client         the HTTP client
     * @param dpopNonceKey   the URL the DPoP nonces of the endpoint are kept under, or {@code null} for a
     *                       request without a DPoP proof
     */
    private record Exchange(HttpHandler handler, HttpClient client, @Nullable String dpopNonceKey) {
    }

    /**
     * Builds and sends one request with a new proof. The {@code DPoP-Nonce} of the answer to a DPoP
     * request is kept for the next request to that URL. A non-success answer to a request that carried a
     * nonce, which names no new one, makes the client forget that nonce. Both happen when the status and
     * the headers of the answer arrive, also for an answer whose body cannot be read.
     *
     * @param nonce the DPoP nonce the proof names, or {@code null} when the endpoint supplied none yet
     */
    private HttpResponse<String> send(Exchange exchange, String accessToken,
            @Nullable SenderConstraint senderConstraint, @Nullable String nonce) {
        HttpRequest.Builder requestBuilder = exchange.handler().requestBuilder()
                .setHeader(ACCEPT, ACCEPT_JSON_OR_JWT)
                .GET();
        authorize(requestBuilder, exchange.handler().getUri().toString(), accessToken, senderConstraint, nonce);
        HttpResponse.BodyHandler<String> boundedBody = backChannel.bodyHandler();
        try {
            return BackChannelHttp.exchange(exchange.client(), requestBuilder.build(), answer -> {
                keepOrForgetNonce(exchange.dpopNonceKey(), nonce, answer);
                return boundedBody.apply(answer);
            }, () -> new TransportException(FAILURE_CONTEXT + ": " + BackChannelHttp.MALFORMED_RESPONSE));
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

    /**
     * Brings the kept DPoP nonce of the contacted URL up to date from the status and the headers of an
     * answer, as {@code TokenEndpointClient} does for the token endpoint.
     *
     * @param nonceKey the URL the nonce is kept under, or {@code null} for a request without a DPoP proof
     * @param nonce    the nonce the proof of the request carried, or {@code null}
     * @param answer   the status and the headers of the answer
     */
    private void keepOrForgetNonce(@Nullable String nonceKey, @Nullable String nonce,
            HttpResponse.ResponseInfo answer) {
        if (nonceKey == null) {
            return;
        }
        Optional<String> supplied = answer.headers().firstValue(DPOP_NONCE_HEADER)
                .filter(DpopNonceStore::isEchoable);
        if (supplied.isPresent()) {
            dpopNonces.remember(nonceKey, supplied.get());
        } else if (nonce != null && !HttpStatusFamily.isSuccess(answer.statusCode())) {
            // Refused with this nonce and no new one named: sending it again would fail every request.
            dpopNonces.forget(nonceKey, nonce);
        }
    }

    /**
     * @return the {@code DPoP-Nonce} value when the answer to a DPoP request is a nonce challenge of a
     *         resource server (RFC 9449 section 9): the status {@code 401}, a {@code WWW-Authenticate}
     *         header that is read as a whole and holds a {@code DPoP} challenge whose {@code error} is
     *         {@code use_dpop_nonce}, and a nonce that {@link DpopNonceStore#isEchoable(String)} accepts.
     *         Otherwise empty: a {@code DPoP-Nonce} header on any other answer only names the next nonce
     */
    private static Optional<String> dpopNonceChallenge(HttpResponse<String> response) {
        if (response.statusCode() != HTTP_UNAUTHORIZED
                || !asksForNonce(response.headers().allValues(WWW_AUTHENTICATE))) {
            return Optional.empty();
        }
        return response.headers().firstValue(DPOP_NONCE_HEADER).filter(DpopNonceStore::isEchoable);
    }

    /**
     * Reads the field values with {@link ChallengeLexer}, under the limits the challenge parsers of the
     * {@code flow} package use. A field value the lexer refuses, too many field values or too many
     * challenges mean that the header is not acted on at all.
     */
    private static boolean asksForNonce(List<String> fieldValues) {
        if (fieldValues.size() > MAX_CHALLENGE_FIELD_VALUES) {
            return false;
        }
        boolean asks = false;
        int challengeCount = 0;
        for (String fieldValue : fieldValues) {
            Optional<ChallengeLexer.ChallengeList> lexed =
                    ChallengeLexer.parseChallenges(fieldValue, MAX_CHALLENGES - challengeCount);
            if (lexed.isEmpty()) {
                return false;
            }
            challengeCount += lexed.get().challengeCount();
            asks = asks || lexed.get().challenges().stream().anyMatch(UserInfoClient::isNonceChallenge);
        }
        return asks;
    }

    private static boolean isNonceChallenge(ChallengeLexer.Challenge challenge) {
        return ChallengeLexer.DPOP.equals(challenge.scheme())
                && ERROR_USE_DPOP_NONCE.equals(challenge.params().get(CHALLENGE_ERROR));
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
     * (RFC 9449 §4.2), and which names {@code nonce} when one is given.
     *
     * @throws IllegalArgumentException with a fixed text if the HTTP client refuses the header value
     */
    private static void authorize(HttpRequest.Builder requestBuilder, String targetUri,
            String accessToken, @Nullable SenderConstraint senderConstraint, @Nullable String nonce) {
        String scheme = senderConstraint == null ? BEARER_SCHEME : senderConstraint.authorizationScheme();
        try {
            requestBuilder.setHeader(AUTHORIZATION, scheme + " " + accessToken);
        } catch (IllegalArgumentException _) {
            // The message of the HTTP client quotes the whole header value, so it is not chained.
            throw new IllegalArgumentException(TOKEN_NO_HEADER_VALUE);
        }
        if (senderConstraint != null) {
            Map<String, String> proofHeaders = new HashMap<>();
            senderConstraint.applyProtectedResource(HTTP_GET, targetUri, accessToken, nonce, proofHeaders);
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
            Optional<String> duplicateMember = limits.duplicateTopLevelMember(bytes);
            if (duplicateMember.isPresent()) {
                // Which of two members counts is the parser's choice, so the document is refused. The
                // name is from the endpoint and is sanitised before it reaches the message (CWE-117).
                throw new TransportException("userinfo endpoint response repeats the top-level member '"
                        + LogSanitizer.sanitize(duplicateMember.get()) + "'");
            }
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
