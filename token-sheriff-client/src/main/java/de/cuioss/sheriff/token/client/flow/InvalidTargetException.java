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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.error.TransportException;
import org.jspecify.annotations.Nullable;

import java.io.Serial;
import java.util.Objects;
import java.util.Optional;

/**
 * Signals that the authorization server refused a token request or a pushed authorization request because a requested RFC 8707
 * <em>resource indicator</em> is invalid, unknown or not permitted for this client — RFC 8707 §2
 * {@code invalid_target}.
 * <p>
 * <strong>The recognition rule is an allow-list of one exact shape.</strong> This type is raised for a
 * non-success response only when the status is a client error ({@code 4xx}) and the RFC 6749 §5.2 body
 * names exactly the error code {@code invalid_target}. Any {@code 5xx} even when it carries this code,
 * any otherwise unrecognised code, and an unparseable, absent, oversize or duplicate-member body, which
 * is an unknown and never a match, raise a plain {@link TransportException}. The codes with typed
 * mappings of their own keep them: {@code invalid_scope} raises {@link InvalidScopeException},
 * {@code invalid_grant} raises {@link CredentialRejectedException}, and the client-authentication
 * refusals ({@code invalid_client}, or {@code unauthorized_client} on HTTP {@code 401}) raise
 * {@link ClientAuthenticationFailedException}. Except for {@code invalid_scope}, which like this code
 * is recognised before the DPoP nonce retry, these are decided on the final answer, the one left after
 * any such retry.
 * <p>
 * <strong>It is never retried.</strong> The token endpoint client classifies this answer before the DPoP
 * {@code use_dpop_nonce} retry, exactly as it classifies {@code invalid_scope}: the answer depends on the
 * request rather than on network conditions, so repeating the same request will not change it.
 * <p>
 * It is <strong>not</strong> a redemption and it says nothing about the presented grant: the server
 * judged the requested resource before it applied any grant, so no new token was issued and the client
 * has no evidence that a refresh token presented with the request was rotated. The refusal does not show
 * that the presented token is still valid server-side. {@link RefreshFlow#classify(Throwable)} therefore
 * classifies this type as {@link RefreshFailureClassification.Kind#SCOPE_REFUSED} — the server judged
 * the request, not the credential: the session is kept, and no retry is owed.
 * <p>
 * It carries the parsed error code and the server's {@code error_description}, the latter only after
 * {@link ErrorTextSanitizer#sanitize(String)} neutralized it (ADR-0022); the raw response body is never
 * carried. The detail message is composed from the observed HTTP status and fixed text only, so no
 * authorization-server-controlled value is interpolated into it (CWE-117).
 * <p>
 * It is a {@link TransportException} (ADR-0006): a {@code catch (TransportException)} catches it and a
 * documented {@code @throws TransportException} covers it. A caller that needs the resource-refusal
 * distinction catches this narrower type.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc8707#section-2">RFC 8707 §2 - Resource Parameter</a>
 * @see <a href="https://www.rfc-editor.org/rfc/rfc6749#section-5.2">RFC 6749 §5.2 - Error Response</a>
 */
// java:S110 — the inheritance depth comes from the library's exception taxonomy (TransportException
// and its ancestors); this type adds exactly one level to it, exactly as InvalidScopeException does.
// The subtype relation is what makes this refusal a TransportException for every caller.
@SuppressWarnings("java:S110")
public class InvalidTargetException extends TransportException {

    @Serial
    private static final long serialVersionUID = 1L;

    /** The RFC 8707 error code this type is raised for. */
    public static final String ERROR_CODE = "invalid_target";

    private final String errorCode;

    @Nullable
    private final String errorDescription;

    /**
     * @param message          the caller-safe detail message; must be composed without interpolating any
     *                         authorization-server-controlled value
     * @param errorCode        the parsed RFC 6749 §5.2 error code; must not be {@code null}
     * @param errorDescription the server's {@code error_description}, or {@code null} when the response
     *                         carried none; it is sanitized here, so the raw value may be passed
     */
    public InvalidTargetException(String message, String errorCode, @Nullable String errorDescription) {
        super(message);
        this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
        this.errorDescription = ErrorTextSanitizer.sanitize(errorDescription);
    }

    /**
     * @return the parsed RFC 6749 §5.2 error code, {@value #ERROR_CODE} for every instance the engine
     *         raises
     */
    public String getErrorCode() {
        return errorCode;
    }

    /**
     * @return the server's {@code error_description}, sanitized against log injection and truncated to
     *         {@value ErrorTextSanitizer#MAX_LENGTH} characters, or empty when the response carried none
     */
    public Optional<String> getErrorDescription() {
        return Optional.ofNullable(errorDescription);
    }
}
