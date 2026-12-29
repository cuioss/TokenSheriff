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
package de.cuioss.sheriff.token.quarkus.producer;

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.http.BearerCredentials;
import de.cuioss.sheriff.token.commons.metrics.MetricIdentifier;
import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.annotation.ServletObjectsResolver;
import de.cuioss.sheriff.token.quarkus.config.ConfigurationGuard;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenRequestState.Outcome;
import de.cuioss.sheriff.token.quarkus.servlet.HttpRequestResolver;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import io.micrometer.core.annotation.Timed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.CreationException;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Typed;
import jakarta.enterprise.inject.spi.InjectionPoint;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import org.eclipse.microprofile.config.Config;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jspecify.annotations.Nullable;

import java.net.URI;
import java.net.URISyntaxException;
import java.security.Principal;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static de.cuioss.sheriff.token.quarkus.TokenSheriffQuarkusLogMessages.WARN.*;

/**
 * CDI producer for extracting and validating bearer tokens from HTTP requests.
 * <p>
 * This producer extracts the token using HttpRequestResolver, validates it using the configured
 * TokenValidator, and checks for required scopes, roles, and groups. The token source is set by
 * {@link JwtPropertyKeys.TOKEN#HEADER} ({@code sheriff.token.token.header}):
 * <ul>
 *   <li>{@code Authorization} (default) - the token is read from the HTTP {@code Authorization}
 *       header's {@code Bearer} credentials</li>
 *   <li>{@code Cookie} - the {@code Authorization} header stays the primary source and is tried first;
 *       the HTTP cookie named by {@link JwtPropertyKeys.TOKEN#COOKIE_NAME}
 *       ({@code sheriff.token.token.cookie-name}, default {@code __Host-Bearer}) is the fallback, read
 *       only when the {@code Authorization} header carries no {@code Bearer} credentials</li>
 * </ul>
 * <p>
 * A browser sends a cookie with every request to the application, also with one another site started.
 * A token from the cookie is therefore accepted for the methods GET, HEAD, OPTIONS and TRACE, and for
 * every other method, and for a request with an {@code Upgrade} header such as the handshake of a
 * WebSocket, only when the request is shown to come from the application's own origin: by
 * {@code Sec-Fetch-Site: same-origin}, or, where the request has no such header, by an {@code Origin}
 * header equal to the configured public
 * origin ({@link JwtPropertyKeys.DPOP#PUBLIC_ORIGIN}) or, without that setting, to the origin of the
 * request URL. Any other such request, and a request that holds the cookie more than once, is answered
 * with {@link BearerTokenStatus#INVALID_REQUEST}. A token from the {@code Authorization} header is not
 * subject to this rule.
 * <p>
 * The {@code Authorization} value is read by {@link BearerCredentials}, which applies the RFC rules: the
 * scheme name matches case-insensitively ({@code Bearer}, {@code bearer} and {@code BEARER} all name it),
 * leading and trailing whitespace of the field value is ignored, and the scheme must be followed by one
 * or more spaces. Two schemes are read: {@code Bearer} (RFC 6750) and {@code DPoP} (RFC 9449 §7.1), the
 * scheme of a sender-constrained token. A value naming another scheme, the bare scheme {@code "Bearer"}
 * (a server or proxy may strip the trailing space of {@code "Bearer "}), or the scheme followed by a tab
 * carries no credentials and is treated as no token at all (with {@code Cookie} configured, the cookie
 * fallback applies). When the scheme is presented but the token is empty, whitespace-only, or holds a
 * space, a tab or a control character, the result is {@link BearerTokenStatus#INVALID_REQUEST} (HTTP 400)
 * and the cookie is not consulted.
 * <p>
 * The validation judges the scheme: the {@code DPoP} scheme needs a bound token, a proof and an issuer
 * with DPoP, and an issuer with DPoP refuses a bound token sent as {@code Bearer} (RFC 9449 §7.2). A
 * token read from the cookie has no scheme and is not judged by one.
 * <p>
 * A request is validated once. The outcome is kept for the request in {@link BearerTokenRequestState},
 * and each caller's scopes, roles and groups are applied to it: the interceptor of {@code @BearerAuth},
 * an injected {@code JsonWebToken} or {@code Principal} and every {@code get()} of a
 * {@code Provider<BearerTokenResult>} see the same token. A DPoP proof is therefore checked once per
 * request.
 * <p>
 * The producer provides both service methods that return {@link BearerTokenResult} with comprehensive
 * validation information and a CDI producer method that returns {@link BearerTokenResult} directly for injection.
 * <p>
 * CDI injection usage example:
 * <pre>{@code
 * @Path("/api")
 * public class MyResource {
 *
 *     @Inject
 *     @BearerToken(requiredScopes = {"read", "write"})
 *     Provider<BearerTokenResult> bearerToken;
 *
 *     @GET
 *     public Response getData() {
 *         BearerTokenResult result = bearerToken.get();
 *         if (result.isNotSuccessfullyAuthorized()) {
 *             return result.createErrorResponse();
 *         }
 *         AccessTokenContent token = result.getAccessTokenContent()
 *                 .orElseThrow(() -> new IllegalStateException("Token content missing after successful authorization"));
 *         // Use validated token
 *         return Response.ok(token.getSubject().orElse("unknown")).build();
 *     }
 * }
 * }</pre>
 * <p>
 * <strong>Important:</strong> The produced result is {@code @Dependent} and holds the outcome of one request.
 * Inject {@link jakarta.inject.Provider} and call {@code get()} in each request. A direct injection of
 * {@link BearerTokenResult} fails the deployment unless the bean is {@code @RequestScoped}, because any other bean
 * may keep the result of its first caller for later callers. {@link BearerToken} gives the details.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
@ApplicationScoped
public class BearerTokenProducer {

    private static final CuiLogger LOGGER = new CuiLogger(BearerTokenProducer.class);
    static final String AUTHORIZATION_HEADER_VALUE = "Authorization";
    static final String COOKIE_HEADER_VALUE = "Cookie";
    /** The default name of the token cookie; the prefix binds it to this host and a secure connection. */
    static final String DEFAULT_COOKIE_NAME = TokenCookieGuard.HOST_PREFIX + "Bearer";
    static final String DOUBLED_COOKIE_MESSAGE = "The token cookie is present more than once";
    static final String CROSS_SITE_COOKIE_MESSAGE =
            "The token cookie is not accepted for a request that can change state and is not shown to come from the application's own origin";
    static final String EMPTY_TOKEN_MESSAGE = "Bearer token is empty";
    static final String MALFORMED_TOKEN_MESSAGE = "Bearer token holds a space or control character";
    static final String EMPTY_DPOP_TOKEN_MESSAGE = "Access token of the DPoP scheme is empty";
    static final String MALFORMED_DPOP_TOKEN_MESSAGE =
            "Access token of the DPoP scheme holds a space or control character";

    private final TokenValidator tokenValidator;
    private final HttpRequestResolver servletObjectsResolver;
    private final Provider<JsonWebToken> jsonWebTokenProvider;
    private final BearerTokenRequestState requestState;
    private final List<IssuerConfig> issuerConfigs;
    private final AtomicReference<List<String>> dpopAlgorithms = new AtomicReference<>();
    private final String tokenHeader;
    private final String tokenCookieName;
    private final @Nullable String publicOrigin;

    /**
     * The settings of the producer.
     *
     * @param tokenHeader     the token source, {@code Authorization} or {@code Cookie}
     * @param tokenCookieName the name of the cookie read with the source {@code Cookie}
     * @param publicOrigin    the origin the {@code htu} claim of a DPoP proof is compared with, if set
     * @since 1.0
     */
    public record Settings(String tokenHeader, String tokenCookieName, Optional<String> publicOrigin) {

        static Settings from(Config config) {
            return new Settings(
                    config.getOptionalValue(JwtPropertyKeys.TOKEN.HEADER, String.class)
                            .orElse(AUTHORIZATION_HEADER_VALUE),
                    config.getOptionalValue(JwtPropertyKeys.TOKEN.COOKIE_NAME, String.class)
                            .orElse(DEFAULT_COOKIE_NAME),
                    config.getOptionalValue(JwtPropertyKeys.DPOP.PUBLIC_ORIGIN, String.class));
        }
    }

    @Inject
    public BearerTokenProducer(TokenValidator tokenValidator,
            @ServletObjectsResolver HttpRequestResolver servletObjectsResolver,
            Provider<JsonWebToken> jsonWebTokenProvider,
            BearerTokenRequestState requestState,
            List<IssuerConfig> issuerConfigs,
            Config config) {
        this(tokenValidator, servletObjectsResolver, jsonWebTokenProvider, requestState, issuerConfigs,
                Settings.from(config));
    }

    /**
     * Creates the producer with given settings instead of the configuration of the application.
     *
     * @param tokenValidator         validates the token of a request
     * @param servletObjectsResolver gives the headers, the address and the method of the request
     * @param jsonWebTokenProvider   the request-scoped token the {@code Principal} producer hands out
     * @param requestState           keeps the outcome of the one validation of a request
     * @param issuerConfigs          the configured issuers, read for the algorithms of the DPoP challenge
     * @param settings               the settings
     * @throws IllegalStateException if the token source or the public origin is invalid
     */
    public BearerTokenProducer(TokenValidator tokenValidator,
            HttpRequestResolver servletObjectsResolver,
            Provider<JsonWebToken> jsonWebTokenProvider,
            BearerTokenRequestState requestState,
            List<IssuerConfig> issuerConfigs,
            Settings settings) {
        // Property values may carry accidental surrounding whitespace — trim before validating
        String trimmedHeader = settings.tokenHeader().trim();
        if (!AUTHORIZATION_HEADER_VALUE.equalsIgnoreCase(trimmedHeader)
                && !COOKIE_HEADER_VALUE.equalsIgnoreCase(trimmedHeader)) {
            throw new IllegalStateException(
                    "Invalid value '%s' for property '%s'. Supported values are '%s' and '%s'."
                            .formatted(settings.tokenHeader(), JwtPropertyKeys.TOKEN.HEADER,
                                    AUTHORIZATION_HEADER_VALUE, COOKIE_HEADER_VALUE));
        }
        this.tokenValidator = tokenValidator;
        this.servletObjectsResolver = servletObjectsResolver;
        this.jsonWebTokenProvider = jsonWebTokenProvider;
        this.requestState = requestState;
        this.issuerConfigs = issuerConfigs;
        this.tokenHeader = trimmedHeader;
        this.tokenCookieName = settings.tokenCookieName().trim();
        // Checked at the start of the application by ConfigurationGuard as well
        this.publicOrigin = settings.publicOrigin().flatMap(ConfigurationGuard::checkedPublicOrigin).orElse(null);
    }

    /**
     * Gets the current request's AccessTokenContent from the configured token source.
     * This method handles tokens without specific requirements.
     *
     * @return Optional containing validated AccessTokenContent, or empty if validation fails
     */
    private Optional<AccessTokenContent> getAccessTokenContent() {
        return getBearerTokenResult(Set.of(), Set.of(), Set.of()).getAccessTokenContent();
    }

    /**
     * Gets comprehensive bearer token validation result with detailed status information.
     * <p>
     * The token of the request is validated on the first call of a request. A later call of the same
     * request applies its requirements to the outcome of that validation and validates nothing again.
     * </p>
     * <p>
     * The three requirement sets are copied on entry, so the returned result never shares a set with the
     * caller: a later change to a caller's set, such as a {@code clear()}, does not change the result.
     * </p>
     *
     * @param requiredScopes Required scopes for the token; must not be {@code null} or hold {@code null}
     * @param requiredRoles Required roles for the token; must not be {@code null} or hold {@code null}
     * @param requiredGroups Required groups for the token; must not be {@code null} or hold {@code null}
     * @return BearerTokenResult containing detailed validation information
     */
    @Timed(value = MetricIdentifier.BEARERTOKEN.VALIDATION, description = "Bearer token validation duration")
    public BearerTokenResult getBearerTokenResult(
            Set<String> requiredScopes, Set<String> requiredRoles, Set<String> requiredGroups) {
        return validate(Set.copyOf(requiredScopes), Set.copyOf(requiredRoles), Set.copyOf(requiredGroups));
    }

    private BearerTokenResult validate(
            Set<String> requiredScopes, Set<String> requiredRoles, Set<String> requiredGroups) {

        LOGGER.debug("Validating bearer token with required scopes: %s, roles: %s, groups: %s",
                requiredScopes, requiredRoles, requiredGroups);

        return switch (requestState.resolve(this::validateRequest)) {
            case Outcome.Verified(var content) ->
                applyRequirements(content, requiredScopes, requiredRoles, requiredGroups);
            case Outcome.NoToken _ ->
                withChallenge(BearerTokenResult.noTokenGiven(requiredScopes, requiredRoles, requiredGroups));
            case Outcome.InvalidRequest(var reason) -> BearerTokenResult.invalidRequest(reason,
                    requiredScopes, requiredRoles, requiredGroups);
            case Outcome.Refused(var failure) -> withChallenge(BearerTokenResult.parsingError(failure,
                    requiredScopes, requiredRoles, requiredGroups));
        };
    }

    private BearerTokenResult applyRequirements(AccessTokenContent tokenContent,
            Set<String> requiredScopes, Set<String> requiredRoles, Set<String> requiredGroups) {
        Set<String> missingScopes = tokenContent.determineMissingScopes(requiredScopes);
        Set<String> missingRoles = tokenContent.determineMissingRoles(requiredRoles);
        Set<String> missingGroups = tokenContent.determineMissingGroups(requiredGroups);

        if (missingScopes.isEmpty() && missingRoles.isEmpty() && missingGroups.isEmpty()) {
            LOGGER.debug("Bearer token validation successful");
            return BearerTokenResult.builder()
                    .status(BearerTokenStatus.FULLY_VERIFIED)
                    .accessTokenContent(tokenContent)
                    .build();
        }
        LOGGER.warn(BEARER_TOKEN_REQUIREMENTS_NOT_MET_DETAILED, missingScopes, missingRoles, missingGroups);
        return withChallenge(BearerTokenResult.builder()
                .status(BearerTokenStatus.CONSTRAINT_VIOLATION)
                .requiredScopes(requiredScopes)
                .requiredRoles(requiredRoles)
                .requiredGroups(requiredGroups)
                .missingScopes(missingScopes)
                .missingRoles(missingRoles)
                .missingGroups(missingGroups)
                .build());
    }

    /**
     * Validates the token of the current request. Called once per request, through
     * {@link BearerTokenRequestState}.
     */
    private Outcome validateRequest() {
        // Resolve headers once and reuse for both extraction and validation request
        Map<String, List<String>> headerMap = servletObjectsResolver.resolveHeaderMap();

        BearerCredentials.Result credentials = BearerCredentials.extractBearerOrDpop(headerMap);
        if (credentials.state() == BearerCredentials.State.MALFORMED) {
            // RFC 6750 §3.1: presented but unusable credentials are a malformed request (400); the
            // cookie is not consulted, because the client did present Authorization credentials
            String reason = malformedReason(credentials);
            LOGGER.debug("%s - invalid request per RFC 6750", reason);
            return new Outcome.InvalidRequest(reason);
        }

        Optional<String> tokenResult = credentials.token();

        // When token.header=Cookie, fall back to cookie extraction if no Authorization token
        if (tokenResult.isEmpty() && COOKIE_HEADER_VALUE.equalsIgnoreCase(tokenHeader)) {
            int cookies = TokenCookieGuard.count(headerMap, tokenCookieName);
            if (cookies > 1) {
                // Which of them the browser put first depends on path and age, not on who set it
                LOGGER.warn(TOKEN_COOKIE_DOUBLED, cookies);
                return new Outcome.InvalidRequest(DOUBLED_COOKIE_MESSAGE);
            }
            tokenResult = extractTokenFromCookieHeader(headerMap);
            if (tokenResult.isPresent() && !isCookieRequestAccepted(headerMap)) {
                return new Outcome.InvalidRequest(CROSS_SITE_COOKIE_MESSAGE);
            }
        }

        if (tokenResult.isEmpty()) {
            if (COOKIE_HEADER_VALUE.equalsIgnoreCase(tokenHeader)) {
                LOGGER.debug("Bearer token not found in Authorization header or '%s' cookie", tokenCookieName);
            } else {
                LOGGER.debug("Bearer token missing or invalid in Authorization header");
            }
            return new Outcome.NoToken();
        }

        // Both sources yield a non-blank token: BearerCredentials refuses an empty one as MALFORMED
        // and the cookie lookup treats an empty or blank value as no cookie
        String bearerToken = tokenResult.get();

        try {
            // The headers go with the request: the pipeline reads the DPoP proof from them and judges
            // the authorization scheme by them (RFC 9449 §7.1, §7.2); URI and method are for htu/htm
            RequestContext requestContext = resolveRequestContext();
            return new Outcome.Verified(tokenValidator.createAccessToken(
                    new AccessTokenRequest(bearerToken, headerMap, requestContext.uri(), requestContext.method())));
        } catch (TokenValidationException e) {
            // The message of a validation failure can quote token-header text (a kid, an alg) that the
            // pipeline interpolates into it verbatim, so it is escaped and bounded before it is logged and
            // the exception object, whose stack trace would print the same message raw, is not attached
            // (CWE-117, ADR-0022). The exception stays in the returned result for callers.
            LOGGER.warn(BEARER_TOKEN_VALIDATION_FAILED, ErrorTextSanitizer.sanitize(e.getMessage()), e.getEventType());
            return new Outcome.Refused(e);
        }
    }

    /**
     * A browser sends the cookie with a request another site started. Such a request is accepted when its
     * method changes no state; any other one must be shown to come from the application's own origin.
     */
    private boolean isCookieRequestAccepted(Map<String, List<String>> headerMap) {
        String method = null;
        String address = null;
        try {
            method = servletObjectsResolver.resolveRequestMethod();
            address = publicOrigin != null ? publicOrigin : servletObjectsResolver.resolveRequestUri();
        } catch (IllegalStateException | UnsupportedOperationException | CreationException e) {
            LOGGER.debug("Could not resolve method or address of the request for the token cookie (%s)",
                    e.getClass().getSimpleName());
        }
        // A method that cannot be read is refused whatever the request says about its origin
        if (method != null && (TokenCookieGuard.isSafeRequest(method, headerMap)
                || TokenCookieGuard.isFromOwnOrigin(headerMap, address))) {
            return true;
        }
        LOGGER.warn(TOKEN_COOKIE_CROSS_SITE_REFUSED, method == null ? "unreadable" : ErrorTextSanitizer.sanitize(method));
        return false;
    }

    private static String malformedReason(BearerCredentials.Result credentials) {
        boolean dpop = credentials.scheme().filter(BearerCredentials.Scheme.DPOP::equals).isPresent();
        if (credentials.isTokenEmpty()) {
            return dpop ? EMPTY_DPOP_TOKEN_MESSAGE : EMPTY_TOKEN_MESSAGE;
        }
        return dpop ? MALFORMED_DPOP_TOKEN_MESSAGE : MALFORMED_TOKEN_MESSAGE;
    }

    /**
     * Adds the algorithms of the {@code DPoP} challenge to a refusal, where an issuer accepts DPoP.
     */
    private BearerTokenResult withChallenge(BearerTokenResult refusal) {
        List<String> algorithms = dpopAlgorithms();
        return algorithms.isEmpty() ? refusal : refusal.withDpopAlgorithms(algorithms);
    }

    /**
     * The signature algorithms a DPoP proof may use, over all issuers with DPoP. Read on first use, since
     * the issuer list is built when the validator is. An application without an issuer, as one that only
     * logs users in, has no such list: its refusals carry no DPoP challenge, and the missing configuration
     * is reported where a token is validated.
     */
    private List<String> dpopAlgorithms() {
        List<String> known = dpopAlgorithms.get();
        if (known == null) {
            Set<String> algorithms = new LinkedHashSet<>();
            try {
                for (IssuerConfig issuerConfig : issuerConfigs) {
                    if (issuerConfig.getDpopConfig() != null) {
                        algorithms.addAll(issuerConfig.getAlgorithmPreferences().getPreferredAlgorithms());
                    }
                }
            } catch (IllegalStateException | CreationException e) {
                LOGGER.debug("No issuer list for the DPoP challenge (%s)", e.getClass().getSimpleName());
            }
            known = List.copyOf(algorithms);
            dpopAlgorithms.set(known);
        }
        return known;
    }


    /**
     * Holds the resolved HTTP request URI and method for DPoP htu/htm validation.
     */
    private record RequestContext(String uri, String method) {
    }

    /**
     * Resolves the HTTP request URI and method for DPoP htu/htm validation.
     * Both values default to {@code null} if resolution fails.
     *
     * @return a RequestContext with the resolved URI and method
     */
    private RequestContext resolveRequestContext() {
        try {
            return new RequestContext(
                    htuAddress(servletObjectsResolver.resolveRequestUri()),
                    servletObjectsResolver.resolveRequestMethod()
            );
        }
        catch (IllegalStateException | UnsupportedOperationException | CreationException e) {
            LOGGER.debug("Could not resolve request URI/method for DPoP htu/htm validation (%s)", e.getClass().getSimpleName());
            return new RequestContext(null, null);
        }
    }

    /**
     * The address the {@code htu} claim of a DPoP proof is compared with.
     * <p>
     * The address the server derives from a request takes its host from the {@code Host} header or the
     * HTTP/2 authority, which the client chooses. With {@link JwtPropertyKeys.DPOP#PUBLIC_ORIGIN} set, the
     * configured origin replaces scheme, host and port, and only the path is taken from the request. A
     * request address that cannot be read then yields no address, and the pipeline refuses the proof.
     *
     * @param requestUri the absolute address of the request as the server sees it, may be {@code null}
     * @return the address for the comparison, or {@code null} when none can be given
     */
    private @Nullable String htuAddress(@Nullable String requestUri) {
        if (publicOrigin == null || requestUri == null) {
            return requestUri;
        }
        try {
            String path = new URI(requestUri).getRawPath();
            return publicOrigin + (path == null || path.isEmpty() ? "/" : path);
        } catch (URISyntaxException e) {
            // The message of the exception quotes the address with its query string, so it is not logged
            LOGGER.debug("Request address is no URI, no htu comparison possible (%s)", e.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Extracts a JWT token from the HTTP Cookie header.
     * <p>
     * Parses the Cookie header value according to RFC 6265 and looks for a cookie
     * matching the configured {@link #tokenCookieName}. Cookie values may optionally
     * be enclosed in double quotes per RFC 6265 Section 4.1.1.
     * </p>
     *
     * @param headerMap the resolved HTTP header map (keys are lowercase)
     * @return Optional containing the token value, or empty if cookie not found
     */
    Optional<String> extractTokenFromCookieHeader(Map<String, List<String>> headerMap) {
        List<String> cookieHeaders = headerMap.get("cookie");
        if (cookieHeaders == null || cookieHeaders.isEmpty()) {
            LOGGER.debug("Cookie header not found in headerMap");
            return Optional.empty();
        }

        // Cookie header format: "name1=value1; name2=value2"
        for (String cookieHeader : cookieHeaders) {
            if (cookieHeader == null) {
                continue;
            }
            Optional<String> result = findCookieValue(cookieHeader);
            if (result.isPresent()) {
                return result;
            }
        }

        LOGGER.debug("Cookie '%s' not found in Cookie header", tokenCookieName);
        return Optional.empty();
    }

    private Optional<String> findCookieValue(String cookieHeader) {
        String[] cookies = cookieHeader.split(";");
        for (String cookie : cookies) {
            String trimmed = cookie.trim();
            int eqIndex = trimmed.indexOf('=');
            if (eqIndex > 0 && tokenCookieName.equals(trimmed.substring(0, eqIndex).trim())) {
                String value = trimmed.substring(eqIndex + 1).trim();
                // Remove optional surrounding double quotes per RFC 6265
                if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
                    value = value.substring(1, value.length() - 1);
                }
                // Blank, not just empty: removing the quotes can leave whitespace only (Bearer="   ")
                if (value.isBlank()) {
                    LOGGER.debug("Cookie '%s' found but value is empty", tokenCookieName);
                    return Optional.empty();
                }
                LOGGER.debug("Token extracted from cookie '%s'", tokenCookieName);
                return Optional.of(value);
            }
        }
        return Optional.empty();
    }

    /**
     * Produces the current request's BearerTokenResult as a CDI bean.
     * <p>
     * This producer method provides comprehensive bearer token validation information
     * including detailed status, error information, and the validated token content.
     * This method extracts the bearer token from the configured token source (the HTTP
     * {@code Authorization} header, with the cookie as fallback when {@code sheriff.token.token.header}
     * is {@code Cookie}) and validates it using the configured TokenValidator.
     * <p>
     * The producer method is {@code @Dependent}: a directly injected result is computed once and lives as long as
     * the bean that holds it. Inject {@link jakarta.inject.Provider} instead, whose {@code get()} validates the
     * current request; {@link BearerToken} gives the details. The method always returns a {@link BearerTokenResult}
     * that describes the validation outcome.
     * <p>
     * Usage example:
     * <pre>{@code
     * @Inject
     * @BearerToken(requiredScopes = {"read", "write"})
     * Provider<BearerTokenResult> bearerToken;
     *
     * public void someMethod() {
     *     BearerTokenResult result = bearerToken.get();
     *     switch (result.getStatus()) {
     *         case FULLY_VERIFIED:
     *             AccessTokenContent token = result.getAccessTokenContent().get();
     *             // Use validated token
     *             break;
     *         case PARSING_ERROR:
     *             // Handle parsing errors with detailed information
     *             EventType eventType = result.getErrorEventType().get();
     *             String message = result.getErrorMessage().get();
     *             break;
     *         default:
     *             // Handle other validation failures
     *     }
     * }
     * }</pre>
     *
     * @param injectionPoint the CDI injection point containing the BearerToken annotation
     * @return the BearerTokenResult containing detailed validation information
     */
   
    @Produces
    @BearerToken
    public BearerTokenResult produceBearerTokenResult(InjectionPoint injectionPoint) {
        BearerToken annotation = injectionPoint.getAnnotated().getAnnotation(BearerToken.class);

        Set<String> requiredScopes = annotation != null ? Set.copyOf(List.of(annotation.requiredScopes())) : Set.of();
        Set<String> requiredRoles = annotation != null ? Set.copyOf(List.of(annotation.requiredRoles())) : Set.of();
        Set<String> requiredGroups = annotation != null ? Set.copyOf(List.of(annotation.requiredGroups())) : Set.of();

        return getBearerTokenResult(requiredScopes, requiredRoles, requiredGroups);
    }

    /**
     * Produces the current request's {@link JsonWebToken} for standard MP-JWT injection.
     * <p>
     * This enables the standard MicroProfile JWT Auth injection pattern:
     * <pre>{@code
     * @Inject JsonWebToken callerPrincipal;
     * }</pre>
     * <p>
     * The produced token wraps the validated {@link AccessTokenContent} of the current HTTP request in
     * a {@link JsonWebTokenAdapter}, which reads a claim without a known type from the payload of that
     * token. If no valid token is present, the bean is an empty {@link JsonWebToken} whose methods return
     * {@code null} or an empty set, and {@code 0} for the two time methods
     * (per MP-JWT spec: "an empty JsonWebToken is injected").
     *
     * <p>
     * The bean has the type {@link JsonWebToken} only. A {@code JsonWebToken} is a {@link Principal} as well;
     * with that type this bean and the one of {@link #producePrincipal()} would both match an injected
     * {@code Principal}, and the application would not build.
     *
     * @return the validated JsonWebToken, or an empty token if not authenticated
     */
    @Produces
    @RequestScoped
    @Typed(JsonWebToken.class)
    public JsonWebToken produceJsonWebToken() {
        return getAccessTokenContent()
                .<JsonWebToken>map(content -> new JsonWebTokenAdapter(content,
                        () -> tokenValidator.getRawClaims(content)))
                .orElse(EmptyJsonWebToken.INSTANCE);
    }

    /**
     * Produces the current request's {@link Principal} for standard Jakarta Security injection.
     * <p>
     * This enables the standard Jakarta Security injection pattern:
     * <pre>{@code
     * @Inject Principal principal;
     * }</pre>
     * <p>
     * The {@link JsonWebToken} is resolved through the CDI container (rather than by
     * calling {@link #produceJsonWebToken()} directly), so both injections hand out the one
     * {@code @RequestScoped} instance of the request.
     *
     * @return the validated Principal (which is the JsonWebToken), or an empty principal
     */
    @Produces
    @RequestScoped
    public Principal producePrincipal() {
        return jsonWebTokenProvider.get();
    }
}