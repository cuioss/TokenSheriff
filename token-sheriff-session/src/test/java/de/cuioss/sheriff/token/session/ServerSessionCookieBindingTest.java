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
import de.cuioss.sheriff.token.client.logout.LogoutSessionSelector;
import de.cuioss.sheriff.token.session.ServerSessionBindingTest.RecordingTokenStore;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding.SameSite;
import de.cuioss.sheriff.token.session.SessionCookieBinding.BoundSession;
import de.cuioss.sheriff.token.session.SessionCookieBinding.IdpTermination;
import de.cuioss.sheriff.token.session.SessionCookieBinding.PersistResult;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the server-mode cookie binding ({@code SESSION-9}): a login's {@code Set-Cookie} round-trips through
 * a request's {@code Cookie} header to the same session; the cookie carries the handle and the hardened
 * attributes and nothing else; a re-issue keeps the session's identity and retires the previous cookie; a
 * cookie header that names no session resolves none and throws nothing; and the binding reports that it can
 * end a session on behalf of the identity provider, and does.
 */
@EnableTestLogger
@DisplayName("ServerSessionCookieBinding")
class ServerSessionCookieBindingTest {

    private static final String NAME = ServerSessionCookieBinding.DEFAULT_COOKIE_NAME;
    private static final String ATTRIBUTES = "; Path=/; Secure; HttpOnly; SameSite=Lax";

    private final CookieSeamFixture fixture = new CookieSeamFixture();
    private final ServerSessionCookieBinding binding = fixture.cookieBinding;

    private BoundSession bound(@Nullable String cookieHeader, SessionRecord sessionRecord, StoredToken tokens) {
        return binding.bind(cookieHeader, sessionRecord, tokens)
                .orElseThrow(() -> new AssertionError("the login must bind a session"));
    }

    @Nested
    @DisplayName("Round trip")
    class RoundTrip {

        @Test
        @DisplayName("Should resolve the bound session from the cookie its Set-Cookie value sets")
        void shouldRoundTripRecordAndTokens() {
            SessionRecord sessionRecord = loginRecord();
            StoredToken tokens = tokens("at-1", "id-token-1");

            BoundSession bound = bound(null, sessionRecord, tokens);
            Optional<ResolvedSession> resolved = binding.resolve(cookieHeader(bound));

            assertAll("round trip",
                    () -> assertEquals(sessionRecord, resolved.orElseThrow().sessionRecord()),
                    () -> assertEquals(bound.session().sessionReference(), resolved.orElseThrow().sessionReference()),
                    () -> assertEquals(Optional.of(tokens), binding.tokens(resolved.orElseThrow())),
                    () -> assertEquals(T0.plus(CookieSeamFixture.LIFETIME), resolved.orElseThrow().absoluteDeadline()));
        }

        @Test
        @DisplayName("Should set one hardened cookie that carries the handle and the session's remaining lifetime")
        void shouldEmitHardenedCookie() {
            BoundSession bound = bound(null, loginRecord(), tokens("at-1", "id-token-1"));

            String setCookie = bound.setCookieHeaders().getFirst();
            String handle = binding.handle(cookieHeader(bound)).orElseThrow().value();

            assertAll("Set-Cookie",
                    () -> assertEquals(1, bound.setCookieHeaders().size()),
                    () -> assertEquals(NAME + "=" + handle + "; Max-Age=3600" + ATTRIBUTES, setCookie),
                    () -> assertFalse(setCookie.contains("at-1"), "no access token in the cookie"),
                    () -> assertFalse(setCookie.contains("id-token-1"), "no ID token in the cookie"),
                    () -> assertFalse(setCookie.contains(SUB), "no subject in the cookie"));
        }

        @Test
        @DisplayName("Should emit SameSite=Strict and a configured cookie name when asked to")
        void shouldHonourNameAndSameSite() {
            ServerSessionCookieBinding strict = new ServerSessionCookieBinding(fixture.sessionBinding,
                    "__Host-sid", SameSite.STRICT, fixture.clock);

            BoundSession bound = strict.bind(null, loginRecord(), tokens("at-1", null)).orElseThrow();
            String setCookie = bound.setCookieHeaders().getFirst();

            assertAll("configured cookie",
                    () -> assertTrue(setCookie.startsWith("__Host-sid="), setCookie),
                    () -> assertTrue(setCookie.endsWith("; Max-Age=3600; Path=/; Secure; HttpOnly; SameSite=Strict"),
                            setCookie),
                    () -> assertTrue(strict.resolve(cookieHeader(bound)).isPresent()),
                    () -> assertTrue(binding.resolve(cookieHeader(bound)).isEmpty(),
                            "the default-named binding reads no cookie of another name"),
                    () -> assertEquals(List.of("__Host-sid=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Strict"),
                            strict.clearingSetCookieHeaders()));
        }

