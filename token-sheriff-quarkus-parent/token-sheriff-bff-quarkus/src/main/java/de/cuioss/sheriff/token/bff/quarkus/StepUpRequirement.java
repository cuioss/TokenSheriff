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

import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;

/**
 * Maps a pending action to the address that starts the step-up it needs ({@code BFF-6},
 * {@code SESSION-8}): what an application answers a request with whose session's authentication is too
 * weak or too old for the action.
 * <p>
 * The application injects the bean, decides itself that an action needs a step-up, and sends the browser to
 * the address — as the target of a navigation, since the step-up start accepts same-origin navigations
 * only. After the step-up the browser returns to the pending action's address, and the application checks
 * the action again against the session's new {@code acr} and {@code auth_time}: the extension does not
 * know what the action is.
 * <p>
 * The default, used when the application supplies no bean of this type, names the extension's step-up
 * endpoint with the challenge and the pending action as its query.
 * <p>
 * Implementations are safe for concurrent use and do not block.
 *
 * @since 1.0
 */
@FunctionalInterface
public interface StepUpRequirement {

    /**
     * @param challenge     the authentication the action needs: {@code acr_values}, {@code max_age} or both
     * @param pendingAction the address of the action to return to after the step-up, as a path of this
     *                      origin; it passes the {@link ReturnAddressPolicy} when the step-up starts
     * @return the address that starts the step-up, as a path of this origin with its query
     * @throws IllegalStateException if the step-up endpoints are switched off
     */
    String stepUpAddress(StepUpChallenge challenge, String pendingAction);
}
