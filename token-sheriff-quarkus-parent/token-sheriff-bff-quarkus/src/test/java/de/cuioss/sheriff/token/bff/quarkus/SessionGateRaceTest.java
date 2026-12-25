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

import de.cuioss.sheriff.token.bff.quarkus.SessionGate.Admission;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding.SameSite;
import de.cuioss.sheriff.token.session.SessionBinding;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SessionGate} against what changes while a request is decided ({@code BFF-5}, {@code BFF-10}): a
 * session that ends, a handle a step-up retires, and a second request of the same session.
 */
@DisplayName("Session gate: a session that changes while a request is decided")
class SessionGateRaceTest {

    private final GateFixture fixture = new GateFixture();
    private final List<SessionHandle> refreshCalls = new ArrayList<>();
    private final AtomicInteger answeredDuringRefresh = new AtomicInteger();
    private SessionGate.Refresh scripted = _ -> SessionRefreshOutcome.NOT_DUE;

    private SessionGate gate(boolean augmented) {
        return new SessionGate(fixture.sessions, handle -> {
            refreshCalls.add(handle);
            return scripted.refreshIfDue(handle);
        }, fixture.sideTable, augmented);
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SessionRefreshOutcome.class, names = {"NOT_DUE", "BACKING_OFF", "NOT_REFRESHABLE"})
    @DisplayName("does not admit a session that ended while the refresh was asked for, whatever it answers")
    void shouldNotAdmitWhenSessionEndedWhileAsking(SessionRefreshOutcome outcome) {
        String cookie = fixture.login();
        scripted = _ -> {
            // As a back-channel logout does while the provider's metadata is waited for.
            fixture.sessions.end(cookie);
            return outcome;
        };

        Admission admission = gate(false).admit(cookie);

        assertFalse(admission.isAdmitted(), outcome.name());
        assertEquals(List.of(), admission.setCookieHeaders());
    }

    @Test
    @DisplayName("reads the session again when no refresh is asked for: one that ended in the meantime is not admitted")
    void shouldNotAdmitSessionThatEndedBeforeRefreshWasSkipped() {
        String cookie = fixture.login();
        AtomicBoolean endAtIntervalCheck = new AtomicBoolean();
        // The interval check reads the clock: the session ends there, as it does for a request that waited
        // for another request's refresh.
        SessionSideTable table = new SessionSideTable(() -> {
            if (endAtIntervalCheck.get()) {
                fixture.sessions.end(cookie);
            }
            return fixture.clock.instant();
        }, 100);
        SessionGate gate = new SessionGate(fixture.sessions, _ -> SessionRefreshOutcome.REFRESHED, table, false);
        boolean first = gate.admit(cookie).isAdmitted();
        endAtIntervalCheck.set(true);

        Admission second = gate.admit(cookie);

        assertTrue(first);
        assertFalse(second.isAdmitted(), "admitted from what was read before the interval check");
    }

    @Test
    @DisplayName("keeps the refresh instant of a session whose handle a step-up retired during the refresh")
    void shouldKeepInstantOfSessionWithRetiredHandle() {
        String cookie = fixture.login();
        scripted = _ -> {
            // As a step-up does: the session lives on under a new handle, the request's cookie is retired.
            fixture.sessions.reissue(fixture.resolved(cookie), GateFixture.recordOf("g-1"),
                    new StoredToken("at-2", "rt-2", null, null, null, GateFixture.SUBJECT)).orElseThrow();
            return SessionRefreshOutcome.REFRESHED;
        };

        Admission admission = gate(false).admit(cookie);

        assertFalse(admission.isAdmitted());
        assertEquals(List.of(), admission.setCookieHeaders());
        assertEquals(1, fixture.sideTable.refreshEntries(), "the session lives, and so does its interval");
    }

