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
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.commons.error.TransportException;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.HookClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.sheriff.token.session.internal.SessionEntry;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what the {@link SessionRefreshCoordinator} answers under a handle that resolves no session
 * ({@code SESSION-5}): {@link SessionRefreshOutcome#HANDLE_RETIRED} when the latest re-issue of a live session
 * retired the handle — at the lookup, and when the engine returned no bundle — and
 * {@link SessionRefreshOutcome#GONE} for a session that was logged out or has expired, and for a handle
 * retired longer ago than the session remembers. The re-issue between the lookup and the token read is pinned by
 * {@code SessionRefreshCoordinatorTest}.
 */
@EnableGeneratorController
@DisplayName("SessionRefreshCoordinator: a handle a re-issue retired")
class SessionRefreshRetiredHandleTest {

    private static final Instant T0 = SessionRefreshDispositionTest.T0;
    private static final String ISS = SessionRefreshDispositionTest.ISS;
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final ServerSessionBinding binding = binding(clock);
    private final SessionRefreshCoordinator coordinator = coordinator(binding);

    private ServerSessionBinding binding(Clock bindingClock) {
        return new ServerSessionBinding(
                SessionConfiguration.builder().lifetime(Duration.ofHours(1)).idleTimeout(IDLE_TIMEOUT).build(),
                new TokenLifecycleManager(tokenStore, new RefreshScheduler()), bindingClock,
                List.<SessionEndedListener>of(events::add));
    }

    private SessionRefreshCoordinator coordinator(ServerSessionBinding sessionBinding) {
        return new SessionRefreshCoordinator(sessionBinding,
                SessionRefreshDispositionTest.metadataWithRevocationEndpoint(), refreshFlow,
                new SessionRefreshDispositionTest.RecordingRevocationClient(), new ScriptedIdTokenBridge(),
                SessionRefreshDispositionTest.clientAuthentication());
    }

    private static String raw() {
        return Generators.letterStrings(20, 40).next();
    }

    private static SessionRecord loginRecord() {
        return SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-login").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-login")).build();
    }

    /** The record a step-up leaves: the same end-user with a stronger, newer authentication. */
    private static SessionRecord steppedUpRecord(String acr) {
        return SessionRecord.builder().iss(ISS).sub("sub1").sid("sid-login").acr(acr)
                .amr(List.of("pwd", "otp")).authTime(T0).groups(List.of("g-login")).build();
    }

    /** A plain-bearer bundle without an ID token and with an unknown expiry, which is always due. */
    private static StoredToken bundle() {
        return new StoredToken(raw(), raw(), null, null, null, null);
    }

    private static SessionHandle sessionHolding(ServerSessionBinding sessionBinding) {
        SessionHandle handle = sessionBinding.bind(loginRecord());
        assertTrue(sessionBinding.storeTokens(handle, bundle()));
        return handle;
    }

    /** Completes a step-up of the session {@code handle} names: a new record, a new handle, a new grant. */
    private static SessionHandle stepUp(ServerSessionBinding sessionBinding, SessionHandle handle, String acr) {
        return sessionBinding.reissue(sessionBinding.resolve(handle).orElseThrow(), steppedUpRecord(acr), bundle())
                .orElseThrow(() -> new AssertionError("the step-up must re-issue the live session")).handle();
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    @Test
    @DisplayName("Should answer HANDLE_RETIRED, not GONE, for a handle a step-up retired before the lookup")
    void shouldAnswerHandleRetiredAtTheLookup() {
        SessionHandle handle = sessionHolding(binding);
        SessionHandle reissued = stepUp(binding, handle, "acr-high");
        refreshFlow.respondWith(null);

        SessionRefreshOutcome underTheRetiredHandle = coordinator.refreshIfDue(handle);

        assertAll("the session lives under the re-issued handle",
                () -> assertEquals(SessionRefreshOutcome.HANDLE_RETIRED, underTheRetiredHandle),
                () -> assertEquals(0, refreshFlow.exchanges(), "no token request was sent"),
                () -> assertEquals(steppedUpRecord("acr-high"),
                        binding.resolve(reissued).orElseThrow().sessionRecord()),
                () -> assertEquals(List.of(), causes(), "no session ended"),
                () -> assertEquals(SessionRefreshOutcome.REFRESHED, coordinator.refreshIfDue(reissued)));
    }

    @Test
    @DisplayName("Should answer HANDLE_RETIRED when the engine returns no bundle and a re-issue retired the handle")
    void shouldAnswerHandleRetiredWhenTheEngineReturnsNoBundle() {
        SessionHandle handle = sessionHolding(binding);
        String sessionId = binding.internalSessionIdOf(binding.resolve(handle).orElseThrow()).orElseThrow();
        List<SessionHandle> reissued = new ArrayList<>();
        refreshFlow.respondWith(null);
        // The token store drops the entry and a re-issue without a grant swaps the handle, both in flight:
        // the engine finds nothing to write its result to, and the request's handle resolves nothing.
        refreshFlow.duringExchange(() -> {
            tokenStore.remove(sessionId);
            reissued.add(binding.reissue(binding.resolve(handle).orElseThrow(), steppedUpRecord("acr-high"))
                    .orElseThrow());
        });

        SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

        assertAll("the session is live, so it is not gone",
                () -> assertEquals(SessionRefreshOutcome.HANDLE_RETIRED, outcome),
                () -> assertEquals(1, refreshFlow.exchanges(), "the exchange ran before the handle was retired"),
                () -> assertTrue(binding.resolve(reissued.getFirst()).isPresent(), "the re-issued handle resolves"),
                () -> assertEquals(List.of(), causes(), "no session ended"));
    }

    @Test
    @DisplayName("Should leave the grant of a step-up alone that landed after the bundle was read, and its back-off too")
    void shouldLeaveTheGrantOfALaterStepUpAlone() {
        HookedScheduler scheduler = new HookedScheduler();
        ServerSessionBinding hooked = new ServerSessionBinding(SessionConfiguration.defaults(),
                new TokenLifecycleManager(tokenStore, scheduler), clock);
        SessionRefreshCoordinator overHooked = coordinator(hooked);
        SessionHandle handle = sessionHolding(hooked);
        StoredToken stepUpGrant = bundle();
        List<SessionHandle> reissued = new ArrayList<>();
        // The request has read the old bundle and asks whether it is due. The step-up lands now, and a
        // request under the new cookie sees its own refresh refused, which records a back-off.
        scheduler.onNextCheck(() -> {
            SessionHandle current = hooked.reissue(hooked.resolve(handle).orElseThrow(), steppedUpRecord("acr-high"),
                    stepUpGrant).orElseThrow().handle();
            reissued.add(current);
            refreshFlow.refuseWith(new TransportException("token endpoint unreachable"));
            assertThrows(TransportException.class, () -> overHooked.refreshIfDue(current));
            refreshFlow.respondWith(null);
        });

        SessionRefreshOutcome underTheRetiredHandle = overHooked.refreshIfDue(handle);

        SessionHandle current = reissued.getFirst();
        assertAll("the request under the previous cookie touches nothing of the new grant",
                () -> assertEquals(SessionRefreshOutcome.HANDLE_RETIRED, underTheRetiredHandle),
                () -> assertEquals(1, refreshFlow.exchanges(), "only the refresh under the new cookie was sent"),
                () -> assertEquals(Optional.of(stepUpGrant), hooked.tokens(hooked.resolve(current).orElseThrow())),
                () -> assertEquals(SessionRefreshOutcome.BACKING_OFF, overHooked.refreshIfDue(current),
                        "the back-off of the new grant holds"));
    }

    @Test
    @DisplayName("Should answer GONE for a logged-out session, under its handle and under the one a step-up retired")
    void shouldAnswerGoneAfterALogout() {
        SessionHandle loggedOut = sessionHolding(binding);
        binding.end(loggedOut);
        SessionHandle retired = sessionHolding(binding);
        SessionHandle reissued = stepUp(binding, retired, "acr-high");
        // A logout sent with the cookie the step-up replaced ends the stepped-up session
        binding.end(retired);

        assertAll("a logged-out session is gone under every handle it had",
                () -> assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(loggedOut)),
                () -> assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(retired)),
                () -> assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(reissued)),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT, SessionEndCause.LOGOUT), causes()),
                () -> assertEquals(0, refreshFlow.exchanges(), "no token request was sent"));
    }

    @Test
    @DisplayName("Should answer GONE for a session logged out between the lookup and the token read")
    void shouldAnswerGoneWhenLoggedOutAfterTheLookup() {
        HookClock hookClock = new HookClock(T0);
        ServerSessionBinding hooked = binding(hookClock);
        SessionHandle handle = sessionHolding(hooked);
        // refreshIfDue reads the clock when it resolves the handle (1) and again for its token read under
        // the session lock (2); the logout lands between the two.
        hookClock.armAt(2, () -> hooked.end(handle));

        SessionRefreshOutcome outcome = coordinator(hooked).refreshIfDue(handle);

        assertAll("the session ended, so the caller may clear the cookie",
                () -> assertTrue(hookClock.fired(), "precondition: the logout ran after the handle resolved"),
                () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT), causes()),
                () -> assertEquals(0, refreshFlow.exchanges(), "no token request was sent"));
    }

    @Test
    @DisplayName("Should answer GONE under a retired handle once its session has expired, and evict it")
    void shouldAnswerGoneForARetiredHandleOfAnExpiredSession() {
        SessionHandle handle = sessionHolding(binding);
        SessionHandle reissued = stepUp(binding, handle, "acr-high");
        clock.advance(IDLE_TIMEOUT.plusSeconds(1));

        SessionRefreshOutcome outcome = coordinator.refreshIfDue(handle);

        assertAll("an expired session is gone under the handle a step-up retired too",
                () -> assertEquals(SessionRefreshOutcome.GONE, outcome),
                () -> assertEquals(List.of(SessionEndCause.EXPIRY), causes(), "the lookup evicted it"),
                () -> assertTrue(binding.resolve(reissued).isEmpty()));
    }

    @Test
    @DisplayName("Should answer HANDLE_RETIRED within the bound of remembered handles, and GONE past it")
    void shouldAnswerHandleRetiredWithinTheBound() {
        List<SessionHandle> handles = new ArrayList<>(List.of(sessionHolding(binding)));
        for (int reissues = 0;reissues <= SessionEntry.REMEMBERED_RETIRED_HANDLES;reissues++) {
            handles.add(stepUp(binding, handles.getLast(), "acr-" + reissues));
        }

        List<SessionRefreshOutcome> outcomes = handles.subList(0, handles.size() - 1).stream()
                .map(coordinator::refreshIfDue).toList();

        assertAll("one re-issue more than the session remembers",
                () -> assertEquals(SessionRefreshOutcome.GONE, outcomes.getFirst()),
                () -> assertEquals(Collections.nCopies(SessionEntry.REMEMBERED_RETIRED_HANDLES,
                        SessionRefreshOutcome.HANDLE_RETIRED), outcomes.subList(1, outcomes.size())),
                () -> assertTrue(binding.resolve(handles.getLast()).isPresent(), "the session lives"),
                () -> assertEquals(List.of(), causes(), "no session ended"));
    }

    /** A scheduler that runs an armed action once, when it is next asked whether a token is due. */
    private static final class HookedScheduler extends RefreshScheduler {

        private @Nullable Runnable nextCheck;

        void onNextCheck(Runnable action) {
            nextCheck = action;
        }

        @Override
        public boolean needsRefresh(StoredToken token, Instant now) {
            Runnable action = nextCheck;
            nextCheck = null;
            if (action != null) {
                action.run();
            }
            return super.needsRefresh(token, now);
        }
    }
}
