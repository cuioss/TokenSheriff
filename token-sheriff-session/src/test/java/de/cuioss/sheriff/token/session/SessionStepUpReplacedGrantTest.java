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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.StepUpCompletion.ReplacedGrant;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Stream;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static de.cuioss.sheriff.token.session.StepUpFixture.elevatedMembers;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that a re-issue and a completed step-up hand back the grant they replaced ({@code SESSION-8}), so the
 * caller can revoke it, and say whether revoking its refresh token could end the new grant.
 */
@EnableTestLogger
@DisplayName("SessionStepUp: the grant a step-up replaces")
class SessionStepUpReplacedGrantTest {

    private final StepUpFixture fixture = new StepUpFixture();
    private final CookieSeamFixture seam = fixture.seam;

    private static StoredToken bundle(String accessToken, @Nullable String refreshToken) {
        return new StoredToken(accessToken, refreshToken, null, null, null, SUB);
    }

    @ParameterizedTest(name = "sid of the step-up''s ID token: {0}")
    @CsvSource(nullValues = "none", value = {"none, true", "sid-login, true", "sid-other, false"})
    @DisplayName("Should hand back the login's grant and tell whether the provider session is the same")
    void shouldHandBackTheReplacedGrant(@Nullable String sid, boolean sameProviderSession) {
        String cookie = seam.login();
        StoredToken login = seam.cookieBinding.tokens(seam.cookieBinding.resolve(cookie).orElseThrow()).orElseThrow();
        String state = fixture.begin(cookie);
        String members = sid == null ? elevatedMembers() : elevatedMembers() + ",\"sid\":\"" + sid + "\"";

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state,
                fixture.exchange(fixture.grant(ISS, SUB, members)));

