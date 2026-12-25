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
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the session-info view ({@code SESSION-10}): {@code 401} problem JSON without a live session and
 * {@code 403} for a requested claim outside the allowlist; the default, explicit and full views; an empty
 * allowlist that discloses no claim; a contributor that can neither widen the allowlist nor replace a
 * validated claim; the session's metadata; {@code Cache-Control: no-store} on every outcome; and an idle
 * deadline that repeated views do not move.
 */
@EnableTestLogger
@DisplayName("SessionInfoView")
class SessionInfoViewTest {

    private static final String ID_TOKEN = "raw-id-token";
    private static final List<String> ALLOWED = List.of("sub", "name", "email", "groups", "rights");
    private static final List<String> DEFAULT_VIEW = List.of("sub", "name");

    private final CookieSeamFixture fixture = new CookieSeamFixture();
    private final Map<String, Object> tokenClaims = new LinkedHashMap<>(Map.of(
            "iss", CookieSeamFixture.ISS, "sub", "sub-alice", "name", "Alice", "email", "alice@example.com",
            "groups", List.of("admin", "user"), "secret_claim", "never-disclosed"));
    private final AtomicInteger claimSourceCalls = new AtomicInteger();
    private final SessionInfoClaimSource claimSource = idToken -> {
        claimSourceCalls.incrementAndGet();
        assertEquals(ID_TOKEN, idToken, "the view hands the session's own ID token to the projection");
        return tokenClaims;
    };

    private SessionInfoView view(List<String> allowed, List<String> defaultView,
            SessionInfoContributor... contributors) {
        return new SessionInfoView(fixture.cookieBinding, new SessionInfoClaimFilter(allowed, defaultView),
                claimSource, List.of(contributors), null);
    }

    private SessionInfoView view() {
        return view(ALLOWED, DEFAULT_VIEW);
    }