    @Test
    @DisplayName("builds the admission from a read made after the access: a session the access no longer finds is not admitted")
    void shouldNotAdmitSessionTheAccessNoLongerFinds() {
        String cookie = fixture.login();
        // The session ends between the gate's last check and the access it records.
        SessionBinding endingAtAccess = (SessionBinding) Proxy.newProxyInstance(
                SessionBinding.class.getClassLoader(), new Class<?>[]{SessionBinding.class},
                (_, method, arguments) -> {
                    if ("recordAccess".equals(method.getName())) {
                        fixture.sessions.end(cookie);
                    }
                    return method.invoke(fixture.binding, arguments);
                });
        SessionGate gate = new SessionGate(new ServerSessionCookieBinding(endingAtAccess,
                        ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, SameSite.LAX, fixture.clock),
                _ -> SessionRefreshOutcome.NOT_DUE, fixture.sideTable, false);

        assertFalse(gate.admit(cookie).isAdmitted());
    }

    @Test
    @DisplayName("sends one token request for two requests of a session that overlap")
    void shouldSendOneTokenRequestForOverlappingRequests() throws Exception {
        AtomicInteger tokenRequests = new AtomicInteger();

        // Due again at once, as with an identity provider that states no expires_in.
        List<Admission> admissions = overlapping(fixture.login(), tokenRequests, () -> SessionRefreshOutcome.REFRESHED);

        assertEquals(1, tokenRequests.get(), "the second request waits and finds the refresh done");
        assertEquals(List.of(true, true), admissions.stream().map(Admission::isAdmitted).toList());
    }

    @Test
    @DisplayName("clears the cookie of a request that waited for a refresh which found the session gone")
    void shouldClearCookieOfWaitingRequestWhenGone() throws Exception {
        String cookie = fixture.login();

        List<Admission> admissions = overlapping(cookie, new AtomicInteger(), () -> {
            fixture.sessions.end(cookie);
            return SessionRefreshOutcome.GONE;
        });

        List<String> clearing = fixture.sessions.clearingSetCookieHeaders();
        assertEquals(List.of(clearing, clearing), admissions.stream().map(Admission::setCookieHeaders).toList());
    }

