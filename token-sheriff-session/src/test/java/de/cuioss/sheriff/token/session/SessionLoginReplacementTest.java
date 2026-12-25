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

import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.internal.SessionEntry;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.token;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins {@link ServerSessionBinding#bindReplacing} ({@code SESSION-4}): a login made by a browser that still
 * presented a handle ends the live session that handle names — exactly one
 * {@link SessionEndCause#REPLACED_BY_LOGIN} event, its tokens cleared, its handle resolving nothing — and
 * returns the handle of a new session; a presented handle that is unknown or names an expired session ends
 * nothing beyond the expiry; and a failed clear of the replaced session is logged and does not fail the
 * login.
 */
@EnableTestLogger
@DisplayName("SessionBinding#bindReplacing")
class SessionLoginReplacementTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration LIFETIME = Duration.ofHours(1);
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final SessionEndedListener recordingListener = events::add;

    private ServerSessionBinding binding(SessionConfiguration configuration, InMemoryTokenStore store) {
        return new ServerSessionBinding(configuration, new TokenLifecycleManager(store, new RefreshScheduler()),
                clock, List.of(recordingListener));
    }

    private ServerSessionBinding binding() {
        return binding(SessionConfiguration.builder().lifetime(LIFETIME).idleTimeout(IDLE_TIMEOUT).build(),
                tokenStore);
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    @Test
    @DisplayName("Should end the presented live session once, clear its tokens and return a new handle")
    void shouldReplacePresentedSession() {
        ServerSessionBinding binding = binding();
        SessionRecord replaced = sessionRecord("sub1", "sid-before-login");
        SessionHandle presented = binding.bind(replaced);
        assertTrue(binding.storeTokens(presented, token("at1")));
        long replacedReference = binding.resolve(presented).orElseThrow().sessionReference();
        SessionRecord loggedIn = sessionRecord("sub1", "sid-after-login");

        SessionHandle fresh = binding.bindReplacing(presented, loggedIn);

        assertAll("replaced session",
                () -> assertNotEquals(presented, fresh, "the login hands out a new handle"),
                () -> assertTrue(binding.resolve(presented).isEmpty(), "the presented handle resolves nothing"),
                () -> assertEquals(loggedIn, binding.resolve(fresh).orElseThrow().sessionRecord(),
                        "the new handle names the logged-in record"),
                () -> assertEquals(0, tokenStore.heldCount(), "the replaced session's tokens are cleared"),
                () -> assertEquals(List.of(new SessionEndedEvent(replaced, replacedReference,
                                SessionEndCause.REPLACED_BY_LOGIN)), List.copyOf(events),
                        "exactly one REPLACED_BY_LOGIN event, for the replaced session"));
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "TokenSheriffSession-101");
    }

    @Test
    @DisplayName("Should end the replaced session before binding, so it counts toward neither bound")
    void shouldEndReplacedSessionBeforeBinding() {
        ServerSessionBinding binding = binding(SessionConfiguration.builder()
                .maxSessions(1).maxSessionsPerSubject(1).build(), tokenStore);
        SessionHandle presented = binding.bind(sessionRecord("sub1", null));

        SessionHandle fresh = assertDoesNotThrow(() -> binding.bindReplacing(presented, sessionRecord("sub1", null)),
                "the replaced session freed its slot of the total bound");

        assertAll("one session",
                () -> assertTrue(binding.resolve(fresh).isPresent(), "the new session is live"),
                () -> assertTrue(binding.resolve(presented).isEmpty(), "the replaced session has ended"),
                () -> assertEquals(List.of(SessionEndCause.REPLACED_BY_LOGIN), causes(),
                        "the replaced session ended by the login, not by the per-subject bound"));
    }

    @Test
    @DisplayName("Should end nothing for a presented handle that names no session")
    void shouldEndNothingForUnknownHandle() {
        ServerSessionBinding binding = binding();
        SessionHandle other = binding.bind(sessionRecord("sub2", "sid2"));
        SessionHandle unknown = SessionHandle.generate(new SecureRandom());

        SessionHandle fresh = binding.bindReplacing(unknown, sessionRecord("sub1", "sid1"));

        assertAll("nothing replaced",
                () -> assertTrue(binding.resolve(fresh).isPresent(), "the login still binds a session"),
                () -> assertTrue(binding.resolve(other).isPresent(), "an unrelated session lives on"),
                () -> assertEquals(List.of(), causes(), "no session ended"));
    }

    @Test
    @DisplayName("Should replace the session that remembers the presented handle as retired, and none past the bound")
    void shouldReplaceByARememberedRetiredHandleOnly() {
        ServerSessionBinding binding = binding();
        SessionHandle first = binding.bind(sessionRecord("sub1", "sid1"));
        SessionHandle second = ServerSessionBindingTest.reissued(binding, first, 1);
        SessionHandle current = ServerSessionBindingTest.reissued(binding, second,
                SessionEntry.REMEMBERED_RETIRED_HANDLES);

        SessionHandle underTheEarlierOne = binding.bindReplacing(first, sessionRecord("sub1", "sid2"));
        boolean livedOn = binding.resolve(current).isPresent();
        List<SessionEndCause> causesBefore = List.copyOf(causes());
        SessionHandle underTheOldestRemembered = binding.bindReplacing(second, sessionRecord("sub1", "sid3"));

        assertAll("the cookie a re-issue just replaced still names the session to replace",
                () -> assertTrue(livedOn, "a handle past the bound replaces nothing"),
                () -> assertEquals(List.of(), causesBefore),
                () -> assertTrue(binding.resolve(current).isEmpty(), "the re-issued session was replaced"),
                () -> assertEquals(List.of(SessionEndCause.REPLACED_BY_LOGIN), causes()),
                () -> assertTrue(binding.resolve(underTheEarlierOne).isPresent(), "each login binds a session"),
                () -> assertTrue(binding.resolve(underTheOldestRemembered).isPresent()));
    }

    @Test
    @DisplayName("Should end an expired presented session by expiry only")
    void shouldEndExpiredSessionByExpiryOnly() {
        ServerSessionBinding binding = binding();
        SessionHandle presented = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(presented, token("at1")));
        clock.advance(IDLE_TIMEOUT);

        SessionHandle fresh = binding.bindReplacing(presented, sessionRecord("sub1", "sid2"));

        assertAll("expired session",
                () -> assertTrue(binding.resolve(fresh).isPresent(), "the login still binds a session"),
                () -> assertEquals(List.of(SessionEndCause.EXPIRY), causes(),
                        "the expired session ended by expiry, and no REPLACED_BY_LOGIN event followed"),
                () -> assertEquals(0, tokenStore.heldCount(), "the eviction cleared the expired session's tokens"));
    }

    @Test
    @DisplayName("Should complete the login when clearing the replaced session's tokens fails")
    void shouldCompleteLoginWhenClearFails() {
        InMemoryTokenStore failingStore = new InMemoryTokenStore() {
            @Override
            public Optional<StoredToken> remove(String sessionId) {
                throw new IllegalStateException("store failure");
            }
        };
        ServerSessionBinding binding = binding(SessionConfiguration.defaults(), failingStore);
        SessionHandle presented = binding.bind(sessionRecord("sub1", "sid1"));
        assertTrue(binding.storeTokens(presented, token("at1")));

        SessionHandle fresh = assertDoesNotThrow(
                () -> binding.bindReplacing(presented, sessionRecord("sub1", "sid2")),
                "a failed clear does not fail the login");

        assertAll("login completed",
                () -> assertTrue(binding.resolve(fresh).isPresent(), "the new session is live"),
                () -> assertTrue(binding.resolve(presented).isEmpty(), "the replaced session has ended all the same"),
                () -> assertEquals(List.of(SessionEndCause.REPLACED_BY_LOGIN), causes(),
                        "the replaced session's event was published"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
    }

    @Test
    @DisplayName("Should reject an absent presented handle or record")
    void shouldRejectAbsentArguments() {
        ServerSessionBinding binding = binding();
        SessionHandle presented = binding.bind(sessionRecord("sub1", null));
        SessionRecord sessionRecord = sessionRecord("sub1", null);

        assertAll("null arguments",
                () -> assertThrows(NullPointerException.class, () -> binding.bindReplacing(null, sessionRecord)),
                () -> assertThrows(NullPointerException.class, () -> binding.bindReplacing(presented, null)),
                () -> assertTrue(binding.resolve(presented).isPresent(), "a refused call ends nothing"));
    }
}
