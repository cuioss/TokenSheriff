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

import de.cuioss.sheriff.token.bff.quarkus.BffRequest.Proof;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import org.jspecify.annotations.Nullable;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The anti-CSRF check of unsafe requests ({@code BFF-4}, ADR-0033 Q8). It has no switch: no setting, and no
 * value of one, makes it pass a request it would refuse.
 *
 * <h2>The check</h2>
 * A request of a safe method — {@code GET}, {@code HEAD}, {@code OPTIONS}, {@code TRACE} (RFC 9110, section
 * 9.2.1) — passes. Any other passes when a page that may call caused it, which the browser states in one of
 * two headers a page cannot set: {@code Origin} names a trusted origin, or {@code Sec-Fetch-Site} is
 * {@code same-origin}. The trusted origins are the origin of the client's redirect URI and those the
 * operator added. A request that carries neither proof is refused: a browser sends {@code Origin} on every
 * unsafe request, so a request without it is not a browser's, or its headers were stripped on the way.
 * {@code Origin: null}, which a sandboxed frame or a redirect chain sends, is no trusted origin.
 * <p>
 * With the anti-CSRF token enabled, a request that carries a live session must also present that session's
 * token ({@link CsrfTokens}) in the {@value BffRequest#CSRF_TOKEN} header. A request without a live session
 * has no token to present and none is asked of it.
 *
 * <h2>Where it applies</h2>
 * {@code BffRoutes} applies it to every unsafe request that carries the session cookie, whatever path of
 * the application it asks for, and {@link BffEndpoints#logout} to every logout. Two paths are never
 * checked: the authorization callback, which the identity provider's redirect reaches cross-site by design
 * and which {@code state} and the browser-bound pending login protect, and the back-channel logout
 * receiver, which no browser calls and the signed logout token protects.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
final class CsrfDefence {

    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");

    private final Set<String> trustedOrigins;
    private final SessionCookieBinding sessions;
    private final @Nullable CsrfTokens tokens;

    /**
     * @param settings the trusted origins, and whether the token is enabled
     * @param sessions resolves the session whose token a request must present
     * @param tokens   the tokens of the sessions; asked only when the token is enabled
     */
    CsrfDefence(BffSettings.Csrf settings, SessionCookieBinding sessions, CsrfTokens tokens) {
        this.trustedOrigins = settings.trustedOrigins();
        this.sessions = Objects.requireNonNull(sessions, "sessions must not be null");
        this.tokens = settings.token() ? Objects.requireNonNull(tokens, "tokens must not be null") : null;
    }

    /**
     * @param method the request's method, in upper case as HTTP names it
     * @return whether the method is safe, so that the check does not apply
     */
    static boolean isSafe(String method) {
        return SAFE_METHODS.contains(method);
    }

    /**
     * The whole check for one request.
     *
     * @param method       the request's method
     * @param proof        what the request says about where it comes from
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     * @return the reason the request is refused for, a fixed text that quotes nothing of the request; empty
     *         when it passes
     */
    Optional<String> refusal(String method, Proof proof, @Nullable String cookieHeader) {
        if (isSafe(method)) {
            return Optional.empty();
        }
        return originRefusal(proof).or(() -> tokenRefusal(proof, cookieHeader));
    }

    /**
     * The half that reads headers only and never blocks.
     *
     * @param proof what the request says about where it comes from
     * @return the reason an unsafe request with this proof is refused for; empty when it passes
     */
    Optional<String> originRefusal(Proof proof) {
        String origin = proof.origin();
        if (proof.isSameOrigin() || (origin != null && trustedOrigins.contains(origin.toLowerCase(Locale.ROOT)))) {
            return Optional.empty();
        }
        return Optional.of(origin == null ? "the request names no origin and is not marked same-origin"
                : "the request's origin is not trusted");
    }

    /** @return whether {@link #tokenRefusal} can refuse a request, so that a caller has to ask it */
    boolean checksToken() {
        return tokens != null;
    }

    /**
     * The half that resolves the session, which may block.
     *
     * @param proof        what the request says about where it comes from
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     * @return the reason an unsafe request is refused for; empty when the token is not enabled, the request
     *         carries no live session, or it presents that session's token
     */
    Optional<String> tokenRefusal(Proof proof, @Nullable String cookieHeader) {
        if (tokens == null) {
            return Optional.empty();
        }
        Optional<ResolvedSession> session = sessions.resolve(cookieHeader);
        if (session.isEmpty() || tokens.matches(session.get(), proof.csrfToken())) {
            return Optional.empty();
        }
        return Optional.of(proof.csrfToken() == null ? "the request carries no anti-CSRF token"
                : "the anti-CSRF token is not the session's");
    }
}
