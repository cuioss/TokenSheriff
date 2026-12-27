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
package de.cuioss.sheriff.token.validation.pipeline.validator;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.JWTValidationLogMessages;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.tools.logging.CuiLogger;
import lombok.RequiredArgsConstructor;

/**
 * Refuses a logout token where an access token or an ID token is expected, also when its header names no
 * type.
 * <p>
 * OpenID Connect Back-Channel Logout 1.0, section 2.4, requires of a logout token an {@code events} claim
 * that is a JSON object with the member {@value #BACKCHANNEL_LOGOUT_EVENT}, and only recommends the type
 * {@code logout+jwt}. {@link TokenHeaderValidator} refuses the type; this validator refuses the member, so
 * a logout token typed {@code JWT} or without a {@code typ} header is no access token and no ID token
 * either. The claims of a logout token are otherwise those of an ID token of the same client.
 * <p>
 * The member is looked up by its name among the members of the JSON object, whatever its value; the claim
 * is never scanned as text. An {@code events} claim that is no JSON object, or that names other events
 * only, is no mark of a logout token and passes. The check runs on a token whose signature is verified, and
 * the signature-only entry does not run it: that entry is the one a logout token is validated through.
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @see <a href="https://openid.net/specs/openid-connect-backchannel-1_0.html#LogoutToken">OpenID Connect
 *      Back-Channel Logout 1.0 - 2.4. Logout Token</a>
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc8725#section-3.12">RFC 8725 - 3.12. Use Mutually
 *      Exclusive Validation Rules for Different Kinds of JWTs</a>
 */
@RequiredArgsConstructor
public class LogoutEventValidator {

    /** The member of the {@code events} claim that declares a JWT to be a logout token. */
    public static final String BACKCHANNEL_LOGOUT_EVENT = "http://schemas.openid.net/event/backchannel-logout";

    private static final CuiLogger LOGGER = new CuiLogger(LogoutEventValidator.class);

    private static final String EVENTS_CLAIM = "events";

    /** What the refusal names in place of a {@code typ}: the claim says the kind, not the header. */
    private static final String LOGOUT_TOKEN = "logout token (events claim)";

    private final SecurityEventCounter securityEventCounter;

    /**
     * Refuses a token whose {@code events} claim holds the member of a logout token.
     *
     * @param decodedJwt   the decoded token, its signature verified
     * @param expectedKind the kind of token the caller asked for
     * @throws TokenValidationException with {@link SecurityEventCounter.EventType#TOKEN_TYPE_MISMATCH} if
     *                                  the token is a logout token
     */
    public void validateNoLogoutEvent(DecodedJwt decodedJwt, TokenType expectedKind) {
        boolean logoutToken = decodedJwt.body().getMap(EVENTS_CLAIM)
                .filter(events -> events.containsKey(BACKCHANNEL_LOGOUT_EVENT))
                .isPresent();
        if (!logoutToken) {
            return;
        }
        String expected = labelOf(expectedKind);
        LOGGER.warn(JWTValidationLogMessages.WARN.TOKEN_TYPE_MISMATCH, LOGOUT_TOKEN, expected);
        securityEventCounter.increment(SecurityEventCounter.EventType.TOKEN_TYPE_MISMATCH);
        throw new TokenValidationException(SecurityEventCounter.EventType.TOKEN_TYPE_MISMATCH,
                "Token type '%s' does not match expected type '%s'".formatted(LOGOUT_TOKEN, expected));
    }

    /** The kind as {@link TokenHeaderValidator} names it in a refusal. */
    private static String labelOf(TokenType kind) {
        return switch (kind) {
            case ACCESS_TOKEN -> "access token";
            case ID_TOKEN -> "ID token";
            case REFRESH_TOKEN -> "refresh token";
        };
    }
}
