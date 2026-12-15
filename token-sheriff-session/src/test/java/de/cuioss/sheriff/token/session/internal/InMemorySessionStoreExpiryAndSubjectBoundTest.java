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
 * replacement that moves a session to another subject takes that subject's per-subject bound, exactly as
 * a creation does ({@code SESSION-1}, {@code SESSION-3}).
 * <p>
 * Every session is created at {@link #T0} unless a case needs a live one at {@link #EXPIRY}, which it
 * creates at {@link #LATER}.
 */
@DisplayName("InMemorySessionStore expiry and subject bound on replace and re-issue")
class InMemorySessionStoreExpiryAndSubjectBoundTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    /** The instant every session created at {@link #T0} has expired, inclusive of the boundary. */
    private static final Instant EXPIRY = T0.plus(IDLE_TIMEOUT);
    /** A creation instant whose sessions are still live at {@link #EXPIRY}. */
    private static final Instant LATER = T0.plus(IDLE_TIMEOUT.dividedBy(2));
    private static final String ISS = "https://issuer.example.com";
    private static final int PER_SUBJECT_BOUND = 2;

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

    private static SessionRecord sessionRecord(String sub) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid(null).amr(List.of("pwd")).groups(List.of()).build();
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

            boolean reissued = store.reissue("s1", sessionRecord("sub1"), replacementHandle, EXPIRY);

            assertAll("re-issue of an expired session",
                    () -> assertFalse(reissued),
                    () -> assertFalse(store.isHeld("s1")),
                    () -> assertTrue(store.resolve(original, T0).isEmpty(), "the old handle resolves nothing"),
                    () -> assertTrue(store.resolve(replacementHandle, T0).isEmpty(),
                            "no new handle was handed out"),
                    () -> assertEquals(List.of("s1"), listener.ended(), "reported once"),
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
                    () -> assertEquals(List.of("s1"), listener.ended()));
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
            boolean reissued = store.reissue("s1", sessionRecord("sub1"), replacementHandle, EXPIRY.minusNanos(1));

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
                            () -> store.reissue("s1", sessionRecord, handle, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.replaceIfCurrent("s1", sessionRecord, sessionRecord, null)));
        }
    }

    @Nested
    @DisplayName("A replacement that changes the subject")
    class SubjectChange {

        @Test
        @DisplayName("Should end the new subject's oldest session on a re-issue at its bound")
        void shouldApplyBoundOnReissue() {
            create("a1", "sub-a", T0);
            create("a2", "sub-a", T0);
            create("b1", "sub-b", LATER);

            boolean reissued = store.reissue("b1", sessionRecord("sub-a"), SessionHandle.generate(random), LATER);

            assertAll("re-issue into a subject at its bound",
                    () -> assertTrue(reissued),
                    () -> assertEquals(List.of("a2", "b1"), subjectSessions("sub-a"), "never above the bound"),
                    () -> assertEquals(List.of(), subjectSessions("sub-b")),
                    () -> assertFalse(store.isHeld("a1"), "the oldest by creation order ended"),
                    () -> assertEquals(List.of("a1"), listener.ended()),
                    () -> assertEquals(0, listener.callsUnderMonitor()));
        }

        @Test
        @DisplayName("Should end the new subject's oldest session on a replace at its bound")
        void shouldApplyBoundOnReplace() {
            create("a1", "sub-a", T0);
            create("a2", "sub-a", T0);
            SessionRecord basis = sessionRecord("sub-b");
            store.create("b1", basis, SessionHandle.generate(random), LATER);

            ReplaceOutcome outcome = store.replaceIfCurrent("b1", basis, sessionRecord("sub-a"), LATER);

            assertAll("replace into a subject at its bound",
                    () -> assertEquals(ReplaceOutcome.REPLACED, outcome),
                    () -> assertEquals(List.of("a2", "b1"), subjectSessions("sub-a"), "never above the bound"),
                    () -> assertFalse(store.isHeld("a1")),
                    () -> assertEquals(List.of("a1"), listener.ended()),
                    () -> assertEquals(0, listener.callsUnderMonitor()));
        }

        @Test
        @DisplayName("Should drop the new subject's expired sessions before it ends a live one")
        void shouldDropExpiredBeforeLive() {
            create("c1", "sub-c", T0);
            create("c2", "sub-c", LATER);
            create("b1", "sub-b", LATER);

            boolean reissued = store.reissue("b1", sessionRecord("sub-c"), SessionHandle.generate(random), EXPIRY);

            assertAll("expired slot reclaimed first",
                    () -> assertTrue(reissued),
                    () -> assertEquals(List.of("c2", "b1"), subjectSessions("sub-c")),
                    () -> assertEquals(List.of("c1"), listener.ended(), "only the expired session ended"));
        }

        @Test
        @DisplayName("Should end nothing when the subject stays the same, whatever its fill")
        void shouldEndNothingForSameSubject() {
            create("a1", "sub-a", T0);
            create("a2", "sub-a", T0);

            boolean reissued = store.reissue("a2", sessionRecord("sub-a"), SessionHandle.generate(random), LATER);

            assertAll("same subject at its bound",
                    () -> assertTrue(reissued),
                    () -> assertEquals(List.of("a1", "a2"), subjectSessions("sub-a")),
                    () -> assertEquals(List.of(), listener.ended()));
        }

        @Test
        @DisplayName("Should end nothing when the new subject is below its bound")
        void shouldEndNothingBelowBound() {
            create("a1", "sub-a", T0);
            create("b1", "sub-b", LATER);

            boolean reissued = store.reissue("b1", sessionRecord("sub-a"), SessionHandle.generate(random), LATER);

            assertAll("new subject below its bound",
                    () -> assertTrue(reissued),
                    () -> assertEquals(List.of("a1", "b1"), subjectSessions("sub-a")),
                    () -> assertEquals(List.of(), listener.ended()));
        }
    }

    /**
     * Records the internal ids a store reports as ended and, for each report, whether the reporting thread
     * held the store monitor at that moment.
     */
    private static final class RecordingListener implements SessionEndListener {

        private final List<String> ended = Collections.synchronizedList(new ArrayList<>());
        private @Nullable InMemorySessionStore observed;
        private int callsUnderMonitor;

        void observe(InMemorySessionStore store) {
            observed = store;
        }

        @Override
        public void sessionEnded(String internalSessionId) {
            ended.add(internalSessionId);
            if (observed != null && Thread.holdsLock(observed)) {
                callsUnderMonitor++;
            }
        }

        List<String> ended() {
            return List.copyOf(ended);
        }

        int callsUnderMonitor() {
            return callsUnderMonitor;
        }
    }
}
