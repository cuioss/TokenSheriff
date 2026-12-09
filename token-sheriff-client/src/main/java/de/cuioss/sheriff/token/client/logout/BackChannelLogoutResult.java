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
import lombok.EqualsAndHashCode;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * The outcome of {@link BackChannelLogoutHandler#handle(String)} ({@code CLIENT-35}).
 * <p>
 * An accepted result carries the {@link LogoutSessionSelector} naming the sessions to end. A refused
 * result carries exactly the {@link LogoutTokenCheck} the
 * {@link de.cuioss.sheriff.token.validation.logout.LogoutTokenValidator} refused the token with,
 * unchanged, and no selector. {@link #toString()} names only the outcome, never a claim value.
 * <p>
 * This class is immutable and thread-safe.
 *
 * @since 1.0
 */
@EqualsAndHashCode
public final class BackChannelLogoutResult {

    private final @Nullable LogoutSessionSelector selector;
    private final @Nullable LogoutTokenCheck failedCheck;

    private BackChannelLogoutResult(@Nullable LogoutSessionSelector selector,
            @Nullable LogoutTokenCheck failedCheck) {
        this.selector = selector;
        this.failedCheck = failedCheck;
    }

    /**
     * Creates an accepted result.
     *
     * @param selector the sessions the logout token names
     * @return the accepted result
     */
    static BackChannelLogoutResult accepted(LogoutSessionSelector selector) {
        return new BackChannelLogoutResult(Objects.requireNonNull(selector, "selector must not be null"), null);
    }

    /**
     * Creates a refused result.
     *
     * @param failedCheck the check the logout token failed
     * @return the refused result
     */
    static BackChannelLogoutResult refused(LogoutTokenCheck failedCheck) {
        return new BackChannelLogoutResult(null,
                Objects.requireNonNull(failedCheck, "failedCheck must not be null"));
    }

    /**
     * @return {@code true} when the logout token was accepted and a selector is present
     */
    public boolean isAccepted() {
        return failedCheck == null;
    }

    /**
     * @return the sessions an accepted logout token names, empty for a refused token
     */
    public Optional<LogoutSessionSelector> getSelector() {
        return Optional.ofNullable(selector);
    }

    /**
     * @return the check a refused logout token failed, empty for an accepted token
     */
    public Optional<LogoutTokenCheck> getFailedCheck() {
        return Optional.ofNullable(failedCheck);
    }

    @Override
    public String toString() {
        return failedCheck == null
                ? "BackChannelLogoutResult(accepted)"
                : "BackChannelLogoutResult(refused=" + failedCheck + ")";
    }
}
