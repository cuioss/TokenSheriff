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
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRefreshOutcome;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link SessionGate}: which requests are admitted ({@code BFF-5}), that only an admitted request moves the
 * idle deadline ({@code SESSION-2}), and the answer to each outcome of a token refresh ({@code BFF-10}).
 */
@EnableTestLogger
@DisplayName("Session gate")
class SessionGateTest {

    private static final Duration STEP = Duration.ofMinutes(1);

    private final GateFixture fixture = new GateFixture();
    private final List<SessionHandle> refreshCalls = new ArrayList<>();
    private SessionGate.Refresh scripted = _ -> SessionRefreshOutcome.NOT_DUE;

    private SessionGate gate(boolean augmented) {
        return new SessionGate(fixture.sessions, handle -> {
            refreshCalls.add(handle);
            return scripted.refreshIfDue(handle);
        }, fixture.sideTable, augmented);
    }

    @Nested
    @DisplayName("Admission")
    class Admitting {

        @Test
        @DisplayName("admits a live session and moves its idle deadline")
        void shouldAdmitAndRecordAccess() {
            String cookie = fixture.login("g-1");
            Instant before = fixture.resolved(cookie).idleDeadline();
            fixture.clock.advance(STEP);

            Admission admission = gate(false).admit(cookie);

            assertAll(
                    () -> assertTrue(admission.isAdmitted()),
                    () -> assertEquals(List.of("g-1"), admission.session().sessionRecord().groups()),
                    () -> assertEquals(Map.of(), admission.values()),
                    () -> assertEquals(before.plus(STEP), fixture.resolved(cookie).idleDeadline(),
                            "the admitted request is the access that moves the idle deadline"));
        }

        @ParameterizedTest(name = "cookie header \"{0}\"")
        @ValueSource(strings = {"", "other=1", "__Host-sheriff-session=not-a-handle",
                "__Host-sheriff-session=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"})
        @DisplayName("does not admit a request whose cookie names no session, refreshes nothing and clears nothing")
        void shouldNotAdmitWithoutSession(String cookieHeader) {
            Admission admission = gate(false).admit(cookieHeader);

            assertAll(
                    () -> assertFalse(admission.isAdmitted()),
                    () -> assertEquals(List.of(), admission.setCookieHeaders()),
                    () -> assertEquals(List.of(), refreshCalls));
        }

        @Test
        @DisplayName("does not admit a request without a Cookie header")
        void shouldNotAdmitWithoutCookieHeader() {
            assertFalse(gate(false).admit(null).isAdmitted());
        }

        @Test
        @DisplayName("does not admit an expired session")
        void shouldNotAdmitExpiredSession() {
            String cookie = fixture.login();
            fixture.clock.advance(Duration.ofMinutes(31));

            assertFalse(gate(false).admit(cookie).isAdmitted());
        }
    }

    @Nested
    @DisplayName("The values of the application's augmentors")
    class Augmented {

        @Test
        @DisplayName("hands the stored values to the identity")
        void shouldHandOutValues() {
            String cookie = fixture.login();
            fixture.sideTable.remember(fixture.resolved(cookie).sessionReference(), Map.of("tenant", "t-1"));

            assertEquals(Map.of("tenant", "t-1"), gate(true).admit(cookie).values());
        }

        @Test
        @DisplayName("does not admit a session whose values this process does not hold, and records no access")
        void shouldFailClosedWithoutValues() {
            String cookie = fixture.login();
            Instant before = fixture.resolved(cookie).idleDeadline();
            fixture.clock.advance(STEP);

            Admission admission = gate(true).admit(cookie);

            assertAll(
                    () -> assertFalse(admission.isAdmitted()),
                    () -> assertEquals(List.of(), admission.setCookieHeaders(), "the session lives; its cookie stays"),
                    () -> assertEquals(before, fixture.resolved(cookie).idleDeadline()));
        }

        @Test
        @DisplayName("drops the values when the session ends")
        void shouldDropValuesAtSessionEnd() {
            String cookie = fixture.login();
            fixture.sideTable.remember(fixture.resolved(cookie).sessionReference(), Map.of("tenant", "t-1"));

            fixture.sessions.end(cookie);

            assertEquals(0, fixture.sideTable.valueEntries());
        }
    }

