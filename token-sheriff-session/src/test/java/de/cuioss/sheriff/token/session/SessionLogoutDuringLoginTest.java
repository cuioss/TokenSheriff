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
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that a back-channel logout which arrives while a login or a step-up completes leaves no live session
 * ({@code SESSION-6}): the provider session a logout has named is remembered for
 * {@link ServerSessionBinding#LOGOUT_MEMORY}, and what would hold it afterwards is not written. Also which
 * sessions a logout token ends that names a {@code sid} the sessions do not hold, and that a session whose
 * tokens could not be cleared is not counted as ended.
 */
@DisplayName("Back-channel logout against a login that completes")
class SessionLogoutDuringLoginTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final String ISS = "https://issuer.example.com";

    private final MutableClock clock = new MutableClock(T0);
    private final List<SessionEndedEvent> events = new ArrayList<>();
    private final ServerSessionBinding binding = binding(new InMemoryTokenStore());
    private final ServerSessionCookieBinding cookieBinding = new ServerSessionCookieBinding(binding,
            ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, ServerSessionCookieBinding.SameSite.LAX, clock);

    private ServerSessionBinding binding(InMemoryTokenStore tokenStore) {
        return new ServerSessionBinding(
                SessionConfiguration.builder().maxSessionsPerSubject(3).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock,
                List.<SessionEndedListener>of(events::add));
    }

    private static SessionRecord login(String sub, @Nullable String sid, @Nullable Instant authTime) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid(sid).amr(List.of("pwd")).authTime(authTime)
                .groups(List.of()).build();
    }

    private static StoredToken tokens() {
        return new StoredToken("access", "refresh", "id", null, null, null);
    }

    private boolean binds(SessionRecord sessionRecord) {
        return cookieBinding.bind(null, sessionRecord, tokens()).isPresent();
    }

    @Test
    @DisplayName("Should bind no session for a provider session a logout has just named, and disturb no other")
    void shouldRefuseTheLoginOfAnEndedProviderSession() {
        for (int index = 0;index < 3;index++) {
            assertTrue(binds(login("alice", "sid-other-" + index, T0)), "precondition: alice is at her bound");
        }
        int ended = binding.endAll(new BySession(ISS, "sid-1"));
        clock.advance(ServerSessionBinding.LOGOUT_MEMORY.minusSeconds(1));

        Optional<SessionCookieBinding.BoundSession> late = cookieBinding.bind(null, login("alice", "sid-1", T0),
                tokens());
        SessionHandle handle = binding.bind(login("alice", "sid-1", T0));

        assertAll("the logout wins",
                () -> assertEquals(0, ended, "the login had not completed when the logout arrived"),
                () -> assertTrue(late.isEmpty()),
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the handle names no session"),
                () -> assertFalse(binding.storeTokens(handle, tokens())),
                () -> assertEquals(List.of(), events, "no session ended to make room for it"),
                () -> assertTrue(binds(login("bob", "sid-2", T0)), "another provider session is not affected"));
    }

    @Test
    @DisplayName("Should forget an ended provider session after the stated time")
    void shouldForgetAfterTheStatedTime() {
        binding.endAll(new BySession(ISS, "sid-1"));
        clock.advance(ServerSessionBinding.LOGOUT_MEMORY);

        assertTrue(binds(login("alice", "sid-1", T0)));
    }

    @Test
    @DisplayName("Should refuse a login the subject authenticated for before a logout by subject, and no later one")
    void shouldTellALoginBeforeTheSubjectsLogoutFromALaterOne() {
        clock.advance(Duration.ofSeconds(10));
        binding.endAll(new BySubject(ISS, "alice"));
        clock.advance(Duration.ofSeconds(10));

        assertAll("by the instant of the authentication",
                () -> assertFalse(binds(login("alice", "sid-1", T0.plusSeconds(10)))),
                () -> assertTrue(binds(login("alice", "sid-2", T0.plusSeconds(11))), "a new login after the logout"),
                () -> assertTrue(binds(login("bob", "sid-3", T0)), "another subject"),
                () -> assertTrue(binds(login("alice", "sid-4", null)),
                        "a login without auth_time cannot be told apart and is accepted"));
    }

    @Test
    @DisplayName("Should not move a session to a provider session a logout has named")
    void shouldRefuseAStepUpIntoAnEndedProviderSession() {
        SessionHandle handle = binding.bind(login("alice", "sid-1", T0));
        ResolvedSession basis = binding.resolve(handle).orElseThrow();
        binding.endAll(new BySession(ISS, "sid-2"));

        Optional<SessionBinding.Reissued> steppedUp = binding.reissue(basis, login("alice", "sid-2", T0), tokens());

        assertAll("the step-up is not written",
                () -> assertTrue(steppedUp.isEmpty()),
                () -> assertEquals("sid-1", binding.resolve(handle).orElseThrow().sessionRecord().sid()));
    }

    @Test
    @DisplayName("Should end the subject's sessions without a sid when no session holds the sid of the logout token")
    void shouldEndSessionsThatHoldNoSid() {
        SessionHandle withoutSid = binding.bind(login("alice", null, T0));
        SessionHandle otherSid = binding.bind(login("alice", "sid-2", T0));
        SessionHandle otherSubject = binding.bind(login("bob", null, T0));

        int matched = binding.endAll(new BySession(ISS, "sid-2", "alice"));
        boolean livesOn = binding.resolve(withoutSid).isPresent();
        int withoutSubject = binding.endAll(new BySession(ISS, "sid-1"));
        int unmatched = binding.endAll(new BySession(ISS, "sid-1", "alice"));

        assertAll("only where the sid finds nothing",
                () -> assertEquals(1, matched, "the session that holds the sid"),
                () -> assertTrue(binding.resolve(otherSid).isEmpty()),
                () -> assertTrue(livesOn, "a sid that is found names its session alone"),
                () -> assertEquals(0, withoutSubject),
                () -> assertEquals(1, unmatched),
                () -> assertTrue(binding.resolve(withoutSid).isEmpty()),
                () -> assertTrue(binding.resolve(otherSubject).isPresent()));
    }

    @Test
    @DisplayName("Should not count a session whose tokens could not be cleared")
    void shouldNotCountASessionWithAFailedClear() {
        List<String> stored = new ArrayList<>();
        ServerSessionBinding failing = binding(new InMemoryTokenStore() {

            @Override
            public Optional<StoredToken> store(String sessionId, StoredToken token) {
                stored.add(sessionId);
                return super.store(sessionId, token);
            }

            @Override
            public Optional<StoredToken> remove(String sessionId) {
                if (sessionId.equals(stored.getFirst())) {
                    throw new IllegalStateException("store closed");
                }
                return super.remove(sessionId);
            }
        });
        SessionHandle first = failing.bind(login("alice", "sid-1", T0));
        SessionHandle second = failing.bind(login("alice", "sid-2", T0));
        assertTrue(failing.storeTokens(first, tokens()));
        assertTrue(failing.storeTokens(second, tokens()));

        LogoutSessionSelector everySession = new BySubject(ISS, "alice");
        int endedCleanly = failing.endAll(everySession);

        assertAll("both ended, one left its tokens behind",
                () -> assertEquals(1, endedCleanly),
                () -> assertTrue(failing.resolve(first).isEmpty()),
                () -> assertTrue(failing.resolve(second).isEmpty()),
                () -> assertEquals(2, events.size()));
    }
}
