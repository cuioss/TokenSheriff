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
package de.cuioss.sheriff.token.bff.quarkus.config;

import de.cuioss.sheriff.token.client.pending.PendingAuthorizationLimits;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionInfoClaimFilter;
import de.cuioss.sheriff.token.session.SessionStepUpLimits;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The checked configuration of the BFF extension ({@code BFF-8}): what
 * {@link BffConfigMapper#map} read from the {@code sheriff.bff.*} keys, with every limit already inside the
 * range its owner allows.
 *
 * @param paths             where the endpoints are served
 * @param sessionCookie     the name and {@code SameSite} attribute of the session cookie
 * @param limits            the limits of the session store, the pending-login store and the step-up
 * @param flow              the defaults of the authorization-code flow ({@code BFF-3})
 * @param logout            what the two logout endpoints need
 * @param sessionInfoClaims the allowlist and default view the session-info view filters by
 *                          ({@code SESSION-10}); the extension holds no second filter
 * @param csrf              what the anti-CSRF check of unsafe requests runs on ({@code BFF-4})
 * @since 1.0
 */
public record BffSettings(Paths paths, SessionCookie sessionCookie, Limits limits, Flow flow, Logout logout,
SessionInfoClaimFilter sessionInfoClaims, Csrf csrf) {

    /**
     * @throws NullPointerException if a component is {@code null}
     */
    public BffSettings {
        Objects.requireNonNull(paths, "paths must not be null");
        Objects.requireNonNull(sessionCookie, "sessionCookie must not be null");
        Objects.requireNonNull(limits, "limits must not be null");
        Objects.requireNonNull(flow, "flow must not be null");
        Objects.requireNonNull(logout, "logout must not be null");
        Objects.requireNonNull(sessionInfoClaims, "sessionInfoClaims must not be null");
        Objects.requireNonNull(csrf, "csrf must not be null");
    }

    /**
     * Whether the callback answers with a page that navigates on instead of completing the login or the
     * step-up itself: a {@code SameSite=Strict} cookie is not sent on the request the identity provider's
     * redirect causes, so the page lets the browser make a same-site request, which carries the cookie
     * (ADR-0033 Q4).
     *
     * @return {@code true} for {@code SameSite=Strict}
     */
    public boolean navigatesByPage() {
        return sessionCookie.sameSite() == ServerSessionCookieBinding.SameSite.STRICT;
    }

    /**
     * How the authorization request reaches the identity provider.
     *
     * @since 1.0
     */
    public enum ParMode {

        /** Pushed when the provider advertises a pushed-authorization-request endpoint, else by redirect. */
        AUTO,

        /** Always pushed; a provider without the endpoint fails the login. */
        REQUIRED,

        /** Never pushed. */
        DISABLED
    }

    /**
     * Where the endpoints are served, each an absolute path without a trailing slash.
     *
     * @param root        the path the login, callback, logout and step-up endpoints live under
     * @param sessionInfo the path of the session-info endpoint
     * @param servesStepUp whether the step-up is switched on, so that its two paths are served
     * @param servesBackChannelLogout whether the back-channel logout is switched on, so that its path is served
     * @since 1.0
     */
    public record Paths(String root, String sessionInfo, boolean servesStepUp, boolean servesBackChannelLogout) {

        /**
         * @return the paths under {@link #root}: every endpoint the extension can register but the
         *         session-info endpoint, whose path is configured on its own and must be none of these
         */
        public List<String> flowEndpoints() {
            return List.of(login(), loginReturn(), callback(), logout(), backChannelLogout(), stepUp(),
                    stepUpReturn());
        }

        /**
         * @return the paths the extension serves in this configuration: the session-info endpoint and the
         *         {@link #flowEndpoints} without those of a feature that is switched off, which are the
         *         application's
         */
        public List<String> served() {
            List<String> served = new ArrayList<>(servedForGet());
            served.addAll(servedForEveryMethod());
            return List.copyOf(served);
        }

        /** @return those of the {@link #served served} paths the extension answers for {@code GET} only */
        public List<String> servedForGet() {
            return servesStepUp
                    ? List.of(login(), loginReturn(), callback(), sessionInfo, stepUp(), stepUpReturn())
                    : List.of(login(), loginReturn(), callback(), sessionInfo);
        }

        /**
         * @return those of the {@link #served served} paths whose endpoint answers every method, and refuses all
         *         but {@code POST}
         */
        public List<String> servedForEveryMethod() {
            return servesBackChannelLogout ? List.of(logout(), backChannelLogout()) : List.of(logout());
        }

        /**
         * @param path a request's path, relative to where the application's routes are mounted
         * @return whether the path is one the extension {@link #served serves}, with or without a slash at its
         *         end, as the router matches them. The identity filter leaves these alone
         */
        public boolean isOwn(String path) {
            return served().contains(withoutTrailingSlash(path));
        }

        private static String withoutTrailingSlash(String path) {
            return path.length() > 1 && path.endsWith("/") ? path.substring(0, path.length() - 1) : path;
        }

        /**
         * @param path a request's path, relative to where the application's routes are mounted
         * @return whether the endpoint at the path decides about an unsafe request itself: the logout, which
         *         runs the anti-CSRF check on every request, and the check's two exceptions, the
         *         authorization callback and the back-channel logout receiver ({@code BFF-4}). While the
         *         back-channel logout is switched off its path is the application's, and checked
         */
        public boolean checksCrossSiteItself(String path) {
            String exact = withoutTrailingSlash(path);
            return logout().equals(exact) || callback().equals(exact)
                    || servesBackChannelLogout && backChannelLogout().equals(exact);
        }

        /** @return the path a login starts at */
        public String login() {
            return root + "/login";
        }

        /** @return the path the navigation page of a {@code SameSite=Strict} login callback leads to */
        public String loginReturn() {
            return root + "/login/return";
        }

        /** @return the path the identity provider redirects back to, for a login and for a step-up */
        public String callback() {
            return root + "/callback";
        }

        /** @return the path of the RP-initiated logout */
        public String logout() {
            return root + "/logout";
        }

        /** @return the path the identity provider posts a logout token to */
        public String backChannelLogout() {
            return root + "/backchannel-logout";
        }

        /** @return the path a step-up starts at */
        public String stepUp() {
            return root + "/step-up";
        }

        /** @return the path the navigation page of a {@code SameSite=Strict} step-up return leads to */
        public String stepUpReturn() {
            return root + "/step-up/return";
        }
    }

    /**
     * What the anti-CSRF check runs on ({@code BFF-4}). The check itself has no switch.
     *
     * @param trustedOrigins the origins an {@code Origin} header may name, each in its serialized form
     *                       ({@code scheme://host[:port]}, lower case, no default port); the origin of the
     *                       client's redirect URI is always among them
     * @param token          whether an unsafe request of a session must also carry the anti-CSRF token
     * @since 1.0
     */
    public record Csrf(Set<String> trustedOrigins, boolean token) {

        /**
         * Copies the origins.
         *
         * @throws NullPointerException if {@code trustedOrigins} is {@code null}
         */
        public Csrf {
            trustedOrigins = Set.copyOf(Objects.requireNonNull(trustedOrigins, "trustedOrigins must not be null"));
        }
    }

    /**
     * The session cookie.
     *
     * @param name     the cookie's name, starting with {@code __Host-}
     * @param sameSite its {@code SameSite} attribute
     * @since 1.0
     */
    public record SessionCookie(String name, ServerSessionCookieBinding.SameSite sameSite) {
    }

    /**
     * The limits of the stores the extension configures.
     *
     * @param session      the session store's lifetime, idle timeout and bounds
     * @param pendingLogin the pending-login store's lifetime and bounds
     * @param stepUp       the step-up's settings, or {@code null} when the step-up endpoints are off
     * @since 1.0
     */
    public record Limits(SessionConfiguration session, PendingAuthorizationLimits pendingLogin,
    @Nullable StepUp stepUp) {

        /** @return the step-up's settings, empty when the step-up endpoints are off */
        public Optional<StepUp> stepUpSettings() {
            return Optional.ofNullable(stepUp);
        }
    }

    /**
     * The step-up's settings.
     *
     * @param limits           the lifetime and bounds of started step-ups
     * @param allowedClockSkew the allowance a required {@code max_age} is widened by, at the start of a
     *                         step-up and when its result is verified. It covers a clock that differs from
     *                         the identity provider's; a {@code max_age} of {@code 0} needs none, the
     *                         session module measures it against the start of the step-up
     * @since 1.0
     */
    public record StepUp(SessionStepUpLimits limits, Duration allowedClockSkew) {
    }

    /**
     * The flow defaults ({@code BFF-3}). {@code response_mode=query} and PKCE {@code S256} are not
     * configurable and therefore not listed.
     *
     * @param par           whether authorization requests are pushed
     * @param dpop          whether the tokens of a login are bound to a DPoP proof key of this process
     * @param privateKeyJwt the key of {@code private_key_jwt} client authentication, or {@code null} when the
     *                      client authenticates with a shared secret
     * @since 1.0
     */
    public record Flow(ParMode par, boolean dpop, @Nullable PrivateKeyJwt privateKeyJwt) {

        /** @return the {@code private_key_jwt} settings, empty for a shared-secret client */
        public Optional<PrivateKeyJwt> privateKeyJwtSettings() {
            return Optional.ofNullable(privateKeyJwt);
        }
    }

    /**
     * The key of {@code private_key_jwt} client authentication (ADR-0033 Q9).
     *
     * @param keyFile   the PEM file holding the key pair
     * @param keyId     the {@code kid} the identity provider knows the public key under
     * @param algorithm the signing algorithm of the client assertion
     * @since 1.0
     */
    public record PrivateKeyJwt(Path keyFile, String keyId, String algorithm) {
    }

    /**
     * What the logout endpoints need.
     *
     * @param postLogoutRedirectUri the registered post-logout redirect URI, or {@code null} when a logout
     *                              builds no end-session redirect
     * @param backChannel           the back-channel logout's settings, or {@code null} when that endpoint is
     *                              off
     * @since 1.0
     */
    public record Logout(@Nullable String postLogoutRedirectUri, @Nullable BackChannel backChannel) {

        /** @return the back-channel logout's settings, empty when that endpoint is off */
        public Optional<BackChannel> backChannelSettings() {
            return Optional.ofNullable(backChannel);
        }
    }

    /**
     * The back-channel logout endpoint's settings.
     *
     * @param freshnessWindow how old a logout token may be
     * @param replayCapacity  how many logout tokens the replay guard remembers
     * @since 1.0
     */
    public record BackChannel(Duration freshnessWindow, int replayCapacity) {
    }
}
