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

import de.cuioss.sheriff.token.bff.quarkus.BffLogMessages.WARN;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import de.cuioss.tools.logging.CuiLogger;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Admits a request by its session ({@code BFF-5}, {@code BFF-10}): the framework-free half of the identity
 * filter. It blocks — the session's tokens may be refreshed at the identity provider — and is called off
 * the event loop.
 *
 * <h2>What an admitted request went through</h2>
 * <ol>
 *   <li>The request's cookie names a live session.</li>
 *   <li>The session's tokens are refreshed when they are due, before anything is read for the identity, so
 *       groups the identity provider changed take effect on this request. A token request is sent for a
 *       session at most once per {@link SessionSideTable#MIN_REFRESH_INTERVAL}, whether it was answered
 *       or refused: an identity provider that states no {@code expires_in} makes every call due, and one
 *       that cannot be reached refuses every call, and without the bound every request of the session
 *       would send a token request.</li>
 *   <li>With a {@link SessionAugmentor} in the application, this process holds the values of the session's
 *       login.</li>
 *   <li>Last, and only then, the access is recorded, which moves the session's idle deadline
 *       ({@code SESSION-2}).</li>
 * </ol>
 * A request that fails one of the first three is not admitted, and no access is recorded for it. A session
 * the third step refuses has had its refresh by then.
 *
 * <h2>The outcomes of a refresh</h2>
 * {@code REFRESHED}, {@code NOT_DUE}, {@code BACKING_OFF} and {@code NOT_REFRESHABLE} let the request go on
 * when its cookie still names a session afterwards: the session is read again, since it may have ended while
 * the identity provider, or the discovery of its metadata, was waited for.
 * {@code GONE} — the session ended, by the refresh or before it — is answered as a request without a
 * session, and the session cookie is cleared. {@code HANDLE_RETIRED} is answered the same way but the
 * cookie is left alone: a step-up re-issued it, the browser may already hold the new one under the same
 * name, and clearing it would take a living session from the user. A refresh that is refused with an
 * exception has either ended the session or kept it for a later try: the request goes on when its cookie
 * still names a session, and is answered as one without a session when it does not — without clearing the
 * cookie, since the gate cannot tell an ended session from a retired cookie then.
 * <p>
 * The class is thread-safe.
 *
 * @since 1.0
 */
final class SessionGate {

    private static final CuiLogger LOGGER = new CuiLogger(SessionGate.class);

    private final ServerSessionCookieBinding sessions;
    private final Refresh refresh;
    private final SessionSideTable sideTable;
    private final boolean augmented;

    /**
     * The sessions a request is deciding about a refresh for, by reference; completed and removed when it has
     * decided. An entry exists only while such a request runs, and it belongs to one session: a token request
     * that takes long holds up no other session.
     */
    private final ConcurrentMap<Long, Decision> deciding = new ConcurrentHashMap<>();

    /**
     * What a request decides about a refresh.
     *
     * @param handle the handle of the request
     * @param gone   completed with whether that handle turned out to name no session any more
     */
    private record Decision(SessionHandle handle, CompletableFuture<Boolean> gone) {
    }

    /**
     * @param sessions  the cookie-level seam of the session module
     * @param refresh   refreshes a session's tokens when they are due
     * @param sideTable what the extension keeps per session
     * @param augmented whether the application has a {@link SessionAugmentor}, so that a session without
     *                  stored values is not admitted
     */
    SessionGate(ServerSessionCookieBinding sessions, Refresh refresh, SessionSideTable sideTable, boolean augmented) {
        this.sessions = Objects.requireNonNull(sessions, "sessions must not be null");
        this.refresh = Objects.requireNonNull(refresh, "refresh must not be null");
        this.sideTable = Objects.requireNonNull(sideTable, "sideTable must not be null");
        this.augmented = augmented;
    }

    /**
     * Decides one request.
     *
     * @param cookieHeader the raw request {@code Cookie} header, may be absent
     * @return the admission
     */
    Admission admit(@Nullable String cookieHeader) {
        Optional<SessionHandle> handle = sessions.handle(cookieHeader);
        Optional<ResolvedSession> resolved = sessions.resolve(cookieHeader);
        if (handle.isEmpty() || resolved.isEmpty()) {
            return Admission.NO_SESSION;
        }
        long reference = resolved.get().sessionReference();
        // A running refresh is waited for whatever the clock says about the interval since the last one.
        if (!deciding.containsKey(reference) && !sideTable.mayRefresh(reference)) {
            return admitted(cookieHeader, reference);
        }
        // One request of a session at a time decides about a refresh: a second one waits for it and goes on
        // with what it did, so that overlapping requests send one token request, not one each. When the
        // handle of the first names no session any more, the cookie of a second one with the same handle is
        // cleared as well.
        Decision mine = new Decision(handle.get(), new CompletableFuture<>());
        Decision other = deciding.putIfAbsent(reference, mine);
        if (other != null) {
            boolean otherIsGone = other.gone().join();
            if (!other.handle().equals(mine.handle())) {
                // A step-up replaced one of the two handles. What was found for the other one says nothing
                // about this request's grant, which can be due itself: decided from the start. A token
                // request the other one sent counts, by the instant the side table keeps. A handle that is
                // replaced already does not come this far, so only requests under way at the step-up repeat it.
                return admit(cookieHeader);
            }
            return otherIsGone ? sessionGone() : admitted(cookieHeader, reference);
        }
        boolean gone = false;
        try {
            // Asked again: another request may have refreshed and left since the first answer.
            if (!sideTable.mayRefresh(reference)) {
                return admitted(cookieHeader, reference);
            }
            SessionRefreshOutcome outcome = refreshed(handle.get());
            gone = outcome == SessionRefreshOutcome.GONE;
            return admittedAfterRefresh(cookieHeader, outcome, reference);
        } finally {
            deciding.remove(reference, mine);
            mine.gone().complete(gone);
        }
    }

    /** A request of a session that is gone, whose cookie is cleared. */
    private Admission sessionGone() {
        return new Admission(null, Map.of(), sessions.clearingSetCookieHeaders());
    }

    /**
     * Goes on after the refresh was asked for. The instant is kept when a token request was sent, answered or refused; the
     * side table records none for a session whose end was announced meanwhile.
     */
    private Admission admittedAfterRefresh(@Nullable String cookieHeader, @Nullable SessionRefreshOutcome outcome,
            long reference) {
        if (outcome == SessionRefreshOutcome.GONE) {
            return sessionGone();
        }
        if (outcome == SessionRefreshOutcome.HANDLE_RETIRED) {
            return Admission.NO_SESSION;
        }
        if (outcome == null || outcome == SessionRefreshOutcome.REFRESHED) {
            sideTable.refreshed(reference);
        }
        return admitted(cookieHeader, reference);
    }

    /**
     * The last two steps: the values of an augmented session, then the access. The admission is built from
     * a read of the session made after the access was recorded. That read sees the record a refresh
     * rebuilt, of this request or of one it waited for, and it finds no session when the session ended or a
     * step-up retired the handle at any point before the access: the request is then not admitted.
     */
    private Admission admitted(@Nullable String cookieHeader, long reference) {
        Map<String, Object> values = sideTable.valuesOf(reference);
        if (values == null && augmented) {
            return Admission.NO_SESSION;
        }
        List<String> cookies = sessions.recordAccess(cookieHeader);
        return sessions.resolve(cookieHeader)
                .map(session -> new Admission(session, values == null ? Map.of() : values, cookies))
                .orElse(Admission.NO_SESSION);
    }

    /** @return the outcome; {@code null} when the refresh was refused with an exception */
    private @Nullable SessionRefreshOutcome refreshed(SessionHandle handle) {
        try {
            return refresh.refreshIfDue(handle);
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        catch (RuntimeException refusal) {
            // Deliberate broad catch: SessionRefreshCoordinator.refreshIfDue declares RuntimeException itself —
            // the refusal of the refresh, of any unchecked type — so there is nothing narrower to name. The
            // type is logged, never the message, which can quote what the provider answered.
            LOGGER.warn(WARN.SESSION_REFRESH_REFUSED, refusal.getClass().getSimpleName());
            return null;
        }
    }

    /**
     * Refreshes a session's tokens when they are due.
     *
     * @since 1.0
     */
    @FunctionalInterface
    interface Refresh {

        /**
         * @param handle the handle of the session
         * @return what was done
         * @throws RuntimeException the refusal of the refresh, as
         *                          {@link de.cuioss.sheriff.token.session.SessionRefreshCoordinator#refreshIfDue}
         *                          documents it
         */
        SessionRefreshOutcome refreshIfDue(SessionHandle handle);
    }

    /**
     * What the gate decided for one request.
     *
     * @param session          the session as it stands after a refresh; {@code null} when the request is not
     *                         admitted
     * @param values           the values the application's augmentors added at the session's login
     * @param setCookieHeaders the {@code Set-Cookie} values the answer must carry: what the recorded access
     *                         needs remembered, or the clearing cookies of a session that is gone
     * @since 1.0
     */
    record Admission(@Nullable ResolvedSession session, Map<String, Object> values, List<String> setCookieHeaders) {

        /** A request without a session, whose cookie is left alone. */
        static final Admission NO_SESSION = new Admission(null, Map.of(), List.of());

        /** Copies the values and the headers. */
        Admission {
            values = Map.copyOf(values);
            setCookieHeaders = List.copyOf(setCookieHeaders);
        }

        /** @return whether the request is admitted */
        boolean isAdmitted() {
            return session != null;
        }
    }
}
