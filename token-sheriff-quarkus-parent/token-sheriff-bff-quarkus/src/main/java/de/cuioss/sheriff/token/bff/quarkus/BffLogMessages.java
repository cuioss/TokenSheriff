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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import lombok.experimental.UtilityClass;

/**
 * DSL-style {@link LogRecord} catalogue of the Token-Sheriff BFF extension.
 * <p>
 * Structured {@code INFO} / {@code WARN} / {@code ERROR} messages carry the {@code TokenSheriffBff} prefix
 * and a stable numeric identifier inside the prefix's per-severity range (INFO 1-99, WARN 100-199, ERROR
 * 200-299). No message takes a token, a session handle, a cookie value, a {@code state} or a query string as
 * an argument: the arguments are configured paths, the issuer, counts, and the fixed names of a reason or
 * an exception type.
 *
 * @since 1.0
 */
@UtilityClass
public final class BffLogMessages {

    private static final String PREFIX = "TokenSheriffBff";

    /**
     * Info-level messages (INFO range 1-99).
     */
    @UtilityClass
    public static final class INFO {

        /** Logged once when the endpoints are registered. */
        public static final LogRecord ENDPOINTS_REGISTERED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(1)
                .template("BFF endpoints registered under '%s', session-info at '%s', session cookie SameSite=%s")
                .build();

        /** Logged when a login ended with a new session. */
        public static final LogRecord LOGIN_COMPLETED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(2)
                .template("Login completed for issuer '%s'")
                .build();

        /**
         * Logged when the logout endpoint answered a {@code POST}, also one without a session; the argument
         * says whether an end-session redirect was built.
         */
        public static final LogRecord LOGOUT_COMPLETED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(3)
                .template("Logout completed, end-session redirect built: %s")
                .build();

        /** Logged when an accepted back-channel logout token ended sessions. */
        public static final LogRecord BACK_CHANNEL_LOGOUT_COMPLETED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(4)
                .template("Back-channel logout ended %s session(s)")
                .build();

        /** Logged when a step-up was written into its session. */
        public static final LogRecord STEP_UP_COMPLETED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(5)
                .template("Step-up completed")
                .build();
    }

    /**
     * Warn-level messages (WARN range 100-199).
     */
    @UtilityClass
    public static final class WARN {

        /** Logged when a callback could not complete a login; the argument is a fixed reason. */
        public static final LogRecord LOGIN_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(100)
                .template("Login refused: %s")
                .build();

        /** Logged when a store's bound refused a login or a step-up; the argument names the store. */
        public static final LogRecord CAPACITY_REACHED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(101)
                .template("Request refused with 503: the %s is at its bound")
                .build();

        /**
         * Logged when the identity provider could not be used; the arguments are the operation and the type of
         * the failure, never its message.
         */
        public static final LogRecord PROVIDER_UNUSABLE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(102)
                .template("Identity provider unusable during %s: %s")
                .build();

        /** Logged when a back-channel logout token was refused; the argument is the check it failed. */
        public static final LogRecord BACK_CHANNEL_LOGOUT_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(103)
                .template("Back-channel logout token refused by check %s")
                .build();

        /**
         * Logged when a logout could only end the session locally, because the provider's metadata was not
         * available: no token was revoked and no end-session redirect built.
         */
        public static final LogRecord LOGOUT_LOCAL_ONLY = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(104)
                .template("Logout ended the session locally only, nothing revoked: %s")
                .build();

        /** Logged when a step-up could not be started or completed; the argument is a fixed reason. */
        public static final LogRecord STEP_UP_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(105)
                .template("Step-up refused: %s")
                .build();

        /**
         * Logged when a periodic sweep of expired sessions failed; the argument is the type of the failure.
         * The next sweep still runs.
         */
        public static final LogRecord SWEEP_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(106)
                .template("Sweep of expired sessions failed: %s")
                .build();