        @Test
        @DisplayName("Should use the default name and SameSite=Lax without configuration")
        void shouldApplyDefaults() {
            ServerSessionCookieBinding defaults = new ServerSessionCookieBinding(
                    new CookieSeamFixture().sessionBinding);

            assertAll("defaults",
                    () -> assertEquals("__Host-sheriff-session", ServerSessionCookieBinding.DEFAULT_COOKIE_NAME),
                    () -> assertEquals(List.of("__Host-sheriff-session=; Max-Age=0" + ATTRIBUTES),
                            defaults.clearingSetCookieHeaders()));
        }

        @Test
        @DisplayName("Should end the session the request's cookie names when a login binds a new one")
        void shouldReplacePresentedSessionOnLogin() {
            String firstCookie = fixture.login();

            BoundSession second = bound(firstCookie, loginRecord("sub-bob"), tokens("at-2", null));

            assertAll("login replacement",
                    () -> assertTrue(binding.resolve(firstCookie).isEmpty(), "the presented session has ended"),
                    () -> assertEquals(List.of(SessionEndCause.REPLACED_BY_LOGIN), fixture.causes()),
                    () -> assertEquals("sub-bob",
                            binding.resolve(cookieHeader(second)).orElseThrow().sessionRecord().sub()),
                    () -> assertEquals(1, fixture.tokenStore.heldCount(), "only the new session holds tokens"));
        }

        @Test
        @DisplayName("Should count the cookie's Max-Age down to the absolute deadline on a re-issue")
        void shouldEmitRemainingLifetimeOnReissue() {
            String cookie = fixture.login();
            fixture.clock.advance(Duration.ofMinutes(5));
            ResolvedSession basis = binding.resolve(cookie).orElseThrow();

            BoundSession reissued = binding.reissue(basis, loginRecord(), tokens("at-2", null)).orElseThrow();

            assertTrue(reissued.setCookieHeaders().getFirst().contains("; Max-Age=3300;"),
                    reissued.setCookieHeaders().getFirst());
        }
    }

    @Nested
    @DisplayName("Handle re-issue")
    class Reissue {

        @Test
        @DisplayName("Should keep the session's identity, retire the previous cookie and hold the new tokens")
        void shouldReissueKeepingIdentity() {
            String oldCookie = fixture.login();
            ResolvedSession basis = binding.resolve(oldCookie).orElseThrow();
            SessionRecord replacement = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-login").acr("acr-high")
                    .amr(List.of("pwd", "otp")).authTime(T0).groups(List.of("g-login")).build();
            StoredToken newTokens = tokens("at-step-up", "id-step-up");

            BoundSession reissued = binding.reissue(basis, replacement, newTokens).orElseThrow();
            String newCookie = cookieHeader(reissued);
            ResolvedSession current = binding.resolve(newCookie).orElseThrow();

            assertAll("re-issue",
                    () -> assertNotEquals(oldCookie, newCookie, "the browser-facing value changed"),
                    () -> assertTrue(binding.resolve(oldCookie).isEmpty(), "the previous cookie names no session"),
                    () -> assertEquals(basis.sessionReference(), current.sessionReference(), "the same session"),
                    () -> assertEquals(basis.absoluteDeadline(), current.absoluteDeadline(),
                            "a re-issue extends no absolute deadline"),
                    () -> assertEquals(replacement, current.sessionRecord()),
                    () -> assertEquals(Optional.of(newTokens), binding.tokens(current)),
                    () -> assertEquals(1, fixture.tokenStore.heldCount(), "one bundle, under the same session"),
                    () -> assertEquals(List.of(), fixture.causes(), "a re-issue ends no session"));
        }

