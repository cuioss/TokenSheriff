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

import de.cuioss.sheriff.token.client.auth.ClientAuthentication;
import de.cuioss.sheriff.token.client.auth.ClientSecretBasicAuth;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.discovery.ProviderMetadata;
import de.cuioss.sheriff.token.client.flow.AuthorizationRequestOptions;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.ParClient;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.client.pending.PendingAuthorizationStoreSaturatedException;
import de.cuioss.sheriff.token.session.SessionStepUp.Grant;
import de.cuioss.sheriff.token.session.SessionStepUp.Initiation;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;
import static de.cuioss.sheriff.token.session.StepUpFixture.*;
import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the guards of {@link SessionStepUp} ({@code SESSION-8}): what a start refuses or leaves unstored, the
 * opaque and size-bounded pending action, the bounds of the step-up transactions, the front-channel and the
 * pushed (PAR) initiation through the engine's {@link StepUpHandler}, and the constructor contracts.
 */
@EnableTestLogger
@DisplayName("SessionStepUp guards and bounds")
class SessionStepUpGuardsTest {

    private static final ClientConfiguration CLIENT_CONFIGURATION = ClientConfiguration.builder()
            .issuer(ISS)
            .clientId("step-up-client")
            .clientSecret("step-up-secret")
            .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
            .scope("openid")
            .redirectUri("https://rp.example.com/callback")
            .build();

    private static final ParClient PAR_CLIENT = new ParClient(CLIENT_CONFIGURATION);

    private final StepUpFixture fixture = new StepUpFixture();
    private final CookieSeamFixture seam = fixture.seam;
    private final SessionStepUp stepUp = fixture.stepUp;

    @Nested
    @DisplayName("Start")
    class Start {

        @Test
        @DisplayName("Should start nothing for a request without a live session")
        void shouldStartNothingWithoutSession() {
            StepUpStart start = stepUp.begin("theme=dark", CHALLENGE, PENDING_ACTION);

            assertAll("no session",
                    () -> assertEquals(StepUpStart.Kind.NO_SESSION, start.kind()),
                    () -> assertNull(start.authorizationUrl()),
                    () -> assertEquals(List.of(), fixture.initiation.challenges));
        }

        @Test
        @DisplayName("Should start nothing for a session of another issuer than the step-up's")
        void shouldStartNothingForAnotherIssuer() {
            SessionRecord otherIssuer = SessionRecord.builder().iss("https://other-issuer.example.com").sub(SUB)
                    .amr(List.of()).groups(List.of()).build();
            String cookie = seam.login(otherIssuer, tokens("at-1", null));

            StepUpStart start = stepUp.begin(cookie, CHALLENGE, PENDING_ACTION);

            assertAll("another issuer",
                    () -> assertEquals(StepUpStart.Kind.OTHER_ISSUER, start.kind()),
                    () -> assertEquals(List.of(), fixture.initiation.challenges,
                            "the user is not sent to a provider that did not authenticate the session"));
        }

        @Test
        @DisplayName("Should surface a failed initiation and leave the bound of started step-ups untouched")
        void shouldSurfaceFailedInitiation() {
            String cookie = seam.login();
            AtomicInteger calls = new AtomicInteger();
            Initiation failingOnce = challenge -> {
                if (calls.incrementAndGet() == 1) {
                    throw new IllegalStateException("pushed authorization request refused");
                }
                return fixture.initiation.initiate(challenge);
            };
            SessionStepUp oneSlot = new SessionStepUp(seam.cookieBinding, ISS, failingOnce,
                    new StepUpResultVerifier(seam.clock, Duration.ZERO),
                    SessionStepUpLimits.builder().maxTransactions(1).build(), seam.clock);

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> oneSlot.begin(cookie, CHALLENGE, PENDING_ACTION));
            StepUpStart afterwards = oneSlot.begin(cookie, CHALLENGE, PENDING_ACTION);

