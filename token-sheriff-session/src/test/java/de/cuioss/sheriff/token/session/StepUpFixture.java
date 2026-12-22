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

import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.flow.StepUpResultVerifier;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.SessionStepUp.Exchange;
import de.cuioss.sheriff.token.session.SessionStepUp.Grant;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static de.cuioss.sheriff.token.session.CookieSeamFixture.*;

/**
 * The fixture of the step-up tests: a {@link SessionStepUp} over the {@link CookieSeamFixture}, a scripted
 * initiation that mints a real {@link FlowContext} per started step-up, and the grants an exchange returns.
 */
final class StepUpFixture {

    /** A challenge the login of {@link CookieSeamFixture#loginRecord()} does not satisfy. */
    static final StepUpChallenge CHALLENGE = new StepUpChallenge("acr-high", 300);
    static final String PENDING_ACTION = "{\"action\":\"sign\",\"document\":\"doc-17\",\"revision\":4}";
    static final String ACCESS_TOKEN = "at-step-up";

    final CookieSeamFixture seam = new CookieSeamFixture();
    final ScriptedInitiation initiation = new ScriptedInitiation();
    final AtomicInteger exchanges = new AtomicInteger();
    final SessionStepUp stepUp;

    StepUpFixture() {
        this(SessionStepUpLimits.defaults());
    }

    StepUpFixture(SessionStepUpLimits limits) {
        this.stepUp = stepUp(seam.cookieBinding, limits);
    }

    SessionStepUp stepUp(SessionCookieBinding cookieBinding, SessionStepUpLimits limits) {
        return new SessionStepUp(cookieBinding, ISS, initiation,
                new StepUpResultVerifier(seam.clock, Duration.ZERO), limits, seam.clock);
    }

    /** Begins a step-up that owes a redirect and answers the {@code state} its callback will carry. */
    String begin(String cookie) {
        StepUpStart start = stepUp.begin(cookie, CHALLENGE, PENDING_ACTION);
        if (start.kind() != StepUpStart.Kind.REDIRECT) {
            throw new AssertionError("expected a redirect, but the start was " + start);
        }
        return initiation.lastState();
    }

    /** The members of an ID token that satisfies {@link #CHALLENGE} at {@link CookieSeamFixture#T0}. */
    static String elevatedMembers() {
        return "\"acr\":\"acr-high\",\"amr\":[\"pwd\",\"otp\"],\"auth_time\":" + T0.getEpochSecond()
                + ",\"groups\":[\"g-step-up\"]";
    }

    /**
     * The grant of a step-up whose ID token is of {@code sub} at {@code iss} with {@code members}, and with
     * the {@code nonce} of the step-up this fixture started last.
     */
    Grant grant(String iss, String sub, String members) {
        return grant(iss, sub, members, initiation.contexts.isEmpty() ? null : initiation.contexts.getLast().nonce());
    }

    /** The grant of the step-up this fixture started with {@code state}: its ID token carries that step-up's nonce. */
    Grant grantFor(String state, String iss, String sub, String members) {
        return grant(iss, sub, members, initiation.nonceOf(state));
    }

    /** The grant of a step-up whose ID token carries {@code nonce}; none when {@code nonce} is absent. */
    static Grant grant(String iss, String sub, String members, @Nullable String nonce) {
        String withNonce = nonce == null ? members
                : "\"nonce\":\"" + nonce + "\"" + (members.isEmpty() ? "" : "," + members);
        IdTokenContent idToken = CookieSeamFixture.idToken(CookieSeamFixture.body(iss, sub, withNonce));
        return new Grant(idToken, new StoredToken(ACCESS_TOKEN, "refresh-" + ACCESS_TOKEN, idToken.getRawToken(),
                null, null, sub));
    }

    /** The grant of a step-up of the session's own user that satisfies {@link #CHALLENGE}. */
    Grant elevatedGrant() {
        return grant(ISS, SUB, elevatedMembers());
    }

    /** An exchange that counts its calls and answers {@code grant}. */
    Exchange exchange(Grant grant) {
        return _ -> {
            exchanges.incrementAndGet();
            return grant;
        };
    }

    /** An exchange that runs {@code duringExchange} — a logout, a refresh — before it answers. */
    Exchange exchange(Runnable duringExchange, Grant grant) {
        return _ -> {
            exchanges.incrementAndGet();
            duringExchange.run();
            return grant;
        };
    }

    /** An initiation that mints a fresh flow context per call, as the engine's step-up handler does. */
    static final class ScriptedInitiation implements SessionStepUp.Initiation {

        final List<StepUpChallenge> challenges = new ArrayList<>();
        final List<FlowContext> contexts = new ArrayList<>();

        @Override
        public StepUpRequest initiate(StepUpChallenge challenge) {
            challenges.add(challenge);
            FlowContext context = FlowContext.create("https://rp.example.com/callback",
                    challenge.getAcrValues().orElse(null), challenge.getMaxAge().orElse(null));
            contexts.add(context);
            return new StepUpRequest(ISS + "/authorize?state=" + context.state(), context);
        }

        String lastState() {
            return contexts.getLast().state();
        }

        String nonceOf(String state) {
            return contexts.stream().filter(context -> context.state().equals(state)).findFirst()
                    .orElseThrow(() -> new AssertionError("no step-up was started with this state")).nonce();
        }
    }
}
