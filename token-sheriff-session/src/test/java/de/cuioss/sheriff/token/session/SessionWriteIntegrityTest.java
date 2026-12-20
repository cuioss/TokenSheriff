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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the three keeping-write defects left over from PLAN-05, one regression test each, through the
 * {@link SessionBinding} contract: a {@link SessionBinding#reissue re-issue} is a compare-and-set against the
 * record the caller resolved (L3-1); a snapshot whose handle a later re-issue retired re-issues nothing, even
 * when that re-issue kept the record, while its {@link SessionBinding#persist persist} still writes (L3-2);
 * and a session's {@code iss} and {@code sub} are fixed, so a persist or a re-issue that would change either
 * is refused with {@link IllegalArgumentException}, leaves the record and ends no session of the subject it
 * would have joined (L3-3).
 * <p>
 * Each case fails against the PLAN-05 merge commit {@code 16c6d8c7}, whose re-issue checked presence only and
 * whose keeping writes moved a session to another subject under that subject's bound.
 */
@DisplayName("Session write integrity")
class SessionWriteIntegrityTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-07-23T10:00:00Z"), ZoneOffset.UTC);
    private static final String ISS = "https://issuer.example.com";
    private static final String OTHER_ISS = "https://other-issuer.example.com";

    private final InMemoryTokenStore tokenStore = new InMemoryTokenStore();
    private final TokenLifecycleManager tokenLifecycleManager =
            new TokenLifecycleManager(tokenStore, new RefreshScheduler());

    private ServerSessionBinding binding(int maxSessionsPerSubject) {
        return new ServerSessionBinding(SessionConfiguration.builder()
                        .maxSessions(100).maxSessionsPerSubject(maxSessionsPerSubject).build(),
                tokenLifecycleManager, CLOCK);
    }

    private static SessionRecord sessionRecord(String iss, String sub, @Nullable String sid) {
        return SessionRecord.builder().iss(iss).sub(sub).sid(sid).amr(List.of("pwd")).groups(List.of()).build();
    }

    private static SessionRecord sessionRecord(String sub, @Nullable String sid) {
        return sessionRecord(ISS, sub, sid);
    }

    private static StoredToken token(String accessToken) {
        return new StoredToken(accessToken, "refresh-" + accessToken, null, null, null, null);
    }

    @Test
    @DisplayName("L3-1: Should re-issue nothing for a basis whose record a persist replaced")
    void shouldNotReissueSupersededBasis() {
        ServerSessionBinding binding = binding(10);
        SessionHandle handle = binding.bind(sessionRecord("sub1", "sid1"));
        ResolvedSession basis = binding.resolve(handle).orElseThrow();
        SessionRecord persisted = sessionRecord("sub1", "sid-refreshed");
        assertEquals(PersistOutcome.WRITTEN, binding.persist(basis, persisted), "precondition");
        SessionRecord steppedUp = SessionRecord.builder().iss(ISS).sub("sub1").sid("sid1").acr("gold")
                .amr(List.of("pwd", "otp")).groups(List.of()).build();

        Optional<SessionHandle> reissued = binding.reissue(basis, steppedUp);

        assertAll("superseded basis",
                () -> assertTrue(reissued.isEmpty(), "a basis a persist replaced re-issues nothing"),
                () -> assertEquals(persisted, binding.resolve(handle).orElseThrow().sessionRecord(),
                        "the persisted record stays"),
                () -> assertTrue(binding.resolve(handle).isPresent(),
                        "no new handle was registered: the previous one is still in force"));
    }

    @Test
    @DisplayName("L3-2: Should re-issue nothing for a snapshot whose handle a record-keeping re-issue retired")
    void shouldNotReissueUnderRetiredHandle() {
        ServerSessionBinding binding = binding(10);
        SessionRecord original = sessionRecord("sub1", "sid1");
        SessionHandle handle = binding.bind(original);
        ResolvedSession first = binding.resolve(handle).orElseThrow();
        ResolvedSession second = binding.resolve(handle).orElseThrow();
        SessionHandle current = binding.reissue(first, original).orElseThrow();
        SessionRecord refreshed = sessionRecord("sub1", "sid-refreshed");

        Optional<SessionHandle> stale = binding.reissue(second, original);
        PersistOutcome persisted = binding.persist(second, refreshed);

        assertAll("retired handle",
                () -> assertTrue(stale.isEmpty(), "the snapshot's handle was retired, although the record was kept"),
                () -> assertEquals(PersistOutcome.WRITTEN, persisted, "a persist compares the record only"),
                () -> assertEquals(refreshed, binding.resolve(current).orElseThrow().sessionRecord(),
                        "the first re-issue's handle stays in force and holds the persisted record"),
                () -> assertTrue(binding.resolve(handle).isEmpty(), "the retired handle resolves nothing"));
    }

    static Stream<Arguments> identityChanges() {
        Write persist = (binding, basis, replacement) -> binding.persist(basis, replacement);
        Write reissue = (binding, basis, replacement) -> binding.reissue(basis, replacement);
        SessionRecord otherSubject = sessionRecord(ISS, "sub-target", null);
        SessionRecord otherIssuer = sessionRecord(OTHER_ISS, "sub-mover", null);
        return Stream.of(
                Arguments.of("persist changing sub", persist, otherSubject),
                Arguments.of("reissue changing sub", reissue, otherSubject),
                Arguments.of("persist changing iss", persist, otherIssuer),
                Arguments.of("reissue changing iss", reissue, otherIssuer));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("identityChanges")
    @DisplayName("L3-3: Should refuse a write that changes iss or sub, keep the record and end no target session")
    void shouldRefuseIdentityChange(String write, Write action, SessionRecord replacement) {
        ServerSessionBinding binding = binding(1);
        SessionRecord moverRecord = sessionRecord(ISS, "sub-mover", null);
        SessionHandle mover = binding.bind(moverRecord);
        SessionRecord targetRecord = sessionRecord(replacement.iss(), replacement.sub(), null);
        SessionHandle target = binding.bind(targetRecord);
        assertTrue(binding.storeTokens(target, token("at-target")), "precondition: the target holds tokens");
        ResolvedSession basis = binding.resolve(mover).orElseThrow();

        assertThrows(IllegalArgumentException.class, () -> action.apply(binding, basis, replacement),
                () -> write + " is refused");

        assertAll(write + " wrote and ended nothing",
                () -> assertEquals(moverRecord, binding.resolve(mover).orElseThrow().sessionRecord(),
                        "the record and the handle stay"),
                () -> assertEquals(targetRecord, binding.resolve(target).orElseThrow().sessionRecord(),
                        "the target subject's session at its bound lives on"),
                () -> assertEquals("at-target", binding.end(target).orElseThrow().accessToken(),
                        "the target's tokens were not cleared"));
    }

    /** One of the two keeping writes, applied to a binding. */
    @FunctionalInterface
    interface Write {
        Object apply(ServerSessionBinding binding, ResolvedSession basis, SessionRecord replacement);
    }
}
