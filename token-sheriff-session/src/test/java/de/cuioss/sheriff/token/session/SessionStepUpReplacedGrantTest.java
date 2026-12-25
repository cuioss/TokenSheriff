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
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.Optional;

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
