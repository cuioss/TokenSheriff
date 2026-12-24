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
import de.cuioss.http.client.handler.HttpStatusFamily;
import de.cuioss.sheriff.token.client.internal.JsonResponseMediaType;
import de.cuioss.sheriff.token.client.internal.LogSanitizer;
import de.cuioss.sheriff.token.client.token.TokenErrorResponse;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

/**
 * Reads the RFC 6749 §5.2 error response of an authenticated back-channel endpoint and recognizes the two
 * refusals the token endpoint and the PAR endpoint share: a failed client authentication and a refused
 * RFC 8707 resource indicator. One implementation, so both endpoints answer the same error in the same way.
 *
 * @since 1.0
 */
final class OAuthErrorReader {

    private static final CuiLogger LOGGER = new CuiLogger(OAuthErrorReader.class);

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

    private final String endpoint;
    private final DslJson<Object> dslJson;
    private final int maxContentSize;

    /**
     * @param endpoint       what messages call the endpoint, at the start of a sentence
     * @param dslJson        the JSON reader of the client
     * @param maxContentSize the largest body that is read, in bytes
     */
    OAuthErrorReader(String endpoint, DslJson<Object> dslJson, int maxContentSize) {
        this.endpoint = endpoint;
        this.dslJson = dslJson;
        this.maxContentSize = maxContentSize;
    }

    /**
     * Builds the typed refusal for a failed client authentication. Status and fixed text only: no
     * AS-controlled value is interpolated (CWE-117).
     */
    ClientAuthenticationFailedException clientAuthenticationRefusal(HttpResponse<String> response) {
        return new ClientAuthenticationFailedException(endpoint + " refused the client authentication with HTTP "
                + response.statusCode() + " (RFC 6749 §5.2 'invalid_client')");
    }

    /**
     * Builds the typed refusal for an {@code invalid_target} answer (RFC 8707). Status and fixed text only
     * in the message (CWE-117); the error_description travels on the exception, sanitized by its
     * constructor (ADR-0022), never the raw body.
     */
    InvalidTargetException targetRefusal(HttpResponse<String> response) {
        return new InvalidTargetException(endpoint + " refused the requested resource with HTTP "
                + response.statusCode() + " (RFC 8707 'invalid_target')",
                InvalidTargetException.ERROR_CODE, errorDescription(response.body()));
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
     * other typed refusals — {@link TokenEndpointClient}'s credentialRejected, the scope and the resource refusal — and
     * otherwise ends as a plain {@link TransportException}.
     */
    boolean clientAuthenticationFailed(HttpResponse<String> response) {
        int status = response.statusCode();
        if (!HttpStatusFamily.isClientError(status)) {
            return false;
        }
        String code = errorCode(response);
        return ERROR_INVALID_CLIENT.equals(code)
                || (status == HTTP_UNAUTHORIZED && ERROR_UNAUTHORIZED_CLIENT.equals(code));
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
     * It is tested next to {@link TokenEndpointClient}'s scopeRefused, before the DPoP nonce retry
     * and again after it, so the refusal is never retried. The four allow-lists share no error code, so
     * none shadows another, and they share no implementation either: each predicate reads the error code
     * on its own.
     */
    boolean targetRefused(HttpResponse<String> response) {
        if (!HttpStatusFamily.isClientError(response.statusCode())) {
            return false;
        }
        return InvalidTargetException.ERROR_CODE.equals(errorCode(response));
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
    String errorCode(HttpResponse<String> response) {
        if (!JsonResponseMediaType.isJson(response.headers())) {
            LOGGER.debug("%s error response does not carry the application/json media type; "
                    + "treating its error code as unknown", endpoint);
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
                LOGGER.debug("%s error response repeats the top-level member '%s'; "
                        + "treating its error code as unknown", endpoint, LogSanitizer.sanitize(duplicateMember.get()));
                return null;
            }
            TokenErrorResponse errorResponse = deserialize(TokenErrorResponse.class, bytes);
            return errorResponse == null ? null : errorResponse.error;
        } catch (IOException e) {
            // The parse-error message can echo an AS-controlled JSON fragment; sanitize it (CWE-117)
            // before it reaches the log appender, matching the success-path parse() site.
            LOGGER.debug("Failed to parse the error response (%s): %s", endpoint,
                    LogSanitizer.sanitize(e.getMessage()));
            return null;
        }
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
    String errorDescription(String body) {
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
            LOGGER.debug("Failed to read the error_description (%s): %s", endpoint,
                    LogSanitizer.sanitize(e.getMessage()));
            return null;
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
    Optional<String> duplicateTopLevelMember(byte[] bytes) throws IOException {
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
    <T>
    T deserialize(Class<T> type, byte[] bytes) throws IOException {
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
