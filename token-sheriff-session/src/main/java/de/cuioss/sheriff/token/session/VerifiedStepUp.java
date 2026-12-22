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

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * What a step-up hands back to the consumer ({@code SESSION-8}): the pending action it supplied when the
 * step-up began, unchanged, and the authentication values the session holds now.
 * <p>
 * <strong>The consumer re-checks the action.</strong> The module neither parses nor interprets the pending
 * action; it only returns the text it was given, to the session it was given for. Whether that action is
 * still the one to perform — the document still at that revision, the user still entitled — and whether the
 * values here meet the consumer's own policy is the consumer's decision, taken on this result and not on
 * anything the browser sends with the return.
 * <p>
 * <strong>The values.</strong> {@link #acr()} and {@link #authTime()} satisfied the challenge of the step-up:
 * the ID token of the completed step-up was verified against it, or the session's stored values were, when
 * the session already satisfied it. {@link #amr()} is reported and was <em>not</em> checked: a challenge
 * carries {@code acr_values} and {@code max_age} only (RFC 9470), so a consumer whose policy names an
 * authentication method checks it here itself.
 * <p>
 * {@link #toString()} names no value: the pending action is the consumer's own and may be sensitive.
 *
 * @param pendingAction the opaque action the consumer supplied at the start, never {@code null}
 * @param acr           the authentication context class reference the session holds now, {@code null} when
 *                      it holds none
 * @param amr           the authentication methods references the session holds now, never {@code null},
 *                      may be empty; copied
 * @param authTime      the instant the issuer authenticated the subject, as the session holds it now,
 *                      {@code null} when it holds none
 * @since 1.0
 */
public record VerifiedStepUp(String pendingAction, @Nullable String acr, List<String> amr,
@Nullable Instant authTime) {

    /**
     * Rejects absent mandatory components and copies the list.
     *
     * @throws NullPointerException if {@code pendingAction} or {@code amr} is {@code null}
     */
    public VerifiedStepUp {
        Objects.requireNonNull(pendingAction, "pendingAction must not be null");
        amr = List.copyOf(Objects.requireNonNull(amr, "amr must not be null"));
    }

    static VerifiedStepUp of(String pendingAction, SessionRecord sessionRecord) {
        return new VerifiedStepUp(pendingAction, sessionRecord.acr(), sessionRecord.amr(),
                sessionRecord.authTime());
    }

    /**
     * @return a representation that carries neither the pending action nor a claim value
     */
    @Override
    public String toString() {
        return "VerifiedStepUp[values redacted]";
    }
}
