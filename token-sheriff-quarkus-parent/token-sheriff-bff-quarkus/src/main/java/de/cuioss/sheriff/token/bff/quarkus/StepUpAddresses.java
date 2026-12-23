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

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.StringJoiner;

/**
 * The default {@link StepUpRequirement}: the address of the extension's step-up endpoint with the challenge
 * and the pending action as its query ({@code BFF-6}). The class is immutable.
 *
 * @since 1.0
 */
final class StepUpAddresses implements StepUpRequirement {

    private final String stepUpPath;
    private final boolean switchedOn;

    /**
     * @param stepUpPath the path of the step-up start, with the path the application's routes are mounted
     *                   under
     * @param switchedOn whether the step-up endpoints are switched on
     */
    StepUpAddresses(String stepUpPath, boolean switchedOn) {
        this.stepUpPath = Objects.requireNonNull(stepUpPath, "stepUpPath must not be null");
        this.switchedOn = switchedOn;
    }

    /**
     * @param rootPath the value of {@code quarkus.http.root-path}, with or without a slash at its start and
     *                 its end
     * @return the path the application's routes are mounted under: with a slash at its start and none at
     *         its end; empty for the root
     */
    static String mountPointOf(String rootPath) {
        String path = rootPath.strip();
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        return path.isEmpty() || path.startsWith("/") ? path : "/" + path;
    }

    @Override
    public String stepUpAddress(StepUpChallenge challenge, String pendingAction) {
        Objects.requireNonNull(challenge, "challenge must not be null");
        Objects.requireNonNull(pendingAction, "pendingAction must not be null");
        if (!switchedOn) {
            throw new IllegalStateException("The step-up endpoints are switched off: set"
                    + " 'sheriff.bff.step-up.enabled=true' to start a step-up.");
        }
        StringJoiner query = new StringJoiner("&", stepUpPath + "?", "");
        challenge.getAcrValues().ifPresent(
                acrValues -> query.add(BffEndpoints.ACR_VALUES_PARAMETER + "=" + encoded(acrValues)));
        challenge.getMaxAge().ifPresent(maxAge -> query.add(BffEndpoints.MAX_AGE_PARAMETER + "=" + maxAge));
        return query.add(BffEndpoints.RETURN_PARAMETER + "=" + encoded(pendingAction)).toString();
    }

    private static String encoded(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