            assertAll("a failed initiation",
                    () -> assertEquals("pushed authorization request refused", failure.getMessage()),
                    () -> assertEquals(StepUpStart.Kind.REDIRECT, afterwards.kind(),
                            "the failed start took none of the one slot"));
        }

        @Test
        @DisplayName("Should hand the pending action back unchanged, whatever it holds")
        void shouldTreatPendingActionAsOpaque() {
            String cookie = seam.login();
            String action = " {\"a\":[1,2],\"b\":\"<script>\"}\r\n\t\u0000 \u00e4\u4e2d\ud83d\ude00 %2F ';-- ";
            stepUp.begin(cookie, CHALLENGE, action);

            StepUpCompletion completion = stepUp.complete(cookie, fixture.initiation.lastState(),
                    fixture.exchange(fixture.elevatedGrant()));

            assertEquals(action, completion.verified().pendingAction());
        }

        @Test
        @DisplayName("Should accept a pending action at the bound and refuse a longer one without echoing it")
        void shouldBoundPendingAction() {
            String cookie = seam.login();
            String atBound = "a".repeat(SessionStepUpLimits.DEFAULT_MAX_PENDING_ACTION_LENGTH);
            String beyond = atBound + "SECRET";

            StepUpStart accepted = stepUp.begin(cookie, CHALLENGE, atBound);
            IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                    () -> stepUp.begin(cookie, CHALLENGE, beyond));

