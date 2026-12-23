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

import lombok.experimental.UtilityClass;

import java.util.Set;

/**
 * The configuration keys of the Token-Sheriff BFF extension ({@code BFF-8}). Every key lives under
 * {@value #PREFIX}; a key under that prefix that is not listed here fails the start, as does a key whose
 * feature is not switched on ({@link BffConfigMapper#validate}).
 * <p>
 * The extension reads its keys directly through MicroProfile Config, like the client extension does
 * (ADR-0026), so a value is never bound to a mapping interface the build would have to know.
 *
 * @since 1.0
 */
@UtilityClass
public class BffRuntimeConfig {

    /** The common prefix of every key of the extension. */
    public static final String PREFIX = "sheriff.bff";

    /** Switches the extension on. Without it no endpoint is registered and every other key is refused. */
    public static final String ENABLED = PREFIX + ".enabled";

    /** The path the endpoints are registered under; default {@value #DEFAULT_ROOT_PATH}. */
    public static final String ROOT_PATH = PREFIX + ".root-path";

    /** The default of {@link #ROOT_PATH}. */
    public static final String DEFAULT_ROOT_PATH = "/auth";

    /** The name of the session cookie; it must start with {@code __Host-}. */
    public static final String SESSION_COOKIE_NAME = PREFIX + ".session-cookie.name";

    /** The {@code SameSite} attribute of the session cookie: {@code lax} (default) or {@code strict}. */
    public static final String SESSION_COOKIE_SAME_SITE = PREFIX + ".session-cookie.same-site";

    /** The absolute lifetime of a session; default one hour. */
    public static final String SESSION_LIFETIME = PREFIX + ".session.lifetime";

    /** The idle timeout of a session; default 30 minutes. */
    public static final String SESSION_IDLE_TIMEOUT = PREFIX + ".session.idle-timeout";

    /** The total bound of live sessions; default 10,000. */
    public static final String SESSION_MAX_SESSIONS = PREFIX + ".session.max-sessions";

    /** The bound of live sessions of one end-user; default 10. */
    public static final String SESSION_MAX_SESSIONS_PER_SUBJECT = PREFIX + ".session.max-sessions-per-subject";

    /** How long a started login may take; default five minutes. */
    public static final String PENDING_LOGIN_LIFETIME = PREFIX + ".pending-login.lifetime";

    /** The bound of started logins of one source address; default 256. */
    public static final String PENDING_LOGIN_MAX_PER_SOURCE = PREFIX + ".pending-login.max-per-source";

    /** The total bound of started logins; default 10,000. */
    public static final String PENDING_LOGIN_MAX_TOTAL = PREFIX + ".pending-login.max-total";

    /** Pushed authorization requests: {@code auto} (default), {@code required} or {@code disabled}. */
    public static final String PAR = PREFIX + ".par";

    /** The registered post-logout redirect URI; without it a logout builds no end-session redirect. */
    public static final String LOGOUT_POST_LOGOUT_REDIRECT_URI = PREFIX + ".logout.post-logout-redirect-uri";

    /** Switches the back-channel logout endpoint on. */
    public static final String BACK_CHANNEL_LOGOUT_ENABLED = PREFIX + ".back-channel-logout.enabled";

    /** How old a logout token may be; default two minutes. Needs {@link #BACK_CHANNEL_LOGOUT_ENABLED}. */
    public static final String BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW = PREFIX + ".back-channel-logout.freshness-window";

    /** How many logout tokens the replay guard remembers; default 10,000. Needs the endpoint switched on. */
    public static final String BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY = PREFIX + ".back-channel-logout.replay-capacity";

    /** Switches the step-up endpoints on. */
    public static final String STEP_UP_ENABLED = PREFIX + ".step-up.enabled";

    /** How long a started step-up may take; default five minutes. Needs {@link #STEP_UP_ENABLED}. */
    public static final String STEP_UP_LIFETIME = PREFIX + ".step-up.lifetime";

    /** The total bound of started step-ups; default 10,000. Needs {@link #STEP_UP_ENABLED}. */
    public static final String STEP_UP_MAX_TRANSACTIONS = PREFIX + ".step-up.max-transactions";

    /** The bound of started step-ups of one end-user; default 4. Needs {@link #STEP_UP_ENABLED}. */
    public static final String STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT = PREFIX + ".step-up.max-transactions-per-subject";

    /**
     * The clock skew a step-up's {@code max_age} is widened by; default none, at most five minutes. Needs
     * {@link #STEP_UP_ENABLED}. It is for an identity provider whose clock differs from this host's. The
     * allowance widens the start as well as the return: a session whose authentication is younger than
     * {@code max_age} plus the allowance satisfies the step-up without a new authentication, a
     * {@code max_age=0} included.
     */
    public static final String STEP_UP_ALLOWED_CLOCK_SKEW = PREFIX + ".step-up.allowed-clock-skew";

