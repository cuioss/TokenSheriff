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

import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.sheriff.token.session.SessionCapacityExceededException;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link InMemorySessionStore} ({@code SESSION-1}): creation, resolution by handle and ending;
 * the {@code (iss, sid)} and {@code (iss, sub)} logout indexes, the repair of the sid index when a re-issue
 * changes the {@code sid}, and the refusal of a re-issue that would change the {@code sub}; the total bound,
 * which refuses a store full of live sessions and reclaims expired slots; the per-subject bound, which ends
 * the subject's session created first; handle re-issue, which keeps the session's identity; and the reports
 * to the {@link SessionEndListener}: every ended session exactly once and with the {@link SessionEndCause}
 * of its end, after the store monitor has been left, and nothing for a write that keeps the session.
 * <p>
 * Every re-issue here names the record the session was created with and the generation of its first handle,
 * {@link #FIRST_GENERATION}, as its basis, unless the case is about a basis that no longer matches.
 * <p>
 * Re-authored behavioural pins of API Sheriff's store test (its Lifecycle, BackChannel, Capacity,
 * HandleReissue, PerSubjectBound and EndReports groups), without its gateway fixtures or token fields. The
 * idle timeout is shorter than the lifetime throughout, so a session created at {@link #T0} expires at
 * {@code T0 + IDLE_TIMEOUT}; every case that needs one expired and one live session creates the live one
 * later.
 */
@DisplayName("InMemorySessionStore")
class InMemorySessionStoreTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    /** The instant every session created at {@link #T0} has expired, inclusive of the boundary. */
    private static final Instant EXPIRY = T0.plus(IDLE_TIMEOUT);
    /** A creation instant whose sessions are still live at {@link #EXPIRY}. */
    private static final Instant LATER = T0.plus(IDLE_TIMEOUT.dividedBy(2));
    private static final String ISS = "https://issuer.example.com";
    private static final String OTHER_ISS = "https://other-issuer.example.com";
    private static final int NO_BOUND = 1_000;
    /** The handle generation of a session that was never re-issued. */
    private static final long FIRST_GENERATION = 0L;

    private final SecureRandom random = new SecureRandom();
    private final RecordingListener listener = new RecordingListener();

    private InMemorySessionStore store(int maxSessions, int maxSessionsPerSubject) {
        InMemorySessionStore store = new InMemorySessionStore(SessionConfiguration.builder()
                .lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT)
                .maxSessions(maxSessions).maxSessionsPerSubject(maxSessionsPerSubject)
                .build(), listener);
        listener.observe(store);
        return store;
    }

    private InMemorySessionStore unbounded() {
        return store(NO_BOUND, NO_BOUND);
    }

    private static SessionRecord sessionRecord(String iss, String sub, @Nullable String sid) {
        return SessionRecord.builder().iss(iss).sub(sub).sid(sid).amr(List.of("pwd")).groups(List.of()).build();
    }

    private static SessionRecord sessionRecord(String sub, @Nullable String sid) {
        return sessionRecord(ISS, sub, sid);
    }

    private SessionHandle create(InMemorySessionStore store, String internalSessionId, SessionRecord sessionRecord,
            Instant now) {
        SessionHandle handle = SessionHandle.generate(random);
        store.create(internalSessionId, sessionRecord, handle, now);
        return handle;
    }

    private static List<String> idsOf(List<SessionEntry> entries) {
        return entries.stream().map(SessionEntry::internalSessionId).toList();
    }

    @Nested
    @DisplayName("Create, resolve, end")
    class Lifecycle {

        @Test
        @DisplayName("Should resolve a created session by its handle")
        void shouldResolveByHandle() {
            InMemorySessionStore store = unbounded();
            SessionRecord created = sessionRecord("sub1", "sid1");

            SessionHandle handle = create(store, "s1", created, T0);

            SessionEntry resolved = store.resolve(handle, T0).orElseThrow();
            assertAll("resolved session",
                    () -> assertEquals("s1", resolved.internalSessionId()),
                    () -> assertEquals(created, resolved.sessionRecord()),
                    () -> assertEquals(1, store.size()),
                    () -> assertTrue(store.isHeld("s1")));
        }

        @Test
        @DisplayName("Should stamp the absolute deadline, the first access and an ascending creation order")
        void shouldStampCreationState() {
            InMemorySessionStore store = unbounded();
            SessionHandle handle = SessionHandle.generate(random);

            SessionEntry first = store.create("s1", sessionRecord("sub1", null), handle, T0);
            SessionEntry second = store.create("s2", sessionRecord("sub2", null), SessionHandle.generate(random), LATER);

            assertAll("creation state",
                    () -> assertEquals(T0.plus(LIFETIME), first.absoluteDeadline()),
                    () -> assertEquals(T0, first.lastAccess(), "the creation is the first access"),
                    () -> assertEquals(T0.plus(IDLE_TIMEOUT), first.idleDeadline(IDLE_TIMEOUT)),
                    () -> assertTrue(first.creationOrder() < second.creationOrder()),
                    () -> assertFalse(first.toString().contains("s1"), "the entry names no internal id"));
        }

        @Test
        @DisplayName("Should resolve nothing for a handle it never issued")
        void shouldResolveNothingForUnknownHandle() {
            InMemorySessionStore store = unbounded();
            create(store, "s1", sessionRecord("sub1", null), T0);

            assertTrue(store.resolve(SessionHandle.generate(random), T0).isEmpty());
        }

        @Test
        @DisplayName("Should end a session, hand back the entry it held, and hand back nothing a second time")
        void shouldEndOnce() {
            InMemorySessionStore store = unbounded();
            SessionHandle handle = create(store, "s1", sessionRecord("sub1", "sid1"), T0);

            var first = store.end("s1", SessionEndCause.LOGOUT);
            var second = store.end("s1", SessionEndCause.LOGOUT);

            assertAll("end",
                    () -> assertEquals("s1", first.orElseThrow().internalSessionId()),
                    () -> assertTrue(second.isEmpty(), "the session was already gone"),
                    () -> assertTrue(store.resolve(handle, T0).isEmpty()),
                    () -> assertFalse(store.isHeld("s1")),
                    () -> assertEquals(0, store.size()),
                    () -> assertEquals(List.of(new Report("s1", SessionEndCause.LOGOUT)), listener.reports(),
                            "reported once, with the cause the caller named"));
        }

        @Test
        @DisplayName("Should hand back the record a re-issue stored, not the one the session was created with")
        void shouldHandBackRecordHeldAtEnd() {
            InMemorySessionStore store = unbounded();
            SessionRecord created = sessionRecord("sub1", "sid1");
            create(store, "s1", created, T0);
            SessionRecord replacement = sessionRecord("sub1", "sid-stepped-up");
            assertTrue(store.reissue("s1", created, FIRST_GENERATION, replacement, SessionHandle.generate(random), T0).isPresent(),
                    "precondition");

            SessionEntry ended = store.end("s1", SessionEndCause.REPLACED_BY_LOGIN).orElseThrow();

            assertEquals(replacement, ended.sessionRecord());
            assertEquals(List.of(new Report("s1", SessionEndCause.REPLACED_BY_LOGIN)), listener.reports(),
                    "end reports whatever cause its caller names");
        }

        @Test
        @DisplayName("Should refuse an internal id already held and leave the store unchanged")
        void shouldRefuseHeldInternalId() {
            InMemorySessionStore store = unbounded();
            SessionRecord original = sessionRecord("sub1", null);
            SessionHandle originalHandle = create(store, "s1", original, T0);
            SessionHandle newHandle = SessionHandle.generate(random);
            SessionRecord other = sessionRecord("sub2", null);

            assertThrows(IllegalStateException.class, () -> store.create("s1", other, newHandle, T0));

            assertAll("unchanged store",
                    () -> assertEquals(original, store.resolve(originalHandle, T0).orElseThrow().sessionRecord()),
                    () -> assertTrue(store.resolve(newHandle, T0).isEmpty(), "the refused handle resolves nothing"),
                    () -> assertEquals(1, store.size()));
        }

        @Test
        @DisplayName("Should end a session whose changed record names a provider session logged out just before")
        void shouldEndOnAChangeIntoALoggedOutProviderSession() {
            InMemorySessionStore store = unbounded();
            create(store, "s1", sessionRecord("sub1", null), T0);
            create(store, "s2", sessionRecord("sub2", null), T0);
            store.endAll(new BySession(ISS, "sid1"), T0);

            boolean loggedOut = store.update("s1", _ -> sessionRecord("sub1", "sid1"), T0);
            boolean other = store.update("s2", _ -> sessionRecord("sub2", "sid2"), T0);

            assertAll("only the provider session that ended",
                    () -> assertFalse(loggedOut, "the logged-out provider session is not resumed"),
                    () -> assertFalse(store.isHeld("s1")),
                    () -> assertTrue(other),
                    () -> assertTrue(store.isHeld("s2")));
        }

        @Test
        @DisplayName("Should reject a missing argument")
        void shouldRejectMissingArguments() {
            InMemorySessionStore store = unbounded();
            SessionRecord sessionRecord = sessionRecord("sub1", null);
            SessionHandle handle = SessionHandle.generate(random);
            SessionConfiguration configuration = SessionConfiguration.defaults();
            BySession logout = new BySession(ISS, "sid1");

            assertAll("null arguments",
                    () -> assertThrows(NullPointerException.class, () -> new InMemorySessionStore(null, listener)),
                    () -> assertThrows(NullPointerException.class, () -> new InMemorySessionStore(configuration, null)),
                    () -> assertThrows(NullPointerException.class, () -> store.create(null, sessionRecord, handle, T0)),
                    () -> assertThrows(NullPointerException.class, () -> store.create("s1", null, handle, T0)),
                    () -> assertThrows(NullPointerException.class, () -> store.create("s1", sessionRecord, null, T0)),
                    () -> assertThrows(NullPointerException.class, () -> store.create("s1", sessionRecord, handle, null)),
                    () -> assertThrows(NullPointerException.class, () -> store.resolve(null, T0)),
                    () -> assertThrows(NullPointerException.class, () -> store.resolve(handle, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.reissue(null, sessionRecord, FIRST_GENERATION, sessionRecord, handle, T0)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.reissue("s1", null, FIRST_GENERATION, sessionRecord, handle, T0)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.reissue("s1", sessionRecord, FIRST_GENERATION, null, handle, T0)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.reissue("s1", sessionRecord, FIRST_GENERATION, sessionRecord, null, T0)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.reissue("s1", sessionRecord, FIRST_GENERATION, sessionRecord, handle, null)),
                    () -> assertThrows(NullPointerException.class, () -> store.end(null, SessionEndCause.LOGOUT)),
                    () -> assertThrows(NullPointerException.class, () -> store.end("s1", null)),
                    () -> assertThrows(NullPointerException.class, () -> store.endAll(null, T0)),
                    () -> assertThrows(NullPointerException.class,
                            () -> store.endAll(logout, null)),
                    () -> assertThrows(NullPointerException.class, () -> store.sweep(null)),
                    () -> assertThrows(NullPointerException.class, () -> store.isHeld(null)));
            assertEquals(0, store.size(), "no rejected call stored anything");
        }
    }

    @Nested
    @DisplayName("Logout indexes (iss, sid) and (iss, sub)")
    class LogoutIndexes {

        @Test
        @DisplayName("Should find the sessions of an issuer's sid in creation order, and none of another issuer")
        void shouldFindBySession() {
            InMemorySessionStore store = unbounded();
            create(store, "s2", sessionRecord("sub2", "sid-a"), T0);
            create(store, "s1", sessionRecord("sub1", "sid-a"), LATER);
            create(store, "s3", sessionRecord("sub3", "sid-b"), T0);
            create(store, "foreign", sessionRecord(OTHER_ISS, "sub1", "sid-a"), T0);

            assertAll("BySession lookups",
                    () -> assertEquals(List.of("s2", "s1"), idsOf(store.findBySession(ISS, "sid-a"))),
                    () -> assertEquals(List.of("foreign"), idsOf(store.findBySession(OTHER_ISS, "sid-a"))),
                    () -> assertEquals(List.of(), idsOf(store.findBySession(ISS, "sid-unknown"))));
        }

        @Test
        @DisplayName("Should find the sessions of an issuer's subject in creation order, and none of another issuer")
        void shouldFindBySubject() {
            InMemorySessionStore store = unbounded();
            create(store, "s1", sessionRecord("user-x", "sid1"), T0);
            create(store, "s2", sessionRecord("user-x", null), LATER);
            create(store, "s3", sessionRecord("user-y", null), T0);
            create(store, "foreign", sessionRecord(OTHER_ISS, "user-x", null), T0);

            assertAll("BySubject lookups",
                    () -> assertEquals(List.of("s1", "s2"), idsOf(store.findBySubject(ISS, "user-x"))),
                    () -> assertEquals(List.of("foreign"), idsOf(store.findBySubject(OTHER_ISS, "user-x"))),
                    () -> assertEquals(List.of(), idsOf(store.findBySubject(ISS, "user-unknown"))));
        }

        @Test
        @DisplayName("Should end every session a BySession selector names, and nothing on a repeat")
        void shouldEndAllBySession() {
            InMemorySessionStore store = unbounded();
            SessionHandle first = create(store, "s1", sessionRecord("sub1", "sid-a"), T0);
            SessionHandle second = create(store, "s2", sessionRecord("sub2", "sid-a"), T0);
            SessionHandle unrelated = create(store, "s3", sessionRecord("sub3", "sid-b"), T0);
            SessionHandle foreign = create(store, "s4", sessionRecord(OTHER_ISS, "sub4", "sid-a"), T0);

            int ended = store.endAll(new BySession(ISS, "sid-a"), T0);

            assertAll("BySession logout",
                    () -> assertEquals(2, ended),
                    () -> assertTrue(store.resolve(first, T0).isEmpty()),
                    () -> assertTrue(store.resolve(second, T0).isEmpty()),
                    () -> assertTrue(store.resolve(unrelated, T0).isPresent(), "another sid is untouched"),
                    () -> assertTrue(store.resolve(foreign, T0).isPresent(), "the same sid of another issuer is untouched"),
                    () -> assertEquals(0, store.endAll(new BySession(ISS, "sid-a"), T0), "the index was cleaned"),
                    () -> assertEquals(List.of(new Report("s1", SessionEndCause.BACK_CHANNEL),
                            new Report("s2", SessionEndCause.BACK_CHANNEL)), listener.sortedReports()));
        }

        @Test
        @DisplayName("Should end every session a BySubject selector names")
        void shouldEndAllBySubject() {
            InMemorySessionStore store = unbounded();
            create(store, "s1", sessionRecord("user-x", "sid1"), T0);
            create(store, "s2", sessionRecord("user-x", null), T0);
            SessionHandle unrelated = create(store, "s3", sessionRecord("user-y", null), T0);

            int ended = store.endAll(new BySubject(ISS, "user-x"), T0);

            assertAll("BySubject logout",
                    () -> assertEquals(2, ended),
                    () -> assertEquals(1, store.size()),
                    () -> assertTrue(store.resolve(unrelated, T0).isPresent(), "another subject is untouched"),
                    () -> assertEquals(List.of(), store.findBySession(ISS, "sid1"), "the sid index went with it"),
                    () -> assertEquals(List.of(new Report("s1", SessionEndCause.BACK_CHANNEL),
                            new Report("s2", SessionEndCause.BACK_CHANNEL)), listener.sortedReports()));
        }

        @Test
        @DisplayName("Should index a session without a sid by its subject only")
        void shouldIndexSessionWithoutSid() {
            InMemorySessionStore store = unbounded();
            create(store, "s1", sessionRecord("sub1", null), T0);

            assertAll("no sid",
                    () -> assertEquals(List.of("s1"), idsOf(store.findBySubject(ISS, "sub1"))),
                    () -> assertEquals(0, store.endAll(new BySession(ISS, "sub1"), T0)),
                    () -> assertEquals(1, store.size()));
        }

        @Test
        @DisplayName("Should repair the sid index when a re-issue changes the sid")
        void shouldRepairSidIndexOnReissue() {
            InMemorySessionStore store = unbounded();
            SessionRecord created = sessionRecord("sub1", "old-sid");
            create(store, "s1", created, T0);
            SessionHandle reissued = SessionHandle.generate(random);
            assertTrue(store.reissue("s1", created, FIRST_GENERATION, sessionRecord("sub1", "new-sid"), reissued, T0).isPresent(),
                    "precondition");

            int endedByStaleKey = store.endAll(new BySession(ISS, "old-sid"), T0);

            assertAll("re-indexed by sid",
                    () -> assertEquals(0, endedByStaleKey, "the previous sid no longer reaches the session"),
                    () -> assertTrue(store.resolve(reissued, T0).isPresent(), "the session survived the stale key"),
                    () -> assertEquals(List.of("s1"), idsOf(store.findBySession(ISS, "new-sid"))));
        }

        @Test
        @DisplayName("Should refuse a re-issue that changes the subject and keep the subject index")
        void shouldRefuseSubjectChangeOnReissue() {
            InMemorySessionStore store = unbounded();
            SessionRecord created = sessionRecord("old-sub", null);
            SessionHandle original = create(store, "s1", created, T0);
            SessionRecord otherSubject = sessionRecord("new-sub", null);
            SessionHandle reissued = SessionHandle.generate(random);

            assertThrows(IllegalArgumentException.class,
                    () -> store.reissue("s1", created, FIRST_GENERATION, otherSubject, reissued, T0));

            assertAll("nothing re-indexed",
                    () -> assertEquals(created, store.resolve(original, T0).orElseThrow().sessionRecord(),
                            "the record and the handle stay"),
                    () -> assertTrue(store.resolve(reissued, T0).isEmpty(), "the refused handle resolves nothing"),
                    () -> assertEquals(List.of("s1"), idsOf(store.findBySubject(ISS, "old-sub"))),
                    () -> assertEquals(List.of(), store.findBySubject(ISS, "new-sub")),
                    () -> assertEquals(List.of(), listener.ended()));
        }
    }

    @Nested
    @DisplayName("Total bound")
    class TotalBound {

        @Test
        @DisplayName("Should refuse a creation at a store full of live sessions and leave the store unchanged")
        void shouldRefuseAtFullLiveStore() {
            InMemorySessionStore store = store(2, NO_BOUND);
            create(store, "s1", sessionRecord("sub1", null), T0);
            create(store, "s2", sessionRecord("sub2", null), T0);
            SessionHandle refusedHandle = SessionHandle.generate(random);
            SessionRecord overflow = sessionRecord("sub3", null);

            SessionCapacityExceededException refusal = assertThrows(SessionCapacityExceededException.class,
                    () -> store.create("s3", overflow, refusedHandle, LATER));

            assertAll("fail-closed refusal",
                    () -> assertTrue(refusal.getMessage().contains("2"), "the message names the bound"),
                    () -> assertFalse(refusal.getMessage().contains("sub3"), "the message names no claim value"),
                    () -> assertEquals(2, store.size()),
                    () -> assertFalse(store.isHeld("s3")),
                    () -> assertTrue(store.resolve(refusedHandle, LATER).isEmpty()),
                    () -> assertEquals(List.of(), listener.ended(), "no session was ended to make room"));
        }

        @Test
        @DisplayName("Should reclaim the slots of expired sessions when a creation reaches the bound")
        void shouldReclaimExpiredSlotsOnCreate() {
            InMemorySessionStore store = store(2, NO_BOUND);
            create(store, "dead1", sessionRecord("sub1", null), T0);
            create(store, "dead2", sessionRecord("sub2", null), T0);

            SessionHandle admitted = create(store, "s3", sessionRecord("sub3", null), EXPIRY);

            assertAll("reclaiming creation",
                    () -> assertEquals(1, store.size(), "both expired sessions released their slots"),
                    () -> assertTrue(store.resolve(admitted, EXPIRY).isPresent()),
                    () -> assertEquals(List.of(new Report("dead1", SessionEndCause.EXPIRY),
                                    new Report("dead2", SessionEndCause.EXPIRY)), listener.sortedReports(),
                            "each expired session reported exactly once, as expired, in any order"));
        }

        @Test
        @DisplayName("Should reclaim only expired slots and keep the live sessions")
        void shouldKeepLiveSessionsWhenReclaiming() {
            InMemorySessionStore store = store(2, NO_BOUND);
            create(store, "dead", sessionRecord("sub1", null), T0);
            SessionHandle live = create(store, "live", sessionRecord("sub2", null), LATER);

            create(store, "s3", sessionRecord("sub3", null), EXPIRY);

            assertAll("partial reclaim",
                    () -> assertTrue(store.resolve(live, EXPIRY).isPresent()),
                    () -> assertEquals(2, store.size()),
                    () -> assertEquals(List.of(new Report("dead", SessionEndCause.EXPIRY)), listener.reports()));
        }

        @Test
        @DisplayName("Should sweep only expired sessions and report how many it ended")
        void shouldSweepExpiredOnly() {
            InMemorySessionStore store = unbounded();
            create(store, "dead1", sessionRecord("sub1", null), T0);
            create(store, "dead2", sessionRecord("sub2", null), T0);
            SessionHandle live = create(store, "live", sessionRecord("sub3", null), LATER);

            int swept = store.sweep(EXPIRY);

            assertAll("sweep",
                    () -> assertEquals(2, swept),
                    () -> assertEquals(1, store.size()),
                    () -> assertTrue(store.resolve(live, EXPIRY).isPresent()),
                    () -> assertEquals(0, store.sweep(EXPIRY), "nothing is left to sweep"),
                    () -> assertEquals(List.of(new Report("dead1", SessionEndCause.EXPIRY),
                            new Report("dead2", SessionEndCause.EXPIRY)), listener.sortedReports()));
        }

        @Test
        @DisplayName("Should admit a re-issue at the bound without sweeping")
        void shouldReissueAtTheBoundWithoutSweeping() {
            InMemorySessionStore store = store(2, NO_BOUND);
            SessionRecord created = sessionRecord("sub1", null);
            create(store, "s1", created, LATER);
            create(store, "dead", sessionRecord("sub2", null), T0);

            // At EXPIRY s1 is live and its neighbour has expired, so a sweep would show in the size.
            boolean reissued = store.reissue("s1", created, FIRST_GENERATION, sessionRecord("sub1", null),
                    SessionHandle.generate(random), EXPIRY).isPresent();

            assertTrue(reissued, "a re-issue consumes no slot");
            assertEquals(2, store.size(), "the expired neighbour still holds its slot");
            assertEquals(List.of(), listener.ended(), "nothing was swept");
        }
    }

    @Nested
    @DisplayName("Lazy eviction")
    class LazyEviction {

        @Test
        @DisplayName("Should evict an expired session on resolve, inclusive of the boundary")
        void shouldEvictOnResolve() {
            InMemorySessionStore store = unbounded();
            SessionHandle handle = create(store, "s1", sessionRecord("sub1", null), T0);

            boolean liveBeforeDeadline = store.resolve(handle, EXPIRY.minusNanos(1)).isPresent();
            boolean heldWhileExpired = store.isHeld("s1");
            boolean resolvedAtDeadline = store.resolve(handle, EXPIRY).isPresent();

            assertAll("lazy eviction",
                    () -> assertTrue(liveBeforeDeadline, "a session is live up to its deadline"),
                    () -> assertTrue(heldWhileExpired, "nothing has evicted it yet"),
                    () -> assertFalse(resolvedAtDeadline, "the deadline itself is expired"),
                    () -> assertFalse(store.isHeld("s1"), "the resolve evicted it"),
                    () -> assertEquals(List.of(new Report("s1", SessionEndCause.EXPIRY)), listener.reports()));
        }

        @Test
        @DisplayName("Should expire at the earlier of the absolute and the idle deadline, both inclusive")
        void shouldExpireAtTheEarlierDeadline() {
            SessionRecord sessionRecord = sessionRecord("sub1", null);
            Instant absoluteDeadline = T0.plus(LIFETIME);
            SessionEntry fresh = new SessionEntry("s1", sessionRecord, "digest", 0, absoluteDeadline, T0);
            SessionEntry recentlyUsed = new SessionEntry("s1", sessionRecord, "digest", 0, absoluteDeadline,
                    absoluteDeadline.minusSeconds(1));

            assertAll("deadlines",
                    () -> assertFalse(fresh.isExpiredAt(EXPIRY.minusNanos(1), IDLE_TIMEOUT)),
                    () -> assertTrue(fresh.isExpiredAt(EXPIRY, IDLE_TIMEOUT), "the idle deadline is earlier"),
                    () -> assertFalse(recentlyUsed.isExpiredAt(absoluteDeadline.minusNanos(1), IDLE_TIMEOUT)),
                    () -> assertTrue(recentlyUsed.isExpiredAt(absoluteDeadline, IDLE_TIMEOUT),
                            "the absolute deadline is earlier and is never extended by an access"));
        }
    }

    @Nested
    @DisplayName("Handle re-issue")
    class HandleReissue {

        @Test
        @DisplayName("Should resolve by the new handle only and keep the session's identity")
        void shouldSwapHandleKeepingIdentity() {
            InMemorySessionStore store = unbounded();
            SessionHandle previous = create(store, "s1", sessionRecord("sub1", "sid1"), T0);
            SessionEntry before = store.resolve(previous, T0).orElseThrow();
            SessionRecord replacement = sessionRecord("sub1", "sid1-stepped-up");
            SessionHandle reissued = SessionHandle.generate(random);

            boolean result = store.reissue("s1", before.sessionRecord(), before.handleGeneration(), replacement,
                    reissued, T0).isPresent();

            SessionEntry after = store.resolve(reissued, LATER).orElseThrow();
            assertAll("re-issue",
                    () -> assertTrue(result),
                    () -> assertTrue(store.resolve(previous, LATER).isEmpty(), "the previous handle resolves nothing"),
                    () -> assertEquals("s1", after.internalSessionId(), "the internal id is kept"),
                    () -> assertEquals(replacement, after.sessionRecord()),
                    () -> assertEquals(before.creationOrder(), after.creationOrder()),
                    () -> assertEquals(before.absoluteDeadline(), after.absoluteDeadline()),
                    () -> assertEquals(before.lastAccess(), after.lastAccess(), "a re-issue is not an access"),
                    () -> assertEquals(FIRST_GENERATION, before.handleGeneration()),
                    () -> assertEquals(FIRST_GENERATION + 1, after.handleGeneration(),
                            "the re-issue advanced the handle generation"),
                    () -> assertEquals(1, store.size()));
        }

        @Test
        @DisplayName("Should accept a re-issue under the handle the session already has")
        void shouldAcceptOwnHandle() {
            InMemorySessionStore store = unbounded();
            SessionRecord created = sessionRecord("sub1", null);
            SessionHandle handle = create(store, "s1", created, T0);
            SessionRecord replacement = sessionRecord("sub1", "sid1");

            assertTrue(store.reissue("s1", created, FIRST_GENERATION, replacement, handle, T0).isPresent());

            assertEquals(replacement, store.resolve(handle, T0).orElseThrow().sessionRecord());
        }

        @Test
        @DisplayName("Should store nothing and register no handle for a session it does not hold")
        void shouldRefuseUnknownSession() {
            InMemorySessionStore store = unbounded();
            SessionHandle handle = SessionHandle.generate(random);

            SessionRecord sessionRecord = sessionRecord("sub1", "sid1");

            boolean reissued = store.reissue("absent", sessionRecord, FIRST_GENERATION, sessionRecord, handle, T0).isPresent();

            assertAll("nothing written",
                    () -> assertFalse(reissued),
                    () -> assertEquals(0, store.size()),
                    () -> assertEquals(List.of(), store.findBySession(ISS, "sid1")),
                    () -> assertDoesNotThrow(() -> store.create("other", sessionRecord("sub2", null), handle, T0),
                            "the refused handle was not registered"));
        }

        @Test
        @DisplayName("Should not bring an ended session back through a re-issue in flight")
        void shouldNotResurrectEndedSession() {
            InMemorySessionStore store = unbounded();
            SessionRecord created = sessionRecord("sub1", "sid1");
            create(store, "s1", created, T0);
            store.endAll(new BySession(ISS, "sid1"), T0);
            SessionHandle reissued = SessionHandle.generate(random);

            boolean result = store.reissue("s1", created, FIRST_GENERATION, created, reissued, T0).isPresent();

            assertFalse(result);
            assertEquals(0, store.size());
            assertTrue(store.resolve(reissued, T0).isEmpty());
        }

        @Test
        @DisplayName("Should refuse a handle that resolves another session, on creation and on re-issue")
        void shouldRefuseHandleOfAnotherSession() {
            InMemorySessionStore store = unbounded();
            SessionHandle first = create(store, "s1", sessionRecord("sub1", null), T0);
            SessionRecord secondRecord = sessionRecord("sub2", null);
            SessionHandle second = create(store, "s2", secondRecord, T0);
            SessionRecord third = sessionRecord("sub3", null);
            SessionRecord replacement = sessionRecord("sub2", "sid2");

            assertThrows(IllegalStateException.class, () -> store.create("s3", third, first, T0));
            assertThrows(IllegalStateException.class,
                    () -> store.reissue("s2", secondRecord, FIRST_GENERATION, replacement, first, T0));

            assertAll("handles stay in force",
                    () -> assertEquals("s1", store.resolve(first, T0).orElseThrow().internalSessionId()),
                    () -> assertEquals("s2", store.resolve(second, T0).orElseThrow().internalSessionId()),
                    () -> assertEquals(sessionRecord("sub2", null),
                            store.resolve(second, T0).orElseThrow().sessionRecord(), "the refused re-issue wrote nothing"),
                    () -> assertEquals(2, store.size()));
        }

        static Stream<Arguments> endPaths() {
            Consumer<InMemorySessionStore> byEnd = store -> store.end("s1", SessionEndCause.LOGOUT);
            Consumer<InMemorySessionStore> bySid = store -> store.endAll(new BySession(ISS, "sid1"), T0);
            Consumer<InMemorySessionStore> bySub = store -> store.endAll(new BySubject(ISS, "sub1"), T0);
            Consumer<InMemorySessionStore> bySweep = store -> store.sweep(EXPIRY);
            return Stream.of(Arguments.of("end", byEnd, SessionEndCause.LOGOUT),
                    Arguments.of("endAll by sid", bySid, SessionEndCause.BACK_CHANNEL),
                    Arguments.of("endAll by sub", bySub, SessionEndCause.BACK_CHANNEL),
                    Arguments.of("sweep", bySweep, SessionEndCause.EXPIRY));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("endPaths")
        @DisplayName("Should release the handle together with the session, however the session ends")
        void shouldReleaseHandleWithSession(String path, Consumer<InMemorySessionStore> ending,
                SessionEndCause expectedCause) {
            InMemorySessionStore store = unbounded();
            SessionHandle handle = create(store, "s1", sessionRecord("sub1", "sid1"), T0);

            ending.accept(store);

            assertEquals(List.of(new Report("s1", expectedCause)), listener.reports(),
                    () -> path + " reports the session once, with its cause");
            assertTrue(store.resolve(handle, LATER).isEmpty(), () -> "the handle resolves nothing after " + path);
            assertDoesNotThrow(() -> store.create("other", sessionRecord("sub2", null), handle, LATER),
                    () -> path + " left no handle behind");
            assertEquals("other", store.resolve(handle, LATER).orElseThrow().internalSessionId());
        }

        @Test
        @DisplayName("Should leave neither a session nor a handle behind when a re-issue races an end")
        void shouldLeaveNothingWhenReissueRacesEnd() throws Exception {
            InMemorySessionStore store = unbounded();
            SessionRecord contended = sessionRecord("sub1", "sid1");
            try (ExecutorService executor = Executors.newFixedThreadPool(2)) {
                for (int round = 0;round < 200;round++) {
                    SessionHandle original = create(store, "s1", contended, T0);
                    SessionHandle reissued = SessionHandle.generate(random);
                    CyclicBarrier start = new CyclicBarrier(2);
                    Future<Boolean> reissue = executor.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return store.reissue("s1", contended, FIRST_GENERATION, contended, reissued, T0).isPresent();
                    });
                    Future<?> end = executor.submit(() -> {
                        start.await(5, TimeUnit.SECONDS);
                        return store.end("s1", SessionEndCause.LOGOUT);
                    });
                    reissue.get(5, TimeUnit.SECONDS);
                    end.get(5, TimeUnit.SECONDS);

                    assertEquals(0, store.size(), "the end wins in either order");
                    assertTrue(store.resolve(reissued, T0).isEmpty(), "the new handle resolves nothing");
                    assertTrue(store.resolve(original, T0).isEmpty(), "the previous handle resolves nothing");
                    assertEquals(List.of(), store.findBySubject(ISS, "sub1"), "no index entry is left");
                }
            }
        }
    }

    @Nested
    @DisplayName("Per-subject bound")
    class PerSubjectBound {

        @Test
        @DisplayName("Should end the subject's session created first when a third is created at a bound of two")
        void shouldEndOldestAtTheBound() {
            InMemorySessionStore store = store(NO_BOUND, 2);
            SessionHandle first = create(store, "s1", sessionRecord("sub", null), T0);
            SessionHandle second = create(store, "s2", sessionRecord("sub", null), T0.plusSeconds(1));

            SessionHandle third = create(store, "s3", sessionRecord("sub", null), T0.plusSeconds(2));

            assertAll("oldest ended",
                    () -> assertTrue(store.resolve(first, T0.plusSeconds(3)).isEmpty()),
                    () -> assertTrue(store.resolve(second, T0.plusSeconds(3)).isPresent()),
                    () -> assertTrue(store.resolve(third, T0.plusSeconds(3)).isPresent()),
                    () -> assertEquals(List.of(new Report("s1", SessionEndCause.BOUND)), listener.reports()));
        }

        @Test
        @DisplayName("Should choose by creation order, kept across a re-issue, not by recent use")
        void shouldChooseByCreationOrder() {
            InMemorySessionStore store = store(NO_BOUND, 2);
            SessionRecord created = sessionRecord("sub", null);
            create(store, "s1", created, T0);
            SessionHandle second = create(store, "s2", sessionRecord("sub", null), T0.plusSeconds(1));
            SessionHandle reissued = SessionHandle.generate(random);
            assertTrue(store.reissue("s1", created, FIRST_GENERATION, sessionRecord("sub", "sid1"), reissued, T0).isPresent(),
                    "precondition: s1 re-issued last");
            assertTrue(store.recordAccess(reissued, T0.plusSeconds(2)), "precondition: s1 accessed last");

            create(store, "s3", sessionRecord("sub", null), T0.plusSeconds(3));

            assertAll("creation order decides",
                    () -> assertTrue(store.resolve(reissued, T0.plusSeconds(4)).isEmpty(), "s1 was still created first"),
                    () -> assertTrue(store.resolve(second, T0.plusSeconds(4)).isPresent()),
                    () -> assertEquals(List.of(), store.findBySession(ISS, "sid1"), "its index entries went with it"),
                    () -> assertEquals(List.of(new Report("s1", SessionEndCause.BOUND)), listener.reports()));
        }

        @Test
        @DisplayName("Should drop the subject's expired sessions first and not count them")
        void shouldNotCountExpiredSessions() {
            InMemorySessionStore store = store(NO_BOUND, 2);
            create(store, "dead", sessionRecord("sub", null), T0);
            SessionHandle live = create(store, "live", sessionRecord("sub", null), LATER);

            SessionHandle created = create(store, "new", sessionRecord("sub", null), EXPIRY);

            assertAll("expired dropped, live kept",
                    () -> assertTrue(store.resolve(live, EXPIRY).isPresent()),
                    () -> assertTrue(store.resolve(created, EXPIRY).isPresent()),
                    () -> assertEquals(2, store.size()),
                    () -> assertEquals(List.of(new Report("dead", SessionEndCause.EXPIRY)), listener.reports(),
                            "an expired session the bound step drops is reported as expired, not as bound"));
        }

        @Test
        @DisplayName("Should leave another subject alone, including the same sub of another issuer")
        void shouldLeaveOtherSubjectsAlone() {
            InMemorySessionStore store = store(NO_BOUND, 1);
            create(store, "a1", sessionRecord("sub-a", null), T0);
            SessionHandle otherSubject = create(store, "b1", sessionRecord("sub-b", null), T0);
            SessionHandle otherIssuer = create(store, "x1", sessionRecord(OTHER_ISS, "sub-a", null), T0);

            create(store, "a2", sessionRecord("sub-a", null), T0.plusSeconds(1));

            assertAll("bound per (iss, sub)",
                    () -> assertTrue(store.resolve(otherSubject, T0.plusSeconds(2)).isPresent()),
                    () -> assertTrue(store.resolve(otherIssuer, T0.plusSeconds(2)).isPresent()),
                    () -> assertEquals(List.of(new Report("a1", SessionEndCause.BOUND)), listener.reports()));
        }

        @Test
        @DisplayName("Should admit a subject at its own bound although the store is full")
        void shouldAdmitSubjectAtItsBoundAtFullStore() {
            InMemorySessionStore store = store(2, 2);
            create(store, "s1", sessionRecord("sub", null), T0);
            create(store, "s2", sessionRecord("sub", null), T0.plusSeconds(1));

            SessionHandle third = create(store, "s3", sessionRecord("sub", null), T0.plusSeconds(2));

            assertTrue(store.resolve(third, T0.plusSeconds(3)).isPresent());
            assertEquals(2, store.size());
            assertEquals(List.of(new Report("s1", SessionEndCause.BOUND)), listener.reports());
        }

        @Test
        @DisplayName("Should refuse a subject below its bound at a full store, ending none of its sessions")
        void shouldRefuseSubjectBelowItsBoundAtFullStore() {
            InMemorySessionStore store = store(2, 2);
            SessionHandle own = create(store, "a1", sessionRecord("sub-a", null), T0);
            SessionHandle other = create(store, "b1", sessionRecord("sub-b", null), T0);
            SessionRecord oneTooMany = sessionRecord("sub-a", null);
            SessionHandle refusedHandle = SessionHandle.generate(random);
            Instant refusedAt = T0.plusSeconds(1);

            assertThrows(SessionCapacityExceededException.class,
                    () -> store.create("a2", oneTooMany, refusedHandle, refusedAt));

            assertAll("nothing ended",
                    () -> assertTrue(store.resolve(own, T0.plusSeconds(2)).isPresent()),
                    () -> assertTrue(store.resolve(other, T0.plusSeconds(2)).isPresent()),
                    () -> assertEquals(List.of(), listener.ended()));
        }
    }

    @Nested
    @DisplayName("End reports")
    class EndReports {

        @Test
        @DisplayName("Should report every ending path exactly once, with the internal id and the cause")
        void shouldReportEveryPathOnce() {
            InMemorySessionStore store = store(3, 1);
            create(store, "by-end", sessionRecord("sub1", null), LATER);
            store.end("by-end", SessionEndCause.LOGOUT);
            store.end("by-end", SessionEndCause.LOGOUT);
            create(store, "by-sid", sessionRecord("sub2", "sid2"), LATER);
            store.endAll(new BySession(ISS, "sid2"), T0);
            create(store, "by-sub", sessionRecord("sub3", null), LATER);
            store.endAll(new BySubject(ISS, "sub3"), T0);
            SessionHandle lazy = create(store, "lazy", sessionRecord("sub4", null), T0);
            store.resolve(lazy, EXPIRY);
            create(store, "swept", sessionRecord("sub5", null), T0);
            store.sweep(EXPIRY);
            create(store, "older", sessionRecord("sub6", null), LATER);
            create(store, "newer", sessionRecord("sub6", null), LATER);
            create(store, "filler1", sessionRecord("sub7", null), T0);
            create(store, "filler2", sessionRecord("sub8", null), LATER);
            create(store, "reclaiming", sessionRecord("sub9", null), EXPIRY);

            assertEquals(List.of(new Report("by-end", SessionEndCause.LOGOUT),
                            new Report("by-sid", SessionEndCause.BACK_CHANNEL),
                            new Report("by-sub", SessionEndCause.BACK_CHANNEL),
                            new Report("lazy", SessionEndCause.EXPIRY),
                            new Report("swept", SessionEndCause.EXPIRY),
                            new Report("older", SessionEndCause.BOUND),
                            new Report("filler1", SessionEndCause.EXPIRY)),
                    listener.reports(), "end, endAll by sid and by sub, lazy eviction, sweep, per-subject and "
                    + "creation sweep each report their session once, with the cause of that path");
        }

        @Test
        @DisplayName("Should call the listener only after it has left the store monitor")
        void shouldReportOutsideTheMonitor() {
            InMemorySessionStore store = store(2, 1);
            create(store, "by-end", sessionRecord("sub1", null), LATER);
            store.end("by-end", SessionEndCause.LOGOUT);
            create(store, "by-sid", sessionRecord("sub2", "sid2"), LATER);
            store.endAll(new BySession(ISS, "sid2"), T0);
            SessionHandle lazy = create(store, "lazy", sessionRecord("sub3", null), T0);
            store.resolve(lazy, EXPIRY);
            create(store, "swept", sessionRecord("sub4", null), T0);
            store.sweep(EXPIRY);
            create(store, "older", sessionRecord("sub5", null), LATER);
            create(store, "newer", sessionRecord("sub5", null), LATER);
            create(store, "expiring", sessionRecord("sub6", null), T0);
            create(store, "reclaiming", sessionRecord("sub7", null), EXPIRY);

            assertEquals(6, listener.ended().size(), "precondition: every ending path was taken");
            assertEquals(0, listener.callsUnderMonitor(),
                    "a listener called under the store monitor could block every store operation");
        }

        @Test
        @DisplayName("Should report nothing for a write that keeps the session or a read")
        void shouldReportNothingWhileSessionLivesOn() {
            InMemorySessionStore store = store(NO_BOUND, 1);
            SessionRecord created = sessionRecord("sub1", "sid1");
            SessionHandle handle = create(store, "s1", created, T0);
            SessionHandle reissued = SessionHandle.generate(random);

            store.reissue("s1", created, FIRST_GENERATION, created, reissued, T0);
            store.resolve(reissued, LATER);
            store.findBySession(ISS, "sid1");
            store.findBySubject(ISS, "sub1");
            store.sweep(LATER);

            assertEquals(List.of(), listener.ended(), "the session lives on");
            assertTrue(store.resolve(handle, LATER).isEmpty(), "precondition: the re-issue took effect");
        }

        @Test
        @DisplayName("Should report nothing for a session it does not hold")
        void shouldReportNothingForUnknownSession() {
            InMemorySessionStore store = unbounded();

            store.end("unknown", SessionEndCause.LOGOUT);
            store.endAll(new BySession(ISS, "unknown"), T0);
            store.endAll(new BySubject(ISS, "unknown"), T0);
            store.sweep(EXPIRY);

            assertEquals(List.of(), listener.ended());
        }

        @Test
        @DisplayName("Should end and report nothing for a creation it refuses")
        void shouldEndNothingForARefusedCreation() {
            InMemorySessionStore store = store(2, 1);
            SessionHandle held = create(store, "a1", sessionRecord("sub-a", null), T0);
            create(store, "b1", sessionRecord("sub-b", null), T0);
            SessionRecord sameSubject = sessionRecord("sub-a", null);
            SessionHandle freshHandle = SessionHandle.generate(random);

            assertThrows(IllegalStateException.class, () -> store.create("a2", sameSubject, held, LATER),
                    "a handle that resolves another session is refused");
            assertThrows(IllegalStateException.class, () -> store.create("b1", sameSubject, freshHandle, LATER),
                    "an internal id already held is refused");

            assertAll("a refused creation costs no session",
                    () -> assertTrue(store.isHeld("a1"), "the subject's session at its bound was not ended"),
                    () -> assertEquals(2, store.size()),
                    () -> assertEquals(List.of(), listener.ended()));
        }
    }

    /** One report a store made: the internal id of the ended session and the cause of its end. */
    private record Report(String internalSessionId, SessionEndCause cause) {
    }

    /**
     * Records the internal id and the cause of every session a store reports as ended and, for each report,
     * whether the reporting thread held the store monitor at that moment.
     */
    private static final class RecordingListener implements SessionEndListener {

        private final List<Report> reports = Collections.synchronizedList(new ArrayList<>());
        private @Nullable InMemorySessionStore observed;
        private int callsUnderMonitor;

        void observe(InMemorySessionStore store) {
            observed = store;
        }

        @Override
        public void sessionEnded(SessionEntry ended, SessionEndCause cause) {
            reports.add(new Report(ended.internalSessionId(), cause));
            if (observed != null && Thread.holdsLock(observed)) {
                callsUnderMonitor++;
            }
        }

        /** @return the internal ids of the ended sessions, in report order */
        List<String> ended() {
            return reports().stream().map(Report::internalSessionId).toList();
        }

        /** @return every report, in report order */
        List<Report> reports() {
            synchronized (reports) {
                return List.copyOf(reports);
            }
        }

        /** @return every report, ordered by internal id, for paths that report in no fixed order */
        List<Report> sortedReports() {
            return reports().stream().sorted(Comparator.comparing(Report::internalSessionId)).toList();
        }

        int callsUnderMonitor() {
            return callsUnderMonitor;
        }
    }
}
