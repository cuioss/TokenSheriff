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

import de.cuioss.sheriff.token.client.flow.AuthorizationCodeFlow.AuthorizationRedirect;
import de.cuioss.sheriff.token.client.flow.CallbackParameters;
import de.cuioss.sheriff.token.client.flow.FlowContext;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.flow.StepUpHandler.StepUpRequest;
import de.cuioss.sheriff.token.client.logout.LogoutStep.LogoutResult;
import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.sheriff.token.session.SessionStepUp;
import de.cuioss.sheriff.token.session.StepUpCompletion;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * What the endpoints ask of the identity provider. {@link ClientEngine} answers through the client engine;
 * the seam keeps {@link BffEndpoints} free of the engine's wiring.
 * <p>
 * Every method that talks to the provider throws the engine's
 * {@link de.cuioss.sheriff.token.commons.error.TokenSheriffException} when the provider cannot be used or
 * refuses.
 *
 * @since 1.0
 */
interface BffEngine {

    /**
     * Builds the authorization request of a login with the flow defaults of {@code BFF-3}.
     *
     * @param started receives the flow context once, before a pushed request is sent to the provider; whatever
     *                it throws reaches the caller unchanged, and nothing is pushed then
     * @return the address to send the browser to and that flow context
     */
    AuthorizationRedirect authorize(Consumer<FlowContext> started);

    /**
     * Builds the authorization request of a step-up with the same defaults.
     *
     * @param challenge what the step-up must reach
     * @return the address to send the browser to and the flow context of the step-up
     */
    StepUpRequest initiateStepUp(StepUpChallenge challenge);

    /**
     * Redeems the code of a callback on the flow context of its authorization request. The engine checks
     * {@code state}, the {@code iss} of the response and the ID token's {@code nonce}, and validates the
     * tokens.
     *
     * @param context    the flow context the authorization request was built with; single-use
     * @param parameters the callback's parameters
     * @return the validated ID token and the token bundle of the grant
     */
    SessionStepUp.Grant redeem(FlowContext context, CallbackParameters parameters);

    /**
     * Revokes the grant a completed step-up replaced: its access token, and its refresh token only when the
     * step-up's grant belongs to another session at the provider. Some providers end the whole provider
     * session with a refresh token, the step-up's grant with it.
     *
     * @param replaced the replaced grant
     * @throws de.cuioss.sheriff.token.commons.error.TokenSheriffException if the provider's metadata is not
     *                               available or a revocation failed; every token was tried unless the
     *                               metadata was missing
     */
    void revokeReplaced(StepUpCompletion.ReplacedGrant replaced);

    /**
     * @param idToken the validated ID token of a login
     * @return the record of the session the login opens
     * @throws IllegalStateException if a claim of the token cannot be read into the record; the message
     *                               carries no claim value
     */
    SessionRecord loginRecord(IdTokenContent idToken);

    /**
     * Ends the session of a request and logs it out at the provider ({@code SESSION-6}): the session is
     * ended first, then its refresh and access token are revoked, best effort, and the end-session redirect
     * is built when one is possible.
     *
     * @param cookieHeader the raw {@code Cookie} header of the request, may be absent
     * @return the end-session redirect, when one was built; a result without one for a request that names
     *         no live session
     * @throws de.cuioss.sheriff.token.commons.error.TokenSheriffException if the provider's metadata is not
     *                               available; the session is not ended then
     * @throws IllegalStateException if the session was ended but its tokens could not be cleared
     */
    LogoutResult logout(@Nullable String cookieHeader);
}