    private String login() {
        return fixture.login(loginRecord(), tokens("at-1", ID_TOKEN));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> member(SessionInfoOutcome outcome, String name) {
        return (Map<String, Object>) outcome.body().get(name);
    }

    private static Map<String, Object> claims(SessionInfoOutcome outcome) {
        return member(outcome, SessionInfoView.CLAIMS_MEMBER);
    }

    private static void assertNoStore(SessionInfoOutcome outcome, String contentType) {
        assertEquals(Map.of("Cache-Control", "no-store", "Content-Type", contentType), outcome.headers());
    }

    @Nested
    @DisplayName("Refusals")
    class Refusals {

        @ParameterizedTest(name = "[{index}] cookie \"{0}\"")
        @NullSource
        @ValueSource(strings = {"", "theme=dark", "__Host-sheriff-session=not-a-handle"})
        @DisplayName("Should answer 401 problem JSON, never a redirect, without a live session")
        void shouldAnswer401WithoutSession(@Nullable String cookieHeader) {
            login();

            SessionInfoOutcome outcome = view().view(cookieHeader, "sub");

            assertAll("401",
                    () -> assertEquals(401, outcome.status()),
                    () -> assertEquals(Map.of("type", "about:blank", "title", "No live session", "status", 401),
                            outcome.body()),
                    () -> assertNoStore(outcome, "application/problem+json"),
                    () -> assertFalse(outcome.headers().containsKey("Location"), "never a redirect"),
                    () -> assertFalse(outcome.isDisclosed()),
                    () -> assertEquals(0, claimSourceCalls.get(), "no token is read without a session"));
        }

        @Test
        @DisplayName("Should disclose no claim of a step-up that completed after the request's cookie was resolved")
        void shouldNotDiscloseTheGrantOfAStepUpBesideIt() {
            String cookie = login();
            SessionRecord steppedUp = SessionRecord.builder().iss(ISS).sub(SUB).acr("acr-high")
                    .amr(List.of("pwd", "otp")).authTime(T0).groups(List.of()).build();
            StoredToken elevatedGrant = tokens("at-high", "id-high");
            // The step-up re-issues the cookie between the view's lookup and its token read.
            SessionCookieBinding racing = new DelegatingCookieBinding(fixture.cookieBinding) {

                @Override
                public Optional<ResolvedSession> resolve(@Nullable String cookieHeader) {
                    Optional<ResolvedSession> resolved = super.resolve(cookieHeader);
                    resolved.ifPresent(session -> assertTrue(
                            reissue(session, steppedUp, elevatedGrant).isPresent()));
                    return resolved;
                }
            };
            SessionInfoView overRacing = new SessionInfoView(racing,
                    new SessionInfoClaimFilter(ALLOWED, DEFAULT_VIEW), claimSource, List.of(), null);

            SessionInfoOutcome outcome = overRacing.view(cookie, null);

            assertAll("the view answers for the session the previous cookie named",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertEquals(0, claimSourceCalls.get(), "the elevated grant's ID token is not read"),
                    () -> assertEquals(Map.of(), claims(outcome)),
                    () -> assertEquals("acr-login",
                            member(outcome, SessionInfoView.SESSION_MEMBER).get("acr")));
        }

        @Test
        @DisplayName("Should answer 401 once the session has ended or expired")
        void shouldAnswer401AfterEndAndExpiry() {
            String ended = login();
            String expired = login();
            int beforeTheEnd = view().view(ended, null).status();
            fixture.cookieBinding.end(ended);
            int afterTheEnd = view().view(ended, null).status();
            int beforeExpiry = view().view(expired, null).status();
            fixture.clock.advance(IDLE_TIMEOUT);
            int afterExpiry = view().view(expired, null).status();

            assertAll("no live session",
                    () -> assertEquals(200, beforeTheEnd),
                    () -> assertEquals(401, afterTheEnd, "ended, with its idle deadline still ahead"),
                    () -> assertEquals(200, beforeExpiry, "the other session outlived that end"),
                    () -> assertEquals(401, afterExpiry));
        }

        @ParameterizedTest(name = "[{index}] claims \"{0}\"")
        @ValueSource(strings = {"secret_claim", "sub,secret_claim", "secret_claim,sub", "sub, unknown", "SUB",
                "*,sub", "sub,*"})
        @DisplayName("Should answer 403 for a selection that names a claim outside the allowlist")
        void shouldAnswer403ForDisallowedClaim(String selection) {
            String cookie = login();

            SessionInfoOutcome outcome = view().view(cookie, selection);

            assertAll("403",
                    () -> assertEquals(403, outcome.status()),
                    () -> assertEquals(Map.of("type", "about:blank", "title", "Claim not permitted", "status", 403),
                            outcome.body()),
                    () -> assertNoStore(outcome, "application/problem+json"),
                    () -> assertEquals(0, claimSourceCalls.get(), "a refused selection reads no token"));
        }

        @Test
        @DisplayName("Should answer 401, not 403, for a disallowed claim without a session")
        void shouldAnswer401BeforeJudgingTheSelection() {
            assertEquals(401, view().view(null, "secret_claim").status());
        }
    }

    @Nested
    @DisplayName("Views")
    class Views {

        @ParameterizedTest(name = "[{index}] claims \"{0}\"")
        @NullSource
        @ValueSource(strings = {"", "  ", ",", " , ,"})
        @DisplayName("Should answer the default view when the request selects no claim")
        void shouldAnswerDefaultView(@Nullable String selection) {
            String cookie = login();

            SessionInfoOutcome outcome = view().view(cookie, selection);

            assertAll("default view",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertTrue(outcome.isDisclosed()),
                    () -> assertEquals(Map.of("sub", "sub-alice", "name", "Alice"), claims(outcome)),
                    () -> assertEquals(List.of("sub", "name"), List.copyOf(claims(outcome).keySet())),
                    () -> assertNoStore(outcome, "application/json"));
        }

        @ParameterizedTest(name = "[{index}] claims \"{0}\" -> {1}")
        @CsvSource(delimiter = '|', value = {
                "email|email",
                "email,sub|email,sub",
                " groups , email |groups,email",
                "email,email|email",
                "rights|''"})
        @DisplayName("Should answer exactly the explicitly selected claims the token holds, in selection order")
        void shouldAnswerExplicitView(String selection, String expectedNames) {
            String cookie = login();

            SessionInfoOutcome outcome = view().view(cookie, selection);

            List<String> expected = expectedNames.isEmpty() ? List.of() : List.of(expectedNames.split(","));
            assertAll("explicit view",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertEquals(expected, List.copyOf(claims(outcome).keySet())));
        }

        @ParameterizedTest(name = "[{index}] claims \"{0}\"")
        @ValueSource(strings = {"*", " * "})
        @DisplayName("Should answer every allowed claim, and no other, for the full view")
        void shouldAnswerFullView(String selection) {
            String cookie = login();

            SessionInfoOutcome outcome = view().view(cookie, selection);

            assertAll("full view",
                    () -> assertEquals(Map.of("sub", "sub-alice", "name", "Alice", "email", "alice@example.com",
                            "groups", List.of("admin", "user")), claims(outcome)),
                    () -> assertFalse(claims(outcome).containsKey("secret_claim")));
        }

        @ParameterizedTest(name = "[{index}] claims \"{0}\"")
        @NullSource
        @ValueSource(strings = {"*", ""})
        @DisplayName("Should disclose no claim under an empty allowlist, and still answer the session")
        void shouldDiscloseNothingUnderEmptyAllowlist(@Nullable String selection) {
            String cookie = login();
            SessionInfoContributor contributor = _ -> Map.of("rights", List.of("read"), "sub", "forged");

            SessionInfoOutcome outcome = view(List.of(), List.of(), contributor).view(cookie, selection);

            assertAll("empty allowlist",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertEquals(Map.of(), claims(outcome)),
                    () -> assertTrue(member(outcome, SessionInfoView.SESSION_MEMBER)
                            .containsKey(SessionInfoView.EXPIRES_AT)));
        }

        @Test
        @DisplayName("Should answer 403 for any named claim under an empty allowlist")
        void shouldRefuseNamedClaimUnderEmptyAllowlist() {
            String cookie = login();

            assertEquals(403, view(List.of(), List.of()).view(cookie, "sub").status());
        }

        @Test
        @DisplayName("Should disclose no token claim, and still answer 200, when the ID token does not validate")
        void shouldDiscloseNoClaimOfAnInvalidToken() {
            String cookie = login();
            SessionInfoClaimSource failing = _ -> {
                throw new TokenValidationException(SecurityEventCounter.EventType.TOKEN_EXPIRED, "expired");
            };
            SessionInfoView view = new SessionInfoView(fixture.cookieBinding,
                    new SessionInfoClaimFilter(ALLOWED, DEFAULT_VIEW), failing,
                    List.of(_ -> Map.of("rights", List.of("read"))), null);

            SessionInfoOutcome outcome = view.view(cookie, "*");

            assertAll("fail closed on disclosure, truthful on the session",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertEquals(Map.of("rights", List.of("read")), claims(outcome)));
        }

        @ParameterizedTest(name = "{0} = {1}")
        @CsvSource({"iss, https://other-issuer.example.com", "sub, sub-mallory", "iss,", "sub,"})
        @DisplayName("Should disclose no token claim when the ID token is not that of the session's end-user")
        void shouldDiscloseNoClaimOfAnotherEndUser(String claim, @Nullable String value) {
            String cookie = login();
            if (value == null) {
                tokenClaims.remove(claim);
            } else {
                tokenClaims.put(claim, value);
            }

            SessionInfoOutcome outcome = view().view(cookie, "*");

            assertAll("the session lives, the token discloses nothing",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertEquals(1, claimSourceCalls.get(), "precondition: the token was read"),
                    () -> assertEquals(Map.of(), claims(outcome)));
        }

        @Test
        @DisplayName("Should disclose no token claim for a session that holds no ID token")
        void shouldDiscloseNoClaimWithoutIdToken() {
            String cookie = fixture.login(loginRecord(), tokens("at-1", null));

            SessionInfoOutcome outcome = view().view(cookie, "*");

            assertAll("no ID token",
                    () -> assertEquals(200, outcome.status()),
                    () -> assertEquals(Map.of(), claims(outcome)),
                    () -> assertEquals(0, claimSourceCalls.get()));
        }
    }

    @Nested
    @DisplayName("Contributors")
    class Contributors {

        @Test
        @DisplayName("Should drop a contributed member the operator has not allowed")
        void shouldNotLetContributorWidenTheAllowlist() {
            String cookie = login();
            SessionInfoContributor contributor = _ -> Map.of("rights", List.of("read"), "pseudonym", "p-17",
                    "secret_claim", "contributed-secret");

            SessionInfoOutcome full = view(ALLOWED, DEFAULT_VIEW, contributor).view(cookie, "*");
            SessionInfoOutcome requested = view(ALLOWED, DEFAULT_VIEW, contributor).view(cookie, "pseudonym");

            assertAll("the allowlist caps a contributor",
                    () -> assertEquals(List.of("read"), claims(full).get("rights"), "an allowed member is disclosed"),
                    () -> assertFalse(claims(full).containsKey("pseudonym"), "a member outside the allowlist is not"),
                    () -> assertFalse(claims(full).containsKey("secret_claim")),
                    () -> assertFalse(full.body().toString().contains("contributed-secret")),
                    () -> assertEquals(403, requested.status(), "nor can a request name it"));
        }

        @Test
        @DisplayName("Should never take a protocol claim from a contributor, also while the ID token does not validate")
        void shouldNotTakeProtocolClaimsFromContributor() {
            String cookie = login();
            SessionInfoClaimSource failing = _ -> {
                throw new TokenValidationException(SecurityEventCounter.EventType.TOKEN_EXPIRED, "expired");
            };
            SessionInfoContributor contributor = _ -> Map.of("sub", "sub-mallory", "acr", "forged-acr", "sid",
                    "forged-sid", "rights", List.of("read"));
            SessionInfoView view = new SessionInfoView(fixture.cookieBinding,
                    new SessionInfoClaimFilter(List.of("sub", "acr", "sid", "rights"), List.of()), failing,
                    List.of(contributor), null);

            SessionInfoOutcome outcome = view.view(cookie, "*");

            assertAll("who was authenticated is never application-supplied",
                    () -> assertEquals(Map.of("rights", List.of("read")), claims(outcome)),
                    () -> assertEquals(SessionInfoView.PROTOCOL_CLAIMS, Set.of("iss", "sub", "aud", "exp", "iat", "nbf", "jti", "auth_time", "nonce",
                                    "acr", "amr", "azp", "sid", "at_hash", "c_hash"),
                            "the set is a security rule: a change to it is a change to this test"));
        }

        @Test
        @DisplayName("Should keep the validated token's claim when a contributor offers one of the same name")
        void shouldNotLetContributorReplaceValidatedClaim() {
            String cookie = login();
            SessionInfoContributor contributor = _ -> Map.of("sub", "sub-mallory", "email", "forged@example.com");

            SessionInfoOutcome outcome = view(ALLOWED, DEFAULT_VIEW, contributor).view(cookie, "sub,email");

            assertEquals(Map.of("sub", "sub-alice", "email", "alice@example.com"), claims(outcome));
        }

        @Test
        @DisplayName("Should include a contributed member in the default view only when the default view names it")
        void shouldApplyTheSelectionToContributedMembers() {
            String cookie = login();
            SessionInfoContributor first = _ -> Map.of("rights", List.of("first"));
            SessionInfoContributor second = _ -> Map.of("rights", List.of("second"));

            SessionInfoOutcome defaultView = view(ALLOWED, DEFAULT_VIEW, first, second).view(cookie, null);
            SessionInfoOutcome withRights = view(ALLOWED, List.of("sub", "rights"), first, second).view(cookie, null);

            assertAll("selection applies to contributed members",
                    () -> assertFalse(claims(defaultView).containsKey("rights")),
                    () -> assertEquals(List.of("first"), claims(withRights).get("rights"),
                            "of two contributors the first one's member is kept"));
        }

        @Test
        @DisplayName("Should hand the contributor the session and surface what it throws")
        void shouldSurfaceContributorFailure() {
            String cookie = login();
            SessionInfoContributor seesSession = session -> Map.of("rights", session.sessionRecord().sub());
            SessionInfoContributor failing = _ -> {
                throw new IllegalStateException("contributor failure");
            };
            SessionInfoView withFailing = view(ALLOWED, DEFAULT_VIEW, failing);

            assertAll("contributor",
                    () -> assertEquals("sub-alice",
                            claims(view(ALLOWED, DEFAULT_VIEW, seesSession).view(cookie, "rights")).get("rights")),
                    () -> assertThrows(IllegalStateException.class, () -> withFailing.view(cookie, null)));
        }
    }

    @Nested
    @DisplayName("Session metadata and renewal")
    class MetadataAndRenewal {

        @Test
        @DisplayName("Should answer the absolute deadline, auth_time and acr of the session")
        void shouldAnswerMetadata() {
            String cookie = login();

            Map<String, Object> session = member(view().view(cookie, null), SessionInfoView.SESSION_MEMBER);

            assertEquals(Map.of("expires_at", T0.plus(LIFETIME).toString(),
                    "auth_time", T0.minusSeconds(60).toString(), "acr", "acr-login"), session);
        }

        @Test
        @DisplayName("Should leave out auth_time and acr a session does not hold")
        void shouldOmitAbsentMetadata() {
            SessionRecord bare = SessionRecord.builder().iss(CookieSeamFixture.ISS).sub("sub-alice")
                    .amr(List.of()).groups(List.of()).build();
            String cookie = fixture.login(bare, tokens("at-1", ID_TOKEN));

            Map<String, Object> session = member(view().view(cookie, null), SessionInfoView.SESSION_MEMBER);

            assertEquals(Map.of("expires_at", T0.plus(LIFETIME).toString()), session);
        }

        @Test
        @DisplayName("Should deliver the anti-CSRF token in the metadata when a source is configured and has one")
        void shouldDeliverCsrfTokenWhenEnabled() {
            String cookie = login();
            SessionInfoClaimFilter filter = new SessionInfoClaimFilter(ALLOWED, DEFAULT_VIEW);
            SessionInfoView enabled = new SessionInfoView(fixture.cookieBinding, filter, claimSource, List.of(),
                    session -> Optional.of("csrf-" + session.sessionRecord().sub()));
            SessionInfoView withoutToken = new SessionInfoView(fixture.cookieBinding, filter, claimSource, List.of(),
                    _ -> Optional.empty());

            assertAll("anti-CSRF token",
                    () -> assertEquals("csrf-sub-alice", member(enabled.view(cookie, null),
                            SessionInfoView.SESSION_MEMBER).get(SessionInfoView.CSRF_TOKEN)),
                    () -> assertFalse(member(withoutToken.view(cookie, null), SessionInfoView.SESSION_MEMBER)
                            .containsKey(SessionInfoView.CSRF_TOKEN)),
                    () -> assertFalse(member(view().view(cookie, null), SessionInfoView.SESSION_MEMBER)
                            .containsKey(SessionInfoView.CSRF_TOKEN), "not enabled: no member"));
        }

        @Test
        @DisplayName("Should leave the idle deadline where it was after repeated views")
        void shouldNotRenewTheSession() {
            String cookie = login();
            Instant idleDeadline = fixture.cookieBinding.resolve(cookie).orElseThrow().idleDeadline();

            for (int poll = 0;poll < 9;poll++) {
                fixture.clock.advance(Duration.ofMinutes(1));
                assertEquals(200, view().view(cookie, "*").status(), "poll " + poll);
            }

            assertEquals(idleDeadline, fixture.cookieBinding.resolve(cookie).orElseThrow().idleDeadline(),
                    "nine views in nine minutes moved no idle deadline");
            fixture.clock.advance(Duration.ofMinutes(1));
            assertAll("a polled session still idles out",
                    () -> assertEquals(401, view().view(cookie, null).status()),
                    () -> assertEquals(List.of(SessionEndCause.EXPIRY), fixture.causes()));
        }

        @Test
        @DisplayName("Should keep tokens and claim values out of the text of an outcome")
        void shouldRedactOutcomeText() {
            String cookie = login();

            SessionInfoOutcome outcome = view().view(cookie, "*");
            Map<String, Object> body = outcome.body();
            Map<String, String> headers = outcome.headers();

            assertAll("no token, no claim value in toString",
                    () -> assertEquals("SessionInfoOutcome[status=200]", outcome.toString()),
                    () -> assertFalse(outcome.body().toString().contains(ID_TOKEN), "no ID token in a body"),
                    () -> assertFalse(outcome.body().toString().contains("at-1"), "no access token in a body"),
                    () -> assertThrows(UnsupportedOperationException.class, () -> body.put("x", "y")),
                    () -> assertThrows(UnsupportedOperationException.class, () -> headers.put("x", "y")));
        }

        @Test
        @DisplayName("Should refuse absent collaborators")
        void shouldRefuseAbsentCollaborators() {
            SessionInfoClaimFilter filter = new SessionInfoClaimFilter(ALLOWED, DEFAULT_VIEW);

            assertAll("null guards",
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionInfoView(null, filter, claimSource)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionInfoView(fixture.cookieBinding, null, claimSource)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionInfoView(fixture.cookieBinding, filter, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionInfoView(fixture.cookieBinding, filter, claimSource, null, null)));
        }
    }
}