        @Test
        @DisplayName("Should write nothing when the session ended since it was resolved")
        void shouldNotReissueEndedSession() {
            String cookie = fixture.login();
            ResolvedSession basis = binding.resolve(cookie).orElseThrow();
            binding.end(cookie);

            Optional<BoundSession> reissued = binding.reissue(basis, loginRecord(), tokens("at-late", null));

            assertAll("a logout wins over a re-issue",
                    () -> assertTrue(reissued.isEmpty()),
                    () -> assertTrue(binding.resolve(cookie).isEmpty(), "no session was created"),
                    () -> assertEquals(0, fixture.tokenStore.heldCount(), "the late tokens were not stored"));
        }

        @Test
        @DisplayName("Should let exactly one of two re-issues from the same snapshot win")
        void shouldLetOneReissueWin() {
            String cookie = fixture.login();
            ResolvedSession basis = binding.resolve(cookie).orElseThrow();

            Optional<BoundSession> first = binding.reissue(basis, loginRecord(), tokens("at-first", null));
            Optional<BoundSession> second = binding.reissue(basis, loginRecord(), tokens("at-second", null));

            assertAll("compare-and-set",
                    () -> assertTrue(first.isPresent()),
                    () -> assertTrue(second.isEmpty(), "the superseded re-issue writes nothing"),
                    () -> assertEquals("at-first", binding.tokens(first.orElseThrow().session())
                            .orElseThrow().accessToken(), "the loser's tokens were not written"));
        }

        @Test
        @DisplayName("Should refuse a replacement that carries another subject or issuer")
        void shouldRefuseAnotherIdentity() {
            String cookie = fixture.login();
            ResolvedSession basis = binding.resolve(cookie).orElseThrow();
            SessionRecord anotherSubject = loginRecord("sub-mallory");
            SessionRecord anotherIssuer = SessionRecord.builder().iss("https://other.example.com").sub(SUB)
                    .amr(List.of()).groups(List.of()).build();
            StoredToken lateTokens = tokens("at-late", null);

            assertAll("fixed identity",
                    () -> assertThrows(IllegalArgumentException.class,
                            () -> binding.reissue(basis, anotherSubject, lateTokens)),
                    () -> assertThrows(IllegalArgumentException.class,
                            () -> binding.reissue(basis, anotherIssuer, lateTokens)),
                    () -> assertEquals(SUB, binding.resolve(cookie).orElseThrow().sessionRecord().sub(),
                            "the cookie still names the unchanged session"),
                    () -> assertEquals("at-login", binding.tokens(binding.resolve(cookie).orElseThrow())
                            .orElseThrow().accessToken()));
        }
    }

    @Nested
    @DisplayName("Cookie header")
    class CookieHeader {