    @Test
    @DisplayName("leaves the cookie of a request that waited for a refresh which found the handle retired")
    void shouldKeepCookieOfWaitingRequestWhenHandleRetired() throws Exception {
        String cookie = fixture.login();

        List<Admission> admissions = overlapping(cookie, new AtomicInteger(), () -> {
            fixture.sessions.end(cookie);
            return SessionRefreshOutcome.HANDLE_RETIRED;
        });

        assertEquals(List.of(List.of(), List.of()), admissions.stream().map(Admission::setCookieHeaders).toList());
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(value = SessionRefreshOutcome.class, names = {"GONE", "HANDLE_RETIRED"})
    @DisplayName("decides for itself when the request it waited for had a replaced handle: refreshes the current grant, then admits")
    void shouldDecideAgainAfterWaitingForAnotherHandle(SessionRefreshOutcome ofReplacedHandle) throws Exception {
        String replaced = fixture.login();
        AtomicInteger asked = new AtomicInteger();
        Iterator<SessionRefreshOutcome> outcomes = List.of(ofReplacedHandle, SessionRefreshOutcome.REFRESHED).iterator();

        List<Admission> admissions = overlapping(replaced, () -> reissued(reissued(replaced)), asked, outcomes::next);

        assertEquals(2, asked.get(), "the outcome for the replaced handle says nothing about the current grant");
        assertEquals(List.of(false, true), admissions.stream().map(Admission::isAdmitted).sorted().toList(),
                "the session lives under the handle of the second request");
        assertTrue(admissions.stream().filter(Admission::isAdmitted)
                .allMatch(admission -> admission.setCookieHeaders().isEmpty()));
    }

    @Test
    @DisplayName("sends no second token request when the request it waited for refreshed under a replaced handle")
    void shouldNotRefreshAgainAfterARefreshUnderAnotherHandle() throws Exception {
        String replaced = fixture.login();
        AtomicInteger asked = new AtomicInteger();

        List<Admission> admissions = overlapping(replaced, () -> reissued(replaced), asked,
                () -> SessionRefreshOutcome.REFRESHED);

        assertEquals(1, asked.get());
        assertEquals(List.of(false, true), admissions.stream().map(Admission::isAdmitted).sorted().toList());
    }

    private String reissued(String cookie) {
        return GateFixture.cookieOf(fixture.sessions.reissue(fixture.resolved(cookie), GateFixture.recordOf("g-1"),
                new StoredToken("at-2", "rt-2", null, null, null, GateFixture.SUBJECT)).orElseThrow()
                .setCookieHeaders());
    }

    @Test
    @DisplayName("waits for a running refresh also when the clock was set back into the interval after the last one")
    void shouldWaitForARunningRefreshAfterAClockRegression() throws Exception {
        String cookie = fixture.login();
        fixture.sideTable.refreshed(fixture.resolved(cookie).sessionReference());
        fixture.clock.advance(Duration.ofMinutes(5));

        overlapping(cookie, () -> {
            fixture.clock.advance(Duration.ofMinutes(-5));
            return cookie;
        }, new AtomicInteger(), () -> SessionRefreshOutcome.REFRESHED);

        assertEquals(0, answeredDuringRefresh.get(), "the second request sees what the refresh changed");
    }

    private List<Admission> overlapping(String cookie, AtomicInteger tokenRequests,
            Supplier<SessionRefreshOutcome> refresh) throws InterruptedException {
        return overlapping(cookie, () -> cookie, tokenRequests, refresh);
    }

    /** Two requests of one session, the second made while the first asks for the refresh. */
    private List<Admission> overlapping(String cookie, Supplier<String> cookieOfSecond, AtomicInteger tokenRequests,
            Supplier<SessionRefreshOutcome> refresh) throws InterruptedException {
        List<Admission> admissions = new CopyOnWriteArrayList<>();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        SessionGate gate = new SessionGate(fixture.sessions, _ -> {
            tokenRequests.incrementAndGet();
            entered.countDown();
            try {
                release.await();
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
            answeredDuringRefresh.set(admissions.size());
            return refresh.get();
        }, fixture.sideTable, false);
        Thread first = new Thread(() -> admissions.add(gate.admit(cookie)));
        first.start();
        assertTrue(entered.await(10, TimeUnit.SECONDS), "the first request asks for the refresh");
        String current = cookieOfSecond.get();
        Thread second = new Thread(() -> admissions.add(gate.admit(current)));

        second.start();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (second.isAlive() && second.getState() != Thread.State.BLOCKED && second.getState() != Thread.State.WAITING
                && tokenRequests.get() == 1
                && System.nanoTime() < deadline) {
            Thread.onSpinWait();
        }
        release.countDown();
        first.join(10_000);
        second.join(10_000);
        return admissions;
    }

    /** A session of a user of its own: the sessions of one user are bounded. */
    private String loginOf(int user) {
        SessionRecord sessionRecord = SessionRecord.builder().iss(GateFixture.ISSUER).sub("sub-" + user)
                .amr(List.of()).groups(List.of()).build();
        return GateFixture.cookieOf(fixture.sessions.bind(null, sessionRecord,
                new StoredToken("at-" + user, null, null, null, null, "sub-" + user)).orElseThrow().setCookieHeaders());
    }

    @Test
    @DisplayName("a token request of one session holds up no other session")
    void shouldNotHoldUpOtherSessions() throws Exception {
        String slow = fixture.login();
        List<String> others = IntStream.range(0, 128).mapToObj(this::loginOf).toList();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean first = new AtomicBoolean(true);
        SessionGate gate = new SessionGate(fixture.sessions, _ -> {
            if (first.getAndSet(false)) {
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();
                }
            }
            return SessionRefreshOutcome.NOT_DUE;
        }, fixture.sideTable, false);
        Thread stalled = new Thread(() -> gate.admit(slow));
        stalled.start();
        assertTrue(entered.await(10, TimeUnit.SECONDS), "the slow token request runs");
        AtomicInteger admitted = new AtomicInteger();
        Thread rest = new Thread(() -> others.stream().map(gate::admit).filter(Admission::isAdmitted)
                .forEach(_ -> admitted.incrementAndGet()));

        rest.start();
        rest.join(5_000);
        int whileStalled = admitted.get();
        release.countDown();
        stalled.join(10_000);
        rest.join(10_000);

        assertEquals(others.size(), whileStalled);
    }
}
