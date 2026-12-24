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

import de.cuioss.sheriff.token.bff.quarkus.BffFixture.Application;
import de.cuioss.sheriff.token.bff.quarkus.BffRequest.Proof;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.SessionInfoContributor;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.cookiePair;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.get;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.post;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.sameOriginGet;
import static de.cuioss.sheriff.token.bff.quarkus.BffFixture.stateOf;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The endpoints' side of the anti-CSRF check ({@code BFF-4}) and of the application's hooks
 * ({@code BFF-6}): the logout, the return-address policy, the augmentors and the default step-up address.
 */
@EnableTestLogger
@DisplayName("Endpoints: the anti-CSRF check of the logout and the application's hooks")
class BffEndpointsHooksTest {

    private static final Map<String, String> TOKEN_ON = Map.of(BffRuntimeConfig.CSRF_TOKEN_ENABLED, "true");

    private static BffFixture withApplication(Application application) {
        return new BffFixture(Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true"), sessions -> sessions, null, application);
    }

    @Nested
    @DisplayName("Logout")
    class Logout {

        @ParameterizedTest(name = "Origin {0}")
        @ValueSource(strings = {"https://evil.example", "null", "https://app.example.com.evil.example"})
        @DisplayName("refuses a logout of a foreign origin with 403, keeps the session and clears no cookie")
        void shouldRefuseForeignOrigin(String origin) {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();

            BffResponse response = fixture.endpoints.logout(post(session, null, new Proof(origin, "cross-site", null)));

            assertAll(
                    () -> assertEquals(403, response.status()),
                    () -> assertEquals(BffProblem.CROSS_SITE_REQUEST.body(), response.body()),
                    () -> assertEquals(List.of(), response.headerValues(BffResponse.SET_COOKIE),
                            "a clearing cookie would log the user out in the browser"),
                    () -> assertEquals(0, fixture.engine.logouts),
                    () -> assertEquals(200, fixture.endpoints.sessionInfo(get(session, null)).status(),
                            "the session is still live"));
            LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN, "TokenSheriffBff-108:");
            LogAsserts.assertNoLogMessagePresent(TestLogLevel.WARN, origin);
        }

        @Test
        @DisplayName("refuses a logout that names no origin and is not marked same-origin")
        void shouldRefuseWithoutProof() {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();

            BffResponse response = fixture.endpoints.logout(post(session, null, Proof.NONE));

            assertEquals(403, response.status());
            assertEquals(200, fixture.endpoints.sessionInfo(get(session, null)).status());
        }

        @Test
        @DisplayName("serves a logout of the application's own origin")
        void shouldServeOwnOrigin() {
            BffFixture fixture = new BffFixture();
            String session = fixture.login();

            BffResponse response = fixture.endpoints.logout(
                    post(session, null, new Proof("https://app.example.com", null, null)));

            assertEquals(204, response.status());
            assertEquals(401, fixture.endpoints.sessionInfo(get(session, null)).status());
        }

        @Test
        @DisplayName("with the token enabled, refuses a logout without the session's token and serves one with it")
        void shouldAskForTokenWhenEnabled() {
            BffFixture fixture = new BffFixture(TOKEN_ON);
            String session = fixture.login();
            String token = fixture.csrfTokens.csrfToken(fixture.sessions.resolve(session).orElseThrow()).orElseThrow();

            BffResponse without = fixture.endpoints.logout(post(session, null));
            BffResponse wrong = fixture.endpoints.logout(post(session, null, new Proof(null, "same-origin", token + "x")));
            int stillLive = fixture.endpoints.sessionInfo(get(session, null)).status();
            BffResponse with = fixture.endpoints.logout(post(session, null, new Proof(null, "same-origin", token)));

            assertAll(
                    () -> assertEquals(403, without.status()),
                    () -> assertEquals(403, wrong.status()),
                    () -> assertEquals(List.of(), wrong.headerValues(BffResponse.SET_COOKIE)),
                    () -> assertEquals(200, stillLive),
                    () -> assertEquals(204, with.status()),
                    () -> assertEquals(401, fixture.endpoints.sessionInfo(get(session, null)).status()));
        }

        @Test
        @DisplayName("delivers the token with the session view only while it is enabled")
        void shouldDeliverTokenThroughSessionView() {
            BffFixture on = new BffFixture(TOKEN_ON);
            String session = on.login();
            String token = on.csrfTokens.csrfToken(on.sessions.resolve(session).orElseThrow()).orElseThrow();
            BffFixture off = new BffFixture();

            String withToken = on.endpoints.sessionInfo(get(session, null)).body();
            String withoutToken = off.endpoints.sessionInfo(get(off.login(), null)).body();

            assertTrue(String.valueOf(withToken).contains("\"csrf_token\":\"" + token + "\""), withToken);
            assertFalse(String.valueOf(withoutToken).contains("csrf_token"), withoutToken);
        }
    }

