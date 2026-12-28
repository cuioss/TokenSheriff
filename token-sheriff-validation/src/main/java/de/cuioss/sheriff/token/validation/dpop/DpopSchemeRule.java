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
package de.cuioss.sheriff.token.validation.dpop;

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.commons.http.BearerCredentials;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;

import java.util.Optional;

/**
 * Judges the authorization scheme an access token was presented with (RFC 9449 §7.1 and §7.2).
 * <p>
 * The scheme is read from the {@code Authorization} header of the {@link AccessTokenRequest}. It counts
 * only when the credentials of that header are the token under validation: a token the caller took from
 * another place, such as a cookie, has no scheme and is not judged by one. A request without headers has
 * no scheme either.
 * <p>
 * The rules:
 * <ul>
 *   <li>the {@code DPoP} scheme for an issuer without DPoP is refused, since nobody would check the
 *       proof;</li>
 *   <li>the {@code DPoP} scheme with a token that has no {@code cnf.jkt} is refused;</li>
 *   <li>the {@code Bearer} scheme with a token that has a {@code cnf.jkt} is refused for an issuer with
 *       DPoP: a resource that supports both schemes must not accept a bound token as a bearer token.</li>
 * </ul>
 * Every refusal counts {@link EventType#DPOP_SCHEME_MISMATCH}.
 *
 * @since 1.0
 */
public final class DpopSchemeRule {

    private static final CuiLogger LOGGER = new CuiLogger(DpopSchemeRule.class);

    static final String DPOP_NOT_CONFIGURED =
            "the DPoP scheme is used, but DPoP is not configured for the issuer of the token";

    static final String DPOP_SCHEME_WITHOUT_BINDING =
            "the DPoP scheme is used, but the access token has no cnf.jkt claim";

    static final String BOUND_TOKEN_AS_BEARER =
            "the access token is bound to a key (cnf.jkt) and must be sent with the DPoP scheme, not as Bearer";

    private DpopSchemeRule() {
        // utility class - never instantiated
    }

    /**
     * Reads the scheme the token of a request was presented with.
     *
     * @param request        the request under validation
     * @param rawAccessToken the access token under validation
     * @return the scheme, or empty when the {@code Authorization} header of the request does not carry
     *         this token with the {@code Bearer} or the {@code DPoP} scheme
     */
    public static Optional<BearerCredentials.Scheme> presentedScheme(AccessTokenRequest request,
            String rawAccessToken) {
        BearerCredentials.Result credentials = BearerCredentials.extractBearerOrDpop(request.httpHeaders());
        if (credentials.token().filter(rawAccessToken::equals).isEmpty()) {
            return Optional.empty();
        }
        return credentials.scheme();
    }

    /**
     * Refuses the {@code DPoP} scheme for an issuer that has no DPoP configured.
     *
     * @param request              the request under validation
     * @param rawAccessToken       the access token under validation
     * @param securityEventCounter counts the refusal
     * @throws TokenValidationException if the token was presented with the {@code DPoP} scheme
     */
    public static void refuseDpopSchemeWithoutDpop(AccessTokenRequest request, String rawAccessToken,
            SecurityEventCounter securityEventCounter) {
        if (presentedScheme(request, rawAccessToken).filter(BearerCredentials.Scheme.DPOP::equals).isPresent()) {
            refuse(DPOP_NOT_CONFIGURED, securityEventCounter);
        }
    }

    /**
     * Judges the scheme for an issuer with DPoP.
     *
     * @param request              the request under validation
     * @param rawAccessToken       the access token under validation
     * @param tokenIsBound         whether the access token carries a {@code cnf.jkt} claim
     * @param securityEventCounter counts the refusal
     * @throws TokenValidationException if the scheme does not fit the token
     */
    static void judge(AccessTokenRequest request, String rawAccessToken, boolean tokenIsBound,
            SecurityEventCounter securityEventCounter) {
        Optional<BearerCredentials.Scheme> scheme = presentedScheme(request, rawAccessToken);
        if (scheme.isEmpty()) {
            return;
        }
        if (scheme.get() == BearerCredentials.Scheme.DPOP && !tokenIsBound) {
            refuse(DPOP_SCHEME_WITHOUT_BINDING, securityEventCounter);
        }
        if (scheme.get() == BearerCredentials.Scheme.BEARER && tokenIsBound) {
            refuse(BOUND_TOKEN_AS_BEARER, securityEventCounter);
        }
    }

    private static void refuse(String reason, SecurityEventCounter securityEventCounter) {
        LOGGER.warn(JWTValidationLogMessages.WARN.DPOP_SCHEME_MISMATCH, reason);
        securityEventCounter.increment(EventType.DPOP_SCHEME_MISMATCH);
        throw new TokenValidationException(EventType.DPOP_SCHEME_MISMATCH,
                ErrorTextSanitizer.sanitize("Authorization scheme does not fit the access token: " + reason));
    }
}
