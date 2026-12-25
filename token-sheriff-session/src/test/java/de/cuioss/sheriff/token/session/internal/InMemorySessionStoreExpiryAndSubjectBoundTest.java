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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.internal.InMemorySessionStore.ReplaceOutcome;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the two writes that keep a session — {@link InMemorySessionStore#reissue} and
 * {@link InMemorySessionStore#replaceIfCurrent} — against the two rules they must not bypass:
 * a session expired at the caller's instant is gone (evicted and reported once, nothing written), and a
 * live session's {@code iss} and {@code sub} are fixed for its life: a replacement that would move it to
 * another issuer or subject is refused with {@link IllegalArgumentException} before anything is written or
 * ended, so no such write can end a session of another subject ({@code SESSION-1}, {@code SESSION-3}). The
 * expiry rule applies first: a write to an expired session evicts it without comparing identities.
 * <p>
 * Every session is created at {@link #T0}, except in the cases that change the subject: there the session
 * the write targets is created at {@link #LATER}, and so is the other subject's second session in the case
 * that writes at {@link #EXPIRY}, where that session stays live while the one created at {@link #T0} has
 * expired. Every re-issue names the record the session was created with and {@link #FIRST_GENERATION} as its
 * basis.
 */
@DisplayName("InMemorySessionStore expiry and fixed identity on replace and re-issue")
class InMemorySessionStoreExpiryAndSubjectBoundTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    /** The instant every session created at {@link #T0} has expired, inclusive of the boundary. */
    private static final Instant EXPIRY = T0.plus(IDLE_TIMEOUT);
    /** A creation instant whose sessions are still live at {@link #EXPIRY}. */
    private static final Instant LATER = T0.plus(IDLE_TIMEOUT.dividedBy(2));
    private static final String ISS = "https://issuer.example.com";
    private static final String OTHER_ISS = "https://other-issuer.example.com";
    private static final int PER_SUBJECT_BOUND = 2;
    /** The handle generation of a session that was never re-issued. */
    private static final long FIRST_GENERATION = 0L;

    private final SecureRandom random = new SecureRandom();
    private final RecordingListener listener = new RecordingListener();
    private final InMemorySessionStore store = newStore();

    private InMemorySessionStore newStore() {
        InMemorySessionStore created = new InMemorySessionStore(SessionConfiguration.builder()
                .lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT)
                .maxSessions(1_000).maxSessionsPerSubject(PER_SUBJECT_BOUND)
                .build(), listener);
        listener.observe(created);
        return created;
    }

    private static SessionRecord sessionRecord(String iss, String sub) {
        return SessionRecord.builder().iss(iss).sub(sub).sid(null).amr(List.of("pwd")).groups(List.of()).build();
    }

    private static SessionRecord sessionRecord(String sub) {
        return sessionRecord(ISS, sub);
    }

    private SessionHandle create(String internalSessionId, String sub, Instant now) {
        SessionHandle handle = SessionHandle.generate(random);
        store.create(internalSessionId, sessionRecord(sub), handle, now);
        return handle;
    }

    private List<String> subjectSessions(String sub) {
        return store.findBySubject(ISS, sub).stream().map(SessionEntry::internalSessionId).toList();
    }

    @Nested
    @DisplayName("A session expired and not yet evicted")
    class ExpiredSession {

        @Test
        @DisplayName("Should evict it and write nothing on a re-issue")
        void shouldEvictOnReissue() {
            SessionHandle original = create("s1", "sub1", T0);
            SessionHandle replacementHandle = SessionHandle.generate(random);
            assertTrue(store.isHeld("s1"), "precondition: expired but not evicted");

            boolean reissued = store.reissue("s1", sessionRecord("sub1"), FIRST_GENERATION, sessionRecord("sub1"),
                    replacementHandle, EXPIRY).isPresent();

            assertAll("re-issue of an expired session",
                    () -> assertFalse(reissued),
                    () -> assertFalse(store.isHeld("s1")),
                    () -> assertTrue(store.resolve(original, T0).isEmpty(), "the old handle resolves nothing"),
                    () -> assertTrue(store.resolve(replacementHandle, T0).isEmpty(),
                            "no new handle was handed out"),
                    () -> assertEquals(List.of("s1"), listener.ended(), "reported once"),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), listener.causes(), "reported as expired"),
                    () -> assertEquals(0, listener.callsUnderMonitor()));
        }

        @Test
        @DisplayName("Should evict it and report it absent on a replace")
        void shouldEvictOnReplace() {
            SessionRecord basis = sessionRecord("sub1");
            store.create("s1", basis, SessionHandle.generate(random), T0);
            assertTrue(store.isHeld("s1"), "precondition: expired but not evicted");

            ReplaceOutcome outcome = store.replaceIfCurrent("s1", basis, sessionRecord("sub1"), EXPIRY);

            assertAll("replace of an expired session",
                    () -> assertEquals(ReplaceOutcome.ABSENT, outcome),
                    () -> assertFalse(store.isHeld("s1")),
                    () -> assertEquals(List.of("s1"), listener.ended(), "reported once"),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), listener.causes(), "reported as expired"),
                    () -> assertEquals(0, listener.callsUnderMonitor()));
        }

        @Test
        @DisplayName("Should evict it before it compares the basis")
        void shouldEvictBeforeComparingBasis() {
            store.create("s1", sessionRecord("sub1"), SessionHandle.generate(random), T0);

            ReplaceOutcome outcome = store.replaceIfCurrent("s1", sessionRecord("other"), sessionRecord("sub1"),
                    EXPIRY);

            assertAll("expired wins over a stale basis",
                    () -> assertEquals(ReplaceOutcome.ABSENT, outcome),
                    () -> assertEquals(List.of("s1"), listener.ended()),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), listener.causes()));
        }

        @Test
        @DisplayName("Should still write to a session live at the caller's instant")
        void shouldWriteToLiveSession() {
            SessionRecord basis = sessionRecord("sub1");
            SessionHandle original = SessionHandle.generate(random);
            store.create("s1", basis, original, T0);
            SessionHandle replacementHandle = SessionHandle.generate(random);

            ReplaceOutcome replaced = store.replaceIfCurrent("s1", basis, sessionRecord("sub1"),
                    EXPIRY.minusNanos(1));
            boolean reissued = store.reissue("s1", sessionRecord("sub1"), FIRST_GENERATION, sessionRecord("sub1"),
                    replacementHandle, EXPIRY.minusNanos(1)).isPresent();

            assertAll("live session",
                    () -> assertEquals(ReplaceOutcome.REPLACED, replaced),
                    () -> assertTrue(reissued),
                    () -> assertTrue(store.isHeld("s1")),
                    () -> assertTrue(store.resolve(original, T0).isEmpty()),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should reject a null instant")
        void shouldRejectNullInstant() {
            SessionRecord sessionRecord = sessionRecord("sub1");
            SessionHandle handle = SessionHandle.generate(random);
            assertAll("null instant",
                    () -> assertThrows(NullPointerException.class,
                            () -> store.reissue("s1", sessionRecord, FIRST_GENERATION, sessionRecord, handle, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.replaceIfCurrent("s1", sessionRecord, sessionRecord, null)));
        }
    }

    @Nested
    @DisplayName("A replacement that changes the issuer or the subject")
    class IdentityChange {

        @Test
        @DisplayName("Should refuse a re-issue into another subject at its bound and end none of its sessions")
        void shouldRefuseSubjectChangeOnReissue() {
            create("a1", "sub-a", T0);
            create("a2", "sub-a", T0);
            SessionHandle original = create("b1", "sub-b", LATER);
            SessionRecord basis = sessionRecord("sub-b");
            SessionRecord otherSubject = sessionRecord("sub-a");
            SessionHandle refusedHandle = SessionHandle.generate(random);

            assertThrows(IllegalArgumentException.class,
                    () -> store.reissue("b1", basis, FIRST_GENERATION, otherSubject, refusedHandle, LATER));

            assertAll("refused re-issue",
                    () -> assertEquals(List.of("a1", "a2"), subjectSessions("sub-a"), "the target subject is intact"),
                    () -> assertEquals(List.of("b1"), subjectSessions("sub-b")),
                    () -> assertEquals(sessionRecord("sub-b"), store.resolve(original, LATER).orElseThrow()
                            .sessionRecord(), "the record and the handle stay"),
                    () -> assertTrue(store.resolve(refusedHandle, LATER).isEmpty(), "no new handle was handed out"),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should refuse a replace into another subject at its bound and end none of its sessions")
        void shouldRefuseSubjectChangeOnReplace() {
            create("a1", "sub-a", T0);
            create("a2", "sub-a", T0);
            SessionRecord basis = sessionRecord("sub-b");
            SessionHandle original = SessionHandle.generate(random);
            store.create("b1", basis, original, LATER);
            SessionRecord otherSubject = sessionRecord("sub-a");

            assertThrows(IllegalArgumentException.class,
                    () -> store.replaceIfCurrent("b1", basis, otherSubject, LATER));

            assertAll("refused replace",
                    () -> assertEquals(List.of("a1", "a2"), subjectSessions("sub-a"), "the target subject is intact"),
                    () -> assertEquals(basis, store.resolve(original, LATER).orElseThrow().sessionRecord()),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should refuse a subject change without dropping the other subject's expired sessions")
        void shouldRefuseWithoutDroppingExpired() {
            create("c1", "sub-c", T0);
            create("c2", "sub-c", LATER);
            create("b1", "sub-b", LATER);
            SessionRecord basis = sessionRecord("sub-b");
            SessionRecord otherSubject = sessionRecord("sub-c");
            SessionHandle refusedHandle = SessionHandle.generate(random);

            assertThrows(IllegalArgumentException.class,
                    () -> store.reissue("b1", basis, FIRST_GENERATION, otherSubject, refusedHandle, EXPIRY));

            assertAll("nothing evicted",
                    () -> assertTrue(store.isHeld("c1"), "the expired session of the other subject stays held"),
                    () -> assertEquals(List.of("c1", "c2"), subjectSessions("sub-c")),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should refuse a subject change also below the other subject's bound")
        void shouldRefuseSubjectChangeBelowBound() {
            create("a1", "sub-a", T0);
            create("b1", "sub-b", LATER);
            SessionRecord basis = sessionRecord("sub-b");
            SessionRecord otherSubject = sessionRecord("sub-a");
            SessionHandle refusedHandle = SessionHandle.generate(random);

            assertThrows(IllegalArgumentException.class,
                    () -> store.reissue("b1", basis, FIRST_GENERATION, otherSubject, refusedHandle, LATER));

            assertAll("refused below the bound",
                    () -> assertEquals(List.of("a1"), subjectSessions("sub-a")),
                    () -> assertEquals(List.of("b1"), subjectSessions("sub-b")),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should refuse an issuer change on a re-issue and on a replace")
        void shouldRefuseIssuerChange() {
            SessionRecord basis = sessionRecord("sub-a");
            SessionHandle original = SessionHandle.generate(random);
            store.create("a1", basis, original, T0);
            SessionRecord otherIssuer = sessionRecord(OTHER_ISS, "sub-a");
            SessionHandle refusedHandle = SessionHandle.generate(random);

            assertAll("issuer is fixed",
                    () -> assertThrows(IllegalArgumentException.class, () -> store.reissue("a1", basis,
                            FIRST_GENERATION, otherIssuer, refusedHandle, LATER)),
                    () -> assertThrows(IllegalArgumentException.class,
                            () -> store.replaceIfCurrent("a1", basis, otherIssuer, LATER)));
            assertAll("nothing written",
                    () -> assertEquals(basis, store.resolve(original, LATER).orElseThrow().sessionRecord()),
                    () -> assertTrue(store.resolve(refusedHandle, LATER).isEmpty()),
                    () -> assertEquals(List.of(), store.findBySubject(OTHER_ISS, "sub-a")),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should end nothing when the subject stays the same, whatever its fill")
        void shouldEndNothingForSameSubject() {
            create("a1", "sub-a", T0);
            create("a2", "sub-a", T0);

            boolean reissued = store.reissue("a2", sessionRecord("sub-a"), FIRST_GENERATION, sessionRecord("sub-a"),
                    SessionHandle.generate(random), LATER).isPresent();

            assertAll("same subject at its bound",
                    () -> assertTrue(reissued),
                    () -> assertEquals(List.of("a1", "a2"), subjectSessions("sub-a")),
                    () -> assertEquals(List.of(), listener.ended()));
        }
    }

    /**
     * Records the internal id and the cause of every session a store reports as ended and, for each report,
     * whether the reporting thread held the store monitor at that moment.
     */
    private static final class RecordingListener implements SessionEndListener {

        private final List<String> ended = Collections.synchronizedList(new ArrayList<>());
        private final List<SessionEndCause> causes = Collections.synchronizedList(new ArrayList<>());
        private @Nullable InMemorySessionStore observed;
        private int callsUnderMonitor;

        void observe(InMemorySessionStore store) {
            observed = store;
        }

        @Override
        public void sessionEnded(SessionEntry endedEntry, SessionEndCause cause) {
            ended.add(endedEntry.internalSessionId());
            causes.add(cause);
            if (observed != null && Thread.holdsLock(observed)) {
                callsUnderMonitor++;
            }
        }

        /** @return the internal ids of the ended sessions, in report order */
        List<String> ended() {
            return List.copyOf(ended);
        }

        /** @return the causes of the reported ends, in report order */
        List<SessionEndCause> causes() {
            return List.copyOf(causes);
        }

        int callsUnderMonitor() {
            return callsUnderMonitor;
        }
    }
}
