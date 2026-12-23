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
package de.cuioss.sheriff.token.bff.quarkus;

import de.cuioss.sheriff.token.client.lifecycle.InMemoryTokenStore;
import de.cuioss.sheriff.token.client.lifecycle.RefreshScheduler;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.lifecycle.TokenLifecycleManager;
import de.cuioss.sheriff.token.session.ResolvedSession;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding.SameSite;
import de.cuioss.sheriff.token.session.SessionConfiguration;
import de.cuioss.sheriff.token.session.SessionRecord;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

/**
 * The session module's real stores on a clock a test moves, with the extension's side table as their
 * listener: what {@link SessionGate} runs on.
 */
final class GateFixture {

    static final String ISSUER = "https://issuer.example.com";
    static final String SUBJECT = "sub-alice";

    final TestClock clock = new TestClock(Instant.parse("2026-01-01T00:00:00Z"));
    final SessionSideTable sideTable = new SessionSideTable(clock, SessionConfiguration.defaults().getMaxSessions());
    final ServerSessionBinding binding = new ServerSessionBinding(SessionConfiguration.defaults(),
            new TokenLifecycleManager(new InMemoryTokenStore(), new RefreshScheduler()), clock, List.of(sideTable));
    final ServerSessionCookieBinding sessions = new ServerSessionCookieBinding(binding,
            ServerSessionCookieBinding.DEFAULT_COOKIE_NAME, SameSite.LAX, clock);

    /** Opens a session with these groups and answers the {@code Cookie} header that carries it. */
    String login(String... groups) {
        return cookieOf(sessions.bind(null, recordOf(groups), new StoredToken("at-1", "rt-1", null, null, null, SUBJECT))
                .orElseThrow().setCookieHeaders());
    }

    static SessionRecord recordOf(String... groups) {
        return SessionRecord.builder().iss(ISSUER).sub(SUBJECT).sid("sid-1").acr("acr-1").amr(List.of("pwd"))
                .authTime(Instant.parse("2025-12-31T23:50:00Z")).groups(List.of(groups)).build();
    }

    /** The {@code name=value} pair of the session cookie among {@code Set-Cookie} values. */
    static String cookieOf(List<String> setCookieHeaders) {
        String setCookie = setCookieHeaders.stream()
                .filter(value -> value.startsWith(ServerSessionCookieBinding.DEFAULT_COOKIE_NAME + "="))
                .findFirst().orElseThrow(() -> new AssertionError("no session cookie in " + setCookieHeaders.size()));
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    ResolvedSession resolved(String cookie) {
        return sessions.resolve(cookie).orElseThrow(() -> new AssertionError("the session is not live"));
    }

    /** A clock that stands still until a test moves it. */
    static final class TestClock extends Clock {

        private Instant now;

        TestClock(Instant start) {
            this.now = start;
        }

        void advance(Duration by) {
            now = now.plus(by);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            throw new UnsupportedOperationException("fixed to UTC");
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
