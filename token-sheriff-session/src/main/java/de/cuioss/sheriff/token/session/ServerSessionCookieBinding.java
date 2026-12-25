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
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The server-mode {@link SessionCookieBinding} ({@code SESSION-9}): a thin layer over a
 * {@link SessionBinding} that reads the session's {@link SessionHandle} from the request's {@code Cookie}
 * header and writes it into a hardened {@code Set-Cookie} value.
 * <p>
 * <strong>The cookie carries the handle and nothing else.</strong> The record, the tokens and the internal
 * session id stay behind the {@link SessionBinding}. Every value this class emits is
 * {@code Path=/; Secure; HttpOnly} with the configured {@code SameSite}, so a name with the {@code __Host-}
 * prefix is honoured by the browser. {@code Max-Age} is the time left until the session's absolute deadline,
 * in whole seconds rounded up, so the browser drops the cookie when the session ends and never before.
 * <p>
 * <strong>The name carries the {@code __Host-} prefix.</strong> A browser accepts a cookie of such a name
 * only from the host itself, over HTTPS, with {@code Path=/} and without a {@code Domain} — so a sibling
 * host or a plain-HTTP response cannot plant a session cookie. A name without the prefix is refused at
 * construction.
 * <p>
 * <strong>Reading the cookie.</strong> The header is split at each {@code ;}. A pair whose name — the text
 * before its first {@code =}, spaces and tabs around it removed — equals the configured name exactly names
 * the session, and its value must be a handle in the one spelling {@link SessionHandle#parse} accepts. A
 * header that carries the name more than once names no session: under the prefix a browser holds one
 * cookie of the name, so a second pair was not set by this host, and no rule could tell which of the two
 * was. Anything else — an absent or empty header, no pair of that name, a value that is no handle — names no
 * session either; nothing is thrown for what a browser sent. The scan reads each character of the header a
 * bounded number of times.
 * <p>
 * <strong>Writes.</strong> {@link #bind} ends the session the request's cookie names and creates the new
 * one through {@link SessionBinding#bindReplacing}; without a readable cookie it is
 * {@link SessionBinding#bind}. It then stores the grant's tokens under the new handle through
 * {@link SessionBinding#storeTokens}, which writes only while that handle names a live session.
 * {@link #reissue} is {@link SessionBinding#reissue(ResolvedSession, SessionRecord, StoredToken)}: a
 * compare-and-set on the record and on the handle the session was resolved under that writes the grant's
 * tokens in the same step, so a step-up that lost to a logout, a refresh or another re-issue writes nothing,
 * and a refresh in flight writes nothing onto the stepped-up record. A session that ended in between yields
 * an empty result. When the token write fails, the session — which no cookie reaches yet — is ended, with
 * the cause {@link SessionEndCause#LOGOUT}, and the failure reaches the caller, so no session is left
 * behind that holds the new record without its tokens.
 * <p>
 * The binding holds a server-side index and reports {@link IdpTermination#SUPPORTED}. It holds no state of
 * its own and is thread-safe when its {@link SessionBinding} is.
 *
 * @since 1.0
 */
public final class ServerSessionCookieBinding implements SessionCookieBinding {

    /** The default session-cookie name, with the {@code __Host-} prefix. */
    public static final String DEFAULT_COOKIE_NAME = "__Host-sheriff-session";

    /** The separators RFC 6265 excludes from a cookie name, beside control characters and the space. */
    private static final String NAME_SEPARATORS = "()<>@,;:\\\"/[]?={}";

    private static final String CLEARED_MAX_AGE = "0";

    private static final String HOST_PREFIX = "__Host-";

    private final SessionBinding sessionBinding;
    private final String cookieName;
    private final String attributes;
    private final Clock clock;

    /**
     * Creates a binding with the {@link #DEFAULT_COOKIE_NAME}, {@link SameSite#LAX} and the UTC system
     * clock.
     *
     * @param sessionBinding the handle-level binding that holds the sessions, never {@code null}
     */
    public ServerSessionCookieBinding(SessionBinding sessionBinding) {
        this(sessionBinding, DEFAULT_COOKIE_NAME, SameSite.LAX, Clock.systemUTC());
    }

    /**
     * Creates a binding.
     *
     * @param sessionBinding the handle-level binding that holds the sessions, never {@code null}
     * @param cookieName     the name of the session cookie: an RFC 6265 token that starts with
     *                       {@code __Host-} and continues after it, never {@code null}
     * @param sameSite       the {@code SameSite} attribute of the session cookie, never {@code null}
     * @param clock          the clock a cookie's {@code Max-Age} is computed against — the clock of
     *                       {@code sessionBinding}; never {@code null}
     * @throws IllegalArgumentException if {@code cookieName} is empty, holds a character outside the
     *                                  token characters of RFC 6265, or is not a name with the
     *                                  {@code __Host-} prefix
     */
    public ServerSessionCookieBinding(SessionBinding sessionBinding, String cookieName, SameSite sameSite,
            Clock clock) {
        this.sessionBinding = Objects.requireNonNull(sessionBinding, "sessionBinding must not be null");
        this.cookieName = requireToken(Objects.requireNonNull(cookieName, "cookieName must not be null"));
        this.attributes = "; Path=/; Secure; HttpOnly; SameSite="
                + Objects.requireNonNull(sameSite, "sameSite must not be null").attributeValue;
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    /**
     * Reads the session handle a request carries. For the callers that work on the handle-level seam of this
     * mode: {@link SessionRefreshCoordinator#refreshIfDue} and {@link SessionLogout#logout}.
     *
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     * @return the handle; empty when the header carries no session cookie or its value is no handle
     */
    public Optional<SessionHandle> handle(@Nullable String cookieHeader) {
        return cookieValue(cookieHeader).flatMap(SessionHandle::parse);
    }

    @Override
    public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
            StoredToken tokens) {
        Objects.requireNonNull(sessionRecord, "sessionRecord must not be null");
        Objects.requireNonNull(tokens, "tokens must not be null");
        Optional<SessionHandle> presented = handle(cookieHeader);
        SessionHandle created = presented.isPresent()
                ? sessionBinding.bindReplacing(presented.get(), sessionRecord)
                : sessionBinding.bind(sessionRecord);
        return bound(created, tokens);
    }

    @Override
    public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
        return handle(cookieHeader).flatMap(sessionBinding::resolve);
    }

    /**
     * {@inheritDoc}
     * <p>
     * The last access lives in the store, so the browser needs no cookie for it: the result is always empty.
     */
    @Override
    public List<String> recordAccess(@Nullable String cookieHeader) {
        handle(cookieHeader).ifPresent(sessionBinding::recordAccess);
        return List.of();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The handle is kept, so a written replacement needs no cookie: the list is always empty.
     */
    @Override
    public PersistResult persist(ResolvedSession basis, SessionRecord replacement) {
        return new PersistResult(sessionBinding.persist(basis, replacement), List.of());
    }

    /**
     * {@inheritDoc}
     * <p>
     * The answer is built from what the write left, not from a second look at the session: a session that ends
     * right after the write is answered like one that ends after this call has returned, so the caller learns
     * which grant was replaced.
     */
    @Override
    public Optional<BoundSession> reissue(ResolvedSession basis, SessionRecord replacement, StoredToken tokens) {
        Objects.requireNonNull(tokens, "tokens must not be null");
        return sessionBinding.reissue(basis, replacement, tokens).map(reissued -> new BoundSession(
                reissued.session(), List.of(setCookie(reissued.handle(), reissued.session())),
                reissued.replacedTokens()));
    }

    @Override
    public Optional<StoredToken> tokens(ResolvedSession session) {
        return sessionBinding.tokens(session);
    }

    @Override
    public Optional<StoredToken> end(@Nullable String cookieHeader) {
        return handle(cookieHeader).flatMap(sessionBinding::end);
    }

    @Override
    public int endAll(LogoutSessionSelector selector) {
        return sessionBinding.endAll(selector);
    }

    @Override
    public IdpTermination idpTermination() {
        return IdpTermination.SUPPORTED;
    }

    @Override
    public List<String> clearingSetCookieHeaders() {
        return List.of(cookieName + "=; Max-Age=" + CLEARED_MAX_AGE + attributes);
    }

    /**
     * Stores the grant's tokens under the handle a creating or re-issuing write just handed out, and builds
     * the cookie for it.
     *
     * @return the bound session; empty when the session ended before its tokens were held, or between the
     *         token write and the read of its deadline
     */
    private Optional<BoundSession> bound(SessionHandle handle, StoredToken tokens) {
        if (!storeOrEnd(handle, tokens)) {
            return Optional.empty();
        }
        return boundAt(handle);
    }

    /** The session a handle names now, with the cookie that carries the handle; empty when it has ended. */
    private Optional<BoundSession> boundAt(SessionHandle handle) {
        return sessionBinding.resolve(handle)
                .map(session -> new BoundSession(session, List.of(setCookie(handle, session))));
    }

    /**
     * Writes the tokens while the handle names a live session. When the write fails, the session is ended
     * before the failure leaves this method: the browser holds no cookie for the handle yet, so a session
     * kept here would hold the new record without its tokens and be reachable by no one.
     */
    private boolean storeOrEnd(SessionHandle handle, StoredToken tokens) {
        boolean completed = false;
        try {
            boolean written = sessionBinding.storeTokens(handle, tokens);
            completed = true;
            return written;
        } finally {
            if (!completed) {
                endUnreachable(handle);
            }
        }
    }

    private void endUnreachable(SessionHandle handle) {
        try {
            sessionBinding.end(handle);
        } catch (IllegalStateException _) {
            // The session has ended; the binding logged the failed clear of its tokens. The failure of the
            // token write is the one the caller is owed, and it is already on its way.
        }
    }

    private String setCookie(SessionHandle handle, ResolvedSession session) {
        return cookieName + "=" + handle.value() + "; Max-Age="
                + maxAge(Duration.between(clock.instant(), session.absoluteDeadline())) + attributes;
    }

    /**
     * The whole seconds a cookie lives for a session with {@code remaining} left: rounded up, because
     * {@code Max-Age=0} deletes the cookie and a session in its last fraction of a second is still live.
     */
    private static long maxAge(Duration remaining) {
        if (!remaining.isPositive()) {
            return 0L;
        }
        return remaining.toNanosPart() == 0 ? remaining.toSeconds() : remaining.toSeconds() + 1;
    }

    /**
     * The value of the one pair of the header that carries the session cookie's name.
     *
     * @return the value, spaces and tabs around it removed; empty when the header is absent, holds no pair
     *         of that name, or holds more than one
     */
    private Optional<String> cookieValue(@Nullable String cookieHeader) {
        if (cookieHeader == null) {
            return Optional.empty();
        }
        String found = null;
        int start = 0;
        int length = cookieHeader.length();
        while (start <= length) {
            int end = cookieHeader.indexOf(';', start);
            if (end < 0) {
                end = length;
            }
            // Searched inside the pair only: a header of many pairs without '=' is read once, not once
            // per pair.
            int separator = cookieHeader.indexOf('=', start, end);
            if (separator >= 0 && cookieName.equals(trimBlanks(cookieHeader, start, separator))) {
                if (found != null) {
                    return Optional.empty();
                }
                found = trimBlanks(cookieHeader, separator + 1, end);
            }
            start = end + 1;
        }
        return Optional.ofNullable(found);
    }

    /** The part of {@code text} from {@code from} to {@code to} without the spaces and tabs around it. */
    private static String trimBlanks(String text, int from, int to) {
        int start = from;
        int end = to;
        while (start < end && isBlank(text.charAt(start))) {
            start++;
        }
        while (end > start && isBlank(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(start, end);
    }

    private static boolean isBlank(char character) {
        return character == ' ' || character == '\t';
    }

    private static String requireToken(String name) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException("cookieName must not be empty");
        }
        for (int index = 0;index < name.length();index++) {
            char character = name.charAt(index);
            if (character <= ' ' || character >= 0x7f || NAME_SEPARATORS.indexOf(character) >= 0) {
                throw new IllegalArgumentException(
                        "cookieName must be an RFC 6265 token, but holds a character that is none at index "
                                + index);
            }
        }
        if (!name.startsWith(HOST_PREFIX) || name.length() == HOST_PREFIX.length()) {
            throw new IllegalArgumentException("cookieName must start with " + HOST_PREFIX
                    + " and continue after it");
        }
        return name;
    }

    /**
     * The {@code SameSite} attribute of the session cookie (ADR-0033 Q4). {@code None} is not offered: a
     * session cookie sent on every cross-site request would lean on the request checks alone.
     *
     * @since 1.0
     */
    public enum SameSite {

        /**
         * The default: the cookie is sent on a top-level navigation from another site, so a callback that
         * arrives as a redirect carries it.
         */
        LAX("Lax"),

        /**
         * The cookie is sent on same-site requests only. A callback that arrives from the identity provider
         * does not carry it, so the consumer answers the callback with a same-origin page that navigates on.
         */
        STRICT("Strict");

        private final String attributeValue;

        SameSite(String attributeValue) {
            this.attributeValue = attributeValue;
        }
    }
}