            assertAll("size bound",
                    () -> assertEquals(StepUpStart.Kind.REDIRECT, accepted.kind()),
                    () -> assertFalse(refusal.getMessage().contains("SECRET"), refusal.getMessage()),
                    () -> assertTrue(refusal.getMessage().contains("2048"), refusal.getMessage()),
                    () -> assertEquals(1, fixture.initiation.challenges.size(),
                            "the refused start reached no initiation"));
        }

        @Test
        @DisplayName("Should keep the pending action and the authorization address out of the outcomes' text")
        void shouldRedactOutcomeText() {
            String cookie = seam.login();
            StepUpStart start = stepUp.begin(cookie, CHALLENGE, PENDING_ACTION);
            String state = fixture.initiation.lastState();
            Grant grant = fixture.elevatedGrant();
            StepUpCompletion completion = stepUp.complete(cookie, state, fixture.exchange(grant));

            assertAll("redaction",
                    () -> assertEquals("StepUpStart[kind=REDIRECT]", start.toString()),
                    () -> assertEquals("StepUpCompletion[kind=COMPLETED, setCookieHeaders=1]", completion.toString()),
                    () -> assertEquals("VerifiedStepUp[values redacted]", completion.verified().toString()),
                    () -> assertEquals("Grant[tokens redacted]", grant.toString()));
        }
    }

    @Nested
    @DisplayName("Transaction bounds")
    class Bounds {

        @Test
        @DisplayName("Should drop a user's own oldest transaction at the bound, and no other user's")
        void shouldEvictOwnOldest() {
            StepUpFixture bounded = new StepUpFixture(SessionStepUpLimits.builder()
                    .maxTransactionsPerSubject(2).build());
            String aliceCookie = bounded.seam.login();
            String bobCookie = bounded.seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
            String bobState = bounded.begin(bobCookie);
            String aliceFirst = bounded.begin(aliceCookie);
            String aliceSecond = bounded.begin(aliceCookie);
            String aliceThird = bounded.begin(aliceCookie);

            StepUpCompletion oldest = bounded.stepUp.complete(aliceCookie, aliceFirst,
                    bounded.exchange(bounded.grantFor(aliceFirst, ISS, SUB, elevatedMembers())));
            StepUpCompletion otherUser = bounded.stepUp.complete(bobCookie, bobState,
                    bounded.exchange(bounded.grantFor(bobState, ISS, "sub-bob", elevatedMembers())));
            StepUpCompletion second = bounded.stepUp.complete(aliceCookie, aliceSecond,
                    bounded.exchange(bounded.grantFor(aliceSecond, ISS, SUB, elevatedMembers())));
            StepUpCompletion third = bounded.stepUp.complete(cookieHeader(second.setCookieHeaders()), aliceThird,
                    bounded.exchange(bounded.grantFor(aliceThird, ISS, SUB, elevatedMembers())));

            assertAll("own-oldest eviction",
                    () -> assertEquals(StepUpCompletion.Kind.UNKNOWN_TRANSACTION, oldest.kind(),
                            "the oldest was dropped"),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, otherUser.kind(),
                            "another user's transaction was kept"),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, second.kind(), "the second was kept"),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, third.kind(), "the newest was stored"));
        }

        @Test
        @DisplayName("Should refuse a new step-up at the total bound and keep those already started")
        void shouldRefuseAtTotalBound() {
            StepUpFixture bounded = new StepUpFixture(SessionStepUpLimits.builder()
                    .maxTransactions(2).maxTransactionsPerSubject(1).build());
            String aliceCookie = bounded.seam.login();
            String bobCookie = bounded.seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
            String carolCookie = bounded.seam.login(loginRecord("sub-carol"), tokens("at-carol", null));
            String aliceState = bounded.begin(aliceCookie);
            bounded.begin(bobCookie);

            assertThrows(PendingAuthorizationStoreSaturatedException.class,
                    () -> bounded.stepUp.begin(carolCookie, CHALLENGE, PENDING_ACTION));

            assertAll("refused at the total bound",
                    () -> assertEquals(2, bounded.initiation.challenges.size(),
                            "no authorization request was built or pushed for the refused start"),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, bounded.stepUp.complete(aliceCookie,
                            aliceState, bounded.exchange(bounded.grantFor(aliceState, ISS, SUB, elevatedMembers())))
                            .kind(), "a started step-up survives the refusal"));
        }

        @Test
        @DisplayName("Should make room at the total bound once the stored transactions have expired")
        void shouldReclaimExpiredTransactions() {
            StepUpFixture bounded = new StepUpFixture(SessionStepUpLimits.builder()
                    .maxTransactions(1).build());
            String aliceCookie = bounded.seam.login();
            String bobCookie = bounded.seam.login(loginRecord("sub-bob"), tokens("at-bob", null));
            bounded.begin(aliceCookie);
            bounded.seam.clock.advance(SessionStepUpLimits.DEFAULT_LIFETIME);

            StepUpStart start = bounded.stepUp.begin(bobCookie, new StepUpChallenge("acr-high", null),
                    PENDING_ACTION);

            assertEquals(StepUpStart.Kind.REDIRECT, start.kind());
        }
    }

    @Nested
    @DisplayName("Initiation through the engine")
    class EngineInitiation {

        private final ProviderMetadata metadata = metadata();
        private final ClientAuthentication clientAuthentication = new ClientSecretBasicAuth(
                CLIENT_CONFIGURATION.getClientId(), CLIENT_CONFIGURATION.getClientSecret());

        private static ProviderMetadata metadata() {
            ProviderMetadata metadata = new ProviderMetadata();
            metadata.issuer = ISS;
            metadata.authorizationEndpoint = ISS + "/authorize";
            metadata.tokenEndpoint = ISS + "/token";
            metadata.codeChallengeMethodsSupported = List.of(ProviderMetadata.CODE_CHALLENGE_METHOD_S256);
            return metadata;
        }

        @Test
        @DisplayName("Should start a front-channel request through the engine's step-up handler")
        void shouldInitiateFrontChannel() {
            RecordingStepUpHandler handler = new RecordingStepUpHandler();
            Initiation initiation = Initiation.frontChannel(handler, CLIENT_CONFIGURATION, metadata,
                    AuthorizationRequestOptions.DEFAULTS);

            StepUpHandler.StepUpRequest request = initiation.initiate(CHALLENGE);

            assertAll("front channel",
                    () -> assertEquals(List.of("initiate"), handler.calls),
                    () -> assertTrue(request.authorizationUrl().startsWith(ISS + "/authorize?"),
                            request.authorizationUrl()),
                    () -> assertTrue(request.authorizationUrl().contains("acr_values=acr-high"),
                            request.authorizationUrl()),
                    () -> assertTrue(request.authorizationUrl().contains("max_age=300"), request.authorizationUrl()),
                    () -> assertTrue(request.authorizationUrl().contains("state=" + request.context().state()),
                            request.authorizationUrl()));
        }

        @Test
        @DisplayName("Should start a pushed request through the engine's PAR path, with no front-channel fallback")
        void shouldInitiatePushed() {
            RecordingStepUpHandler handler = new RecordingStepUpHandler();
            Initiation initiation = Initiation.pushed(handler, CLIENT_CONFIGURATION, metadata, PAR_CLIENT, clientAuthentication,
                    AuthorizationRequestOptions.DEFAULTS);

            StepUpHandler.StepUpRequest request = initiation.initiate(CHALLENGE);

            assertAll("pushed",
                    () -> assertEquals(List.of("initiatePushed"), handler.calls,
                            "the PAR path is the only one called"),
                    () -> assertEquals(ISS + "/authorize?client_id=step-up-client&request_uri=urn:par:1",
                            request.authorizationUrl()));
        }

        @Test
        @DisplayName("Should refuse absent arguments of either initiation")
        void shouldRefuseAbsentArguments() {
            StepUpHandler handler = new StepUpHandler();
            AuthorizationRequestOptions options = AuthorizationRequestOptions.DEFAULTS;

            assertAll("null guards",
                    () -> assertThrows(NullPointerException.class,
                            () -> Initiation.frontChannel(null, CLIENT_CONFIGURATION, metadata, options)),
                    () -> assertThrows(NullPointerException.class,
                            () -> Initiation.frontChannel(handler, null, metadata, options)),
                    () -> assertThrows(NullPointerException.class,
                            () -> Initiation.frontChannel(handler, CLIENT_CONFIGURATION, null, options)),
                    () -> assertThrows(NullPointerException.class,
                            () -> Initiation.frontChannel(handler, CLIENT_CONFIGURATION, metadata, null)),
                    () -> assertThrows(NullPointerException.class, () -> Initiation.pushed(null,
                            CLIENT_CONFIGURATION, metadata, PAR_CLIENT, clientAuthentication, options)),
                    () -> assertThrows(NullPointerException.class, () -> Initiation.pushed(handler, null, metadata,
                            PAR_CLIENT, clientAuthentication, options)),
                    () -> assertThrows(NullPointerException.class, () -> Initiation.pushed(handler,
                            CLIENT_CONFIGURATION, null, PAR_CLIENT, clientAuthentication, options)),
                    () -> assertThrows(NullPointerException.class, () -> Initiation.pushed(handler,
                            CLIENT_CONFIGURATION, metadata, null, clientAuthentication, options)),
                    () -> assertThrows(NullPointerException.class, () -> Initiation.pushed(handler,
                            CLIENT_CONFIGURATION, metadata, PAR_CLIENT, null, options)),
                    () -> assertThrows(NullPointerException.class, () -> Initiation.pushed(handler,
                            CLIENT_CONFIGURATION, metadata, PAR_CLIENT, clientAuthentication, null)));
        }
    }

    @Nested
    @DisplayName("Contracts")
    class Contracts {

        @Test
        @DisplayName("Should refuse absent arguments")
        void shouldRefuseAbsentArguments() {
            String cookie = seam.login();
            StepUpResultVerifier verifier = new StepUpResultVerifier();
            SessionStepUpLimits limits = SessionStepUpLimits.defaults();
            Clock clock = seam.clock;
            Initiation initiation = fixture.initiation;
            SessionCookieBinding binding = seam.cookieBinding;

            assertAll("null guards",
                    () -> assertThrows(NullPointerException.class, () -> new SessionStepUp(null, ISS, initiation)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionStepUp(binding, null, initiation)),
                    () -> assertThrows(NullPointerException.class, () -> new SessionStepUp(binding, ISS, null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionStepUp(binding, ISS, initiation, null, limits, clock)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionStepUp(binding, ISS, initiation, verifier, null, clock)),
                    () -> assertThrows(NullPointerException.class,
                            () -> new SessionStepUp(binding, ISS, initiation, verifier, limits, null)),
                    () -> assertThrows(NullPointerException.class, () -> stepUp.begin(cookie, null, PENDING_ACTION)),
                    () -> assertThrows(NullPointerException.class, () -> stepUp.begin(cookie, CHALLENGE, null)),
                    () -> assertThrows(NullPointerException.class, () -> stepUp.complete(cookie, "state", null)));
        }

        @Test
        @DisplayName("Should refuse an initiation or an exchange that answers nothing")
        void shouldRefuseAbsentAnswers() {
            String cookie = seam.login();
            SessionStepUp silent = new SessionStepUp(seam.cookieBinding, ISS, _ -> null);
            String state = fixture.begin(cookie);

            assertAll("absent answers",
                    () -> assertThrows(NullPointerException.class, () -> silent.begin(cookie, CHALLENGE,
                            PENDING_ACTION)),
                    () -> assertThrows(NullPointerException.class, () -> stepUp.complete(cookie, state, _ -> null)));
        }

        @Test
        @DisplayName("Should refuse a grant whose bundle does not carry the verified ID token")
        void shouldRefuseGrantWithAnotherIdToken() {
            Grant grant = fixture.elevatedGrant();
            StoredToken otherIdToken = tokens("at-1", "another-id-token");
            StoredToken noIdToken = tokens("at-1", null);
            var verified = grant.idToken();

            assertAll("the session holds the very token that was verified",
                    () -> assertThrows(IllegalArgumentException.class, () -> new Grant(verified, otherIdToken)),
                    () -> assertThrows(IllegalArgumentException.class, () -> new Grant(verified, noIdToken)),
                    () -> assertThrows(NullPointerException.class, () -> new Grant(null, noIdToken)),
                    () -> assertThrows(NullPointerException.class, () -> new Grant(verified, null)));
        }

        @Test
        @DisplayName("Should step a session up with the default verifier, limits and clock")
        void shouldWorkWithDefaults() {
            SessionStepUp defaults = new SessionStepUp(seam.cookieBinding, ISS, fixture.initiation);
            String cookie = seam.login();

            StepUpStart start = defaults.begin(cookie, new StepUpChallenge("acr-high", null), PENDING_ACTION);
            StepUpCompletion completion = defaults.complete(cookie, fixture.initiation.lastState(),
                    fixture.exchange(fixture.grant(ISS, SUB, "\"acr\":\"acr-high\"")));

            assertAll("defaults",
                    () -> assertEquals(StepUpStart.Kind.REDIRECT, start.kind()),
                    () -> assertEquals(StepUpCompletion.Kind.COMPLETED, completion.kind()));
        }
    }

    /** A step-up handler that records which path was taken and pushes nothing over the network. */
    private static final class RecordingStepUpHandler extends StepUpHandler {

        private final List<String> calls = new ArrayList<>();

        @Override
        public StepUpRequest initiate(ClientConfiguration configuration, ProviderMetadata metadata,
                StepUpChallenge challenge, AuthorizationRequestOptions options) {
            calls.add("initiate");
            return super.initiate(configuration, metadata, challenge, options);
        }

        @Override
        public StepUpRequest initiatePushed(ClientConfiguration configuration, ProviderMetadata metadata,
                StepUpChallenge challenge, ParClient parClient, ClientAuthentication clientAuthentication,
                AuthorizationRequestOptions options) {
            calls.add("initiatePushed");
            return new StepUpRequest(metadata.authorizationEndpoint + "?client_id=" + configuration.getClientId()
                    + "&request_uri=urn:par:1", FlowContext.create(configuration.getRedirectUri()));
        }
    }
}