    @Nested
    @DisplayName("Token refresh")
    class Refreshing {

        @ParameterizedTest(name = "{0}")
        @EnumSource(SessionRefreshOutcome.class)
        @DisplayName("lets the request go on, but for a session that is gone or a handle that is retired")
        void shouldContinue(SessionRefreshOutcome outcome) {
            String cookie = fixture.login("g-1");
            scripted = _ -> outcome;
            // Exhaustive: an outcome added to the enum has to be given its answer here.
            boolean expected = switch (outcome) {
                case NOT_DUE, BACKING_OFF, NOT_REFRESHABLE, REFRESHED -> true;
                case GONE, HANDLE_RETIRED -> false;
            };

            Admission admission = gate(false).admit(cookie);

            assertEquals(expected, admission.isAdmitted(), outcome.name());
            assertEquals(1, refreshCalls.size());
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
        @DisplayName("keeps no refresh instant of a session that ended while the instant was recorded")
        void shouldKeepNoInstantOfSessionThatEndedWhileRecording() {
            String cookie = fixture.login();
            // The recording reads the clock: the session ends there, after its end was announced to nobody
            // who could still drop the instant.
            SessionSideTable table = new SessionSideTable(() -> {
                fixture.sessions.end(cookie);
                return fixture.clock.instant();
            }, 100);
            SessionGate gate = new SessionGate(fixture.sessions, _ -> SessionRefreshOutcome.REFRESHED, table, false);

            Admission admission = gate.admit(cookie);

            assertFalse(admission.isAdmitted());
            assertEquals(0, table.refreshEntries(), "an instant of an ended session would take a live one's place");
        }

        @Test
        @DisplayName("sends one token request for two requests of a session that overlap")
        void shouldSendOneTokenRequestForOverlappingRequests() throws Exception {
            String cookie = fixture.login();
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch release = new CountDownLatch(1);
            AtomicInteger tokenRequests = new AtomicInteger();
            SessionGate gate = new SessionGate(fixture.sessions, _ -> {
                tokenRequests.incrementAndGet();
                entered.countDown();
                try {
                    release.await();
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();
                }
                // Due again at once, as with an identity provider that states no expires_in.
                return SessionRefreshOutcome.REFRESHED;
            }, fixture.sideTable, false);
            List<Admission> admissions = new CopyOnWriteArrayList<>();
            Thread first = new Thread(() -> admissions.add(gate.admit(cookie)));
            Thread second = new Thread(() -> admissions.add(gate.admit(cookie)));
            first.start();
            assertTrue(entered.await(10, TimeUnit.SECONDS), "the first request asks for the refresh");

            second.start();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (second.getState() != Thread.State.BLOCKED && tokenRequests.get() == 1
                    && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            release.countDown();
            first.join(10_000);
            second.join(10_000);

            assertEquals(1, tokenRequests.get(), "the second request waits and finds the refresh done");
            assertEquals(List.of(true, true), admissions.stream().map(Admission::isAdmitted).toList());
        }

        @Test
        @DisplayName("builds the identity from the record the refresh wrote, so new groups hold on this request")
        void shouldSeeGroupsOfRefresh() {
            String cookie = fixture.login("g-old");
            scripted = _ -> {
                fixture.sessions.persist(fixture.resolved(cookie), GateFixture.recordOf("g-new", "g-admin"));
                return SessionRefreshOutcome.REFRESHED;
            };

            Admission admission = gate(false).admit(cookie);

            assertNotNull(admission.session());
            assertEquals(List.of("g-new", "g-admin"), admission.session().sessionRecord().groups());
        }

        @Test
        @DisplayName("answers GONE as no session and clears the session cookie")
        void shouldClearCookieWhenGone() {
            String cookie = fixture.login();
            Instant before = fixture.resolved(cookie).idleDeadline();
            fixture.clock.advance(STEP);
            scripted = _ -> SessionRefreshOutcome.GONE;

            Admission admission = gate(false).admit(cookie);

            assertAll(
                    () -> assertFalse(admission.isAdmitted()),
                    () -> assertEquals(fixture.sessions.clearingSetCookieHeaders(), admission.setCookieHeaders()),
                    () -> assertEquals(before, fixture.resolved(cookie).idleDeadline(), "no access is recorded"));
        }

        @Test
        @DisplayName("answers HANDLE_RETIRED as no session and never clears the session cookie")
        void shouldNotClearCookieWhenHandleRetired() {
            String cookie = fixture.login();
            scripted = _ -> SessionRefreshOutcome.HANDLE_RETIRED;

            Admission admission = gate(false).admit(cookie);

            assertAll(
                    () -> assertFalse(admission.isAdmitted()),
                    () -> assertEquals(List.of(), admission.setCookieHeaders(),
                            "the browser may hold the cookie of the re-issued handle under the same name"));
        }

        @Test
        @DisplayName("lets the request go on after a refused refresh that kept the session")
        void shouldContinueAfterRefusalThatKeepsSession() {
            String cookie = fixture.login("g-1");
            String secret = "detail-the-provider-answered";
            scripted = _ -> {
                throw new IllegalStateException(secret);
            };

            Admission admission = gate(false).admit(cookie);

            assertTrue(admission.isAdmitted());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                    "TokenSheriffBff-109: Token refresh of a session refused:"
                            + " IllegalStateException");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, secret);
        }

