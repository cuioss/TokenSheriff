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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The session-info view ({@code SESSION-10}; ADR-0033 Q11): one framework-neutral answer to "is this
 * browser logged in, and as whom" that every consumer serves from its own edge — a gateway pipeline as well
 * as the BFF extension.
 * <p>
 * <strong>In and out.</strong> {@link #view} takes the raw request {@code Cookie} header and the raw claim
 * selection and returns a {@link SessionInfoOutcome}: a status, a JSON body as a map, and headers. It reads
 * no request and writes no response.
 * <p>
 * <strong>What it discloses.</strong> The body of a {@code 200} holds two members:
 * <ul>
 *   <li>{@value #CLAIMS_MEMBER} — the selected claims the operator's {@link SessionInfoClaimFilter} allows.
 *       Their source is the session's validated ID token, read through the {@link SessionInfoClaimSource}
 *       in the JSON types the token gives them — an array stays an array, a number a number — and the
 *       members the application's {@link SessionInfoContributor contributors} offer;</li>
 *   <li>{@value #SESSION_MEMBER} — the session's metadata: {@value #EXPIRES_AT}, the absolute deadline;
 *       {@value #AUTH_TIME} and {@value #ACR} of the session record, each when the record holds it; and
 *       {@value #CSRF_TOKEN} when an anti-CSRF token source is configured and has a token for the session
 *       (ADR-0033 Q8). The instants are ISO-8601 text.</li>
 * </ul>
 * No access, refresh or ID token ever appears in a body.
 * <p>
 * <strong>Selection.</strong> No selection, or a blank one, answers the filter's default view. {@value
 * #FULL_VIEW} answers every allowed claim. Otherwise the selection is a comma-separated list of claim names.
 * A list that names a claim outside the allowlist is refused as a whole with {@code 403}, before anything
 * is read or disclosed; the refusal does not say which name it was.
 * <p>
 * <strong>The allowlist caps every source.</strong> A claim outside the allowlist is never disclosed: not
 * from the ID token, and not from a contributor, whose members pass the same filter and the same selection.
 * A contributed member with the name of a claim the validated ID token holds is dropped, so a contributor
 * cannot replace a validated claim either. An empty allowlist discloses no claim, and the view then still
 * answers the session's metadata.
 * <p>
 * <strong>An ID token that does not validate discloses nothing.</strong> When the session holds no ID token,
 * or its token no longer validates — it has expired without a refresh that renewed it, for one — the view
 * discloses no claim of it and still answers {@code 200} with the session's metadata and the allowed
 * contributed members: the session is live, and the view is also the logged-in sentinel. A token that does not
 * name the session's own {@code iss} and {@code sub} discloses nothing either: its claims are not those of the
 * user the page shows.
 * <p>
 * <strong>No session is {@code 401}, never a redirect.</strong> The view is polled by script; where the
 * browser navigates next is the client's decision. Every outcome carries {@code Cache-Control: no-store}.
 * <p>
 * <strong>A poll keeps no session alive.</strong> The view only {@link SessionCookieBinding#resolve
 * resolves} the session and never records an access, so the idle deadline of a session that is only polled
 * passes as if nobody had asked.
 * <p>
 * The class holds no mutable state and is thread-safe when its collaborators are.
 *
 * @since 1.0
 */
public final class SessionInfoView {

    private static final CuiLogger LOGGER = new CuiLogger(SessionInfoView.class);

    private static final String ISS = "iss";
    private static final String SUB = "sub";

    /** The selection that answers every claim the operator allows. */
    public static final String FULL_VIEW = "*";

    /** The body member that holds the disclosed claims. */
    public static final String CLAIMS_MEMBER = "claims";

    /** The body member that holds the session's metadata. */
    public static final String SESSION_MEMBER = "session";

    /** The metadata member that holds the session's absolute deadline. */
    public static final String EXPIRES_AT = "expires_at";

    /** The metadata member that holds the instant the issuer authenticated the subject. */
    public static final String AUTH_TIME = "auth_time";

    /** The metadata member that holds the session's authentication context class reference. */
    public static final String ACR = "acr";

    /**
     * The claims of an ID token that state who was authenticated, for whom, when and how. Only the validated
     * ID token discloses a claim of one of these names; a {@link SessionInfoContributor} never does, also
     * while the session's ID token does not validate.
     */
    public static final Set<String> PROTOCOL_CLAIMS = Set.of(ISS, SUB, "aud", "exp", "iat", "nbf", "jti",
            AUTH_TIME, "nonce", ACR, "amr", "azp", "sid", "at_hash", "c_hash");

    /** The metadata member that holds the anti-CSRF token, when one is configured. */
    public static final String CSRF_TOKEN = "csrf_token";

    private static final char SELECTION_SEPARATOR = ',';

    private final SessionCookieBinding sessionCookieBinding;
    private final SessionInfoClaimFilter claimFilter;
    private final SessionInfoClaimSource claimSource;
    private final List<SessionInfoContributor> contributors;
    private final @Nullable CsrfTokenSource csrfTokenSource;

    /**
     * Creates a view without contributors and without an anti-CSRF token.
     *
     * @param sessionCookieBinding the binding that resolves the request's session, never {@code null}
     * @param claimFilter          the operator's allowlist and default view, never {@code null}
     * @param claimSource          the projection of the session's ID token, never {@code null}
     */
    public SessionInfoView(SessionCookieBinding sessionCookieBinding, SessionInfoClaimFilter claimFilter,
            SessionInfoClaimSource claimSource) {
        this(sessionCookieBinding, claimFilter, claimSource, List.of(), null);
    }

    /**
     * Creates a view.
     *
     * @param sessionCookieBinding the binding that resolves the request's session, never {@code null}
     * @param claimFilter          the operator's allowlist and default view, never {@code null}
     * @param claimSource          the projection of the session's ID token, never {@code null}
     * @param contributors         the application's contributors, asked in this order; the list is copied,
     *                             never {@code null}, and holds no {@code null} element. When two offer a
     *                             member of the same name, the first one's is kept
     * @param csrfTokenSource      the source of the session's anti-CSRF token, or {@code null} when that
     *                             optional token is not enabled
     * @throws NullPointerException if a mandatory argument or a contributor is {@code null}
     */
    public SessionInfoView(SessionCookieBinding sessionCookieBinding, SessionInfoClaimFilter claimFilter,
            SessionInfoClaimSource claimSource, List<SessionInfoContributor> contributors,
            @Nullable CsrfTokenSource csrfTokenSource) {
        this.sessionCookieBinding = Objects.requireNonNull(sessionCookieBinding,
                "sessionCookieBinding must not be null");
        this.claimFilter = Objects.requireNonNull(claimFilter, "claimFilter must not be null");
        this.claimSource = Objects.requireNonNull(claimSource, "claimSource must not be null");
        this.contributors = List.copyOf(Objects.requireNonNull(contributors, "contributors must not be null"));
        this.csrfTokenSource = csrfTokenSource;
    }

    /**
     * Answers one request for the view.
     *
     * @param cookieHeader    the raw request {@code Cookie} header, may be absent
     * @param claimsSelection the raw claim selection: absent or blank for the default view,
     *                        {@value #FULL_VIEW} for every allowed claim, otherwise claim names separated
     *                        by commas; may be absent
     * @return the view as {@code 200}; {@code 401} problem JSON when the request carries no live session;
     *         {@code 403} problem JSON when the selection names a claim outside the allowlist. Every
     *         outcome carries {@code Cache-Control: no-store}
     * @throws RuntimeException whatever a contributor or the anti-CSRF token source throws; nothing is
     *                          disclosed then
     */
    public SessionInfoOutcome view(@Nullable String cookieHeader, @Nullable String claimsSelection) {
        Optional<ResolvedSession> resolved = sessionCookieBinding.resolve(cookieHeader);
        if (resolved.isEmpty()) {
            LOGGER.debug("Session-info request without a live session: 401");
            return SessionInfoOutcome.unauthenticated();
        }
        Optional<Collection<String>> selection = select(claimsSelection);
        if (selection.isEmpty()) {
            LOGGER.debug("Session-info request names a claim outside the allowlist: 403");
            return SessionInfoOutcome.forbidden();
        }
        ResolvedSession session = resolved.get();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put(CLAIMS_MEMBER, claimFilter.filter(candidates(session), selection.get()));
        body.put(SESSION_MEMBER, metadata(session));
        return SessionInfoOutcome.disclosed(body);
    }

    /**
     * Reads the selection.
     *
     * @return the selected claim names, all of them allowed; empty when the selection names a claim outside
     *         the allowlist
     */
    private Optional<Collection<String>> select(@Nullable String claimsSelection) {
        if (claimsSelection == null || claimsSelection.isBlank()) {
            return Optional.of(claimFilter.defaultView());
        }
        if (FULL_VIEW.equals(claimsSelection.strip())) {
            return Optional.of(claimFilter.allowedClaims());
        }
        Set<String> requested = new LinkedHashSet<>();
        int start = 0;
        while (start <= claimsSelection.length()) {
            int end = claimsSelection.indexOf(SELECTION_SEPARATOR, start);
            if (end < 0) {
                end = claimsSelection.length();
            }
            String claim = claimsSelection.substring(start, end).strip();
            if (!claim.isEmpty()) {
                if (!claimFilter.isAllowed(claim)) {
                    return Optional.empty();
                }
                requested.add(claim);
            }
            start = end + 1;
        }
        return Optional.of(requested.isEmpty() ? claimFilter.defaultView() : requested);
    }

    /**
     * Collects what may be disclosed for the session before the allowlist is applied: the contributed
     * members, and over them the claims of the validated ID token, which a contributed member never
     * replaces. A contributed member with the name of a {@link #PROTOCOL_CLAIMS protocol claim} is dropped
     * whether or not the token validates, so what identifies the user and the authentication is never
     * application-supplied.
     */
    private Map<String, Object> candidates(ResolvedSession session) {
        Map<String, Object> tokenClaims = tokenClaims(session);
        Map<String, Object> candidates = new LinkedHashMap<>();
        for (SessionInfoContributor contributor : contributors) {
            contributor.contribute(session).forEach((name, value) -> {
                if (value != null && !PROTOCOL_CLAIMS.contains(name) && !tokenClaims.containsKey(name)) {
                    candidates.putIfAbsent(name, value);
                }
            });
        }
        candidates.putAll(tokenClaims);
        return candidates;
    }

    /**
     * The validated claims of the session's ID token; none when it holds no ID token, when that token does not
     * validate, or when it does not name the session's end-user.
     */
    private Map<String, Object> tokenClaims(ResolvedSession session) {
        Optional<String> idToken = sessionCookieBinding.tokens(session).map(StoredToken::idToken);
        if (idToken.isEmpty()) {
            return Map.of();
        }
        try {
            Map<String, Object> claims = claimSource.claims(idToken.get());
            SessionRecord sessionRecord = session.sessionRecord();
            if (sessionRecord.iss().equals(claims.get(ISS)) && sessionRecord.sub().equals(claims.get(SUB))) {
                return claims;
            }
            LOGGER.debug("Session-info view discloses no ID-token claim: the token names another end-user");
            return Map.of();
        } catch (TokenValidationException e) {
            // The session is live, but its ID token does not validate now: no claim of it is disclosed.
            LOGGER.debug("Session-info view discloses no ID-token claim: the token does not validate (%s)",
                    e.getEventType());
            return Map.of();
        }
    }

    private Map<String, Object> metadata(ResolvedSession session) {
        SessionRecord sessionRecord = session.sessionRecord();
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put(EXPIRES_AT, session.absoluteDeadline().toString());
        Instant authTime = sessionRecord.authTime();
        if (authTime != null) {
            metadata.put(AUTH_TIME, authTime.toString());
        }
        String acr = sessionRecord.acr();
        if (acr != null) {
            metadata.put(ACR, acr);
        }
        if (csrfTokenSource != null) {
            csrfTokenSource.csrfToken(session).ifPresent(token -> metadata.put(CSRF_TOKEN, token));
        }
        return Collections.unmodifiableMap(metadata);
    }

    /**
     * The source of a session's anti-CSRF token (ADR-0033 Q8). The token is optional: a consumer that
     * enables it hands the view this source, and the token then travels in the session's metadata, so the
     * client needs no further endpoint for it. The module mints and checks no such token itself.
     *
     * @since 1.0
     */
    @FunctionalInterface
    public interface CsrfTokenSource {

        /**
         * @param session the live session the view is answered for, never {@code null}
         * @return the session's anti-CSRF token; empty when the session has none
         */
        Optional<String> csrfToken(ResolvedSession session);
    }
}
