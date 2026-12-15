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

import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.token;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the deadlines of the {@link ServerSessionBinding} ({@code SESSION-2}) on an injected mutable clock:
 * a session expires at the earlier of its absolute deadline and its idle deadline, each inclusive of its
 * boundary; resolving renews nothing; only a recorded access moves the idle deadline, forward only, and
 * never the absolute deadline or the record; a replace and a re-issue are not accesses; expired sessions
 * are evicted lazily and by the sweep, and either way their tokens are cleared.
 * <p>
 * Re-authored pins of API Sheriff's store test groups for the time-to-live and the idle timeout. Every
 * session is bound at {@link #T0} unless a case moves the clock first.
 */
@DisplayName("Session deadlines")
class SessionDeadlineTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    private static final Duration JUST_BEFORE = Duration.ofNanos(1);

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.builder()
                    .lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT).build(),
            new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock);

    /** A clock the test moves by hand. */
    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void set(Instant instant) {
            now = instant;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private SessionHandle bindWithTokens() {
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(handle, token("at1")));
        return handle;
    }

    @Nested
    @DisplayName("Expiry")
    class Expiry {

        @Test
        @DisplayName("Should expire at the idle deadline, inclusive of the boundary, and report both deadlines")
        void shouldExpireAtIdleDeadline() {
            SessionHandle handle = bindWithTokens();
            ResolvedSession resolved = binding.resolve(handle).orElseThrow();
            assertEquals(T0.plus(IDLE_TIMEOUT), resolved.idleDeadline());
            assertEquals(T0.plus(LIFETIME), resolved.absoluteDeadline());

            clock.set(T0.plus(IDLE_TIMEOUT).minus(JUST_BEFORE));
            assertTrue(binding.resolve(handle).isPresent(), "live until the idle boundary");

            clock.set(T0.plus(IDLE_TIMEOUT));
            assertTrue(binding.resolve(handle).isEmpty(), "expired at the idle boundary");
            assertEquals(0, tokenStore.heldCount(), "the lazy eviction cleared the tokens");
        }

        @Test
        @DisplayName("Should expire at the absolute deadline, inclusive of the boundary, however recently accessed")
        void shouldExpireAtAbsoluteDeadline() {
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            for (Instant access = T0.plus(IDLE_TIMEOUT.dividedBy(2)); access.isBefore(T0.plus(LIFETIME));
                 access = access.plus(IDLE_TIMEOUT.dividedBy(2))) {
                clock.set(access);
                assertTrue(binding.recordAccess(handle));
            }

            clock.set(T0.plus(LIFETIME).minus(JUST_BEFORE));
            assertEquals(T0.plus(LIFETIME), binding.resolve(handle).orElseThrow().absoluteDeadline(),
                    "an access never extends the lifetime");

            clock.set(T0.plus(LIFETIME));
            assertTrue(binding.resolve(handle).isEmpty(), "expired at the absolute boundary");
        }

        @Test
        @DisplayName("Should not renew a session by resolving it")
        void shouldNotRenewOnResolve() {
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));

            clock.set(T0.plus(IDLE_TIMEOUT).minus(Duration.ofMinutes(1)));
            assertTrue(binding.resolve(handle).isPresent());

            clock.set(T0.plus(IDLE_TIMEOUT));
            assertTrue(binding.resolve(handle).isEmpty());
        }

        @Test
        @DisplayName("Should answer a persist on an expired, not yet evicted session GONE and clear its tokens")
        void shouldAnswerPersistOnExpiredSessionGone() {
            SessionHandle handle = bindWithTokens();
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            clock.set(T0.plus(IDLE_TIMEOUT));

            // The persist is the first call to meet the expired session: nothing resolved or swept it before.
            PersistOutcome outcome = binding.persist(basis, sessionRecord("sub1", "sid1"));

            assertAll("persist on an expired session",
                    () -> assertEquals(PersistOutcome.GONE, outcome),
                    () -> assertEquals(0, tokenStore.heldCount(), "the persist evicted it and cleared its tokens"),
                    () -> assertTrue(binding.resolve(handle).isEmpty()),
                    () -> assertEquals(0, binding.sweep(), "nothing was left for the sweep"));
        }

        @Test
        @DisplayName("Should refuse a re-issue on an expired, not yet evicted session and hand out no handle")
        void shouldRefuseReissueOnExpiredSession() {
            SessionHandle handle = bindWithTokens();
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            clock.set(T0.plus(IDLE_TIMEOUT));

            Optional<SessionHandle> reissued = binding.reissue(basis, sessionRecord("sub1", "sid1"));

            assertAll("re-issue on an expired session",
                    () -> assertTrue(reissued.isEmpty()),
                    () -> assertEquals(0, tokenStore.heldCount(), "the re-issue evicted it and cleared its tokens"),
                    () -> assertTrue(binding.resolve(handle).isEmpty()));
        }

        @Test
        @DisplayName("Should refuse token writes and an end on an expired session")
        void shouldRefuseTokenWritesAndEndOnExpiredSession() {
            SessionHandle handle = bindWithTokens();
            clock.set(T0.plus(IDLE_TIMEOUT));

            assertAll("expired session",
                    () -> assertFalse(binding.storeTokens(handle, token("late"))),
                    () -> assertTrue(binding.end(handle).isEmpty()),
                    () -> assertEquals(0, tokenStore.heldCount()));
        }
    }

    @Nested
    @DisplayName("Recorded access")
    class RecordedAccess {

        @Test
        @DisplayName("Should move the idle deadline and leave the record and the absolute deadline")
        void shouldMoveIdleDeadline() {
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            ResolvedSession before = binding.resolve(handle).orElseThrow();
            Instant access = T0.plus(Duration.ofMinutes(5));

            clock.set(access);
            assertTrue(binding.recordAccess(handle));

            ResolvedSession after = binding.resolve(handle).orElseThrow();
            assertAll("after the access",
                    () -> assertEquals(access.plus(IDLE_TIMEOUT), after.idleDeadline()),
                    () -> assertEquals(before.absoluteDeadline(), after.absoluteDeadline()),
                    () -> assertEquals(before.sessionRecord(), after.sessionRecord()));
            clock.set(T0.plus(IDLE_TIMEOUT));
            assertTrue(binding.resolve(handle).isPresent(), "live past its first idle deadline");
        }

        @Test
        @DisplayName("Should ignore an access at an earlier instant than the last one")
        void shouldIgnoreEarlierAccess() {
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            Instant latest = T0.plus(Duration.ofMinutes(8));
            clock.set(latest);
            binding.recordAccess(handle);

            clock.set(T0.plus(Duration.ofMinutes(2)));
            assertTrue(binding.recordAccess(handle));

            assertEquals(latest.plus(IDLE_TIMEOUT), binding.resolve(handle).orElseThrow().idleDeadline());
        }

        @Test
        @DisplayName("Should record nothing for an unknown handle")
        void shouldIgnoreUnknownHandle() {
            binding.bind(sessionRecord("sub1", null));

            SessionHandle unknown = SessionHandle.generate(new SecureRandom());
            assertFalse(binding.recordAccess(unknown));
        }

        @Test
        @DisplayName("Should evict an expired session instead of recording the access, clearing its tokens")
        void shouldEvictExpiredSessionOnAccess() {
            SessionHandle handle = bindWithTokens();
            clock.set(T0.plus(IDLE_TIMEOUT));

            assertFalse(binding.recordAccess(handle));
            assertEquals(0, tokenStore.heldCount());
            clock.set(T0);
            assertTrue(binding.resolve(handle).isEmpty(), "the session was evicted, not only reported expired");
        }

        @Test
        @DisplayName("Should not count a persist or a reissue as an access")
        void shouldNotCountWritesAsAccess() {
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            clock.set(T0.plus(Duration.ofMinutes(5)));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            assertEquals(PersistOutcome.WRITTEN, binding.persist(basis, sessionRecord("sub1", "sid2")));
            clock.set(T0.plus(Duration.ofMinutes(6)));
            ResolvedSession replaced = binding.resolve(handle).orElseThrow();

            SessionHandle reissued = binding.reissue(replaced, sessionRecord("sub1", "sid3")).orElseThrow();

            assertEquals(T0.plus(IDLE_TIMEOUT), binding.resolve(reissued).orElseThrow().idleDeadline());
        }
    }

    @Nested
    @DisplayName("Sweep")
    class Sweep {

        @Test
        @DisplayName("Should end only expired sessions and clear their tokens")
        void shouldSweepOnlyExpiredSessions() {
            SessionHandle expired = bindWithTokens();
            clock.set(T0.plus(IDLE_TIMEOUT.dividedBy(2)));
            SessionHandle live = binding.bind(sessionRecord("sub2", null));
            binding.storeTokens(live, token("at2"));
            clock.set(T0.plus(IDLE_TIMEOUT));

            assertEquals(1, binding.sweep());

            assertAll("after the sweep",
                    () -> assertEquals(1, tokenStore.heldCount(), "only the live session's tokens remain"),
                    () -> assertTrue(binding.resolve(live).isPresent()),
                    () -> assertEquals(0, binding.sweep(), "nothing is left to sweep"));
            clock.set(T0);
            assertTrue(binding.resolve(expired).isEmpty(), "the swept session is gone, not only expired");
        }

        @Test
        @DisplayName("Should end a session past its absolute deadline although its idle deadline lies ahead")
        void shouldSweepAbsoluteExpiry() {
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            for (Instant access = T0.plus(IDLE_TIMEOUT.dividedBy(2)); access.isBefore(T0.plus(LIFETIME));
                 access = access.plus(IDLE_TIMEOUT.dividedBy(2))) {
                clock.set(access);
                assertTrue(binding.recordAccess(handle));
            }
            clock.set(T0.plus(LIFETIME));

            assertEquals(1, binding.sweep());
            assertTrue(binding.resolve(handle).isEmpty());
        }
    }
}