        @Test
        @DisplayName("answers a refused refresh that ended the session as no session, without clearing the cookie")
        void shouldNotAdmitAfterRefusalThatEndsSession() {
            String cookie = fixture.login();
            scripted = _ -> {
                fixture.sessions.end(cookie);
                throw new IllegalStateException("refused");
            };

            Admission admission = gate(false).admit(cookie);

            assertAll(
                    () -> assertFalse(admission.isAdmitted()),
                    () -> assertEquals(List.of(), admission.setCookieHeaders()));
        }

        @Test
        @DisplayName("does not admit when the session ended while a refresh reported REFRESHED")
        void shouldNotAdmitWhenSessionEndedDuringRefresh() {
            String cookie = fixture.login();
            scripted = _ -> {
                fixture.sessions.end(cookie);
                return SessionRefreshOutcome.REFRESHED;
            };

            assertFalse(gate(false).admit(cookie).isAdmitted());
            assertEquals(0, fixture.sideTable.refreshEntries(), "the ended session leaves no refresh instant");
        }

        @Test
        @DisplayName("sends no second token request within the interval after a refused refresh")
        void shouldBoundRefusedRefreshes() {
            String cookie = fixture.login();
            scripted = _ -> {
                throw new IllegalStateException("the provider cannot be reached");
            };
            SessionGate gate = gate(false);

            gate.admit(cookie);
            gate.admit(cookie);
            int withinInterval = refreshCalls.size();
            fixture.clock.advance(SessionSideTable.MIN_REFRESH_INTERVAL);
            gate.admit(cookie);

            assertEquals(1, withinInterval, "an outage must not turn every request into a token request");
            assertEquals(2, refreshCalls.size());
        }

        @Test
        @DisplayName("refreshes a session whose every call is due once per interval, not once per request")
        void shouldBoundRefreshes() {
            String cookie = fixture.login();
            scripted = _ -> SessionRefreshOutcome.REFRESHED;
            SessionGate gate = gate(false);

            gate.admit(cookie);
            gate.admit(cookie);
            fixture.clock.advance(SessionSideTable.MIN_REFRESH_INTERVAL.minusMillis(1));
            gate.admit(cookie);
            int withinInterval = refreshCalls.size();
            fixture.clock.advance(Duration.ofMillis(1));
            Admission afterInterval = gate.admit(cookie);

            assertAll(
                    () -> assertEquals(1, withinInterval, "three requests in a row cause one refresh"),
                    () -> assertEquals(2, refreshCalls.size(), "the session is refreshed again after the interval"),
                    () -> assertTrue(afterInterval.isAdmitted()));
        }

        @Test
        @DisplayName("asks again at the next request when the refresh was not due")
        void shouldAskAgainWhenNotDue() {
            String cookie = fixture.login();
            SessionGate gate = gate(false);

            gate.admit(cookie);
            gate.admit(cookie);

            assertEquals(2, refreshCalls.size(), "only a refresh that was sent starts the interval");
        }
    }
}
