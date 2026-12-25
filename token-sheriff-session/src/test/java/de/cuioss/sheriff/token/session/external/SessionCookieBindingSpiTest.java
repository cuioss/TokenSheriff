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
import de.cuioss.sheriff.token.session.CookieSeamFixture;
import de.cuioss.sheriff.token.session.PersistOutcome;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding.IdpTermination;
import de.cuioss.sheriff.token.session.SessionCookieBinding.PersistResult;
import de.cuioss.sheriff.token.session.SessionInfoClaimFilter;
import de.cuioss.sheriff.token.session.SessionInfoOutcome;
import de.cuioss.sheriff.token.session.SessionInfoView;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.session.SessionStepUp.Grant;
import de.cuioss.sheriff.token.session.StepUpCompletion;
import de.cuioss.sheriff.token.session.StepUpStart;
import de.cuioss.sheriff.token.session.VerifiedStepUp;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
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
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that the cookie-level seam ({@code SESSION-9}) is implementable outside the session module, from its
 * published types alone, by a binding that keeps no state but a key — what keeps a sealed-cookie binding
 * possible for a consumer (ADR-0033 Q6). Such a binding builds its snapshots through
 * {@link ResolvedSession#of}, attaches what it unsealed and reads it back when the snapshot returns, reports
 * that it cannot end a session on behalf of the identity provider, and carries the session-info view and a
 * whole step-up unchanged; and a snapshot of one binding is refused by another.
 */
@DisplayName("SessionCookieBinding implemented outside the module")
class SessionCookieBindingSpiTest {

    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");
    private static final String ISS = "https://issuer.example.com";
    private static final String SUB = "sub-alice";
    private static final Clock CLOCK = Clock.fixed(T0, ZoneOffset.UTC);

    private final SessionCookieBinding sealed = new SealedCookieBindingFixture(CLOCK, Duration.ofHours(1));

    private static SessionRecord sessionRecord() {
        return SessionRecord.builder().iss(ISS).sub(SUB).acr("acr-login").amr(List.of("pwd"))
                .authTime(T0.minusSeconds(60)).groups(List.of()).build();
    }

    private static StoredToken tokens() {
        return new StoredToken("at-1", "rt-1", "id-token-1", null, T0.plusSeconds(300), SUB,
                List.of("https://api.example.com"));
    }

    private static String cookieHeader(List<String> setCookieHeaders) {
        String setCookie = setCookieHeaders.getFirst();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    private static String cookieHeader(BoundSession bound) {
        return cookieHeader(bound.setCookieHeaders());
    }

    @Test
    @DisplayName("Should bind and resolve a session through a binding that keeps nothing but its key")
    void shouldRoundTripThroughAStatelessBinding() {
        BoundSession bound = sealed.bind(null, sessionRecord(), tokens()).orElseThrow();
        String cookie = cookieHeader(bound);
        SessionCookieBinding otherKey = new SealedCookieBindingFixture(CLOCK, Duration.ofHours(1));
        String tampered = cookie.substring(0, cookie.length() - 4) + "AAAA";

        ResolvedSession resolved = sealed.resolve(cookie).orElseThrow();

        assertAll("stateless binding",
                () -> assertEquals(sessionRecord(), resolved.sessionRecord()),
                () -> assertEquals(T0.plus(Duration.ofHours(1)), resolved.absoluteDeadline()),
                () -> assertEquals(bound.session().sessionReference(), resolved.sessionReference()),
                () -> assertEquals(Optional.of(tokens()), sealed.tokens(resolved),
                        "the tokens come back from what the binding attached to its snapshot"),
                () -> assertFalse(cookie.contains("at-1") || cookie.contains("id-token-1"), "sealed, not readable"),
                () -> assertTrue(sealed.resolve(tampered).isEmpty(), "an altered value unseals nothing"),
                () -> assertTrue(otherKey.resolve(cookie).isEmpty(), "nor does another key"),
                () -> assertTrue(sealed.resolve(SealedCookieBindingFixture.NAME + "=").isEmpty()),
                () -> assertTrue(sealed.resolve(null).isEmpty()));
    }

    @Test
    @DisplayName("Should hand the tokens to a logout and leave the end to the clearing cookie")
    void shouldEndByTheClearingCookie() {
        String cookie = cookieHeader(sealed.bind(null, sessionRecord(), tokens()).orElseThrow());
        SessionCookieBinding expiring = new SealedCookieBindingFixture(CLOCK, Duration.ZERO);
        BoundSession expired = expiring.bind(null, sessionRecord(), tokens()).orElseThrow();

        assertAll("an end without a store",
                () -> assertEquals(Optional.of(tokens()), sealed.end(cookie), "the logout gets what to revoke"),
                () -> assertEquals(List.of("__Host-sealed-session=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Lax"),
                        sealed.clearingSetCookieHeaders()),
                () -> assertTrue(sealed.end("theme=dark").isEmpty()),
                () -> assertTrue(expiring.resolve(cookieHeader(expired)).isEmpty(), "past its deadline"),
                () -> assertTrue(expiring.tokens(expired.session()).isEmpty()),
                () -> assertEquals(PersistOutcome.GONE, expiring.persist(expired.session(), sessionRecord()).outcome()),
                () -> assertTrue(expiring.reissue(expired.session(), sessionRecord(), tokens()).isEmpty()));
    }

    @Test
    @DisplayName("Should persist a record by answering the cookie that carries it")
    void shouldPersistIntoANewCookie() {
        BoundSession bound = sealed.bind(null, sessionRecord(), tokens()).orElseThrow();
        SessionRecord refreshed = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-refreshed").acr("acr-login")
                .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-refreshed")).build();

        PersistResult persisted = sealed.persist(sealed.resolve(cookieHeader(bound)).orElseThrow(), refreshed);

        ResolvedSession after = sealed.resolve(cookieHeader(persisted.setCookieHeaders())).orElseThrow();
        assertAll("a stateless persist",
                () -> assertEquals(PersistOutcome.WRITTEN, persisted.outcome()),
                () -> assertEquals(refreshed, after.sessionRecord()),
                () -> assertEquals(bound.session().sessionReference(), after.sessionReference()),
                () -> assertEquals(Optional.of(tokens()), sealed.tokens(after), "the tokens were kept"));
    }

    @Test
    @DisplayName("Should hand back the grant a re-issue replaced, and none when the session keeps its grant")
    void shouldHandBackTheReplacedGrant() {
        BoundSession bound = sealed.bind(null, sessionRecord(), tokens()).orElseThrow();
        StoredToken newGrant = new StoredToken("at-new-grant", "rt-new-grant", null, null, null, null);

        BoundSession kept = sealed.reissue(bound.session(), sessionRecord(), tokens()).orElseThrow();
        BoundSession replaced = sealed.reissue(kept.session(), sessionRecord(), newGrant).orElseThrow();

        assertAll("the bundle the caller may revoke",
                () -> assertNull(bound.replacedTokens(), "a login replaces nothing"),
                () -> assertNull(kept.replacedTokens(), "the session still holds this grant"),
                () -> assertEquals(tokens(), replaced.replacedTokens()));
    }

    @Test
    @DisplayName("Should refuse a replacement for another issuer or subject in both writes")
    void shouldRefuseAnotherIdentity() {
        BoundSession bound = sealed.bind(null, sessionRecord(), tokens()).orElseThrow();
        ResolvedSession basis = sealed.resolve(cookieHeader(bound)).orElseThrow();
        SessionRecord otherSubject = SessionRecord.builder().iss(ISS).sub("sub-bob").amr(List.of("pwd"))
                .groups(List.of()).build();
        SessionRecord otherIssuer = SessionRecord.builder().iss("https://other.example.com").sub(SUB)
                .amr(List.of("pwd")).groups(List.of()).build();
        StoredToken tokens = tokens();

        assertAll("a session keeps its issuer and subject",
                () -> assertThrows(IllegalArgumentException.class, () -> sealed.persist(basis, otherSubject)),
                () -> assertThrows(IllegalArgumentException.class, () -> sealed.persist(basis, otherIssuer)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> sealed.reissue(basis, otherSubject, tokens)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> sealed.reissue(basis, otherIssuer, tokens)),
                () -> assertTrue(sealed.reissue(basis, sessionRecord(), tokens).isPresent(),
                        "the same identity is written"));
    }

    @Test
    @DisplayName("Should report that a binding without a server-side index cannot end a session for the provider")
    void shouldReportUnsupportedIdpTermination() {
        String cookie = cookieHeader(sealed.bind(null, sessionRecord(), tokens()).orElseThrow());

        int ended = sealed.endAll(new LogoutSessionSelector.BySubject(ISS, SUB));

        assertAll("capability flag",
                () -> assertEquals(IdpTermination.UNSUPPORTED, sealed.idpTermination()),
                () -> assertEquals(0, ended, "nothing is reported as ended"),
                () -> assertTrue(sealed.resolve(cookie).isPresent(), "and nothing was"));
    }

    @Test
    @DisplayName("Should answer the session-info view over a stateless binding")
    void shouldCarryTheSessionInfoView() {
        String cookie = cookieHeader(sealed.bind(null, sessionRecord(), tokens()).orElseThrow());
        AtomicReference<String> validatedIdToken = new AtomicReference<>();
        SessionInfoView view = new SessionInfoView(sealed, new SessionInfoClaimFilter(List.of("name"),
                List.of("name")), idToken -> {
            validatedIdToken.set(idToken);
            return Map.of("iss", ISS, "sub", SUB, "name", "Alice");
        });

        SessionInfoOutcome outcome = view.view(cookie, null);
        SessionInfoOutcome withoutSession = view.view(null, null);

        assertAll("view over the seam",
                () -> assertEquals(200, outcome.status()),
                () -> assertEquals(Map.of("name", "Alice"), outcome.body().get(SessionInfoView.CLAIMS_MEMBER)),
                () -> assertEquals("id-token-1", validatedIdToken.get(), "the ID token the cookie carried"),
                () -> assertEquals(401, withoutSession.status()));
    }

    @Test
    @DisplayName("Should carry a whole step-up over a stateless binding")
    void shouldCarryTheStepUp() {
        BoundSession login = sealed.bind(null, sessionRecord(), tokens()).orElseThrow();
        String cookie = cookieHeader(login);
        List<FlowContext> contexts = new ArrayList<>();
        SessionStepUp stepUp = new SessionStepUp(sealed, ISS, _ -> {
            contexts.add(FlowContext.create("https://rp.example.com/callback", "acr-high", null));
            return new StepUpRequest(ISS + "/authorize", contexts.getLast());
        });
        StepUpStart start = stepUp.begin(cookie, new StepUpChallenge("acr-high", null), "pending");
        FlowContext context = contexts.getLast();
        IdTokenContent idToken = CookieSeamFixture.idToken(CookieSeamFixture.body(ISS, SUB,
                "\"nonce\":\"" + context.nonce() + "\",\"acr\":\"acr-high\",\"amr\":[\"pwd\",\"otp\"]"));
        StoredToken grantTokens = new StoredToken("at-step-up", "rt-step-up", idToken.getRawToken(), null, null, SUB);

        StepUpCompletion completion = stepUp.complete(cookie, context.state(),
                _ -> new Grant(idToken, grantTokens));

        ResolvedSession after = sealed.resolve(cookieHeader(completion.setCookieHeaders())).orElseThrow();
        assertAll("step-up over the seam",
                () -> assertEquals(StepUpStart.Kind.REDIRECT, start.kind()),
                () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()),
                () -> assertEquals(new VerifiedStepUp("pending", "acr-high", List.of("pwd", "otp"), null),
                        completion.verified()),
                () -> assertEquals("acr-high", after.sessionRecord().acr()),
                () -> assertEquals(login.session().sessionReference(), after.sessionReference(), "the same session"),
                () -> assertEquals(Optional.of(grantTokens), sealed.tokens(after)));
    }

    @Test
    @DisplayName("Should refuse a snapshot another binding built, in either direction")
    void shouldRefuseForeignSnapshot() {
        ServerSessionBinding serverBinding = new ServerSessionBinding(SessionConfiguration.builder().build(),
                new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), CLOCK, List.of());
        ServerSessionCookieBinding server = new ServerSessionCookieBinding(serverBinding);
        BoundSession serverBound = server.bind(null, sessionRecord(), tokens()).orElseThrow();
        ResolvedSession sealedSnapshot = sealed.bind(null, sessionRecord(), tokens()).orElseThrow().session();
        ResolvedSession serverSession = serverBound.session();
        ResolvedSession forged = ResolvedSession.of(sessionRecord(), T0.plusSeconds(3600), T0.plusSeconds(600),
                serverBinding, serverSession.sessionReference());
        SessionRecord replacement = sessionRecord();
        StoredToken tokens = tokens();

        assertAll("a snapshot is bound to the binding that resolved it",
                () -> assertThrows(IllegalArgumentException.class, () -> server.tokens(sealedSnapshot)),
                () -> assertThrows(IllegalArgumentException.class, () -> server.persist(sealedSnapshot, replacement)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> server.reissue(sealedSnapshot, replacement, tokens)),
                () -> assertThrows(IllegalArgumentException.class, () -> server.tokens(forged),
                        "naming the binding itself as the owner does not forge its snapshot"),
                () -> assertThrows(IllegalArgumentException.class, () -> server.persist(forged, replacement)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> server.reissue(forged, replacement, tokens)),
                () -> assertThrows(IllegalArgumentException.class, () -> sealed.tokens(serverSession)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> sealed.persist(serverSession, replacement)),
                () -> assertFalse(sealedSnapshot.isResolvedBy(serverBinding)),
                () -> assertThrows(NullPointerException.class, () -> sealedSnapshot.isResolvedBy(null)));
    }

    @Test
    @DisplayName("Should hand a binding's attached state to the holder of that binding's token only")
    void shouldGuardTheBindingState() {
        Object token = new Object();
        List<String> state = List.of("unsealed-state");
        ResolvedSession withState = ResolvedSession.of(sessionRecord(), T0.plusSeconds(3600), T0.plusSeconds(600),
                token, 7L, state);
        ResolvedSession withoutState = ResolvedSession.of(sessionRecord(), T0.plusSeconds(3600),
                T0.plusSeconds(600), token, 7L);
        SessionRecord aRecord = sessionRecord();
        Instant absoluteDeadline = T0.plusSeconds(3600);
        Instant idleDeadline = T0.plusSeconds(600);

        assertAll("binding state",
                () -> assertEquals(Optional.of(state), withState.bindingState(token, List.class)),
                () -> assertTrue(withState.bindingState(new Object(), List.class).isEmpty(), "another holder"),
                () -> assertTrue(withState.bindingState(token, String.class).isEmpty(), "another type"),
                () -> assertTrue(withoutState.bindingState(token, List.class).isEmpty(), "no state attached"),
                () -> assertFalse(withState.toString().contains("unsealed-state"), withState.toString()),
                () -> assertThrows(NullPointerException.class, () -> withState.bindingState(null, List.class)),
                () -> assertThrows(NullPointerException.class, () -> withState.bindingState(token, null)),
                () -> assertThrows(NullPointerException.class, () -> ResolvedSession.of(aRecord, absoluteDeadline,
                        idleDeadline, token, 7L, null)));
    }
}
