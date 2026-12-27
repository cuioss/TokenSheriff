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

import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.BackChannel;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.Csrf;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.Flow;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.Limits;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.Logout;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.ParMode;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.Paths;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.PrivateKeyJwt;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.SessionCookie;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings.StepUp;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationLimits;
import de.cuioss.sheriff.token.client.quarkus.config.ClientConfigMapper;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding.SameSite;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionInfoClaimFilter;
import de.cuioss.sheriff.token.session.SessionStepUpLimits;
import lombok.experimental.UtilityClass;
import org.eclipse.microprofile.config.Config;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Checks the {@code sheriff.bff.*} keys and maps them to {@link BffSettings} ({@code BFF-8}).
 * <p>
 * {@link #validate} is what the extension runs when the application starts. It refuses, each with an
 * {@link IllegalStateException} that names the key and never a secret value:
 * <ul>
 *   <li>a key under the prefix the extension does not know;</li>
 *   <li>any key other than {@link BffRuntimeConfig#ENABLED} itself while that key is not {@code true}, and
 *       a key of the step-up, the back-channel logout or {@code private_key_jwt} while that feature is not
 *       switched on — the key would be ignored without a word (ADR-0026);</li>
 *   <li>a value that does not parse, and a limit outside the range its owner allows;</li>
 *   <li>a client the endpoints cannot run a login with: not configured, without a redirect URI, without
 *       the {@code openid} scope — no ID token would come back, so every login would fail — or with a client
 *       authentication the extension cannot present;</li>
 *   <li>the client id in the audience list of access tokens of the login's issuer entry, unless that entry
 *       sets {@code shared-token-audience-allowed=true}: the ID token of a login would pass as a bearer
 *       token ({@code BFF-12}).</li>
 * </ul>
 * An application that has the extension on its class path and sets no {@code sheriff.bff.*} key passes.
 * <p>
 * A key that reaches the configuration only as an environment variable in its upper-case spelling
 * ({@code SHERIFF_BFF_...}) is read when it names a known key, but an unknown one in that spelling is not
 * seen: MicroProfile Config lists it under the variable's name, which no rule maps back to a key.
 *
 * @since 1.0
 */
@UtilityClass
public class BffConfigMapper {

    /** The default of {@link BffRuntimeConfig#BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW}. */
    public static final Duration DEFAULT_FRESHNESS_WINDOW = Duration.ofMinutes(2);

    /**
     * The largest {@link BffRuntimeConfig#BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW}. The validator itself accepts
     * far more, but a logout token is delivered at once, and the replay guard has to remember every token
     * for the length of the window.
     */
    public static final Duration MAX_FRESHNESS_WINDOW = Duration.ofMinutes(10);

    /** The default of {@link BffRuntimeConfig#BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY}. */
    public static final int DEFAULT_REPLAY_CAPACITY = 10_000;

    /** The default of {@link BffRuntimeConfig#STEP_UP_ALLOWED_CLOCK_SKEW}. */
    public static final Duration DEFAULT_STEP_UP_CLOCK_SKEW = Duration.ZERO;

    /** The largest {@link BffRuntimeConfig#STEP_UP_ALLOWED_CLOCK_SKEW}. */
    public static final Duration MAX_STEP_UP_CLOCK_SKEW = Duration.ofMinutes(5);

    /** The default of {@link BffRuntimeConfig#PRIVATE_KEY_JWT_ALGORITHM}. */
    public static final String DEFAULT_PRIVATE_KEY_JWT_ALGORITHM = "RS256";

    /**
     * The longest configured path: {@link BffRuntimeConfig#ROOT_PATH} and
     * {@link BffRuntimeConfig#SESSION_INFO_PATH}. An endpoint below the root adds its own fixed segment to it.
     */
    static final int MAX_PATH_LENGTH = 256;

    /** The scope that makes an authorization request an OpenID Connect authentication request. */
    static final String OPENID_SCOPE = "openid";

    private static final String SESSION_INFO_SEGMENT = "/session";
    private static final String HTTPS = "https";
    private static final String HTTP = "http";
    private static final int HTTPS_PORT = 443;
    private static final int HTTP_PORT = 80;
    private static final String HOST_PREFIX = "__Host-";
    private static final String BFF = "Token-Sheriff BFF property '";
    private static final String NOT_TRUE = "' is not true";

    /** The characters of a path: the unreserved ones and the slash between its segments. */
    private static final Pattern PATH_CHARACTERS = Pattern.compile("[/A-Za-z0-9._~-]+");

    /** An RFC 6265 cookie name: an RFC 7230 token. */
    private static final Pattern COOKIE_NAME = Pattern.compile("[!#$%&'*+.^_`|~0-9A-Za-z-]+");

    /** A list entry as MicroProfile Config names it: the key with an index. */
    private static final Pattern INDEX_SUFFIX = Pattern.compile("\\[\\d+]$");

    /**
     * @param config the application's configuration
     * @return whether {@link BffRuntimeConfig#ENABLED} is {@code true}
     * @throws IllegalStateException if the value is not a boolean
     */
    public static boolean isEnabled(Config config) {
        return read(config, BffRuntimeConfig.ENABLED, Boolean.class).orElse(Boolean.FALSE);
    }

    /**
     * Checks the whole configuration of the extension, as the class comment lists it.
     *
     * @param config the application's configuration
     * @throws IllegalStateException for the first refusal found; it names the key and what to change
     */
    public static void validate(Config config) {
        refuseUnknownKeys(config);
        if (!isEnabled(config)) {
            refuseKeysWithout(config, without(BffRuntimeConfig.KNOWN_KEYS, BffRuntimeConfig.ENABLED),
                    BffRuntimeConfig.ENABLED + NOT_TRUE);
            return;
        }
        map(config);
    }

    /**
     * Reads and checks every key of the extension, and the client configuration the endpoints run on.
     *
     * @param config the application's configuration
     * @return the checked settings
     * @throws IllegalStateException as {@link #validate} documents for a switched-on extension
     */
    public static BffSettings map(Config config) {
        ClientConfiguration client = requireClient(config);
        // Called for its refusal; the entries it names are for the warning at start.
        LoginIssuerAudience.entriesAcceptingClientId(config, client);
        boolean stepUp = flag(config, BffRuntimeConfig.STEP_UP_ENABLED);
        boolean backChannel = flag(config, BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED);
        boolean privateKeyJwt = client.getAuthMethod() == ClientAuthMethod.PRIVATE_KEY_JWT;
        if (!stepUp) {
            refuseKeysWithout(config, BffRuntimeConfig.STEP_UP_KEYS, BffRuntimeConfig.STEP_UP_ENABLED + NOT_TRUE);
        }
        if (!backChannel) {
            refuseKeysWithout(config, BffRuntimeConfig.BACK_CHANNEL_LOGOUT_KEYS,
                    BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED + NOT_TRUE);
        }
        if (!privateKeyJwt) {
            refuseKeysWithout(config, BffRuntimeConfig.PRIVATE_KEY_JWT_KEYS,
                    ClientRuntimeConfig.AUTH_METHOD + "' is not private_key_jwt");
        }
        Paths paths = paths(config, stepUp, backChannel);
        return new BffSettings(paths, sessionCookie(config),
                new Limits(sessionLimits(config), pendingLoginLimits(config), stepUp ? stepUp(config) : null),
                new Flow(parMode(config), flag(config, BffRuntimeConfig.DPOP_ENABLED),
                        privateKeyJwt ? privateKeyJwt(config) : null),
                new Logout(postLogoutRedirectUri(config, client), backChannel ? backChannel(config) : null),
                sessionInfoClaims(config), csrf(config, client));
    }

    /**
     * Names the issuer entries of the login that accept the client id as an audience of access tokens
     * ({@code BFF-12}); the extension warns of each when the application starts.
     *
     * @param config the application's configuration
     * @return the names of the entries of {@code sheriff.token.issuers} whose audience list of access tokens
     *         holds the client id and that set {@code shared-token-audience-allowed=true}; empty when the
     *         extension is not switched on
     * @throws IllegalStateException as {@link #validate} documents
     */
    public static List<String> entriesAcceptingClientIdOfBearerTokens(Config config) {
        if (!isEnabled(config)) {
            return List.of();
        }
        return LoginIssuerAudience.entriesAcceptingClientId(config, requireClient(config));
    }

    /**
     * Names the issuer entries of the login whose bearer endpoints take the ID token of a login as well
     * ({@code BFF-12}); the extension warns of each when the application starts.
     * <p>
     * Such an entry names no audience of access tokens, no {@code access-token-required-claims} beyond the
     * claims every ID token carries and no {@code expected-token-type} other than {@code JWT}, and the
     * application has a place that takes a bearer token without a required scope.
     *
     * @param config    the application's configuration
     * @param endpoints the places that take a bearer token without a required scope, as the build found them
     * @return the names of the entries of {@code sheriff.token.issuers} that separate the kinds of token by
     *         nothing and set {@code shared-token-audience-allowed=true}; empty when the extension is not
     *         switched on, when there is no such place, and when every entry separates the kinds
     * @throws IllegalStateException if such an entry does not set the switch, naming the entry, one of the
     *                               places and the ways out, and as {@link #validate} documents
     */
    public static List<String> entriesAcceptingIdTokenAsBearerToken(Config config,
            BearerEndpointsWithoutScope endpoints) {
        if (!isEnabled(config) || endpoints.endpoints().isEmpty()) {
            return List.of();
        }
        return BearerTokenKindSeparation.entriesAcceptingIdTokens(config, requireClient(config), endpoints.endpoints());
    }

    /**
     * The ways out an application has for an injected {@code JsonWebToken} or {@code Principal} beside those
     * of every place that takes a bearer token without a required scope ({@code BFF-12}).
     *
     * @param endpoints the places that take a bearer token without a required scope, as the build found them
     * @return the text to add to a message that ends with the other ways out: empty when no such type is
     *         injected, else the sentences, each after a full stop and the last without one
     */
    public static String waysOutOfInjectedTokens(BearerEndpointsWithoutScope endpoints) {
        return BearerTokenKindSeparation.waysOutOfInjectedTokens(endpoints.endpoints()).stream()
                .map(sentence -> ". " + sentence)
                .collect(Collectors.joining());
    }

    private static void refuseUnknownKeys(Config config) {
        Set<String> unknown = new TreeSet<>();
        for (String name : config.getPropertyNames()) {
            if (name.startsWith(BffRuntimeConfig.PREFIX + ".") && !BffRuntimeConfig.KNOWN_KEYS.contains(keyOf(name))) {
                unknown.add(name);
            }
        }
        if (!unknown.isEmpty()) {
            throw new IllegalStateException("Unknown Token-Sheriff BFF " + (unknown.size() == 1 ? "property " : "properties ")
                    + unknown + ". The extension knows no such key, so the value would be ignored."
                    + " Correct the spelling or remove it.");
        }
    }

    /**
     * The key a property name stands for: an index suffix is dropped for a key that holds a list. Any other
     * name is its own key, so an indexed spelling of a single-valued key is unknown instead of ignored.
     */
    private static String keyOf(String name) {
        String plain = INDEX_SUFFIX.matcher(name).replaceFirst("");
        return BffRuntimeConfig.LIST_KEYS.contains(plain) ? plain : name;
    }

    private static void refuseKeysWithout(Config config, Set<String> keys, String missingSwitch) {
        Set<String> present = new TreeSet<>();
        for (String key : keys) {
            if (config.getOptionalValue(key, String.class).isPresent()) {
                present.add(key);
            }
        }
        // A list written element by element, as YAML writes it, has no value under the plain key.
        for (String name : config.getPropertyNames()) {
            String key = keyOf(name);
            if (!key.equals(name) && keys.contains(key)) {
                present.add(key);
            }
        }
        if (!present.isEmpty()) {
            String key = present.iterator().next();
            throw new IllegalStateException(BFF + key + "' is set but '" + missingSwitch
                    + ", so it would be ignored. Switch the feature on, or remove '" + key + "'.");
        }
    }

    private static Set<String> without(Set<String> keys, String excluded) {
        Set<String> remaining = new TreeSet<>(keys);
        remaining.remove(excluded);
        return remaining;
    }

    /**
     * The client the endpoints run a login with, checked as far as it can be without a network call.
     */
    private static ClientConfiguration requireClient(Config config) {
        if (!ClientConfigMapper.isConfigured(config)) {
            throw new IllegalStateException("'" + BffRuntimeConfig.ENABLED + "' is true but the Token-Sheriff client"
                    + " is not configured. Set '" + ClientRuntimeConfig.ISSUER + "' and '"
                    + ClientRuntimeConfig.CLIENT_ID + "'.");
        }
        ClientConfiguration client;
        try {
            client = ClientConfigMapper.map(config);
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("'" + BffRuntimeConfig.ENABLED + "' is true but the Token-Sheriff client"
                    + " configuration is invalid: " + e.getMessage(), e);
        }
        if (client.getRedirectUri() == null) {
            throw new IllegalStateException("'" + BffRuntimeConfig.ENABLED + "' is true but '"
                    + ClientRuntimeConfig.REDIRECT_URI + "' is not set. Set it to the public address of the"
                    + " callback endpoint, '<origin><" + BffRuntimeConfig.ROOT_PATH + ">/callback'.");
        }
        if (!client.getScopes().contains(OPENID_SCOPE)) {
            throw new IllegalStateException("'" + BffRuntimeConfig.ENABLED + "' is true but '"
                    + ClientRuntimeConfig.SCOPES + "' does not hold '" + OPENID_SCOPE + "'. Without that scope the"
                    + " identity provider issues no ID token and every login fails. Add '" + OPENID_SCOPE
                    + "' to the scopes.");
        }
        ClientAuthMethod method = client.getAuthMethod();
        if (method == ClientAuthMethod.TLS_CLIENT_AUTH) {
            throw new IllegalStateException("'" + ClientRuntimeConfig.AUTH_METHOD
                    + "' is tls_client_auth, which the BFF extension does not offer (ADR-0012). Use"
                    + " client_secret_basic, client_secret_post or private_key_jwt.");
        }
        // private_key_jwt needs no secret: its key is read from the sheriff.bff.private-key-jwt keys, see
        // privateKeyJwt(Config).
        boolean secretBased = method == ClientAuthMethod.CLIENT_SECRET_BASIC
                || method == ClientAuthMethod.CLIENT_SECRET_POST;
        if (secretBased && client.getClientSecret() == null) {
            throw new IllegalStateException("'" + ClientRuntimeConfig.AUTH_METHOD + "' needs a client secret"
                    + " but '" + ClientRuntimeConfig.CLIENT_SECRET + "' is not set.");
        }
        return client;
    }

    private static Paths paths(Config config, boolean stepUp, boolean backChannel) {
        String root = path(config, BffRuntimeConfig.ROOT_PATH, BffRuntimeConfig.DEFAULT_ROOT_PATH);
        String sessionInfo = path(config, BffRuntimeConfig.SESSION_INFO_PATH, root + SESSION_INFO_SEGMENT);
        Paths paths = new Paths(root, sessionInfo, stepUp, backChannel);
        // Also none of a switched-off feature: the start would fail on the day it is switched on.
        if (paths.flowEndpoints().contains(sessionInfo)) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.SESSION_INFO_PATH + "' names the path of another"
                    + " endpoint of the extension. Choose a path of its own.");
        }
        return paths;
    }

    /** One or more non-empty segments of unreserved characters, each led by a slash; no trailing slash. */
    private static boolean isSegments(String value) {
        return value.startsWith("/") && !value.endsWith("/") && !value.contains("//")
                && PATH_CHARACTERS.matcher(value).matches();
    }

    private static String path(Config config, String key, String defaultValue) {
        String value = read(config, key, String.class).orElse(defaultValue);
        if (value.length() > MAX_PATH_LENGTH || !isSegments(value) || value.contains("/./")
                || value.contains("/../") || value.endsWith("/.") || value.endsWith("/..")) {
            throw new IllegalStateException(BFF + key + "' is not a usable path. Set it to an absolute path of"
                    + " letters, digits, '.', '_', '~' and '-' that does not end with a slash, such as '"
                    + defaultValue + "'.");
        }
        return value;
    }

    private static SessionCookie sessionCookie(Config config) {
        String name = read(config, BffRuntimeConfig.SESSION_COOKIE_NAME, String.class)
                .orElse(ServerSessionCookieBinding.DEFAULT_COOKIE_NAME);
        if (!name.startsWith(HOST_PREFIX) || name.length() == HOST_PREFIX.length()
                || !COOKIE_NAME.matcher(name).matches()) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.SESSION_COOKIE_NAME + "' must start with '"
                    + HOST_PREFIX + "', continue after it and hold only characters a cookie name allows.");
        }
        if (BffRuntimeConfig.PENDING_LOGIN_COOKIE_NAME.equals(name)) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.SESSION_COOKIE_NAME + "' must not be '"
                    + BffRuntimeConfig.PENDING_LOGIN_COOKIE_NAME + "', the name of the pending-login cookie.");
        }
        String sameSite = read(config, BffRuntimeConfig.SESSION_COOKIE_SAME_SITE, String.class).orElse("lax");
        return new SessionCookie(name, switch (sameSite.toLowerCase(Locale.ROOT)) {
            case "lax" -> SameSite.LAX;
            case "strict" -> SameSite.STRICT;
            default -> throw new IllegalStateException(BFF + BffRuntimeConfig.SESSION_COOKIE_SAME_SITE
                    + "' must be 'lax' or 'strict'. 'none' is not offered: it would send the session cookie on"
                    + " every cross-site request (ADR-0033 Q4).");
        });
    }

    private static SessionConfiguration sessionLimits(Config config) {
        SessionConfiguration.SessionConfigurationBuilder builder = SessionConfiguration.builder();
        read(config, BffRuntimeConfig.SESSION_LIFETIME, Duration.class).ifPresent(builder::lifetime);
        read(config, BffRuntimeConfig.SESSION_IDLE_TIMEOUT, Duration.class).ifPresent(builder::idleTimeout);
        read(config, BffRuntimeConfig.SESSION_MAX_SESSIONS, Integer.class).ifPresent(builder::maxSessions);
        read(config, BffRuntimeConfig.SESSION_MAX_SESSIONS_PER_SUBJECT, Integer.class)
                .ifPresent(builder::maxSessionsPerSubject);
        return checked(builder::build, "session limits", BffRuntimeConfig.SESSION_LIFETIME,
                BffRuntimeConfig.SESSION_IDLE_TIMEOUT, BffRuntimeConfig.SESSION_MAX_SESSIONS,
                BffRuntimeConfig.SESSION_MAX_SESSIONS_PER_SUBJECT);
    }

    private static PendingAuthorizationLimits pendingLoginLimits(Config config) {
        Duration lifetime = read(config, BffRuntimeConfig.PENDING_LOGIN_LIFETIME, Duration.class)
                .orElse(PendingAuthorizationLimits.DEFAULT_LIFETIME);
        int maxPerSource = read(config, BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE, Integer.class)
                .orElse(PendingAuthorizationLimits.DEFAULT_MAX_PER_SOURCE);
        int maxTotal = read(config, BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL, Integer.class)
                .orElse(PendingAuthorizationLimits.DEFAULT_MAX_TOTAL);
        return checked(() -> new PendingAuthorizationLimits(lifetime, maxPerSource, maxTotal), "pending-login limits",
                BffRuntimeConfig.PENDING_LOGIN_LIFETIME, BffRuntimeConfig.PENDING_LOGIN_MAX_PER_SOURCE,
                BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL);
    }

    private static StepUp stepUp(Config config) {
        Duration skew = read(config, BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW, Duration.class)
                .orElse(DEFAULT_STEP_UP_CLOCK_SKEW);
        if (skew.isNegative() || skew.compareTo(MAX_STEP_UP_CLOCK_SKEW) > 0) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.STEP_UP_ALLOWED_CLOCK_SKEW
                    + "' must lie between PT0S and " + MAX_STEP_UP_CLOCK_SKEW + ", but was " + skew + ".");
        }
        return new StepUp(stepUpLimits(config), skew);
    }

    private static SessionStepUpLimits stepUpLimits(Config config) {
        SessionStepUpLimits.SessionStepUpLimitsBuilder builder = SessionStepUpLimits.builder();
        read(config, BffRuntimeConfig.STEP_UP_LIFETIME, Duration.class).ifPresent(builder::lifetime);
        read(config, BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS, Integer.class).ifPresent(builder::maxTransactions);
        read(config, BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT, Integer.class)
                .ifPresent(builder::maxTransactionsPerSubject);
        return checked(builder::build, "step-up limits", BffRuntimeConfig.STEP_UP_LIFETIME,
                BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS, BffRuntimeConfig.STEP_UP_MAX_TRANSACTIONS_PER_SUBJECT);
    }

    private static BackChannel backChannel(Config config) {
        Duration window = read(config, BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW, Duration.class)
                .orElse(DEFAULT_FRESHNESS_WINDOW);
        if (window.isZero() || window.isNegative() || window.compareTo(MAX_FRESHNESS_WINDOW) > 0) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.BACK_CHANNEL_LOGOUT_FRESHNESS_WINDOW
                    + "' must be a positive duration of at most " + MAX_FRESHNESS_WINDOW
                    + ", but was " + window + ".");
        }
        int capacity = read(config, BffRuntimeConfig.BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY, Integer.class)
                .orElse(DEFAULT_REPLAY_CAPACITY);
        if (capacity <= 0) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.BACK_CHANNEL_LOGOUT_REPLAY_CAPACITY
                    + "' must be greater than 0, but was " + capacity + ".");
        }
        return new BackChannel(window, capacity);
    }

    private static ParMode parMode(Config config) {
        String value = read(config, BffRuntimeConfig.PAR, String.class).orElse("auto");
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "auto" -> ParMode.AUTO;
            case "required" -> ParMode.REQUIRED;
            case "disabled" -> ParMode.DISABLED;
            default -> throw new IllegalStateException(BFF + BffRuntimeConfig.PAR
                    + "' must be 'auto', 'required' or 'disabled'.");
        };
    }

    private static PrivateKeyJwt privateKeyJwt(Config config) {
        String keyFile = required(config, BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE);
        String keyId = required(config, BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_ID);
        String algorithm = read(config, BffRuntimeConfig.PRIVATE_KEY_JWT_ALGORITHM, String.class)
                .orElse(DEFAULT_PRIVATE_KEY_JWT_ALGORITHM);
        return new PrivateKeyJwt(Path.of(keyFile), keyId, algorithm);
    }

    private static String required(Config config, String key) {
        return read(config, key, String.class).orElseThrow(() -> new IllegalStateException(BFF + key
                + "' is required when '" + ClientRuntimeConfig.AUTH_METHOD + "' is private_key_jwt."));
    }

    private static @Nullable String postLogoutRedirectUri(Config config, ClientConfiguration client) {
        Optional<String> configured = read(config, BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI, String.class);
        if (configured.isEmpty()) {
            return null;
        }
        if (!isRedirectUri(configured.get(), client.isAllowInsecureHttp())) {
            throw new IllegalStateException(BFF + BffRuntimeConfig.LOGOUT_POST_LOGOUT_REDIRECT_URI
                    + "' must be an absolute https URI with a host and without a fragment, as it is registered"
                    + " at the identity provider.");
        }
        return configured.get();
    }

    private static boolean isRedirectUri(String value, boolean allowInsecureHttp) {
        try {
            URI uri = new URI(value);
            boolean scheme = HTTPS.equalsIgnoreCase(uri.getScheme())
                    || (allowInsecureHttp && HTTP.equalsIgnoreCase(uri.getScheme()));
            return scheme && uri.getHost() != null && uri.getRawFragment() == null;
        } catch (URISyntaxException _) {
            return false;
        }
    }

    /**
     * The origin of the redirect URI is this application's own, as the identity provider knows it; the
     * operator adds the origins of other applications allowed to call.
     */
    private static Csrf csrf(Config config, ClientConfiguration client) {
        Set<String> origins = new TreeSet<>();
        origins.add(originOf(Objects.requireNonNull(client.getRedirectUri(), "the redirect URI is checked before"),
                true, true).orElseThrow(() -> new IllegalStateException("'" + ClientRuntimeConfig.REDIRECT_URI
                + "' names no origin the anti-CSRF check can trust. Set it to an absolute http(s) URI"
                + " with a host.")));
        for (String configured : list(config, BffRuntimeConfig.CSRF_TRUSTED_ORIGINS)) {
            origins.add(originOf(configured.strip(), client.isAllowInsecureHttp(), false)
                    .orElseThrow(() -> new IllegalStateException(BFF + BffRuntimeConfig.CSRF_TRUSTED_ORIGINS
                            + "' holds a value that is no origin. An origin is a scheme, a host and an optional"
                            + " port, such as 'https://admin.example.com', without a path; the scheme is https.")));
        }
        return new Csrf(origins, flag(config, BffRuntimeConfig.CSRF_TOKEN_ENABLED));
    }

    /**
     * The serialized origin of a URI (RFC 6454, section 6.2): scheme and host in lower case, the port only
     * when it is not the scheme's default.
     *
     * @param value             the URI
     * @param allowInsecureHttp whether {@code http} is accepted beside {@code https}
     * @param withPath          whether the URI may carry a path and a query, as a redirect URI does
     * @return the origin; empty when the value is no absolute URI of an accepted scheme with a host, or
     *         carries a part an origin does not have
     */
    private static Optional<String> originOf(String value, boolean allowInsecureHttp, boolean withPath) {
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException _) {
            return Optional.empty();
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        boolean accepted = HTTPS.equals(scheme) || (allowInsecureHttp && HTTP.equals(scheme));
        // An opaque URI, as "https:app.example.com", has no path at all and no host.
        String path = uri.getRawPath();
        boolean bare = path != null && path.isEmpty() && uri.getRawQuery() == null;
        if (!accepted || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null
                || !(withPath || bare)) {
            return Optional.empty();
        }
        int defaultPort = HTTPS.equals(scheme) ? HTTPS_PORT : HTTP_PORT;
        String port = uri.getPort() < 0 || uri.getPort() == defaultPort ? "" : ":" + uri.getPort();
        return Optional.of(scheme + "://" + uri.getHost().toLowerCase(Locale.ROOT) + port);
    }

    private static SessionInfoClaimFilter sessionInfoClaims(Config config) {
        List<String> allowed = list(config, BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS);
        List<String> defaultView = list(config, BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW);
        return checked(() -> new SessionInfoClaimFilter(allowed, defaultView), "session-info claims",
                BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW);
    }

    private static List<String> list(Config config, String key) {
        try {
            return config.getOptionalValues(key, String.class).orElse(List.of());
        } catch (IllegalArgumentException e) {
            throw unreadable(key, e);
        }
    }

    private static boolean flag(Config config, String key) {
        return read(config, key, Boolean.class).orElse(Boolean.FALSE);
    }

    private static <T> Optional<T> read(Config config, String key, Class<T> type) {
        try {
            return config.getOptionalValue(key, type);
        } catch (IllegalArgumentException e) {
            throw unreadable(key, e);
        }
    }

    /** The converter's message may quote the value, so it is not repeated; the cause carries it. */
    private static IllegalStateException unreadable(String key, IllegalArgumentException cause) {
        return new IllegalStateException(BFF + key + "' cannot be read as the type the key expects."
                + " A duration is an ISO-8601 value such as PT5M, a bound is a whole number, a switch is true"
                + " or false.", cause);
    }

    /** Builds a limits object and turns its refusal into one that names the keys it was built from. */
    private static <T> T checked(Supplier<T> build, String what, String... keys) {
        try {
            return build.get();
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("Token-Sheriff BFF " + what + " are invalid: " + e.getMessage()
                    + ". Check " + String.join(", ", keys) + ".", e);
        }
    }
}