        assertEquals(new ReplacedGrant(login, sameProviderSession), completion.replaced());
    }

    /** A bundle whose ID token names {@code sid}, as a refresh stores it. */
    private static StoredToken refreshedBundle(String sid) {
        return bundle("at-refreshed", "rt-refreshed", "\"sid\":\"" + sid + "\"");
    }

    private static StoredToken bundle(String accessToken, String refreshToken, String idTokenMembers) {
        return new StoredToken(accessToken, refreshToken,
                CookieSeamFixture.jwt(CookieSeamFixture.body(ISS, SUB, idTokenMembers)), null, null, SUB);
    }

    private ReplacedGrant replacedAfter(Consumer<String> duringExchange, String sidOfTheStepUp) {
        String cookie = seam.login();
        String state = fixture.begin(cookie);
        StepUpCompletion completion = fixture.stepUp.complete(cookie, state,
                fixture.exchange(() -> duringExchange.accept(cookie),
                        fixture.grant(ISS, SUB, elevatedMembers() + ",\"sid\":\"" + sidOfTheStepUp + "\"")));
        assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind());
        return Objects.requireNonNull(completion.replaced(), "a grant was replaced");
    }

    private void store(String cookie, StoredToken tokens) {
        assertTrue(seam.sessionBinding.storeTokens(seam.cookieBinding.handle(cookie).orElseThrow(), tokens));
    }

    @ParameterizedTest(name = "sid of the step-up''s ID token: {0}")
    @CsvSource({"sid-refreshed, true", "sid-login, false"})
    @DisplayName("Should judge the provider session of the grant it replaced, not of the one it started from")
    void shouldJudgeTheGrantARefreshInstalled(String sid, boolean sameProviderSession) {
        StoredToken refreshed = refreshedBundle("sid-refreshed");

        ReplacedGrant replaced = replacedAfter(cookie -> {
            store(cookie, refreshed);
            ResolvedSession basis = seam.cookieBinding.resolve(cookie).orElseThrow();
            assertEquals(PersistOutcome.WRITTEN, seam.sessionBinding.persist(basis,
                    SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-refreshed").acr("acr-login")
                            .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of()).build()));
        }, sid);

        assertEquals(new ReplacedGrant(refreshed, sameProviderSession), replaced);
    }

    @Test
    @DisplayName("Should judge a grant whose refresh has not written its sid to the record yet by its ID token")
    void shouldJudgeAGrantTheRecordDoesNotDescribeYet() {
        StoredToken refreshed = refreshedBundle("sid-refreshed");

        ReplacedGrant replaced = replacedAfter(cookie -> store(cookie, refreshed), "sid-refreshed");

        assertEquals(new ReplacedGrant(refreshed, true), replaced);
    }

    @Test
    @DisplayName("Should take the provider session for the same when the session never had a sid")
    void shouldNotJudgeASessionWithoutSid() {
        SessionRecord withoutSid = SessionRecord.builder().iss(ISS).sub(SUB).acr("acr-login").amr(List.of("pwd"))
                .authTime(T0.minusSeconds(60)).groups(List.of()).build();
        StoredToken login = bundle("at-login", "rt-login");
        String cookie = seam.login(withoutSid, login);
        String state = fixture.begin(cookie);

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state,
                fixture.exchange(fixture.grant(ISS, SUB, elevatedMembers() + ",\"sid\":\"sid-step-up\"")));

        assertEquals(new ReplacedGrant(login, true), completion.replaced());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("bundlesAndTheProviderSession")
    @DisplayName("Should take the provider session for the same unless the record tells another one and the ID token does not contradict it")
    void shouldTakeAnUnknownProviderSessionForTheSame(String described, StoredToken held,
            boolean sameProviderSession) {
        ReplacedGrant replaced = replacedAfter(cookie -> store(cookie, held), "sid-other");

        assertEquals(new ReplacedGrant(held, sameProviderSession), replaced, described);
    }

    static Stream<Arguments> bundlesAndTheProviderSession() {
        return Stream.of(
                Arguments.of("no sid in the ID token: the record tells", bundle("at-1", "rt-1", ""), false),
                Arguments.of("a JSON null as sid counts as none", bundle("at-1", "rt-1", "\"sid\":null"), false),
                Arguments.of("an empty sid", bundle("at-1", "rt-1", "\"sid\":\"\""), true),
                Arguments.of("a sid that is no string", bundle("at-1", "rt-1", "\"sid\":7"), true),
                Arguments.of("an ID token that cannot be read",
                        new StoredToken("at-1", "rt-1", "not-a-token", null, null, SUB), true),
                Arguments.of("an encrypted ID token",
                        new StoredToken("at-1", "rt-1", "a.b.c.d.e", null, null, SUB), true));
    }

    @Test
    @DisplayName("Should hand back the replaced bundle from a re-issue, and none for a bundle of the same grant")
    void shouldHandBackFromTheReissue() {
        BoundSession login = seam.cookieBinding.bind(null, loginRecord(), bundle("at-1", "rt-1")).orElseThrow();
        StoredToken refreshed = bundle("at-2", "rt-1");
        BoundSession sameGrant = seam.cookieBinding.reissue(login.session(), loginRecord(), refreshed).orElseThrow();
        BoundSession newGrant = seam.cookieBinding.reissue(sameGrant.session(), loginRecord(),
                bundle("at-3", "rt-3")).orElseThrow();

        assertAll(
                () -> assertNull(login.replacedTokens(), "a login replaces nothing"),
                () -> assertNull(sameGrant.replacedTokens(), "the refresh token is still the session's"),
                () -> assertEquals(refreshed, newGrant.replacedTokens()));
    }

    @Test
    @DisplayName("Should hand back nothing when the step-up was not written")
    void shouldHandBackNothingForAnEndedSession() {
        String cookie = seam.login();
        String state = fixture.begin(cookie);

        StepUpCompletion completion = fixture.stepUp.complete(cookie, state,
                fixture.exchange(() -> assertEquals(Optional.of("at-login"),
                        seam.cookieBinding.end(cookie).map(StoredToken::accessToken)), fixture.elevatedGrant()));

        assertAll(
                () -> assertEquals(StepUpCompletion.Kind.SESSION_GONE, completion.kind()),
                () -> assertNull(completion.replaced()));
    }

    @Test
    @DisplayName("Should refuse a replaced grant beside an answer that wrote nothing")
    void shouldRefuseReplacedGrantForAnotherKind() {
        ReplacedGrant replaced = new ReplacedGrant(bundle("at-1", null), true);
        List<String> none = List.of();

        assertThrows(IllegalArgumentException.class,
                () -> new StepUpCompletion(StepUpCompletion.Kind.SUPERSEDED, null, none, replaced));
    }
}
