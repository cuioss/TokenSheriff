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

import de.cuioss.sheriff.token.client.flow.CredentialRejectedException;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.RecordingRevocationClient;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ISS;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.T0;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.clientAuthentication;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.metadataWithRevocationEndpoint;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.raw;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the session-ended SPI once per {@link SessionEndCause} ({@code SESSION-7}): every way a session ends
 * — logout, back-channel logout, expiry, the per-subject bound, replacement by a new login and a refused
 * refresh that removed its tokens — publishes exactly one {@link SessionEndedEvent} for the ended session,
 * with that cause, its record and its reference. On every path the first listener throws: the end still
 * completes, the session's tokens are still cleared, the operation still returns its normal result, the next
 * listener is still told and the failure is logged once as {@code TokenSheriffSession-102}.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("One session-ended event per cause, with a throwing listener on every path")
class SessionEndedEventPerCauseTest {

    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    private static final String LISTENER_FAILED = "TokenSheriffSession-102";

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> told = Collections.synchronizedList(new ArrayList<>());
    private final AtomicInteger throwingCalls = new AtomicInteger();
    private final SessionEndedListener throwing = event -> {
        throwingCalls.incrementAndGet();
        throw new IllegalStateException("listener failure");
    };
    private final ScriptedRefreshFlow refreshFlow = new ScriptedRefreshFlow();
    private final ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.builder()
            .idleTimeout(IDLE_TIMEOUT).maxSessionsPerSubject(1).build(),
            new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock,
            List.<SessionEndedListener>of(throwing, told::add));
    private final SessionRefreshCoordinator coordinator = new SessionRefreshCoordinator(binding,
            metadataWithRevocationEndpoint(), refreshFlow, new RecordingRevocationClient(),
            new ScriptedIdTokenBridge(), clientAuthentication());

    /**
     * The session a case ends, captured before the end, and whether the ending operation returned its
     * normal result.
     */
    private record Ended(SessionHandle handle, SessionRecord sessionRecord, long reference,
            String internalSessionId, boolean operationCompleted) {
    }

    /** Ends one live session, holding tokens, by the path that reports {@code cause}. */
    private Ended endWith(SessionEndCause cause) {
        SessionRecord sessionRecord = sessionRecord("sub1", "sid1");
        SessionHandle handle = binding.bind(sessionRecord);
        assertTrue(binding.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
        ResolvedSession resolved = binding.resolve(handle).orElseThrow();
        String internalSessionId = binding.internalSessionIdOf(resolved).orElseThrow();
        boolean completed = switch (cause) {
            case LOGOUT -> binding.end(handle).isPresent();
            case BACK_CHANNEL -> binding.endAll(new BySession(ISS, "sid1")) == 1;
            case EXPIRY -> {
                clock.advance(IDLE_TIMEOUT);
                yield binding.sweep() == 1;
            }
            case BOUND -> binding.resolve(binding.bind(sessionRecord("sub1", "sid-next"))).isPresent();
            case REPLACED_BY_LOGIN ->
                    binding.resolve(binding.bindReplacing(handle, sessionRecord("sub1", "sid-login"))).isPresent();
            case REFRESH -> {
                CredentialRejectedException refusal = new CredentialRejectedException("refresh token rejected");
                refreshFlow.refuseWith(refusal);
                yield assertThrows(CredentialRejectedException.class,
                        () -> coordinator.refreshIfDue(handle)) == refusal;
            }
        };
        return new Ended(handle, sessionRecord, resolved.sessionReference(), internalSessionId, completed);
    }

    private List<SessionEndedEvent> told() {
        synchronized (told) {
            return List.copyOf(told);
        }
    }

    @ParameterizedTest(name = "{0}")
    @EnumSource(SessionEndCause.class)
    @DisplayName("Should publish exactly one event with the cause, past a throwing listener")
    void shouldPublishOneEventPerCause(SessionEndCause cause) {
        Ended ended = endWith(cause);

        assertAll("one event, end complete",
                () -> assertTrue(ended.operationCompleted(), "the ending operation returned its normal result"),
                () -> assertTrue(binding.resolve(ended.handle()).isEmpty(), "the ended session resolves nothing"),
                () -> assertTrue(tokenStore.retrieve(ended.internalSessionId()).isEmpty(),
                        "the ended session's tokens are cleared"),
                () -> assertEquals(List.of(new SessionEndedEvent(ended.sessionRecord(), ended.reference(), cause)),
                        told(), "the next listener was told exactly once, of this session and cause"),
                () -> assertEquals(1, throwingCalls.get(), "the throwing listener was called once too"));
        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, LISTENER_FAILED);
        LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "listener failure");
    }
}