        @ParameterizedTest(name = "[{index}] \"{0}\"")
        @NullSource
        @ValueSource(strings = {"", " ", ";", "=", "garbage", "theme=dark; lang=de",
                "__Host-sheriff-session", "__Host-sheriff-session=", "__Host-sheriff-session=not-a-handle",
                "__Host-sheriff-session=\"quoted\"", "__Host-sheriff-session=%00",
                "__Host-sheriff-session=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA==",
                "__Host-sheriff-session=a=b=c", ";;;==;;", "\u0000\u0001\u0002"})
        @DisplayName("Should resolve no session, and throw nothing, for a header that names none")
        void shouldResolveNothingForMalformedHeader(@Nullable String cookieHeader) {
            fixture.login();

            assertAll("no session",
                    () -> assertTrue(binding.resolve(cookieHeader).isEmpty()),
                    () -> assertTrue(binding.handle(cookieHeader).isEmpty()),
                    () -> assertTrue(binding.end(cookieHeader).isEmpty()),
                    () -> assertEquals(List.of(), binding.recordAccess(cookieHeader)),
                    () -> assertEquals(List.of(), fixture.causes(), "nothing was ended"));
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @ValueSource(strings = {"%s", "theme=dark; %s", "%s; theme=dark", "theme=dark;%s;lang=de",
                " \t%s \t", "theme=dark;  %s  ; lang=de"})
        @DisplayName("Should find the session cookie among other cookies and around blanks")
        void shouldFindSessionCookie(String template) {
            String cookie = fixture.login();

            Optional<ResolvedSession> resolved = binding.resolve(template.formatted(cookie));

            assertEquals(SUB, resolved.orElseThrow().sessionRecord().sub());
        }

        @ParameterizedTest(name = "[{index}] {0}")
        @ValueSource(strings = {"x%s", "X-%s", "%sx", "%s.old", "%s "})
        @DisplayName("Should not read a cookie whose name only contains the session cookie's name")
        void shouldMatchNameExactly(String nameTemplate) {
            String cookie = fixture.login();
            String value = cookie.substring(cookie.indexOf('=') + 1);
            String otherName = nameTemplate.formatted(NAME).replace(' ', '_');

            assertTrue(binding.resolve(otherName + "=" + value).isEmpty(), otherName);
        }

        @Test
        @DisplayName("Should name no session when the header carries the session cookie more than once")
        void shouldRefuseDuplicateSessionCookie() {
            String aliceCookie = fixture.login();
            String bobCookie = fixture.login(loginRecord("sub-bob"), tokens("at-bob", null));

            assertAll("a second cookie of the name was not set by this host: neither is chosen",
                    () -> assertTrue(binding.resolve(aliceCookie + "; " + bobCookie).isEmpty()),
                    () -> assertTrue(binding.resolve(bobCookie + "; " + aliceCookie).isEmpty()),
                    () -> assertTrue(binding.resolve(aliceCookie + "; theme=dark; " + aliceCookie).isEmpty(),
                            "also when both carry the same value"),
                    () -> assertTrue(binding.resolve(NAME + "=not-a-handle; " + aliceCookie).isEmpty(),
                            "an unreadable cookie is not skipped in favour of another one"),
                    () -> assertTrue(binding.handle(aliceCookie + "; " + bobCookie).isEmpty()),
                    () -> assertTrue(binding.end(aliceCookie + "; " + bobCookie).isEmpty()),
                    () -> assertEquals(List.of(), fixture.causes(), "the ambiguous header ended neither session"),
                    () -> assertEquals(SUB, binding.resolve(aliceCookie).orElseThrow().sessionRecord().sub()));
        }

        @ParameterizedTest(name = "[{index}] \"{0}\"")
        @ValueSource(strings = {"", " ", "a b", "a;b", "a=b", "a,b", "na\tme", "näme", "a\"b", "a/b", "a(b)",
                "a\u007fb", "a\u0000b", "__Host-a b", "__Host-a=b", "sid", "sheriff-session", "__Host-",
                "__host-sid", "__Secure-sid", "x__Host-sid"})
        @DisplayName("Should refuse a cookie name that is no RFC 6265 token or lacks the __Host- prefix")
        void shouldRefuseInvalidCookieName(String cookieName) {
            assertThrows(IllegalArgumentException.class, () -> new ServerSessionCookieBinding(
                    fixture.sessionBinding, cookieName, SameSite.LAX, fixture.clock));
        }

        @Test
        @DisplayName("Should refuse absent constructor arguments")
        void shouldRefuseAbsentArguments() {
            assertAll("null guards",
                    () -> assertThrows(NullPointerException.class, () -> new ServerSessionCookieBinding(null)),
                    () -> assertThrows(NullPointerException.class, () -> new ServerSessionCookieBinding(
                            fixture.sessionBinding, null, SameSite.LAX, fixture.clock)),
                    () -> assertThrows(NullPointerException.class, () -> new ServerSessionCookieBinding(
                            fixture.sessionBinding, NAME, null, fixture.clock)),
                    () -> assertThrows(NullPointerException.class, () -> new ServerSessionCookieBinding(
                            fixture.sessionBinding, NAME, SameSite.LAX, null)));
        }
    }

    @Nested
    @DisplayName("Ending and capability")
    class EndingAndCapability {

        @Test
        @DisplayName("Should report that it ends sessions on behalf of the identity provider, and end them")
        void shouldEndOnBehalfOfTheIdentityProvider() {
            String aliceCookie = fixture.login();
            String bobCookie = fixture.login(loginRecord("sub-bob"), tokens("at-bob", null));

            int ended = binding.endAll(new LogoutSessionSelector.BySubject(ISS, SUB));

            assertAll("back-channel end",
                    () -> assertEquals(IdpTermination.SUPPORTED, binding.idpTermination()),
                    () -> assertEquals(1, ended),
                    () -> assertTrue(binding.resolve(aliceCookie).isEmpty()),
                    () -> assertTrue(binding.resolve(bobCookie).isPresent(), "another subject's session lives on"),
                    () -> assertEquals(List.of(SessionEndCause.BACK_CHANNEL), fixture.causes()));
        }

