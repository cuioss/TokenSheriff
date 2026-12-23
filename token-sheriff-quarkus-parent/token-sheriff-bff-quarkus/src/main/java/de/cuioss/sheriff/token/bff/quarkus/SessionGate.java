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
import java.util.stream.Stream;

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

    /** The number of locks, and so the most requests that decide about a refresh at the same time. */
    static final int REFRESH_LOCKS = 64;

    private final ServerSessionCookieBinding sessions;
    private final Refresh refresh;
    private final SessionSideTable sideTable;
    private final boolean augmented;

    /** Striped by the session's reference: a fixed number, whatever the number of sessions. */
    private final Object[] refreshLocks = Stream.generate(Object::new).limit(REFRESH_LOCKS).toArray();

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
        // One request of a session at a time decides about a refresh: a second one waits, and then finds the
        // instant the first one recorded, so that overlapping requests send one token request, not one each.
        synchronized (refreshLocks[Math.floorMod(Long.hashCode(reference), refreshLocks.length)]) {
            if (sideTable.mayRefresh(reference)) {
                return admittedAfterRefresh(cookieHeader, handle.get(), reference);
            }
        }
        // Read again: the request may have waited for another request's refresh, which rebuilt the record,
        // and the session may have ended or its handle been retired in the meantime.
        return sessions.resolve(cookieHeader).map(session -> admitted(cookieHeader, session))
                .orElse(Admission.NO_SESSION);
    }

    /**
     * Asks for the refresh and reads the session again, whatever the outcome: the record may have been
     * rebuilt from the new ID token, and the session may have ended while the identity provider, or the
     * discovery of its metadata, was waited for. The instant is kept only when a token request was sent,
     * answered or refused, and only for a cookie that still names a session: the instant of one that does
     * not is dropped again, so that no entry outlives its session.
     */
    private Admission admittedAfterRefresh(@Nullable String cookieHeader, SessionHandle handle, long reference) {
        SessionRefreshOutcome outcome = refreshed(handle);
        if (outcome == SessionRefreshOutcome.GONE) {
            return new Admission(null, Map.of(), sessions.clearingSetCookieHeaders());
        }
        if (outcome == SessionRefreshOutcome.HANDLE_RETIRED) {
            return Admission.NO_SESSION;
        }
        if (outcome == null || outcome == SessionRefreshOutcome.REFRESHED) {
            sideTable.refreshed(reference);
        }
        // Read after the instant is recorded, not before: an end that is announced from here on drops the
        // instant, and one that was announced before is seen by this read.
        Optional<ResolvedSession> resolved = sessions.resolve(cookieHeader);
        if (resolved.isEmpty()) {
            sideTable.notRefreshed(reference);
        }
        return resolved.map(session -> admitted(cookieHeader, session)).orElse(Admission.NO_SESSION);
    }

    /** The last two steps: the values of an augmented session, then the access. */
    private Admission admitted(@Nullable String cookieHeader, ResolvedSession session) {
        Map<String, Object> values = sideTable.valuesOf(session.sessionReference());
        if (values == null && augmented) {
            return Admission.NO_SESSION;
        }
        List<String> cookies = sessions.recordAccess(cookieHeader);
        return new Admission(session, values == null ? Map.of() : values, cookies);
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