    @Nested
    @DisplayName("ReturnAddressPolicy")
    class ReturnAddress {

        private final ReturnAddressPolicy defaultPolicy = new TokenSheriffBffProducer(
                BffFixture.configOf(Map.of())).returnAddressPolicy();

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"/", "/app", "/app/inbox?a=1&b=2#top", "/a/b//c"})
        @DisplayName("the default allows a path of this origin")
        void shouldAllowSameOriginPath(String address) {
            assertEquals(address, defaultPolicy.allowed(address));
        }

        @ParameterizedTest(name = "\"{0}\"")
        @ValueSource(strings = {"", "//evil.example", "//evil.example/app", "/\\evil.example", "\\\\evil.example",
                "/app\\..\\x", "https://evil.example/", "http://app.example.com/app", "javascript:alert(1)", "app",
                "/app\r\nSet-Cookie: x=1", "/caf\u00e9", " /app"})
        @DisplayName("the default answers / for everything else")
        void shouldFallBack(String address) {
            assertEquals("/", defaultPolicy.allowed(address));
        }

        @Test
        @DisplayName("the default answers / without an address, and bounds the length at 512")
        void shouldBoundLength() {
            String longest = "/" + "a".repeat(511);

            assertAll(
                    () -> assertEquals("/", defaultPolicy.allowed(null)),
                    () -> assertEquals(longest, defaultPolicy.allowed(longest)),
                    () -> assertEquals("/", defaultPolicy.allowed(longest + "a")));
        }

        @ParameterizedTest(name = "quarkus.http.root-path={0}: {1}")
        @CsvSource({"/shop, /shop/", "/shop/, /shop/", "shop, /shop/", "/, /"})
        @DisplayName("the default falls back to the path the application is mounted under")
        void shouldFallBackInsideApplication(String rootPath, String expected) {
            ReturnAddressPolicy policy = new TokenSheriffBffProducer(
                    BffFixture.configOf(Map.of("quarkus.http.root-path", rootPath))).returnAddressPolicy();

            assertAll(
                    () -> assertEquals(expected, policy.allowed(null)),
                    () -> assertEquals(expected, policy.allowed("https://evil.example/")),
                    () -> assertEquals("/other", policy.allowed("/other"), "a path of this origin is allowed"));
        }

        @Test
        @DisplayName("a policy of the application decides the address of a login, at its start and at its end")
        void shouldUseOverriddenPolicyForLogin() {
            List<String> asked = new ArrayList<>();
            BffFixture fixture = withApplication(new Application(requested -> {
                asked.add(String.valueOf(requested));
                return "/canonical" + ("/app".equals(requested) ? "" : "/home");
            }, List.of(), List.of()));

            BffResponse start = fixture.endpoints.login(get(null, "return=%2Fapp"));
            BffResponse callback = fixture.endpoints.callback(get(cookiePair(start, PendingLoginCookie.NAME),
                    "code=c1&state=" + stateOf(start)));

            assertAll(
                    () -> assertEquals(List.of("/canonical/home"), callback.headerValues(BffResponse.LOCATION),
                            "the stored address passes the policy again when the login completes"),
                    () -> assertEquals(List.of("/app", "/canonical"), asked));
        }

        @Test
        @DisplayName("an absolute address the application's policy allows is kept until the login completes")
        void shouldKeepAbsoluteAddressOfPolicy() {
            String portal = "https://portal.example/after-login";
            BffFixture fixture = withApplication(new Application(
                    requested -> portal.equals(requested) ? portal : "/", List.of(), List.of()));

            BffResponse start = fixture.endpoints.login(get(null, "return=https%3A%2F%2Fportal.example%2Fafter-login"));
            BffResponse callback = fixture.endpoints.callback(get(cookiePair(start, PendingLoginCookie.NAME),
                    "code=c1&state=" + stateOf(start)));

            assertEquals(List.of(portal), callback.headerValues(BffResponse.LOCATION));
        }

        @ParameterizedTest(name = "{0} times \"{1}\"")
        @CsvSource({"512, a", "511, \u754c", "171, \u754c"})
        @DisplayName("an address of the policy the pending-login cookie has no room for is dropped: the policy is asked without one")
        void shouldNotCarryOverlongAddressOfPolicy(int count, String character) {
            // Counted in the bytes the cookie holds: 171 characters of three bytes each are 514 with the slash.
            String overlong = "/" + character.repeat(count);
            List<String> asked = new ArrayList<>();
            BffFixture fixture = withApplication(new Application(requested -> {
                asked.add(String.valueOf(requested));
                return "/app".equals(requested) ? overlong : "/home";
            }, List.of(), List.of()));

            BffResponse start = fixture.endpoints.login(get(null, "return=%2Fapp"));
            BffResponse callback = fixture.endpoints.callback(get(cookiePair(start, PendingLoginCookie.NAME),
                    "code=c1&state=" + stateOf(start)));

            assertEquals(302, start.status());
            assertEquals(List.of("/home"), callback.headerValues(BffResponse.LOCATION));
            assertEquals(List.of("/app", "null"), asked);
        }

        @Test
        @DisplayName("a policy of the application decides the address a step-up returns to")
        void shouldUseOverriddenPolicyForStepUp() {
            BffFixture fixture = withApplication(new Application(_ -> "/canonical", List.of(), List.of()));
            String session = fixture.login();
            String state = stateOf(fixture.endpoints.stepUp(sameOriginGet(session, "max_age=60&return=%2Fx")));
            fixture.engine.idTokenMembers = "\"sid\":\"sid-1\",\"acr\":\"acr-high\",\"amr\":[\"pwd\",\"otp\"],\"auth_time\":"
                    + Instant.now().minusSeconds(5).getEpochSecond();
            BffResponse completed = fixture.endpoints.callback(get(session, "code=c2&state=" + state));

            assertEquals(302, completed.status());
            assertEquals(List.of("/canonical"), completed.headerValues(BffResponse.LOCATION));
        }

        @Test
        @DisplayName("a policy that answers null against its contract fails the request instead of redirecting")
        void shouldFailOnNullAnswer() {
            BffFixture fixture = withApplication(new Application(_ -> null, List.of(), List.of()));
            BffRequest request = get(null, null);

            assertThrows(NullPointerException.class, () -> fixture.endpoints.login(request));
        }
    }

    @Nested
    @DisplayName("SessionAugmentor")
    class Augmentor {

        @Test
        @DisplayName("keeps the values of every augmentor with the session, the first one's on a shared name")
        void shouldKeepValuesWithSession() {
            SessionAugmentor first = sessionRecord -> Map.of("tenant", "t-of-" + sessionRecord.sub(), "shared", "first");
            SessionAugmentor second = _ -> Map.of("shared", "second", "first_login", true);
            BffFixture fixture = withApplication(new Application(BffFixture.SAME_ORIGIN_PATHS, List.of(first, second),
                    List.of()));

            String session = fixture.login();

            assertEquals(Map.of("tenant", "t-of-" + BffFixture.SUBJECT, "shared", "first", "first_login", true),
                    fixture.sideTable.valuesOf(fixture.sessions.resolve(session).orElseThrow().sessionReference()));
        }

        @Test
        @DisplayName("keeps an entry for a login whose augmentors answered nothing, and none without an augmentor")
        void shouldKeepEntryOnlyWithAugmentor() {
            BffFixture augmented = withApplication(new Application(BffFixture.SAME_ORIGIN_PATHS, List.of(_ -> Map.of()),
                    List.of()));
            BffFixture plain = new BffFixture();

            augmented.login();
            plain.login();

            assertEquals(1, augmented.sideTable.valueEntries());
            assertEquals(0, plain.sideTable.valueEntries());
        }

        @Test
        @DisplayName("drops the values of the session a new login replaces, and of one that logs out")
        void shouldDropValuesWithSession() {
            BffFixture fixture = withApplication(new Application(BffFixture.SAME_ORIGIN_PATHS,
                    List.of(_ -> Map.of("tenant", "t-1")), List.of()));
            String first = fixture.login();
            BffResponse start = fixture.endpoints.login(get(first, null));

            BffResponse callback = fixture.endpoints.callback(get(first + "; "
                    + cookiePair(start, PendingLoginCookie.NAME), "code=c1&state=" + stateOf(start)));
            int afterReplacement = fixture.sideTable.valueEntries();
            fixture.endpoints.logout(post(cookiePair(callback, fixture.settings.sessionCookie().name()), null));

            assertEquals(1, afterReplacement, "the replaced session's values went with it");
            assertEquals(0, fixture.sideTable.valueEntries());
        }

        @Test
        @DisplayName("fails the login when an augmentor fails, and creates no session")
        void shouldFailLoginWhenAugmentorFails() {
            AtomicInteger bound = new AtomicInteger();
            BffFixture fixture = new BffFixture(Map.of(), sessions -> new DelegatingSessions(sessions) {
                @Override
                public Optional<BoundSession> bind(@Nullable String cookieHeader, SessionRecord sessionRecord,
                        StoredToken tokens) {
                    bound.incrementAndGet();
                    return super.bind(cookieHeader, sessionRecord, tokens);
                }
            }, null, new Application(BffFixture.SAME_ORIGIN_PATHS, List.of(_ -> {
                throw new IllegalStateException("directory unavailable");
            }), List.of()));
            BffResponse start = fixture.endpoints.login(get(null, null));
            BffRequest callback = get(cookiePair(start, PendingLoginCookie.NAME), "code=c1&state=" + stateOf(start));

            assertThrows(IllegalStateException.class, () -> fixture.endpoints.callback(callback));

            assertEquals(0, fixture.sideTable.valueEntries());
            assertEquals(0, bound.get(), "no session was bound");
        }
    }

    @Nested
    @DisplayName("SessionViewContributor")
    class Contributor {

        @Test
        @DisplayName("adds the application's members to the session view")
        void shouldContribute() {
            SessionInfoContributor contributor = session -> Map.of("rights", List.of("read", "sign"),
                    "subject_of_session", session.sessionRecord().sub());
            BffFixture fixture = new BffFixture(Map.of(
                            BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, "rights,subject_of_session,not_offered",
                            BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW, "rights,subject_of_session"), sessions -> sessions, null,
                    new Application(BffFixture.SAME_ORIGIN_PATHS, List.of(), List.of(contributor)));

            String body = String.valueOf(fixture.endpoints.sessionInfo(get(fixture.login(), null)).body());

            assertTrue(body.contains("\"rights\":[\"read\",\"sign\"]"), body);
            assertTrue(body.contains("\"subject_of_session\":\"" + BffFixture.SUBJECT + "\""), body);
        }
    }

    @Nested
    @DisplayName("StepUpRequirement")
    class StepUp {

        @Test
        @DisplayName("the default names the step-up endpoint with the challenge and the pending action")
        void shouldBuildStepUpAddress() {
            StepUpRequirement requirement = new StepUpAddresses("/app/auth/step-up", true);

            assertAll(
                    () -> assertEquals("/app/auth/step-up?acr_values=urn%3Aacr%3Ahigh+urn%3Aacr%3Amid&max_age=300"
                            + "&return=%2Fdocs%2F7%3Frev%3D3%26sign%3Dtrue",
                            requirement.stepUpAddress(new StepUpChallenge("urn:acr:high urn:acr:mid", 300),
                                    "/docs/7?rev=3&sign=true")),
                    () -> assertEquals("/app/auth/step-up?max_age=0&return=%2F",
                            requirement.stepUpAddress(new StepUpChallenge(null, 0), "/")));
        }

        @ParameterizedTest(name = "root path \"{0}\" is mounted at \"{1}\"")
        @CsvSource({"/, ''", "'', ''", "/app, /app", "/app/, /app", "app, /app", "app/, /app", "/a/b/, /a/b"})
        @DisplayName("the default reads the root path with or without a slash at its start and its end")
        void shouldNormaliseRootPath(String rootPath, String mountPoint) {
            assertEquals(mountPoint, StepUpAddresses.mountPointOf(rootPath));
        }

        @Test
        @DisplayName("the address the default builds starts a step-up that returns to the pending action")
        void shouldStartStepUpAtBuiltAddress() {
            BffFixture fixture = withApplication(Application.NONE);
            String session = fixture.login();
            String address = new StepUpAddresses(fixture.settings.paths().stepUp(), true)
                    .stepUpAddress(new StepUpChallenge("urn:acr:high", null), "/docs/7?rev=3");

            BffResponse start = fixture.endpoints.stepUp(sameOriginGet(session, address.substring(address.indexOf('?') + 1)));

            assertAll(
                    () -> assertEquals(fixture.settings.paths().stepUp(), address.substring(0, address.indexOf('?'))),
                    () -> assertEquals(302, start.status()),
                    () -> assertEquals("urn:acr:high", fixture.engine.challenges.getLast().acrValues()));
        }

        @Test
        @DisplayName("the default refuses to build an address while the step-up is off, naming the key")
        void shouldRefuseWhileOff() {
            StepUpRequirement requirement = new StepUpAddresses("/auth/step-up", false);
            StepUpChallenge challenge = new StepUpChallenge("urn:acr:high", null);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> requirement.stepUpAddress(challenge, "/"));

            assertTrue(failure.getMessage().contains(BffRuntimeConfig.STEP_UP_ENABLED), failure.getMessage());
        }

        @Test
        @DisplayName("the producer builds the default under the path the application's routes are mounted at")
        void shouldProduceDefaultUnderMountPoint() {
            Map<String, String> properties = Map.of(BffRuntimeConfig.STEP_UP_ENABLED, "true",
                    "quarkus.http.root-path", "/app/");
            TokenSheriffBffProducer producer = new TokenSheriffBffProducer(BffFixture.configOf(properties));

            StepUpRequirement requirement = producer.stepUpRequirement(producer.bffSettings());

            assertEquals("/app/auth/step-up?max_age=60&return=%2Fx",
                    requirement.stepUpAddress(new StepUpChallenge(null, 60), "/x"));
        }
    }
}
