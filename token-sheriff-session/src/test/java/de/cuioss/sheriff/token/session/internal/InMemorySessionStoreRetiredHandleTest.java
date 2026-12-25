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
import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionHandle;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.internal.InMemorySessionStore.ReplaceOutcome;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins what the store remembers of a retired handle ({@code SESSION-3}): a handle one of a session's last
 * {@value SessionEntry#REMEMBERED_RETIRED_HANDLES} re-issues retired still finds that session through {@link InMemorySessionStore#resolveRetired} — the lookup
 * an end uses, so that a logout sent with the handle a concurrent re-issue has just replaced does not leave
 * the session alive — while it resolves no session for any read or write; a handle
 * retired longer ago names nothing;
 * the retired handle survives the writes that keep the session and goes with the session when it ends.
 */
@DisplayName("InMemorySessionStore retired handle")
class InMemorySessionStoreRetiredHandleTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final Duration IDLE_TIMEOUT = Duration.ofMinutes(10);
    private static final String ISS = "https://issuer.example.com";

    private final SecureRandom random = new SecureRandom();
    private final List<SessionEndCause> causes = new ArrayList<>();
    private final InMemorySessionStore store = new InMemorySessionStore(SessionConfiguration.builder()
            .lifetime(Duration.ofHours(1)).idleTimeout(IDLE_TIMEOUT).build(), (_, cause) -> causes.add(cause));

    private static SessionRecord sessionRecord(String sid) {
        return SessionRecord.builder().iss(ISS).sub("sub1").sid(sid).amr(List.of("pwd")).groups(List.of()).build();
    }

    /** Re-issues the session {@code s1}, whose record is {@code held} under handle generation {@code generation}. */
    private SessionHandle reissue(SessionRecord held, long generation, SessionRecord replacement) {
        SessionHandle next = SessionHandle.generate(random);
        assertTrue(store.reissue("s1", held, generation, replacement, next, T0).isPresent(), "precondition: re-issued");
        return next;
    }

    private Optional<String> retired(SessionHandle handle) {
        return store.resolveRetired(handle, T0).map(SessionEntry::internalSessionId);
    }

    @Test
    @DisplayName("Should find a session by the handles its last re-issues retired, and by no earlier one")
    void shouldRememberTheLastRetiredHandles() {
        SessionHandle first = SessionHandle.generate(random);
        store.create("s1", sessionRecord("sid1"), first, T0);
        Optional<String> beforeAnyReissue = retired(first);
        SessionHandle second = reissue(sessionRecord("sid1"), 0L, sessionRecord("sid1"));
        Optional<String> afterOneReissue = retired(first);
        SessionHandle third = reissue(sessionRecord("sid1"), 1L, sessionRecord("sid1"));
        Optional<String> afterTwoReissues = retired(first);
        SessionHandle latestRetired = third;
        for (long generation = 2L;generation < SessionEntry.REMEMBERED_RETIRED_HANDLES;generation++) {
            latestRetired = reissue(sessionRecord("sid1"), generation, sessionRecord("sid1"));
        }
        Optional<String> atTheBound = retired(first);
        SessionHandle current = reissue(sessionRecord("sid1"), SessionEntry.REMEMBERED_RETIRED_HANDLES,
                sessionRecord("sid1"));
        SessionHandle lastRetired = latestRetired;

        assertAll("a bounded number of retired handles per session",
                () -> assertEquals(Optional.empty(), beforeAnyReissue, "a current handle is no retired one"),
                () -> assertEquals(Optional.of("s1"), afterOneReissue),
                () -> assertEquals(Optional.of("s1"), afterTwoReissues),
                () -> assertEquals(Optional.of("s1"), atTheBound),
                () -> assertEquals(Optional.empty(), retired(first), "past the bound"),
                () -> assertEquals(Optional.of("s1"), retired(second)),
                () -> assertEquals(Optional.of("s1"), retired(lastRetired)),
                () -> assertEquals(Optional.empty(), retired(current), "the current handle"),
                () -> assertTrue(store.resolve(second, T0).isEmpty(), "a retired handle resolves nothing"),
                () -> assertFalse(store.recordAccess(second, T0), "and records no access"),
                () -> assertEquals(Optional.empty(), retired(SessionHandle.generate(random)), "an unknown handle"),
                () -> assertThrows(NullPointerException.class, () -> store.resolveRetired(second, null)));
    }

    @Test
    @DisplayName("Should keep the retired handle over the writes that keep the session")
    void shouldKeepTheRetiredHandleOverWrites() {
        SessionHandle first = SessionHandle.generate(random);
        store.create("s1", sessionRecord("sid1"), first, T0);
        SessionHandle second = reissue(sessionRecord("sid1"), 0L, sessionRecord("sid1"));

        ReplaceOutcome replaced = store.replaceIfCurrent("s1", sessionRecord("sid1"), sessionRecord("sid2"), T0);
        boolean accessed = store.recordAccess(second, T0.plusSeconds(30));

        assertAll("a replaced record and a recorded access",
                () -> assertEquals(ReplaceOutcome.REPLACED, replaced),
                () -> assertTrue(accessed),
                () -> assertEquals(Optional.of("s1"), retired(first)),
                () -> assertEquals(List.of(), causes, "nothing ended"));
    }

    @Test
    @DisplayName("Should forget the retired handle when the session ends, and evict an expired session it names")
    void shouldForgetTheRetiredHandleWithTheSession() {
        SessionHandle first = SessionHandle.generate(random);
        store.create("s1", sessionRecord("sid1"), first, T0);
        reissue(sessionRecord("sid1"), 0L, sessionRecord("sid1"));
        SessionHandle firstOfTheOther = SessionHandle.generate(random);
        store.create("s2", sessionRecord("sid9"), firstOfTheOther, T0);
        SessionHandle next = SessionHandle.generate(random);
        assertTrue(store.reissue("s2", sessionRecord("sid9"), 0L, sessionRecord("sid9"), next, T0).isPresent());

        store.end("s1", SessionEndCause.LOGOUT);
        Optional<SessionEntry> afterTheEnd = store.resolveRetired(first, T0);
        Optional<SessionEntry> expired = store.resolveRetired(firstOfTheOther, T0.plus(IDLE_TIMEOUT));

        assertAll("no retired handle outlives its session",
                () -> assertTrue(afterTheEnd.isEmpty()),
                () -> assertTrue(expired.isEmpty(), "an expired session is no session to end"),
                () -> assertFalse(store.isHeld("s2"), "it was evicted by the lookup"),
                () -> assertEquals(List.of(SessionEndCause.LOGOUT, SessionEndCause.EXPIRY), causes),
                () -> assertTrue(store.resolveRetired(firstOfTheOther, T0).isEmpty()));
    }
}
