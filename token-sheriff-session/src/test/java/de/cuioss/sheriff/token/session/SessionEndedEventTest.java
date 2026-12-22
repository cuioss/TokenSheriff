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
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the public session-ended SPI ({@code SESSION-7}): the {@link SessionEndedEvent} record — absent
 * components refused, a {@code toString} that names no claim value — and its publication by the
 * {@link ServerSessionBinding} to every {@link SessionEndedListener}: the event's reference is the one
 * {@link ResolvedSession#sessionReference()} returned for the session, it survives a re-issue, two sessions
 * with equal records and no {@code sid} carry distinct references, each listener is called in isolation (one
 * throwing a runtime exception, an {@link Error} or an undeclared checked exception is logged as
 * {@code TokenSheriffSession-102}, the next one is still told, and every other session ended at once is still
 * cleared and announced), and the event is published also when clearing the session's tokens failed.
 */
@EnableTestLogger
@DisplayName("SessionEndedEvent and its publication")
class SessionEndedEventTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-23T10:00:00Z"), ZoneOffset.UTC);
    private static final String ISS = "https://issuer.example.com";

    private final RecordingListener listener = new RecordingListener();

    private static SessionRecord sessionRecord(String sub, @Nullable String sid) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid(sid).amr(List.of("pwd")).groups(List.of()).build();
    }

    private static StoredToken token(String accessToken) {
        return new StoredToken(accessToken, "refresh-" + accessToken, null, null, null, null);
    }

    private static ServerSessionBinding binding(TokenLifecycleManager tokenLifecycleManager,
            SessionEndedListener... listeners) {
        return new ServerSessionBinding(SessionConfiguration.defaults(), tokenLifecycleManager, CLOCK,
                List.of(listeners));
    }

    private ServerSessionBinding binding() {
        return binding(new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), listener);
    }

    @Nested
    @DisplayName("The event record")
    class EventRecord {

        @Test
        @DisplayName("Should reject an absent record or cause")
        void shouldRejectAbsentComponents() {
            SessionRecord sessionRecord = sessionRecord("sub1", "sid1");

            assertAll("null components",
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionEndedEvent(null, 1L, SessionEndCause.LOGOUT)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionEndedEvent(sessionRecord, 1L, null)));
        }

        @Test
        @DisplayName("Should name the reference and the cause in toString, and no claim value")
        void shouldRedactToString() {
            SessionEndedEvent event = new SessionEndedEvent(sessionRecord("user-secret", "sid-secret"), 42L,
                    SessionEndCause.BACK_CHANNEL);

            String rendered = event.toString();

            assertAll("redacted toString",
                    () -> assertEquals("SessionEndedEvent[sessionReference=42, cause=BACK_CHANNEL]", rendered),
                    () -> assertFalse(rendered.contains("user-secret"), "no sub"),
                    () -> assertFalse(rendered.contains("sid-secret"), "no sid"),
                    () -> assertFalse(rendered.contains(ISS), "no issuer"));
        }

        @Test
        @DisplayName("Should hand back the components it was built with")
        void shouldExposeComponents() {
            SessionRecord sessionRecord = sessionRecord("sub1", null);

            SessionEndedEvent event = new SessionEndedEvent(sessionRecord, 7L, SessionEndCause.EXPIRY);

            assertAll("components",
                    () -> assertEquals(sessionRecord, event.sessionRecord()),
                    () -> assertEquals(7L, event.sessionReference()),
                    () -> assertEquals(SessionEndCause.EXPIRY, event.cause()));
        }
    }

    @Nested
    @DisplayName("The session reference")
    class SessionReference {

        @Test
        @DisplayName("Should carry the reference the resolved snapshot returned, with the record the session held")
        void shouldMatchResolvedSession() {
            ServerSessionBinding binding = binding();
            SessionRecord bound = sessionRecord("sub1", "sid1");
            SessionHandle handle = binding.bind(bound);
            long reference = binding.resolve(handle).orElseThrow().sessionReference();

            binding.end(handle);

            assertEquals(List.of(new SessionEndedEvent(bound, reference, SessionEndCause.LOGOUT)),
                    listener.events());
        }

        @Test
        @DisplayName("Should keep the reference across a re-issue and report the re-issued record")
        void shouldKeepReferenceAcrossReissue() {
            ServerSessionBinding binding = binding();
            SessionHandle original = binding.bind(sessionRecord("sub1", "sid1"));
            ResolvedSession before = binding.resolve(original).orElseThrow();
            SessionRecord steppedUp = sessionRecord("sub1", "sid-stepped-up");
            SessionHandle reissued = binding.reissue(before, steppedUp).orElseThrow();
            ResolvedSession after = binding.resolve(reissued).orElseThrow();

            binding.end(reissued);

            assertAll("stable reference",
                    () -> assertEquals(before.sessionReference(), after.sessionReference(),
                            "the re-issue kept the reference"),
                    () -> assertEquals(List.of(new SessionEndedEvent(steppedUp, before.sessionReference(),
                            SessionEndCause.LOGOUT)), listener.events(), "the end names the same session"));
        }

        @Test
        @DisplayName("Should tell apart two sessions with equal records and no sid")
        void shouldDistinguishIdenticalSessions() {
            ServerSessionBinding binding = binding();
            SessionRecord shared = sessionRecord("sub1", null);
            SessionHandle first = binding.bind(shared);
            SessionHandle second = binding.bind(shared);
            long firstReference = binding.resolve(first).orElseThrow().sessionReference();
            long secondReference = binding.resolve(second).orElseThrow().sessionReference();

            binding.end(second);

            assertAll("distinct references",
                    () -> assertNotEquals(firstReference, secondReference),
                    () -> assertEquals(List.of(new SessionEndedEvent(shared, secondReference,
                            SessionEndCause.LOGOUT)), listener.events(), "only the second session ended"),
                    () -> assertTrue(binding.resolve(first).isPresent(), "the first session lives on"));
        }
    }

    @Nested
    @DisplayName("Publication")
    class Publication {

        @Test
        @DisplayName("Should report a back-channel logout by sid and by sub with BACK_CHANNEL")
        void shouldReportBackChannel() {
            ServerSessionBinding binding = binding();
            SessionHandle bySid = binding.bind(sessionRecord("sub1", "sid1"));
            SessionHandle bySub = binding.bind(sessionRecord("sub2", null));
            long sidReference = binding.resolve(bySid).orElseThrow().sessionReference();
            long subReference = binding.resolve(bySub).orElseThrow().sessionReference();

            binding.endAll(new BySession(ISS, "sid1"));
            binding.endAll(new BySubject(ISS, "sub2"));

            assertEquals(List.of(
                            new SessionEndedEvent(sessionRecord("sub1", "sid1"), sidReference, SessionEndCause.BACK_CHANNEL),
                            new SessionEndedEvent(sessionRecord("sub2", null), subReference, SessionEndCause.BACK_CHANNEL)),
                    listener.events());
        }

        @Test
        @DisplayName("Should publish nothing when nothing ended")
        void shouldPublishNothingWithoutAnEnd() {
            ServerSessionBinding binding = binding();
            SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
            ResolvedSession basis = binding.resolve(handle).orElseThrow();
            SessionHandle between = binding.reissue(basis, sessionRecord("sub1", "sid1")).orElseThrow();
            SessionHandle reissued = binding.reissue(binding.resolve(between).orElseThrow(),
                    sessionRecord("sub1", "sid1")).orElseThrow();

            binding.end(handle);
            binding.endAll(new BySession(ISS, "unknown"));

            assertAll("no end",
                    () -> assertTrue(binding.resolve(reissued).isPresent(), "precondition: the session lives on"),
                    () -> assertEquals(List.of(), listener.events(), "a re-issue and an end under a handle "
                            + "an earlier re-issue retired are no ends"));
        }

        @Test
        @DisplayName("Should log WARN-102 for a throwing listener, still tell the next one and still end")
        void shouldIsolateThrowingListener() {
            SessionEndedListener throwing = event -> {
                throw new IllegalStateException("listener message carrying sub1");
            };
            TokenLifecycleManager tokenLifecycleManager =
                    new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler());
            ServerSessionBinding binding = binding(tokenLifecycleManager, throwing, listener);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));
            binding.storeTokens(handle, token("at1"));

            Optional<StoredToken> cleared = binding.end(handle);

            assertAll("isolated listener",
                    () -> assertEquals("at1", cleared.orElseThrow().accessToken(), "the end completed"),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended"),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT),
                            listener.events().stream().map(SessionEndedEvent::cause).toList(),
                            "the next listener was told"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-102");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, IllegalStateException.class.getName());
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "listener message carrying sub1");
        }

        @Test
        @DisplayName("Should clear and announce every session ended at once when a listener throws an Error")
        void shouldIsolateListenerThrowingError() {
            SessionEndedListener throwing = event -> {
                throw new AssertionError("listener message carrying sub1");
            };
            ServerSessionBindingTest.RecordingTokenStore tokenStore = new ServerSessionBindingTest.RecordingTokenStore();
            ServerSessionBinding binding = binding(new TokenLifecycleManager(tokenStore, new RefreshScheduler()),
                    throwing, listener);
            List<SessionHandle> handles = List.of(binding.bind(sessionRecord("sub1", "sid1")),
                    binding.bind(sessionRecord("sub1", "sid2")), binding.bind(sessionRecord("sub1", "sid3")));
            handles.forEach(handle -> assertTrue(binding.storeTokens(handle, token("at-" + handles.indexOf(handle)))));

            assertEquals(3, binding.endAll(new BySubject(ISS, "sub1")), "the call completes with every end");

            assertAll("every ended session cleared and announced",
                    () -> assertEquals(0, tokenStore.heldCount(), "no ended session keeps its tokens"),
                    () -> assertTrue(handles.stream().allMatch(handle -> binding.resolve(handle).isEmpty())),
                    () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL, SessionEndCause.BACK_CHANNEL,
                                    SessionEndCause.BACK_CHANNEL),
                            listener.events().stream().map(SessionEndedEvent::cause).toList(),
                            "the next listener was told of every session"));
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, AssertionError.class.getName());
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "listener message carrying sub1");
        }

        @Test
        @DisplayName("Should isolate a listener throwing an undeclared checked exception")
        void shouldIsolateListenerThrowingCheckedException() {
            SessionEndedListener throwing = event -> SessionEndedEventTest.<RuntimeException>throwUndeclared(
                    new IOException("listener message carrying sub1"));
            ServerSessionBinding binding = binding(
                    new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), throwing, listener);
            SessionHandle handle = binding.bind(sessionRecord("sub1", null));

            assertDoesNotThrow(() -> binding.end(handle), "the end completes");

            assertEquals(List.of(SessionEndCause.LOGOUT),
                    listener.events().stream().map(SessionEndedEvent::cause).toList(), "the next listener was told");
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, IOException.class.getName());
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "listener message carrying sub1");
        }

        @Test
        @DisplayName("Should publish the event also when clearing the tokens failed")
        void shouldPublishWhenClearFails() {
            InMemoryTokenStore failingStore = new InMemoryTokenStore() {
                @Override
                public Optional<StoredToken> remove(String sessionId) {
                    throw new IllegalStateException("store failure");
                }
            };
            ServerSessionBinding binding = binding(new TokenLifecycleManager(failingStore, new RefreshScheduler()),
                    listener);
            SessionRecord bound = sessionRecord("sub1", null);
            SessionHandle handle = binding.bind(bound);
            long reference = binding.resolve(handle).orElseThrow().sessionReference();
            binding.storeTokens(handle, token("at1"));

            assertThrows(IllegalStateException.class, () -> binding.end(handle), "the failed clear is surfaced");

            assertEquals(List.of(new SessionEndedEvent(bound, reference, SessionEndCause.LOGOUT)),
                    listener.events());
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
        }

        @Test
        @DisplayName("Should clear and announce every session ended at once when a token clear throws an Error")
        void shouldIsolateClearThrowingError() {
            FailingFirstRemoveStore tokenStore =
                    new FailingFirstRemoveStore(new AssertionError("store message carrying at-0"));
            ServerSessionBinding binding = binding(new TokenLifecycleManager(tokenStore, new RefreshScheduler()),
                    listener);
            List<SessionHandle> handles = List.of(binding.bind(sessionRecord("sub1", "sid1")),
                    binding.bind(sessionRecord("sub1", "sid2")), binding.bind(sessionRecord("sub1", "sid3")));
            handles.forEach(handle -> assertTrue(binding.storeTokens(handle, token("at-" + handles.indexOf(handle)))));

            int ended = assertDoesNotThrow(() -> binding.endAll(new BySubject(ISS, "sub1")),
                    "the failed clear does not leave the end");

            assertAll("every other session cleared, every session announced",
                    () -> assertEquals(3, ended, "the call completes with every end"),
                    () -> assertEquals(3, tokenStore.removeCalls(), "every ended session's clear was attempted"),
                    () -> assertEquals(1, tokenStore.heldCount(), "only the failing session keeps its tokens"),
                    () -> assertTrue(handles.stream().allMatch(handle -> binding.resolve(handle).isEmpty())),
                    () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL, SessionEndCause.BACK_CHANNEL,
                                    SessionEndCause.BACK_CHANNEL),
                            listener.events().stream().map(SessionEndedEvent::cause).toList(),
                            "every session's event, the failing one included, was published"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
            LogAsserts.assertLogMessagePresentContaining(TestLogLevel.WARN, AssertionError.class.getName());
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "store message carrying at-0");
        }

        @Test
        @DisplayName("Should surface a token clear throwing an undeclared checked exception to the logout caller")
        void shouldSurfaceClearThrowingCheckedException() {
            FailingFirstRemoveStore tokenStore =
                    new FailingFirstRemoveStore(new IOException("store message carrying at1"));
            ServerSessionBinding binding = binding(new TokenLifecycleManager(tokenStore, new RefreshScheduler()),
                    listener);
            SessionRecord bound = sessionRecord("sub1", null);
            SessionHandle handle = binding.bind(bound);
            long reference = binding.resolve(handle).orElseThrow().sessionReference();
            binding.storeTokens(handle, token("at1"));

            IllegalStateException failure = assertThrows(IllegalStateException.class, () -> binding.end(handle),
                    "the failed clear is surfaced as for a runtime exception");

            assertAll("clear failure surfaced, event published",
                    () -> assertEquals(ServerSessionBinding.CLEAR_FAILED_MESSAGE + IOException.class.getName(),
                            failure.getMessage()),
                    () -> assertTrue(binding.resolve(handle).isEmpty(), "the session has ended"),
                    () -> assertEquals(List.of(new SessionEndedEvent(bound, reference, SessionEndCause.LOGOUT)),
                            listener.events()));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffSession-101");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, "store message carrying at1");
        }

        @Test
        @DisplayName("Should let a listener call back into the binding")
        void shouldAllowCallbackIntoBinding() {
            List<Optional<ResolvedSession>> seen = Collections.synchronizedList(new ArrayList<>());
            AtomicReference<ServerSessionBinding> bindingRef = new AtomicReference<>();
            AtomicReference<SessionHandle> handleRef = new AtomicReference<>();
            SessionEndedListener callingBack = event -> seen.add(bindingRef.get().resolve(handleRef.get()));
            ServerSessionBinding binding = binding(
                    new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), callingBack);
            bindingRef.set(binding);
            handleRef.set(binding.bind(sessionRecord("sub1", null)));

            binding.end(handleRef.get());

            assertEquals(List.of(Optional.empty()), seen, "the listener ran once and saw the session gone");
        }

        @Test
        @DisplayName("Should reject an absent listener list or listener")
        void shouldRejectAbsentListeners() {
            TokenLifecycleManager tokenLifecycleManager =
                    new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler());
            SessionConfiguration configuration = SessionConfiguration.defaults();
            List<SessionEndedListener> withNull = Collections.singletonList(null);

            assertAll("null listeners",
                    () -> assertThrows(NullPointerException.class,
                            () -> new ServerSessionBinding(configuration, tokenLifecycleManager, CLOCK, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new ServerSessionBinding(configuration, tokenLifecycleManager, CLOCK, withNull)));
        }
    }

    /** Throws {@code failure} without declaring it, as a listener written in another JVM language can. */
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void throwUndeclared(Throwable failure) throws T {
        throw (T) failure;
    }

    /**
     * A token store whose first {@code remove} throws the given failure, undeclared when it is checked, and
     * whose later removes succeed.
     */
    private static final class FailingFirstRemoveStore extends InMemoryTokenStore {

        private final Throwable failure;
        private final Set<String> stored = ConcurrentHashMap.newKeySet();
        private final AtomicInteger removeCalls = new AtomicInteger();

        FailingFirstRemoveStore(Throwable failure) {
            this.failure = failure;
        }

        @Override
        public void store(String sessionId, StoredToken token) {
            stored.add(sessionId);
            super.store(sessionId, token);
        }

        @Override
        public Optional<StoredToken> remove(String sessionId) {
            if (removeCalls.getAndIncrement() == 0) {
                SessionEndedEventTest.<RuntimeException>throwUndeclared(failure);
            }
            return super.remove(sessionId);
        }

        int removeCalls() {
            return removeCalls.get();
        }

        long heldCount() {
            return stored.stream().filter(sessionId -> retrieve(sessionId).isPresent()).count();
        }
    }

    /** Records every event it is told of, in order. */
    private static final class RecordingListener implements SessionEndedListener {

        private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void sessionEnded(SessionEndedEvent event) {
            events.add(event);
        }

        List<SessionEndedEvent> events() {
            synchronized (events) {
                return List.copyOf(events);
            }
        }
    }
}