        @Test
        @DisplayName("Should hand back the ended session's tokens and offer the clearing cookie")
        void shouldEndAndClear() {
            StoredToken tokens = tokens("at-1", "id-1");
            String cookie = fixture.login(loginRecord(), tokens);

            Optional<StoredToken> held = binding.end(cookie);

            assertAll("logout",
                    () -> assertEquals(Optional.of(tokens), held),
                    () -> assertTrue(binding.resolve(cookie).isEmpty()),
                    () -> assertTrue(binding.end(cookie).isEmpty(), "a second end finds no session"),
                    () -> assertEquals(List.of(NAME + "=; Max-Age=0" + ATTRIBUTES),
                            binding.clearingSetCookieHeaders()),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT), fixture.causes()));
        }

        @Test
        @DisplayName("Should move the idle deadline on a recorded access only, and emit no cookie for it")
        void shouldRecordAccess() {
            String cookie = fixture.login();
            fixture.clock.advance(Duration.ofMinutes(4));

            List<String> emitted = binding.recordAccess(cookie);

            assertAll("recorded access",
                    () -> assertEquals(List.of(), emitted),
                    () -> assertEquals(T0.plus(Duration.ofMinutes(4)).plus(IDLE_TIMEOUT),
                            binding.resolve(cookie).orElseThrow().idleDeadline()));
        }

        @Test
        @DisplayName("Should replace the record without a new cookie, and never for a session that ended")
        void shouldPersistWithoutCookie() {
            String cookie = fixture.login();
            ResolvedSession basis = binding.resolve(cookie).orElseThrow();
            SessionRecord replacement = SessionRecord.builder().iss(ISS).sub(SUB).sid("sid-login").acr("acr-login")
                    .amr(List.of("pwd")).authTime(T0.minusSeconds(60)).groups(List.of("g-refreshed")).build();

            PersistResult written = binding.persist(basis, replacement);
            binding.end(cookie);
            PersistResult gone = binding.persist(basis, replacement);

            assertAll("persist",
                    () -> assertEquals(PersistOutcome.WRITTEN, written.outcome()),
                    () -> assertEquals(List.of(), written.setCookieHeaders(), "the handle is kept"),
                    () -> assertEquals(PersistOutcome.GONE, gone.outcome()),
                    () -> assertTrue(binding.resolve(cookie).isEmpty(), "a persist creates no session"));
        }

        @Test
        @DisplayName("Should end the unreachable session and surface the failure when the token write fails")
        void shouldEndSessionWhenTokenWriteFails() {
            RecordingTokenStore failing = new RecordingTokenStore() {
                @Override
                public Optional<StoredToken> store(String sessionId, StoredToken token) {
                    throw new IllegalStateException("store failure");
                }
            };
            CookieSeamFixture failingFixture = new CookieSeamFixture(failing);
            SessionRecord sessionRecord = loginRecord();
            StoredToken tokens = tokens("at-1", null);

            assertThrows(IllegalStateException.class,
                    () -> failingFixture.cookieBinding.bind(null, sessionRecord, tokens));

            assertAll("no session without its tokens",
                    () -> assertEquals(0, failingFixture.sessionBinding.endAll(
                            new LogoutSessionSelector.BySubject(ISS, SUB)), "the session was ended, none is left"),
                    () -> assertEquals(List.of(SessionEndCause.LOGOUT), failingFixture.causes()));
        }

        @Test
        @DisplayName("Should keep cookie values out of the text of a bound session and a persist result")
        void shouldRedactCookieValues() {
            BoundSession bound = bound(null, loginRecord(), tokens("at-1", null));
            String handle = binding.handle(cookieHeader(bound)).orElseThrow().value();
            PersistResult result = new PersistResult(PersistOutcome.WRITTEN, bound.setCookieHeaders());

            assertAll("redaction",
                    () -> assertFalse(bound.toString().contains(handle), bound.toString()),
                    () -> assertFalse(result.toString().contains(handle), result.toString()),
                    () -> assertTrue(bound.toString().contains("setCookieHeaders=1"), bound.toString()),
                    () -> assertTrue(result.toString().contains("WRITTEN"), result.toString()));
        }
    }
}
