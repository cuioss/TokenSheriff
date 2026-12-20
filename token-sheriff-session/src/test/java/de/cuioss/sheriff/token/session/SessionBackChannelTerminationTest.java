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

import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.EndSessionFlow;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.sheriff.token.client.logout.LogoutStep;
import de.cuioss.sheriff.token.client.logout.PostLogoutRedirectValidator;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.MutableClock;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.RecordingRevocationClient;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedIdTokenBridge;
import de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ScriptedRefreshFlow;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import static de.cuioss.sheriff.token.session.ServerSessionBindingTest.sessionRecord;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.ISS;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.T0;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.clientAuthentication;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.metadataWithRevocationEndpoint;
import static de.cuioss.sheriff.token.session.SessionRefreshDispositionTest.raw;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins a back-channel logout as the session layer carries it out ({@code SESSION-6}, {@code SESSION-7}):
 * {@link SessionBinding#endAll} with a {@link BySession} selector ends exactly the session of that issuer
 * and {@code sid}, and with a {@link BySubject} selector exactly the sessions of that issuer and
 * {@code sub}; each ended session publishes one {@link SessionEndCause#BACK_CHANNEL} event and loses its
 * tokens, and no revocation is made — the provider has already ended the session.
 * <p>
 * The revocation client is the one the session's refresh coordinator and RP-initiated logout are wired with,
 * and it records every revocation. A positive control — an RP-initiated logout through the same client after
 * the back-channel ends — shows that the client does see the revocations made through it, so its silence
 * during the back-channel ends is evidence rather than an unwired recorder.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("Back-channel termination of sessions")
class SessionBackChannelTerminationTest {

    private static final String OTHER_ISS = "https://other-issuer.example.com";
    private static final String REGISTERED_REDIRECT = "https://rp.example.com/postlogout";

    private final MutableClock clock = new MutableClock(T0);
    private final RecordingTokenStore tokenStore = new RecordingTokenStore();
    private final List<SessionEndedEvent> events = Collections.synchronizedList(new ArrayList<>());
    private final RecordingRevocationClient revocationClient = new RecordingRevocationClient();
    private final ProviderMetadata metadata = metadataWithRevocationEndpoint();
    private final ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
            new TokenLifecycleManager(tokenStore, new RefreshScheduler()), clock,
            List.<SessionEndedListener>of(events::add));
    private final SessionRefreshCoordinator coordinator = new SessionRefreshCoordinator(binding, metadata,
            new ScriptedRefreshFlow(), revocationClient, new ScriptedIdTokenBridge(), clientAuthentication());
    private final SessionLogout sessionLogout = new SessionLogout(binding, new LogoutStep(revocationClient,
            new EndSessionFlow(new PostLogoutRedirectValidator(Set.of(REGISTERED_REDIRECT)))));

    /** A bound session with its tokens, and the reference and internal id it was given. */
    private record Bound(SessionHandle handle, long reference, String internalSessionId) {
    }

    private Bound bound(String iss, String sub, @Nullable String sid) {
        SessionHandle handle = binding.bind(sessionRecord(iss, sub, sid));
        assertTrue(binding.storeTokens(handle, new StoredToken(raw(), raw(), null, null, null, null)));
        ResolvedSession resolved = binding.resolve(handle).orElseThrow();
        return new Bound(handle, resolved.sessionReference(), binding.internalSessionIdOf(resolved).orElseThrow());
    }

    private boolean live(Bound session) {
        return binding.resolve(session.handle()).isPresent();
    }

    private Optional<StoredToken> tokensOf(Bound session) {
        return tokenStore.retrieve(session.internalSessionId());
    }

    private List<SessionEndCause> causes() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::cause).toList();
        }
    }

    private Set<Long> endedReferences() {
        synchronized (events) {
            return events.stream().map(SessionEndedEvent::sessionReference).collect(Collectors.toSet());
        }
    }

    @Test
    @DisplayName("Should end exactly the session the issuer names by sid, clear its tokens and revoke nothing")
    void shouldEndBySession() {
        Bound named = bound(ISS, "sub1", "sid1");
        Bound sameSubjectOtherSid = bound(ISS, "sub1", "sid2");
        Bound otherIssuerSameSid = bound(OTHER_ISS, "sub1", "sid1");

        int ended = binding.endAll(new BySession(ISS, "sid1"));

        assertAll("ended by sid",
                () -> assertEquals(1, ended, "exactly one session ended"),
                () -> assertFalse(live(named), "the named session has ended"),
                () -> assertTrue(tokensOf(named).isEmpty(), "its tokens are cleared"),
                () -> assertTrue(live(sameSubjectOtherSid), "another sid of the same subject lives on"),
                () -> assertTrue(tokensOf(sameSubjectOtherSid).isPresent(), "and keeps its tokens"),
                () -> assertTrue(live(otherIssuerSameSid), "the same sid of another issuer lives on"),
                () -> assertTrue(tokensOf(otherIssuerSameSid).isPresent(), "and keeps its tokens"),
                () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL), causes(), "one BACK_CHANNEL event"),
                () -> assertEquals(Set.of(named.reference()), endedReferences(), "naming the ended session"),
                () -> assertEquals(List.of(), revocationClient.revokedTokens(), "nothing is revoked"));
    }

    @Test
    @DisplayName("Should end exactly the sessions of the issuer's sub, clear their tokens and revoke nothing")
    void shouldEndBySubject() {
        Bound first = bound(ISS, "sub1", "sid1");
        Bound second = bound(ISS, "sub1", null);
        Bound otherSubject = bound(ISS, "sub2", "sid3");
        Bound otherIssuerSameSubject = bound(OTHER_ISS, "sub1", "sid4");

        int ended = binding.endAll(new BySubject(ISS, "sub1"));

        assertAll("ended by sub",
                () -> assertEquals(2, ended, "both sessions of the subject ended"),
                () -> assertFalse(live(first), "the first session of the subject has ended"),
                () -> assertFalse(live(second), "the second session of the subject has ended"),
                () -> assertTrue(tokensOf(first).isEmpty(), "its tokens are cleared"),
                () -> assertTrue(tokensOf(second).isEmpty(), "its tokens are cleared"),
                () -> assertTrue(live(otherSubject), "another subject of the issuer lives on"),
                () -> assertTrue(tokensOf(otherSubject).isPresent(), "and keeps its tokens"),
                () -> assertTrue(live(otherIssuerSameSubject), "the same sub of another issuer lives on"),
                () -> assertTrue(tokensOf(otherIssuerSameSubject).isPresent(), "and keeps its tokens"),
                () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL, SessionEndCause.BACK_CHANNEL), causes(),
                        "one BACK_CHANNEL event per ended session"),
                () -> assertEquals(Set.of(first.reference(), second.reference()), endedReferences(),
                        "naming exactly the ended sessions"),
                () -> assertEquals(List.of(), revocationClient.revokedTokens(), "nothing is revoked"));
    }

    @Test
    @DisplayName("Should end nothing more on a repeated back-channel logout, and leave the sessions to refresh GONE")
    void shouldEndNothingTwice() {
        Bound named = bound(ISS, "sub1", "sid1");
        binding.endAll(new BySession(ISS, "sid1"));

        int endedAgain = binding.endAll(new BySession(ISS, "sid1"));
        int endedBySubject = binding.endAll(new BySubject(ISS, "sub1"));

        assertAll("idempotent",
                () -> assertEquals(0, endedAgain, "the repeated logout by sid ends nothing"),
                () -> assertEquals(0, endedBySubject, "the subject holds no other session"),
                () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL), causes(), "still one event"),
                () -> assertEquals(SessionRefreshOutcome.GONE, coordinator.refreshIfDue(named.handle()),
                        "a later refresh finds the session gone"),
                () -> assertEquals(List.of(), revocationClient.revokedTokens(), "nothing is revoked"));
    }

    @Test
    @DisplayName("Control: the same revocation client records the revocations of an RP-initiated logout")
    void shouldRecordRevocationsOfRpInitiatedLogout() {
        Bound backChannel = bound(ISS, "sub1", "sid1");
        Bound rpInitiated = bound(ISS, "sub2", "sid2");
        StoredToken rpTokens = tokensOf(rpInitiated).orElseThrow();
        binding.endAll(new BySession(ISS, "sid1"));
        List<String> afterBackChannel = revocationClient.revokedTokens();

        sessionLogout.logout(rpInitiated.handle(), metadata, clientAuthentication(), null, null);

        assertAll("positive control",
                () -> assertFalse(live(backChannel)),
                () -> assertEquals(List.of(), afterBackChannel, "the back-channel end revoked nothing"),
                () -> assertEquals(List.of(rpTokens.refreshToken(), rpTokens.accessToken()),
                        revocationClient.revokedTokens(), "the RP-initiated logout revoked through the same client"),
                () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL, SessionEndCause.LOGOUT), causes()));
    }
}
