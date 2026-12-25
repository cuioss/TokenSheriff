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
package de.cuioss.sheriff.token.client.logout;

import de.cuioss.sheriff.token.validation.logout.LogoutTokenCheck;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidationResult;
import de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * Handles an OpenID Connect Back-Channel Logout 1.0 logout token ({@code CLIENT-35}).
 * <p>
 * {@link #handle(String)} validates the token once through the caller-built
 * {@link LogoutTokenValidator} and maps the outcome:
 * <ul>
 *   <li>an accepted token carrying a {@code sid} selects that one session of its issuer,
 *   {@link LogoutSessionSelector.BySession}, which also carries the token's {@code sub} when there is one</li>
 *   <li>an accepted token without a {@code sid} selects every session of its issuer and {@code sub},
 *   {@link LogoutSessionSelector.BySubject}</li>
 *   <li>a refused token passes the validator's {@link LogoutTokenCheck} through unchanged, with no
 *   selector</li>
 * </ul>
 * The validator owns the replay guard ({@code VALIDATION-10.5}); this handler adds no {@code jti} memory
 * and no capacity or window setting of its own. Receiving the logout request over HTTP and looking up and
 * ending the selected sessions stay with the caller. The handler does not log. A refusal carries only the
 * failed check; the selector of an accepted token carries its issuer and its {@code sid} or {@code sub}.
 * <p>
 * This class is thread-safe because the validator it holds is.
 *
 * @since 1.0
 * @see <a href="https://openid.net/specs/openid-connect-backchannel-1_0.html">Back-Channel Logout 1.0</a>
 */
public final class BackChannelLogoutHandler {

    private final LogoutTokenValidator validator;

    /**
     * Creates a handler.
     *
     * @param validator the validator that checks every logout token and owns the replay guard
     * @throws NullPointerException if {@code validator} is {@code null}
     */
    public BackChannelLogoutHandler(LogoutTokenValidator validator) {
        this.validator = Objects.requireNonNull(validator, "validator must not be null");
    }

    /**
     * Handles one raw logout token.
     *
     * @param rawLogoutToken the {@code logout_token} as received, may be {@code null} or blank (refused as
     *                       {@link LogoutTokenCheck#SIGNATURE})
     * @return the selected sessions, or the one check the token failed; never {@code null}
     */
    public BackChannelLogoutResult handle(@Nullable String rawLogoutToken) {
        LogoutTokenValidationResult result = validator.validate(rawLogoutToken);
        Optional<LogoutTokenCheck> failedCheck = result.getFailedCheck();
        if (failedCheck.isPresent()) {
            return BackChannelLogoutResult.refused(failedCheck.get());
        }
        // An accepted result always carries the issuer and at least one of sub and sid
        String issuer = result.getIssuer().orElseThrow();
        Optional<String> sessionId = result.getSessionId();
        LogoutSessionSelector selector = sessionId.isPresent()
                ? new LogoutSessionSelector.BySession(issuer, sessionId.get(), result.getSubject().orElse(null))
                : new LogoutSessionSelector.BySubject(issuer, result.getSubject().orElseThrow());
        return BackChannelLogoutResult.accepted(selector);
    }
}