    /** The path of the session-info endpoint; default {@code <root-path>/session}. */
    public static final String SESSION_INFO_PATH = PREFIX + ".session-info.path";

    /** The ID-token claims the session-info view may disclose; default none. */
    public static final String SESSION_INFO_ALLOWED_CLAIMS = PREFIX + ".session-info.allowed-claims";

    /** The claims the session-info view discloses when a request selects none; default none. */
    public static final String SESSION_INFO_DEFAULT_VIEW = PREFIX + ".session-info.default-view";

    /** Binds the tokens of a login to a DPoP proof key of this process (ADR-0033 Q9); default off. */
    public static final String DPOP_ENABLED = PREFIX + ".dpop.enabled";

    /**
     * The PEM file with the key pair of {@code private_key_jwt} client authentication. Needs
     * {@code sheriff.client.auth-method=private_key_jwt}.
     */
    public static final String PRIVATE_KEY_JWT_KEY_FILE = PREFIX + ".private-key-jwt.key-file";

    /** The {@code kid} the identity provider knows the public key under. */
    public static final String PRIVATE_KEY_JWT_KEY_ID = PREFIX + ".private-key-jwt.key-id";

    /** The signing algorithm of the client assertion; default {@code RS256}. */
    public static final String PRIVATE_KEY_JWT_ALGORITHM = PREFIX + ".private-key-jwt.algorithm";

    /**
     * Origins trusted by the anti-CSRF check ({@code BFF-4}) besides the origin of the client's redirect URI,
     * which is always trusted: each an {@code https} origin without a path, such as
     * {@code https://admin.example.com}. No key switches the check off.
     */
    public static final String CSRF_TRUSTED_ORIGINS = PREFIX + ".csrf.trusted-origins";

    /**
     * Adds the anti-CSRF token as a second proof ({@code BFF-4}); default off. The session-info view then
     * delivers the token, and an unsafe request of a session must carry it in the {@code X-CSRF-Token} header.
     */
    public static final String CSRF_TOKEN_ENABLED = PREFIX + ".csrf.token.enabled";

    /**
     * The name of the pending-login cookie ({@code BFF-2}). It is not configurable; the session cookie must
     * not take it.
     */
    public static final String PENDING_LOGIN_COOKIE_NAME = "__Host-sheriff-login";

    /** The keys that hold a list, and so may be written element by element with an index suffix. */
    static final Set<String> LIST_KEYS = Set.of(SESSION_INFO_ALLOWED_CLAIMS, SESSION_INFO_DEFAULT_VIEW,
            CSRF_TRUSTED_ORIGINS);

    /** The keys that need {@link #STEP_UP_ENABLED}. */
    static final Set<String> STEP_UP_KEYS = Set.of(STEP_UP_LIFETIME, STEP_UP_MAX_TRANSACTIONS,
            STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT, STEP_UP_ALLOWED_CLOCK_SKEW);

    /** The keys that need {@link #BACK_CHANNEL_LOGOUT_ENABLED}. */
    static final Set<String> BACK_CHANNEL_LOGOUT_KEYS = Set.of(BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW,
            BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY);

    /** The keys that need {@code private_key_jwt} as the client's authentication method. */
    static final Set<String> PRIVATE_KEY_JWT_KEYS = Set.of(PRIVATE_KEY_JWT_KEY_FILE, PRIVATE_KEY_JWT_KEY_ID,
            PRIVATE_KEY_JWT_ALGORITHM);

    /** Every key the extension knows. */
    static final Set<String> KNOWN_KEYS = Set.of(ENABLED, ROOT_PATH, SESSION_COOKIE_NAME, SESSION_COOKIE_SAME_SITE,
            SESSION_LIFETIME, SESSION_IDLE_TIMEOUT, SESSION_MAX_SESSIONS, SESSION_MAX_SESSIONS_PER_SUBJECT,
            PENDING_LOGIN_LIFETIME, PENDING_LOGIN_MAX_PER_SOURCE, PENDING_LOGIN_MAX_TOTAL, PAR,
            LOGOUT_POST_LOGOUT_REDIRECT_URI, BACK_CHANNEL_LOGOUT_ENABLED, BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW,
            BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY, STEP_UP_ENABLED, STEP_UP_LIFETIME, STEP_UP_MAX_TRANSACTIONS,
            STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT, STEP_UP_ALLOWED_CLOCK_SKEW, SESSION_INFO_PATH, SESSION_INFO_ALLOWED_CLAIMS,
            SESSION_INFO_DEFAULT_VIEW, DPOP_ENABLED, PRIVATE_KEY_JWT_KEY_FILE, PRIVATE_KEY_JWT_KEY_ID,
            PRIVATE_KEY_JWT_ALGORITHM, CSRF_TRUSTED_ORIGINS, CSRF_TOKEN_ENABLED);
}
