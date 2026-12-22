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
package de.cuioss.sheriff.token.session.external;

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding.IdpTermination;
import de.cuioss.sheriff.token.session.SessionInfoClaimFilter;
import de.cuioss.sheriff.token.session.SessionInfoOutcome;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.session.StepUpStart;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that the cookie-level seam ({@code SESSION-9}) is implementable outside the session module, from its
 * published types alone — what keeps a sealed-cookie binding possible for a consumer (ADR-0033 Q6): such a
 * binding builds its snapshots through {@link ResolvedSession#of}, reports that it cannot end a session on
 * behalf of the identity provider, and carries the session-info view and the start of a step-up unchanged;
 * and a snapshot of one binding is refused by another.
 */
@DisplayName("SessionCookieBinding implemented outside the module")
class SessionCookieBindingSpiTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final String ISS = "https://issuer.example.com";
    private static final Clock CLOCK = Clock.fixed(T0, ZoneOffset.UTC);

    private final SessionCookieBinding sealed = new SealedCookieBindingFixture(CLOCK, Duration.ofHours(1));

    private static SessionRecord sessionRecord() {
        return SessionRecord.builder().iss(ISS).sub("sub-alice").acr("acr-login").amr(List.of("pwd"))
                .authTime(T0.minusSeconds(60)).groups(List.of()).build();
    }

    private static StoredToken tokens() {
        return new StoredToken("at-1", "rt-1", "id-token-1", null, null, null);
    }

    private static String cookieHeader(BoundSession bound) {
        String setCookie = bound.setCookieHeaders().getFirst();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    @Test
    @DisplayName("Should bind, resolve and end a session through a binding written outside the module")
    void shouldRoundTripThroughAnOutsideBinding() {
        BoundSession bound = sealed.bind(null, sessionRecord(), tokens()).orElseThrow();
        String cookie = cookieHeader(bound);

        ResolvedSession resolved = sealed.resolve(cookie).orElseThrow();

        assertAll("outside binding",
                () -> assertEquals(sessionRecord(), resolved.sessionRecord()),
                () -> assertEquals(T0.plus(Duration.ofHours(1)), resolved.absoluteDeadline()),
                () -> assertEquals(bound.session().sessionReference(), resolved.sessionReference()),
                () -> assertEquals(Optional.of(tokens()), sealed.tokens(resolved)),
                () -> assertEquals(Optional.of(tokens()), sealed.end(cookie)),
                () -> assertTrue(sealed.resolve(cookie).isEmpty()));
    }

    @Test
    @DisplayName("Should report that a binding without a server-side index cannot end a session for the provider")
    void shouldReportUnsupportedIdpTermination() {
        String cookie = cookieHeader(sealed.bind(null, sessionRecord(), tokens()).orElseThrow());

        int ended = sealed.endAll(new LogoutSessionSelector.BySubject(ISS, "sub-alice"));

        assertAll("capability flag",
                () -> assertEquals(IdpTermination.UNSUPPORTED, sealed.idpTermination()),
                () -> assertEquals(0, ended, "nothing is reported as ended"),
                () -> assertTrue(sealed.resolve(cookie).isPresent(), "and nothing was"));
    }

    @Test
    @DisplayName("Should answer the session-info view over a binding written outside the module")
    void shouldCarryTheSessionInfoView() {
        String cookie = cookieHeader(sealed.bind(null, sessionRecord(), tokens()).orElseThrow());
        SessionInfoView view = new SessionInfoView(sealed, new SessionInfoClaimFilter(List.of("name"),
                List.of("name")), idToken -> Map.of("name", "Alice", "raw", idToken));

        SessionInfoOutcome outcome = view.view(cookie, null);
        SessionInfoOutcome withoutSession = view.view(null, null);

        assertAll("view over the seam",
                () -> assertEquals(200, outcome.status()),
                () -> assertEquals(Map.of("name", "Alice"), outcome.body().get(SessionInfoView.CLAIMS_MEMBER)),
                () -> assertEquals(401, withoutSession.status()));
    }

    @Test
    @DisplayName("Should start a step-up over a binding written outside the module")
    void shouldCarryTheStepUp() {
        String cookie = cookieHeader(sealed.bind(null, sessionRecord(), tokens()).orElseThrow());
        List<FlowContext> contexts = new ArrayList<>();
        SessionStepUp stepUp = new SessionStepUp(sealed, ISS, _ -> {
            contexts.add(FlowContext.create("https://rp.example.com/callback"));
            return new StepUpRequest(ISS + "/authorize", contexts.getLast());
        });

        StepUpStart start = stepUp.begin(cookie, new StepUpChallenge("acr-high", null), "pending");

        assertAll("step-up over the seam",
                () -> assertEquals(StepUpStart.Kind.REDIRECT, start.kind()),
                () -> assertEquals(1, contexts.size()));
    }

    @Test
    @DisplayName("Should refuse a snapshot another binding built, in either direction")
    void shouldRefuseForeignSnapshot() {
        ServerSessionBinding serverBinding = new ServerSessionBinding(SessionConfiguration.builder().build(),
                new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), CLOCK, List.of());
        ServerSessionCookieBinding server = new ServerSessionCookieBinding(serverBinding);
        BoundSession serverBound = server.bind(null, sessionRecord(), tokens()).orElseThrow();
        ResolvedSession sealedSnapshot = sealed.bind(null, sessionRecord(), tokens()).orElseThrow().session();
        ResolvedSession forged = ResolvedSession.of(sessionRecord(), T0.plusSeconds(3600), T0.plusSeconds(600),
                serverBinding, serverBound.session().sessionReference());
        SessionRecord replacement = sessionRecord();
        StoredToken tokens = tokens();

        assertAll("a snapshot is bound to the binding that resolved it",
                () -> assertThrows(IllegalArgumentException.class, () -> server.tokens(sealedSnapshot)),
                () -> assertThrows(IllegalArgumentException.class, () -> server.persist(sealedSnapshot, replacement)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> server.reissue(sealedSnapshot, replacement, tokens)),
                () -> assertThrows(IllegalArgumentException.class, () -> server.tokens(forged),
                        "naming the binding itself as the owner does not forge its snapshot"),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> server.reissue(forged, replacement, tokens)),
                () -> assertThrows(IllegalArgumentException.class, () -> sealed.tokens(serverBound.session())),
                () -> assertFalse(sealedSnapshot.isResolvedBy(serverBinding)),
                () -> assertThrows(NullPointerException.class, () -> sealedSnapshot.isResolvedBy(null)));
    }
}