        /**
         * Logged once when a login start carries a forwarding header the server did not apply, because address
         * forwarding is off or the proxy is not trusted: every browser then counts against the reverse proxy's address in the pending-login bound. The
         * argument is the name of the header, never its value.
         */
        public static final LogRecord FORWARDING_HEADER_NOT_HONOURED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(107)
                .template("A login start carries the forwarding header '%s', which this server does not honour:"
                        + " all logins behind the proxy share one pending-login bound. Configure"
                        + " 'quarkus.http.proxy' for the proxy in front of this application")
                .build();

        /** Logged when the anti-CSRF check refused an unsafe request; the argument is a fixed reason. */
        public static final LogRecord CROSS_SITE_REQUEST_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(108)
                .template("Unsafe request refused by the anti-CSRF check: %s")
                .build();

        /**
         * Logged when a session's token refresh was refused, whether the session is kept or the refusal
         * ended it; the argument is the type of the failure, never its message.
         */
        public static final LogRecord SESSION_REFRESH_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(109)
                .template("Token refresh of a session refused: %s")
                .build();

        /**
         * Logged when a session's tokens could not be refreshed because the identity provider's metadata was
         * not available; the argument is the type of the failure. The request goes on.
         */
        public static final LogRecord SESSION_REFRESH_SKIPPED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(110)
                .template("Token refresh of a session skipped, the identity provider's metadata is unavailable: %s")
                .build();

        /**
         * Logged when the tokens a completed step-up replaced could not be revoked; the argument is the type
         * of the failure, never its message. The step-up stays completed.
         */
        public static final LogRecord REPLACED_GRANT_NOT_REVOKED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(111)
                .template("Step-up completed, but the tokens it replaced could not be revoked: %s")
                .build();

        /**
         * Logged when the application starts, for an issuer entry of the login whose audience list of access
         * tokens holds the client id and that accepts it ({@code BFF-12}); the arguments are the name of the
         * entry and the key of the switch that accepts it.
         */
        public static final LogRecord CLIENT_ID_ACCEPTED_AS_BEARER_AUDIENCE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(112)
                .template("Issuer entry '%s' accepts the client id as an audience of access tokens ('%s' is true):"
                        + " the ID token of a login passes the audience check of a bearer token. Require a scope"
                        + " on every endpoint that takes a bearer token, or set 'access-token-required-claims' or"
                        + " 'expected-token-type' of the entry")
                .build();

        /**
         * Logged when the application starts, for an issuer entry of the login that separates an access token
         * from the ID token of a login by nothing and accepts that ({@code BFF-12}); the arguments are the
         * name of the entry, the key of the switch that accepts it, the number of places that take a bearer
         * token without a required scope, the first of them, and the ways out of an injected
         * {@code JsonWebToken} or {@code Principal}, which is empty when none is injected.
         */
        public static final LogRecord ID_TOKEN_ACCEPTED_AS_BEARER_TOKEN = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(113)
                .template("Issuer entry '%s' separates an access token from the ID token of a login by nothing"
                        + " (no audience of access tokens, no required claim beyond those every ID token carries,"
                        + " no type of access tokens), and accepts that ('%s' is true): the ID token of a login"
                        + " passes as a bearer token at %s place(s) that require no scope, such as %s. Name the"
                        + " audience of the API, or require a scope at each of these places%s")
                .build();
    }

    /**
     * Error-level messages (ERROR range 200-299).
     */
    @UtilityClass
    public static final class ERROR {

        /**
         * Logged when a logout could not clear the tokens of the session it ended; the argument is the type
         * of the failure.
         */
        public static final LogRecord LOGOUT_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(200)
                .template("Logout failed while the session's tokens were cleared: %s")
                .build();

        /**
         * Logged when an endpoint ended with a failure no rule of the extension answers; the arguments are
         * the configured path of the route — never the path of the request — and the type of the failure,
         * or the status when the router failed the request without one.
         */
        public static final LogRecord UNEXPECTED_FAILURE = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(201)
                .template("Request to '%s' failed unexpectedly: %s")
                .build();

        /**
         * Logged when the identity provider refused this client's authentication: the client's credential or
         * its registration is wrong, and no login succeeds until an operator corrects it. The argument is the
         * operation.
         */
        public static final LogRecord CLIENT_AUTHENTICATION_REFUSED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(202)
                .template("The identity provider refused the client authentication during %s")
                .build();
    }
}
