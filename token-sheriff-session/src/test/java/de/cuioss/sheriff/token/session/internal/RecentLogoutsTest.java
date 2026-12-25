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

import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySession;
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector.BySubject;
import de.cuioss.sheriff.token.session.SessionRecord;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the memory of back-channel logouts ({@code SESSION-6}): for how long a logout is remembered, also when the
 * clock is set back, that no logout pushes out another, and which logins a logout by subject refuses.
 */
@DisplayName("RecentLogouts")
class RecentLogoutsTest {

    private static final String ISS = "https://issuer.example.com";
    private static final Instant T0 = Instant.parse("2026-07-23T10:00:00Z");

    private final RecentLogouts logouts = new RecentLogouts(Duration.ofMinutes(10));

    private static SessionRecord login(String sub, @Nullable String sid, @Nullable Instant authTime) {
        return SessionRecord.builder().iss(ISS).sub(sub).sid(sid).amr(List.of()).authTime(authTime).groups(List.of())
                .build();
    }

    @ParameterizedTest(name = "{0} s after the logout: remembered {1}")
    @DisplayName("Should remember a logout for the given time in both directions of the clock")
    @CsvSource({"0,true", "599,true", "600,false", "-599,true", "-600,false"})
    void shouldRememberForTheGivenTime(long secondsAfter, boolean remembered) {
        logouts.remember(new BySession(ISS, "sid1", null), T0);

        assertEquals(remembered, logouts.hasEnded(login("sub1", "sid1", null), T0.plusSeconds(secondsAfter)));
    }

    @ParameterizedTest(name = "authenticated {0} s after the logout: refused {1}")
    @DisplayName("Should refuse the logins a subject authenticated for up to its logout")
    @CsvSource({"-1,true", "0,true", "1,false"})
    void shouldCompareTheAuthenticationWithTheLogoutOfASubject(long secondsAfter, boolean refused) {
        logouts.remember(new BySubject(ISS, "sub1"), T0);

        SessionRecord login = login("sub1", "sid1", T0.plusSeconds(secondsAfter));

        assertAll("a logout by subject",
                () -> assertEquals(refused, logouts.hasEnded(login, T0.plusSeconds(5))),
                () -> assertFalse(logouts.hasEndedProviderSession(login, T0.plusSeconds(5)),
                        "it names no provider session"));
    }

    @Test
    @DisplayName("Should admit a login of the subject that states no auth_time")
    void shouldAdmitALoginWithoutAuthTime() {
        logouts.remember(new BySubject(ISS, "sub1"), T0);

        assertFalse(logouts.hasEnded(login("sub1", null, null), T0));
    }

    @ParameterizedTest(name = "sid {0}, authenticated {1} s after the logout: refused {2}")
    @DisplayName("Should place a login without a sid by the subject a logout of a provider session names")
    @CsvSource({",-1,true", ",0,true", ",1,false", "sid2,-1,false"})
    void shouldPlaceALoginWithoutSid(@Nullable String sid, long secondsAfter, boolean refused) {
        logouts.remember(new BySession(ISS, "sid1", "sub1"), T0);

        SessionRecord login = login("sub1", sid, T0.plusSeconds(secondsAfter));

        assertAll("a login the logout may have ended",
                () -> assertEquals(refused, logouts.hasEnded(login, T0.plusSeconds(5))),
                () -> assertFalse(logouts.hasEnded(login("sub2", null, T0), T0.plusSeconds(5)), "another subject"));
    }

    @Test
    @DisplayName("Should keep every logout of the last minutes, however many follow it")
    void shouldKeepEveryRecentLogout() {
        logouts.remember(new BySession(ISS, "sid-first", null), T0);
        logouts.remember(new BySubject(ISS, "sub-first"), T0);
        for (int index = 0;index < 10_001;index++) {
            logouts.remember(new BySession(ISS, "sid" + index, null), T0);
            logouts.remember(new BySubject(ISS, "sub" + index), T0);
        }

        assertAll("no logout pushes out another",
                () -> assertTrue(logouts.hasEnded(login("sub-other", "sid-first", null), T0)),
                () -> assertTrue(logouts.hasEnded(login("sub-first", null, T0), T0)));
    }

    @Test
    @DisplayName("Should drop the logouts whose time is over when it remembers another")
    void shouldDropWhatIsOver() {
        for (int index = 0;index < 100;index++) {
            logouts.remember(new BySession(ISS, "sid" + index, null), T0.plusSeconds(index));
        }

        logouts.remember(new BySession(ISS, "sid-last", null), T0.plusSeconds(649));

        assertEquals(51, logouts.size(), "the fifty of the last ten minutes and the new one");
    }

    @Test
    @DisplayName("Should keep the later instant when a logout that read the clock earlier is remembered last")
    void shouldKeepTheLaterInstant() {
        Instant later = T0.plusSeconds(5);
        logouts.remember(new BySubject(ISS, "sub1"), later);
        logouts.remember(new BySubject(ISS, "sub1"), T0);
        logouts.remember(new BySession(ISS, "sid2", "sub2"), later);
        logouts.remember(new BySession(ISS, "sid2", "sub2"), T0);
        Instant inBetween = T0.plusSeconds(3);

        assertAll("the logout that happened later still refuses what was authenticated before it",
                () -> assertTrue(logouts.hasEnded(login("sub1", null, inBetween), later)),
                () -> assertTrue(logouts.hasEnded(login("sub2", null, inBetween), later)),
                () -> assertTrue(logouts.hasEnded(login("sub2", "sid2", null), T0.plusSeconds(602)),
                        "ten minutes from the later one"));
    }

    @Test
    @DisplayName("Should replace an instant the clock had jumped ahead to once it is corrected")
    void shouldReplaceAnInstantFarAhead() {
        logouts.remember(new BySubject(ISS, "sub1"), T0.plus(Duration.ofDays(1)));
        logouts.remember(new BySubject(ISS, "sub1"), T0);

        assertAll("the corrected clock counts",
                () -> assertTrue(logouts.hasEnded(login("sub1", null, T0), T0)),
                () -> assertFalse(logouts.hasEnded(login("sub1", null, T0.plusSeconds(1)), T0.plusSeconds(2))));
    }

    @Test
    @DisplayName("Should count a repeated logout from its latest instant")
    void shouldCountFromTheLatestLogout() {
        logouts.remember(new BySession(ISS, "sid1", null), T0);
        logouts.remember(new BySession(ISS, "sid1", null), T0.plusSeconds(300));

        assertTrue(logouts.hasEnded(login("sub1", "sid1", null), T0.plusSeconds(700)));
    }
}
