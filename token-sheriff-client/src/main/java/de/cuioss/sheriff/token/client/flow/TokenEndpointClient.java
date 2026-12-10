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
import com.dslplatform.json.JsonReader;
import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.http.client.handler.HttpStatusFamily;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.dpop.ConstraintBinding;
import de.cuioss.sheriff.token.client.dpop.SenderConstraint;
import de.cuioss.sheriff.token.client.internal.AccessTokenConfirmation;
import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.client.internal.FormEncoder;
import de.cuioss.sheriff.token.client.internal.HeaderValues;
import de.cuioss.sheriff.token.client.internal.JsonResponseMediaType;
import de.cuioss.sheriff.token.client.internal.LogSanitizer;
import de.cuioss.sheriff.token.client.token.TokenErrorResponse;
import de.cuioss.sheriff.token.client.token.TokenResponse;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

/**
 * Thin transport wrapper for the OAuth 2.0 back-channel token endpoint.
 * <p>
 * The client composes the commons-blessed cui-http {@link HttpHandler} (design fork 1) to perform
 * the authenticated, form-encoded {@code POST} to the token endpoint over TLS, then normalizes the
 * JSON response into a {@link TokenResponse}. It adds no transport hardening of its own — TLS/SSRF
 * posture is inherited from {@code HttpHandler}. Client authentication is decorated onto the request
 * by the caller (headers and/or form parameters); this class is auth-agnostic transport only.
 * <p>
 * <strong>A transport failure is never classified as a rejected credential, by construction rather
 * than by a guard.</strong> A connection failure, a DNS failure, an SSRF-blocked target or an interrupt
 * throws out of {@code BackChannelHttp.validatedHandler} or {@code send} before any {@link HttpResponse}
 * exists, so such a failure can never reach the status check below and can never be classified as a
 * rejected credential. Only a response the server actually produced is ever classified. Preserve that
 * ordering: a transient network fault reported as a dead credential is exactly the inversion the
 * classification exists to prevent.
 * <p>
 * That is not a guarantee that the server did nothing. A plain {@link TransportException} — a lost
 * response, a {@code 5xx} the server returned after processing the request, an unrecognized error — can
 * follow a refresh-token rotation, because a token request is a non-idempotent {@code POST}: the
 * server-side outcome is unknown. Only the typed pre-redemption refusals ({@link InvalidScopeException},
 * {@link InvalidTargetException}, {@link ClientAuthenticationFailedException},
 * {@link CredentialRejectedException}) carry the server's answer that it did not redeem the grant.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public class TokenEndpointClient {

    private static final CuiLogger LOGGER = new CuiLogger(TokenEndpointClient.class);

    private static final String CONTENT_TYPE = "Content-Type";
    private static final String FORM_URLENCODED = "application/x-www-form-urlencoded";
    private static final String HTTP_POST = "POST";
    private static final String DPOP_NONCE_HEADER = "DPoP-Nonce";
    private static final String FAILURE_CONTEXT = "Token endpoint request failed";
    private static final String PARAM_RESOURCE = "resource";

    /** Marker for "no status line was received", outside every HTTP status family. */
    private static final int NO_STATUS = -1;

    /**
     * The single RFC 6749 §5.2 error code this client treats as the authorization server declaring the
     * presented credential dead. It is an allow-list of one: see {@link #credentialRejected}.
     */
    private static final String ERROR_INVALID_GRANT = "invalid_grant";

    /** The RFC 6749 §5.2 error code for a failed client authentication: see {@link #clientAuthenticationFailed}. */
    private static final String ERROR_INVALID_CLIENT = "invalid_client";

    /**
     * The error code Keycloak pairs with HTTP 401 for a wrong client secret; recognized as a failed client
     * authentication on {@value #HTTP_UNAUTHORIZED} only: see {@link #clientAuthenticationFailed}.
     */
    private static final String ERROR_UNAUTHORIZED_CLIENT = "unauthorized_client";

    private static final int HTTP_UNAUTHORIZED = 401;

    /** The RFC 6749 §5.2 member carrying the server's human-readable refusal text. */
    private static final String MEMBER_ERROR_DESCRIPTION = "error_description";

    private final DslJson<Object> dslJson;
    private final int maxContentSize;
    private final BackChannelHttp backChannel;
    private final Function<HttpHandler, HttpClient> clientSource;

    /**
     * @param configuration the client configuration carrying the TLS policy; must not be {@code null}
     */
    public TokenEndpointClient(ClientConfiguration configuration) {
        this(configuration, null);
    }

    /**
     * Creates a client whose token requests are sent through the {@link HttpClient} that
     * {@code clientSource} returns for the validated endpoint handler. The public constructor passes no
     * source, which selects the back-channel helper's shared, per-scheme client.
     *
     * @param configuration the client configuration carrying the TLS policy; must not be {@code null}
     * @param clientSource  the source of the {@link HttpClient} a token request is sent through, given the
     *                      validated endpoint handler, or {@code null} for the shared back-channel client
     */
    TokenEndpointClient(ClientConfiguration configuration,
            @Nullable Function<HttpHandler, HttpClient> clientSource) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        ParserConfig parserConfig = ParserConfig.builder().build();
        this.dslJson = parserConfig.getDslJson();
        this.maxContentSize = parserConfig.getMaxPayloadSize();
        this.backChannel = new BackChannelHttp(configuration, maxContentSize,
                BackChannelHttp.FIXED_PARSER_CONFIG_ORIGIN);
        this.clientSource = clientSource == null ? backChannel::sharedClient : clientSource;
    }

    /**
     * Performs a form-encoded {@code POST} to the token endpoint with no sender-constraint and
     * normalizes the response.
     *
     * @param tokenEndpoint    the absolute token endpoint URL (from discovery); must be TLS unless
     *                         {@link ClientConfiguration#allowInsecureHttp} is set
     * @param formParameters   the form-encoded request body parameters (e.g. {@code grant_type})
     * @param requestHeaders   additional request headers (e.g. an {@code Authorization} header)
     * @return the normalized token response
     * @throws TransportException if the request fails or the response is not successful; the
     *         {@link CredentialRejectedException} subtype when the authorization server declared the
     *         presented credential invalid, the {@link ClientAuthenticationFailedException} subtype when
     *         it refused the client's own authentication, the {@link InvalidScopeException} subtype when
     *         it refused the requested scope, the {@link InvalidTargetException} subtype when it refused a
     *         requested resource indicator, and the {@link RedeemedResponseException} subtype when the
     *         response was successful but its body could not be parsed — see
     *         {@link #requestToken(String, Map, Map, SenderConstraint)}
     * @throws IllegalArgumentException if the HTTP client refuses the request before sending it — a
     *         request header the JDK client does not permit, for example; nothing is sent, and the
     *         exception is the caller's programming fault, not a transport failure
     */
    public TokenResponse requestToken(String tokenEndpoint,
            Map<String, String> formParameters,
            Map<String, String> requestHeaders) {
        return requestToken(tokenEndpoint, formParameters, requestHeaders, null);
    }

    /**
     * Performs a form-encoded {@code POST} to the token endpoint, attaching a DPoP proof when a
     * sender-constraint is supplied, and normalizes the response.
     * <p>
     * When {@code senderConstraint} is a DPoP constraint, a proof is generated and added as the
     * {@code DPoP} header. The proof's {@code htu} names the target URI of the request (RFC 9449 §4.2):
     * the URL actually contacted, which is {@code tokenEndpoint} itself or, when
     * {@link ClientConfiguration#backChannelOrigin} applied, its back-channel rewrite. If the
     * authorization server rejects the first attempt with a {@code use_dpop_nonce} challenge — a
     * non-success status carrying a {@code DPoP-Nonce} response header (RFC 9449 §8) — the nonce is
     * echoed into a fresh proof and the request is retried once, rather than surfacing the recoverable
     * challenge as an opaque transport failure. An {@code invalid_scope} or {@code invalid_target} answer
     * is terminal and is never retried with a nonce, whatever headers it carries. mTLS constraints add no header (the binding is
     * transport-level) and never trigger a nonce retry.
     *
     * @param tokenEndpoint    the absolute token endpoint URL (from discovery); must be TLS unless
     *                         {@link ClientConfiguration#allowInsecureHttp} is set
     * @param formParameters   the form-encoded request body parameters (e.g. {@code grant_type})
     * @param requestHeaders   additional request headers (e.g. an {@code Authorization} header)
     * @param senderConstraint the DPoP/mTLS sender-constraint to apply, or {@code null} for a plain
     *                         bearer-token request
     * @return the normalized token response
     * @throws TransportException if the request fails or the response is not successful (after a
     *         nonce retry where applicable). The {@link RedeemedResponseException} subtype described
     *         below means the grant was redeemed. A plain {@link TransportException} makes no claim
     *         about the server-side outcome: a lost response or a {@code 5xx} can follow a
     *         refresh-token rotation, so the grant may or may not have been consumed. Only the four
     *         typed refusals {@link InvalidScopeException}, {@link InvalidTargetException},
     *         {@link ClientAuthenticationFailedException} and {@link CredentialRejectedException}
     *         guarantee that the server did not redeem the grant. Five narrower subtypes carry the
     *         distinctions a caller may need to
     *         act on: {@link InvalidScopeException} when the non-success status is a {@code 4xx} whose
     *         RFC 6749 §5.2 body names exactly {@code invalid_scope}, so the server refused the requested
     *         scope before applying any grant and repeating the request will not change the answer — any
     *         {@code 5xx} carrying that code stays a plain {@link TransportException};
     *         {@link InvalidTargetException} when the non-success status is a {@code 4xx} whose
     *         RFC 6749 §5.2 body names exactly the RFC 8707 code {@code invalid_target}, so the server
     *         refused a requested resource indicator before applying any grant; like
     *         {@code invalid_scope} it is classified before the nonce retry and never retried, and any
     *         {@code 5xx} carrying that code stays a plain {@link TransportException};
     *         {@link ClientAuthenticationFailedException} when the non-success status is
     *         a {@code 4xx} whose RFC 6749 §5.2 body names {@code invalid_client}, or exactly
     *         {@code 401} with {@code unauthorized_client} (Keycloak's wrong-secret answer), so the
     *         server refused the client before processing the grant — {@code unauthorized_client} on
     *         any other status, and any {@code 5xx}, stay a plain {@link TransportException};
     *         {@link CredentialRejectedException} when the non-success status is a
     *         {@code 4xx} whose RFC 6749 §5.2 body names {@code invalid_grant}, so the server declared
     *         the presented credential dead without redeeming it; and
     *         {@link RedeemedResponseException} when the body cannot be parsed <em>after</em> a success
     *         status, because by then the server has already redeemed the grant. A success body whose
     *         top-level JSON object repeats a member name is likewise a {@link RedeemedResponseException}:
     *         neither the first nor the last occurrence is accepted. A body that cannot be read at all
     *         after a success status line — one larger than the payload bound, for example — is a
     *         {@link RedeemedResponseException} too, never a pre-redemption failure. Under a DPoP
     *         {@code senderConstraint} a {@link RedeemedResponseException} is also raised when the
     *         issued token is not bound to the proof key: the {@code token_type} is not {@code DPoP}
     *         (a {@code Bearer} downgrade), or the access token is a JWT whose {@code cnf.jkt} is absent
     *         or differs from the proof-key thumbprint, or whose {@code cnf} claim is not an object
     *         carrying a string {@code jkt}. A body the JSON library cannot read — including one
     *         truncated inside a string escape — never escapes as an unchecked exception: after a
     *         success status it is a {@link RedeemedResponseException}, and as a non-success error
     *         body it is an unknown error code, so the failure is a plain {@link TransportException}
     *         and never a {@link CredentialRejectedException}, {@link ClientAuthenticationFailedException},
     *         {@link InvalidScopeException} or {@link InvalidTargetException}. A non-success error body whose top-level JSON object
     *         repeats a member name is likewise an unknown error code, never any of those subtypes.
     *         A response whose {@code Content-Type} lines do not all carry {@code application/json}
     *         (parameters such as {@code charset} allowed) is never parsed as JSON: after a success
     *         status it is a {@link RedeemedResponseException}, and as a non-success error body it is
     *         an unknown error code, so the failure is a plain {@link TransportException}
     * @throws IllegalArgumentException if the HTTP client refuses the request before sending it — a
     *         request header the JDK client does not permit, for example; nothing is sent, and the
     *         exception is the caller's programming fault, not a transport failure
     */
    public TokenResponse requestToken(String tokenEndpoint,
            Map<String, String> formParameters,
            Map<String, String> requestHeaders,
            @Nullable SenderConstraint senderConstraint) {
        return requestToken(tokenEndpoint, formParameters, List.of(), requestHeaders, senderConstraint);
    }

    /**
     * Performs a form-encoded {@code POST} to the token endpoint that names RFC 8707 resource indicators,
     * attaching a DPoP proof when a sender-constraint is supplied, and normalizes the response.
     * <p>
     * The body carries the form parameters exactly as
     * {@link #requestToken(String, Map, Map, SenderConstraint)} sends them, followed by one
     * {@code resource} parameter per entry, in list order. The body is encoded once and reused unchanged
     * for a DPoP {@code use_dpop_nonce} retry. Response handling, the nonce retry and every exception are
     * exactly those of the four-argument form, which delegates here with an empty list.
     * <p>
     * The flows of this engine call this overload only when a resource list is present, so an override
     * of the four-argument method is not reached by a resource-bearing request.
     *
     * @param tokenEndpoint    the absolute token endpoint URL (from discovery); must be TLS unless
     *                         {@link ClientConfiguration#allowInsecureHttp} is set
     * @param formParameters   the single-valued form-encoded request body parameters
     * @param resources        the already validated resource indicators, in request order; must not be
     *                         {@code null}, may be empty
     * @param requestHeaders   additional request headers (e.g. an {@code Authorization} header)
     * @param senderConstraint the DPoP/mTLS sender-constraint to apply, or {@code null} for a plain
     *                         bearer-token request
     * @return the normalized token response
     * @throws TransportException       as {@link #requestToken(String, Map, Map, SenderConstraint)}
     * @throws IllegalArgumentException as {@link #requestToken(String, Map, Map, SenderConstraint)}
     * @since 1.0
     */
    public TokenResponse requestToken(String tokenEndpoint,
            Map<String, String> formParameters,
            List<String> resources,
            Map<String, String> requestHeaders,
            @Nullable SenderConstraint senderConstraint) {
        Objects.requireNonNull(tokenEndpoint, "tokenEndpoint must not be null");
        Objects.requireNonNull(formParameters, "formParameters must not be null");
        Objects.requireNonNull(resources, "resources must not be null");
        Objects.requireNonNull(requestHeaders, "requestHeaders must not be null");

        HttpHandler handler = backChannel.validatedHandler(tokenEndpoint, FAILURE_CONTEXT);
        HttpClient client = clientSource.apply(handler);
        String body = FormEncoder.encode(formParameters, PARAM_RESOURCE, resources);
        String targetUri = handler.getUri().toString();

        HttpResponse<String> response = send(handler, client, body,
                proofHeaders(targetUri, requestHeaders, senderConstraint, null));
        if (!HttpStatusFamily.isSuccess(response.statusCode())) {
            // An invalid_scope or invalid_target answer is terminal and is classified before any nonce
            // retry: the nonce retry exists for use_dpop_nonce only, and retrying a request refusal could
            // turn it into a transport failure of the retry, which would be reported as PRE_REDEMPTION.
            if (scopeRefused(response)) {
                throw scopeRefusal(response);
            }
            if (targetRefused(response)) {
                throw targetRefusal(response);
            }
            Optional<String> nonce = dpopNonceChallenge(response, senderConstraint);
            if (nonce.isPresent()) {
                response = send(handler, client, body,
                        proofHeaders(targetUri, requestHeaders, senderConstraint, nonce.get()));
            }
        }
        if (!HttpStatusFamily.isSuccess(response.statusCode())) {
            throw unsuccessfulResponseFailure(response);
        }
        if (!JsonResponseMediaType.isJson(response.headers())) {
            // After a success status the grant is already redeemed: post-redemption failure.
            throw new RedeemedResponseException(
                    "Token endpoint response Content-Type is not application/json");
        }
        TokenResponse tokenResponse = parse(response.body());
        verifySenderConstraint(tokenResponse, senderConstraint);
        return tokenResponse;
    }

    /**
     * Classifies the final non-success response — the one left after any DPoP nonce retry — and returns
     * the failure the caller throws. The checks run in a fixed order: a failed client authentication, a
     * rejected credential, a refused scope, a refused resource indicator, and otherwise a plain
     * {@link TransportException}. Every message carries the observed status and fixed text only: no
     * AS-controlled value is interpolated into it (CWE-117).
     *
     * @param response the non-success response to classify
     * @return the exception that reports the response; never {@code null}
     */
    private TransportException unsuccessfulResponseFailure(HttpResponse<String> response) {
        if (clientAuthenticationFailed(response)) {
            // Status and fixed text only, exactly as below: no AS-controlled value is interpolated
            // (CWE-117).
            return new ClientAuthenticationFailedException(
                    "Token endpoint refused the client authentication with HTTP "
                            + response.statusCode() + " (RFC 6749 §5.2 'invalid_client')");
        }
        if (credentialRejected(response)) {
            // The detail message is composed from the observed status and fixed text only: no part
            // of the AS-controlled error body is interpolated into it (CWE-117), which is what
            // keeps this exception free of AS-controlled state.
            return new CredentialRejectedException(
                    "Token endpoint rejected the presented credential with HTTP "
                            + response.statusCode() + " (RFC 6749 §5.2 'invalid_grant')");
        }
        if (scopeRefused(response)) {
            return scopeRefusal(response);
        }
        if (targetRefused(response)) {
            return targetRefusal(response);
        }
        return new TransportException(
                "Token endpoint returned unexpected HTTP status " + response.statusCode());
    }

    /**
     * Builds the typed refusal for an {@code invalid_scope} answer. Status and fixed text only in the
     * message (CWE-117); the error_description travels on the exception, sanitized by its constructor
     * (ADR-0022), never the raw body.
     */
    private InvalidScopeException scopeRefusal(HttpResponse<String> response) {
        return new InvalidScopeException(
                "Token endpoint refused the requested scope with HTTP "
                        + response.statusCode() + " (RFC 6749 §5.2 'invalid_scope')",
                InvalidScopeException.ERROR_CODE, errorDescription(response.body()));
    }

    /**
     * Builds the typed refusal for an {@code invalid_target} answer (RFC 8707). Status and fixed text only
     * in the message (CWE-117); the error_description travels on the exception, sanitized by its
     * constructor (ADR-0022), never the raw body.
     */
    private InvalidTargetException targetRefusal(HttpResponse<String> response) {
        return new InvalidTargetException(
                "Token endpoint refused the requested resource with HTTP "
                        + response.statusCode() + " (RFC 8707 'invalid_target')",
                InvalidTargetException.ERROR_CODE, errorDescription(response.body()));
    }

    /**
     * Verifies that a token issued under a DPoP sender-constraint is actually bound to the proof key
     * (RFC 9449 §5 and §6.1). mTLS constraints and unconstrained requests are not checked here: an
     * mTLS-bound token is presented as {@code Bearer} and its certificate binding is transport-level.
     * <p>
     * Under a DPoP constraint two conditions must hold, and either failure is fatal:
     * <ol>
     *   <li>the {@code token_type} is {@code DPoP} (case-insensitive) — a {@code Bearer} token issued in
     *       answer to a DPoP-proofed request is a downgrade to an unbound token;</li>
     *   <li>when the access token decodes as a compact JWS whose payload is a JSON object, its
     *       {@code cnf.jkt} is present and equals the proof-key thumbprint recorded in the constraint's
     *       binding — a JWT without {@code cnf.jkt}, or whose {@code cnf} is not an object or whose
     *       {@code jkt} is not a string, is not bound to the proof key, and one with a different
     *       {@code jkt} is bound to somebody else's key.</li>
     * </ol>
     * An access token that does not decode as a JWS whose payload is a JSON object (an opaque reference
     * token, a JWE, a malformed value) skips only the {@code cnf.jkt} comparison; the {@code token_type}
     * condition still applies. The check runs after a success status, so the grant is already redeemed and every
     * rejection is a {@link RedeemedResponseException}. Exception messages carry fixed text plus
     * sanitized (CWE-117) authorization-server values only.
     */
    private void verifySenderConstraint(TokenResponse tokenResponse, @Nullable SenderConstraint senderConstraint) {
        if (senderConstraint == null || senderConstraint.method() != ConstraintBinding.Method.DPOP) {
            return;
        }
        if (!TokenResponse.TOKEN_TYPE_DPOP.equalsIgnoreCase(tokenResponse.tokenType)) {
            throw new RedeemedResponseException(
                    "Token endpoint issued token_type '" + LogSanitizer.sanitize(tokenResponse.tokenType)
                            + "' in answer to a DPoP-constrained request; expected 'DPoP'");
        }
        Optional<byte[]> payload = jwtPayload(tokenResponse.accessToken);
        if (payload.isEmpty()) {
            return;
        }
        String expectedJkt = senderConstraint.binding().confirmation();
        Optional<String> issuedJkt = readConfirmation(payload.get()).getJkt();
        if (issuedJkt.isEmpty()) {
            throw new RedeemedResponseException(
                    "Token endpoint issued a DPoP JWT access token without a cnf.jkt binding");
        }
        if (!expectedJkt.equals(issuedJkt.get())) {
            throw new RedeemedResponseException(
                    "Token endpoint issued a DPoP JWT access token bound to cnf.jkt '"
                            + LogSanitizer.sanitize(issuedJkt.get())
                            + "', which does not match the DPoP proof-key thumbprint");
        }
    }

    /**
     * Decides whether the access token is a parseable JWT: a compact JWS (exactly three dot-separated
     * parts) whose payload part is non-empty base64url that decodes to a syntactically valid JSON
     * object. This is a decode-only step for the issuance-time binding check — the token's signature
     * and claims are never validated here, and the probe reads no member of the object.
     * <p>
     * No size guard is applied to the decoded payload: {@link #parse(String)} already rejects any
     * response body larger than the configured payload bound, the access token is a substring of that
     * body, and base64url decoding shrinks its input, so the decoded payload is always within the bound.
     *
     * @return the decoded payload bytes when the access token is a JWT, or empty when it is not (an
     *         opaque token, a JWE, a value with the wrong part count, an empty or non-base64url payload
     *         part, or a payload that is not a JSON object) — only then is the {@code cnf.jkt}
     *         comparison skipped
     */
    private Optional<byte[]> jwtPayload(String accessToken) {
        String[] parts = accessToken.split("\\.", -1);
        if (parts.length != 3 || parts[1].isEmpty()) {
            return Optional.empty();
        }
        byte[] payload;
        try {
            payload = Base64.getUrlDecoder().decode(parts[1]);
        } catch (IllegalArgumentException e) {
            LOGGER.debug("Access token payload is not base64url; skipping the cnf.jkt comparison");
            return Optional.empty();
        }
        try {
            if (deserialize(AccessTokenConfirmation.JsonObjectProbe.class, payload) == null) {
                LOGGER.debug("Access token payload is JSON null; skipping the cnf.jkt comparison");
                return Optional.empty();
            }
        } catch (IOException e) {
            LOGGER.debug("Access token payload is not a JSON object; skipping the cnf.jkt comparison: %s",
                    LogSanitizer.sanitize(e.getMessage()));
            return Optional.empty();
        }
        return Optional.of(payload);
    }

    /**
     * Reads the {@code cnf} claim of a payload {@link #jwtPayload(String)} already established to be a
     * JSON object. The read is strict: the access token is known to be a JWT, so a {@code cnf} that is
     * not an object, or a {@code jkt} that is not a string, is an unbound token and fails closed — it
     * never degrades into the "not a JWT" skip.
     *
     * @return the confirmation view; its {@code jkt} is empty when {@code cnf} or {@code cnf.jkt} is
     *         absent or {@code null}
     * @throws RedeemedResponseException when {@code cnf} cannot be read as an object carrying a string
     *         {@code jkt}
     */
    private AccessTokenConfirmation readConfirmation(byte[] payload) {
        try {
            AccessTokenConfirmation confirmation = deserialize(AccessTokenConfirmation.class, payload);
            return confirmation == null ? new AccessTokenConfirmation() : confirmation;
        } catch (IOException e) {
            LOGGER.debug("Access token cnf claim is malformed: %s", LogSanitizer.sanitize(e.getMessage()));
            throw new RedeemedResponseException(
                    "Token endpoint issued a DPoP JWT access token whose cnf claim is not an object with a string jkt",
                    e);
        }
    }

    /**
     * Whether the authorization server attributed this refusal to the presented credential itself.
     * <p>
     * The predicate is an <strong>allow-list of exactly one error code</strong>: the status is a client
     * error ({@code 4xx}) AND the body parses as an RFC 6749 §5.2 error response AND its {@code error}
     * member is exactly {@value #ERROR_INVALID_GRANT}. Everything else — an unparseable body, an absent
     * body, a body with no {@code error} member, an oversize body, an unrecognized code, and any
     * {@code 5xx} even when it carries an {@code invalid_grant} body — answers {@code false} and is
     * reported as an ordinary transport failure.
     * <p>
     * The asymmetry is deliberate and the fail-safe direction is to preserve the session. Reporting a
     * transient fault as a dead credential destroys a working session; reporting a dead credential as a
     * transient fault merely delays the discovery until the next refresh. A {@code 5xx} is the server
     * saying it failed, not that this credential is bad, so the {@code error} body it happens to carry
     * is not evidence about the credential.
     * <p>
     * It is evaluated after {@link #clientAuthenticationFailed}: a failed client authentication is
     * reported as {@link ClientAuthenticationFailedException}, which says nothing about the presented
     * grant, and the allow-lists of the two — and of {@link #scopeRefused} and {@link #targetRefused},
     * evaluated after both — share no error code, so none ever shadows another.
     */
    private boolean credentialRejected(HttpResponse<String> response) {
        if (!HttpStatusFamily.isClientError(response.statusCode())) {
            return false;
        }
        return ERROR_INVALID_GRANT.equals(errorCode(response));
    }

    /**
     * Whether the authorization server refused the client's own authentication, as opposed to the grant.
     * <p>
     * The predicate is an <strong>allow-list of exact shapes</strong>: the status is a client error
     * ({@code 4xx}) and the RFC 6749 §5.2 {@code error} member is exactly {@value #ERROR_INVALID_CLIENT};
     * or the status is exactly {@value #HTTP_UNAUTHORIZED} and the {@code error} member is exactly
     * {@value #ERROR_UNAUTHORIZED_CLIENT} — Keycloak's answer to a wrong client secret. Everything else
     * answers {@code false}: {@code unauthorized_client} on any other status (a {@code 403} is an
     * authenticated client refused a grant type), any {@code 5xx} whatever its body, and every body
     * {@link #errorCode} reports as unknown. A refusal answering {@code false} here falls through to the
     * other typed refusals — {@link #credentialRejected}, the scope and the resource refusal — and
     * otherwise ends as a plain {@link TransportException}.
     */
    private boolean clientAuthenticationFailed(HttpResponse<String> response) {
        int status = response.statusCode();
        if (!HttpStatusFamily.isClientError(status)) {
            return false;
        }
        String code = errorCode(response);
        return ERROR_INVALID_CLIENT.equals(code)
                || (status == HTTP_UNAUTHORIZED && ERROR_UNAUTHORIZED_CLIENT.equals(code));
    }

    /**
     * Whether the authorization server refused the requested scope rather than the client or the grant.
     * <p>
     * The predicate is an <strong>allow-list of exactly one error code</strong>: the status is a client
     * error ({@code 4xx}) and the RFC 6749 §5.2 {@code error} member is exactly
     * {@value InvalidScopeException#ERROR_CODE}. Any {@code 5xx} whatever its body, any other code, and
     * every body {@link #errorCode} reports as unknown answer {@code false}. A response answering
     * {@code false} here is not thereby a plain {@link TransportException}: another code keeps its own
     * typed mapping, and only an otherwise unrecognised code ends as a plain {@link TransportException}.
     * The four allow-lists — this one, {@link #targetRefused},
     * {@link #clientAuthenticationFailed} and {@link #credentialRejected} — share no error code, so none
     * shadows another, and they share no implementation either: each predicate reads the error code on
     * its own.
     */
    private boolean scopeRefused(HttpResponse<String> response) {
        if (!HttpStatusFamily.isClientError(response.statusCode())) {
            return false;
        }
        return InvalidScopeException.ERROR_CODE.equals(errorCode(response));
    }

    /**
     * Whether the authorization server refused a requested RFC 8707 resource indicator rather than the
     * client, the grant or the scope.
     * <p>
     * The predicate is an <strong>allow-list of exactly one error code</strong>: the status is a client
     * error ({@code 4xx}) and the RFC 6749 §5.2 {@code error} member is exactly
     * {@value InvalidTargetException#ERROR_CODE}. Any {@code 5xx} whatever its body, any other code, and
     * every body {@link #errorCode} reports as unknown answer {@code false}. A response answering
     * {@code false} here is not thereby a plain {@link TransportException}: another code keeps its own
     * typed mapping, and only an otherwise unrecognised code ends as a plain {@link TransportException}.
     * It is tested next to {@link #scopeRefused}, before the DPoP nonce retry
     * and again after it, so the refusal is never retried. The four allow-lists share no error code, so
     * none shadows another, and they share no implementation either: each predicate reads the error code
     * on its own.
     */
    private boolean targetRefused(HttpResponse<String> response) {
        if (!HttpStatusFamily.isClientError(response.statusCode())) {
            return false;
        }
        return InvalidTargetException.ERROR_CODE.equals(errorCode(response));
    }

    /**
     * Reads the {@code error_description} member of an error body {@link #errorCode} has already
     * recognized — so the body is present, within the payload bound, parseable and free of repeated
     * top-level members. Only the top level is walked, and every other value is skipped without being
     * materialized.
     *
     * @return the raw description, or {@code null} when the member is absent, JSON {@code null}, not a
     *         string, or the body cannot be walked; the caller hands it to
     *         {@link InvalidScopeException} or {@link InvalidTargetException}, which sanitizes it
     */
    @Nullable
    private String errorDescription(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        try {
            JsonReader<Object> reader = dslJson.newReader(bytes, bytes.length);
            if (reader.getNextToken() != '{' || reader.getNextToken() == '}') {
                return null;
            }
            while (true) {
                String name = reader.readKey();
                if (MEMBER_ERROR_DESCRIPTION.equals(name)) {
                    return reader.last() == '"' ? reader.readString() : null;
                }
                if (reader.skip() != ',') {
                    return null;
                }
                reader.getNextToken();
            }
        } catch (IOException | ArrayIndexOutOfBoundsException e) {
            // The catch also covers an ArrayIndexOutOfBoundsException, which is outside the library's
            // declared IOException contract. A body truncated inside a string escape is reported as a
            // ParsingException (an IOException). The description is optional, so an unreadable one is
            // dropped; the message can echo an AS-controlled fragment, so it is sanitized (CWE-117).
            LOGGER.debug("Failed to read the token endpoint error_description: %s",
                    LogSanitizer.sanitize(e.getMessage()));
            return null;
        }
    }

    /**
     * @return the RFC 6749 §5.2 {@code error} code of an error response, or {@code null} when the
     *         response does not carry the {@code application/json} media type (see
     *         {@link JsonResponseMediaType}), or its body is absent, blank, larger than the configured
     *         payload bound, unparseable, repeats a top-level member name, or carries no {@code error}
     *         member. Every one of those is an "unknown", never a match — the allow-list above only
     *         ever fires on a positively recognized code. A repeated member (for example two
     *         {@code error} members) leaves the effective value to the parser's first-wins or last-wins
     *         choice, so the body is ambiguous and is not read as any code
     */
    @Nullable
    private String errorCode(HttpResponse<String> response) {
        if (!JsonResponseMediaType.isJson(response.headers())) {
            LOGGER.debug("Token endpoint error response does not carry the application/json media type; "
                    + "treating its error code as unknown");
            return null;
        }
        String body = response.body();
        if (body == null || body.isBlank()) {
            return null;
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxContentSize) {
            return null;
        }
        try {
            Optional<String> duplicateMember = duplicateTopLevelMember(bytes);
            if (duplicateMember.isPresent()) {
                // The member name is AS-controlled, so sanitize it (CWE-117) before it reaches the log.
                LOGGER.debug("Token endpoint error response repeats the top-level member '%s'; "
                        + "treating its error code as unknown", LogSanitizer.sanitize(duplicateMember.get()));
                return null;
            }
            TokenErrorResponse errorResponse = deserialize(TokenErrorResponse.class, bytes);
            return errorResponse == null ? null : errorResponse.error;
        } catch (IOException e) {
            // The parse-error message can echo an AS-controlled JSON fragment; sanitize it (CWE-117)
            // before it reaches the log appender, matching the success-path parse() site.
            LOGGER.debug("Failed to parse token endpoint error response: %s",
                    LogSanitizer.sanitize(e.getMessage()));
            return null;
        }
    }

    /**
     * Composes the request headers for one attempt: the caller-supplied headers plus, when a DPoP
     * constraint is present, a fresh single-use {@code DPoP} proof whose {@code htu} is
     * {@code targetUri}, the URL actually contacted (optionally echoing a challenged {@code nonce}). A
     * fresh map is returned per attempt so the caller's header map is never mutated and each retry
     * carries its own single-use proof.
     */
    private static Map<String, String> proofHeaders(String targetUri, Map<String, String> requestHeaders,
            @Nullable SenderConstraint senderConstraint, @Nullable String nonce) {
        Map<String, String> headers = new HashMap<>(requestHeaders);
        if (senderConstraint != null) {
            senderConstraint.apply(HTTP_POST, targetUri, nonce, headers);
        }
        return headers;
    }

    /**
     * @return the {@code DPoP-Nonce} value when the failed response is a recoverable
     *         {@code use_dpop_nonce} challenge against a DPoP constraint, otherwise empty. A nonce
     *         carrying {@code CR}, {@code LF} or {@code NUL} is no challenge: it is never echoed, no
     *         retry is made, and the refusal stays the original non-success status
     */
    private static Optional<String> dpopNonceChallenge(HttpResponse<String> response,
            @Nullable SenderConstraint senderConstraint) {
        if (senderConstraint == null || senderConstraint.method() != ConstraintBinding.Method.DPOP) {
            return Optional.empty();
        }
        return response.headers().firstValue(DPOP_NONCE_HEADER)
                .filter(nonce -> !nonce.isBlank())
                .filter(nonce -> !HeaderValues.containsLineBreakOrNul(nonce));
    }

    /**
     * Sends one token request with the bounded body handler, recording the status line the handler sees.
     * <p>
     * The exchange runs through {@link BackChannelHttp#exchange}, which tells request-side from
     * response-side faults by the {@link HttpClient#sendAsync} contract. A failure of the exchange that
     * {@link BackChannelHttp#isMalformedFraming(Throwable)} recognises is the malformed-response failure
     * ({@link BackChannelHttp#MALFORMED_RESPONSE}):
     * a {@link RedeemedResponseException} when the body handler recorded a success status, otherwise a
     * pre-redemption {@link TransportException} — including a {@code 204} whose {@code Content-Length} the
     * JDK refuses before any body handler runs. Every other {@link IOException} of the exchange — a cancelled
     * exchange, a body past the payload bound, and a response-side runtime failure or a checked or nested
     * cause, each of which the exchange maps to an {@link IOException} with the fixed text
     * {@code "the HTTP exchange failed"} and no chained cause — is a {@link RedeemedResponseException}
     * after a recorded success status and a pre-redemption {@link TransportException} otherwise, so no raw
     * runtime exception leaves this method after the grant was redeemed. A request timeout that ends the
     * wait before the response headers arrive leaves no status recorded, so it is a pre-redemption
     * {@link TransportException}. On JDK 21 and 25 the request timeout was observed not to bound a body
     * that stalls after the response headers; on JDK 27 it was observed to, so such a call ends with the
     * request-timeout failure or with the JDK's own {@code IOException} for the body it cut short. Either
     * outcome follows a recorded status and is classified like any other {@link IOException} of the body
     * read. An
     * {@link IllegalArgumentException} for a request the client refuses before sending is a request-side
     * fault: it is not caught here and reaches the caller of {@code requestToken} as thrown.
     * </p>
     *
     * @throws IllegalArgumentException if the HTTP client refuses the request before sending it
     */
    private HttpResponse<String> send(HttpHandler handler, HttpClient client, String body,
            Map<String, String> requestHeaders) {
        HttpRequest.Builder requestBuilder = handler.requestBuilder()
                .setHeader(CONTENT_TYPE, FORM_URLENCODED)
                .POST(HttpRequest.BodyPublishers.ofString(body));
        requestHeaders.forEach(requestBuilder::setHeader);
        HttpResponse.BodyHandler<String> boundedBody = backChannel.bodyHandler();
        AtomicInteger observedStatus = new AtomicInteger(NO_STATUS);
        try {
            return BackChannelHttp.exchange(client, requestBuilder.build(), responseInfo -> {
                observedStatus.set(responseInfo.statusCode());
                return boundedBody.apply(responseInfo);
            }, () -> malformedResponse(observedStatus.get()));
        } catch (IOException e) {
            LOGGER.debug(e, "Token endpoint request failed: %s", e.getMessage());
            if (HttpStatusFamily.isSuccess(observedStatus.get())) {
                // The status line was a success before the body read failed (for example a body past
                // the payload bound): the server has already redeemed the grant, so this is a
                // post-redemption failure, never a pre-redemption one.
                throw new RedeemedResponseException("Token endpoint response body could not be read after HTTP "
                        + observedStatus.get() + ": " + e.getMessage(), e);
            }
            throw new TransportException("Token endpoint request failed: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new TransportException("Token endpoint request interrupted", e);
        }
    }

    /**
     * Builds the failure for a response the JDK client refused as malformed, such as a
     * {@code Content-Length} that is not a number; the JDK's exception carries the raw header value and is
     * neither chained nor reused (CWE-117, CWE-532). Only a success status the body handler actually saw
     * proves the grant redeemed; for a {@code 204} or other no-body reply the JDK refuses the header before
     * any body handler runs, so the status is never observed and the failure is a pre-redemption one.
     */
    private static TransportException malformedResponse(int observedStatus) {
        LOGGER.debug("Token endpoint response refused by the HTTP client as malformed");
        if (HttpStatusFamily.isSuccess(observedStatus)) {
            return new RedeemedResponseException("Token endpoint response body could not be read after HTTP "
                    + observedStatus + ": " + BackChannelHttp.MALFORMED_RESPONSE);
        }
        return new TransportException("Token endpoint request failed: " + BackChannelHttp.MALFORMED_RESPONSE);
    }

    // Every branch below runs only after HttpStatusFamily.isSuccess(...) held for the response, so the
    // authorization server has already accepted the request and consumed the presented grant. Each
    // therefore raises RedeemedResponseException — a TransportException subtype, caught by any catch
    // block for TransportException and covered by a documented @throws clause for it — which is
    // what lets a caller that must fail closed tell a post-redemption failure from a pre-redemption one.
    //
    // java:S2589 — body is non-null by every current caller/handler wiring, but the guard is kept
    // (consistent with the equivalent parse() entry guards in UserInfoClient / ParClient) as
    // defensive resilience against a future change to the shared bounded body-handler.
    @SuppressWarnings("java:S2589")
    private TokenResponse parse(String body) {
        if (body == null || body.isBlank()) {
            throw new RedeemedResponseException("Empty token endpoint response");
        }
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > maxContentSize) {
            throw new RedeemedResponseException("Token endpoint response exceeds maximum allowed size of "
                    + maxContentSize + " bytes (" + BackChannelHttp.FIXED_PARSER_CONFIG_ORIGIN + ")");
        }
        try {
            Optional<String> duplicateMember = duplicateTopLevelMember(bytes);
            if (duplicateMember.isPresent()) {
                // A repeated member leaves the effective value to the parser's last-wins or first-wins
                // choice, so neither copy is trustworthy: refuse the body. The member name is
                // AS-controlled, so sanitize it (CWE-117) before it reaches the exception message.
                throw new RedeemedResponseException("Token endpoint response repeats the top-level member '"
                        + LogSanitizer.sanitize(duplicateMember.get()) + "'");
            }
            TokenResponse tokenResponse = deserialize(TokenResponse.class, bytes);
            if (tokenResponse == null || tokenResponse.accessToken == null) {
                throw new RedeemedResponseException("Token endpoint response is missing the access_token");
            }
            if (!tokenResponse.hasRecognizedTokenType()) {
                // RFC 6749 §5.1 makes token_type REQUIRED; a missing or unrecognized type must not be
                // silently consumed as Bearer. tokenType is AS-controlled, so sanitize it (CWE-117)
                // before it reaches the exception message on a plain-text appender path.
                throw new RedeemedResponseException("Token endpoint response has an unsupported token_type: "
                        + LogSanitizer.sanitize(tokenResponse.tokenType));
            }
            return tokenResponse;
        } catch (IOException e) {
            // The parse-error message can echo an AS-controlled JSON fragment; sanitize it (CWE-117)
            // before it reaches the log appender or the exception message, matching the token_type site.
            String sanitizedError = LogSanitizer.sanitize(e.getMessage());
            LOGGER.debug("Failed to parse token endpoint response: %s", sanitizedError);
            throw new RedeemedResponseException("Failed to parse token endpoint response: " + sanitizedError, e);
        }
    }

    /**
     * Walks the member names of the top-level JSON object, skipping every value without materializing
     * it, and reports the first name that occurs twice. Only the top level is inspected: nested objects
     * are skipped as values. A body whose top level is not an object is left to the deserializer, which
     * already rejects it.
     * <p>
     * The caller has already bounded {@code bytes} by the configured payload size, so the walk is a
     * bounded second pass. Input the reader cannot walk — including input the library signals with an
     * unchecked exception — is reported as an {@link IOException}, so it takes the caller's existing
     * parse-failure path.
     *
     * @return the first repeated top-level member name, or empty when every name is unique
     * @throws IOException when the top-level object cannot be walked
     */
    private Optional<String> duplicateTopLevelMember(byte[] bytes) throws IOException {
        try {
            JsonReader<Object> reader = dslJson.newReader(bytes, bytes.length);
            if (reader.getNextToken() != '{' || reader.getNextToken() == '}') {
                return Optional.empty();
            }
            Set<String> names = new HashSet<>();
            while (true) {
                String name = reader.readKey();
                if (!names.add(name)) {
                    return Optional.of(name);
                }
                byte next = reader.skip();
                if (next == '}') {
                    return Optional.empty();
                }
                if (next != ',') {
                    throw new IOException("Expecting ',' or '}' after a top-level member value");
                }
                reader.getNextToken();
            }
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            // Same deliberate broad catch as deserialize(): the reader signals some unreadable input with
            // unchecked exceptions outside its contract.
            throw new IOException("Unreadable JSON (" + e.getClass().getSimpleName() + ")", e);
        }
    }

    /**
     * The single JSON deserialize seam for every authorization-server-controlled payload this client
     * reads. The JSON library can signal malformed input with an unchecked exception outside its
     * declared {@link IOException} contract, so the read is also guarded against it. Such an exception
     * is folded into the {@link IOException} every call site already handles, so an unreadable payload
     * always takes the site's parse-failure path and never escapes the documented
     * {@link TransportException} / {@link RedeemedResponseException} contract after the grant was
     * redeemed. A body truncated inside a string escape is reported by the library as a
     * {@code ParsingException}, which already is an {@link IOException}. The fold changes no acceptance
     * decision: input the library reads is returned unchanged. The wrapping message is fixed text only;
     * the cause is attached.
     *
     * @return the deserialized value, or {@code null} when the payload is the JSON literal {@code null}
     * @throws IOException when the payload cannot be read as {@code type}, whether the library signalled
     *         that with a parse error or with an unchecked exception
     */
    @Nullable
    private <T> T deserialize(Class<T> type, byte[] bytes) throws IOException {
        try {
            return dslJson.deserialize(type, bytes, bytes.length);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException e) {
            // Deliberate broad catch: the JSON library can signal a payload it cannot read with an
            // unchecked exception outside its declared IOException contract, so no specific type can be
            // named without leaving a hole. A body cut off inside a string escape is reported as a
            // ParsingException (an IOException).
            throw new IOException("Unreadable JSON (" + e.getClass().getSimpleName() + ")", e);
        }
    }

}
