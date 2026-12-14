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
package de.cuioss.sheriff.token.client.pending;

import java.time.Duration;
import java.util.Objects;

/**
 * The validated bounds of a pending-authorization store ({@code CLIENT-37}).
 * <p>
 * Each of the three limits is configurable only inside the floor and ceiling {@code CLIENT-37} states;
 * the defaults are those of ADR-0033 Q3:
 * <table>
 *   <caption>Limits, defaults and allowed ranges</caption>
 *   <tr><th>Limit</th><th>Default</th><th>Floor</th><th>Ceiling</th></tr>
 *   <tr><td>{@code lifetime}</td><td>5 minutes</td><td>1 minute</td><td>15 minutes</td></tr>
 *   <tr><td>{@code maxPerSource}</td><td>256</td><td>1</td><td>10,000, and at most {@code maxTotal}</td></tr>
 *   <tr><td>{@code maxTotal}</td><td>10,000</td><td>100</td><td>100,000</td></tr>
 * </table>
 * A value outside its range, or a {@code maxPerSource} above {@code maxTotal}, is refused at
 * construction with an {@link IllegalArgumentException} naming the field and its allowed range. A value
 * is never clamped into range.
 *
 * @param lifetime     how long a pending login stays takeable after it was stored
 * @param maxPerSource the number of pending logins one source key may hold; at this bound the source's
 *                     own oldest entry is evicted
 * @param maxTotal     the number of pending logins the store holds in total; at this bound a new start of
 *                     a source below {@code maxPerSource} is refused and the started logins are kept
 * @since 1.0
 */
public record PendingAuthorizationLimits(Duration lifetime, int maxPerSource, int maxTotal) {

    /** The default lifetime of a pending login (ADR-0033 Q3). */
    public static final Duration DEFAULT_LIFETIME = Duration.ofMinutes(5);

    /** The shortest allowed lifetime. */
    public static final Duration MIN_LIFETIME = Duration.ofMinutes(1);

    /** The longest allowed lifetime. */
    public static final Duration MAX_LIFETIME = Duration.ofMinutes(15);

    /** The default number of pending logins per source key (ADR-0033 Q3). */
    public static final int DEFAULT_MAX_PER_SOURCE = 256;

    /** The smallest allowed per-source bound. */
    public static final int MIN_MAX_PER_SOURCE = 1;

    /** The largest allowed per-source bound. */
    public static final int MAX_MAX_PER_SOURCE = 10_000;

    /** The default total number of pending logins (ADR-0033 Q3). */
    public static final int DEFAULT_MAX_TOTAL = 10_000;

    /** The smallest allowed total bound. */
    public static final int MIN_MAX_TOTAL = 100;

    /** The largest allowed total bound. */
    public static final int MAX_MAX_TOTAL = 100_000;

    /**
     * Validates the limits.
     *
     * @throws NullPointerException     if {@code lifetime} is {@code null}
     * @throws IllegalArgumentException if a value lies outside its floor and ceiling, or if
     *                                  {@code maxPerSource} exceeds {@code maxTotal}
     */
    public PendingAuthorizationLimits {
        Objects.requireNonNull(lifetime, "lifetime must not be null");
        if (lifetime.compareTo(MIN_LIFETIME) < 0 || lifetime.compareTo(MAX_LIFETIME) > 0) {
            throw new IllegalArgumentException("lifetime must be between %s and %s, but was %s"
                    .formatted(MIN_LIFETIME, MAX_LIFETIME, lifetime));
        }
        if (maxPerSource < MIN_MAX_PER_SOURCE || maxPerSource > MAX_MAX_PER_SOURCE) {
            throw new IllegalArgumentException("maxPerSource must be between %s and %s, but was %s"
                    .formatted(MIN_MAX_PER_SOURCE, MAX_MAX_PER_SOURCE, maxPerSource));
        }
        if (maxTotal < MIN_MAX_TOTAL || maxTotal > MAX_MAX_TOTAL) {
            throw new IllegalArgumentException("maxTotal must be between %s and %s, but was %s"
                    .formatted(MIN_MAX_TOTAL, MAX_MAX_TOTAL, maxTotal));
        }
        if (maxPerSource > maxTotal) {
            throw new IllegalArgumentException("maxPerSource must not exceed maxTotal (%s), but was %s"
                    .formatted(maxTotal, maxPerSource));
        }
    }

    /**
     * @return the ADR-0033 Q3 defaults: 5 minutes, 256 per source, 10,000 in total
     */
    public static PendingAuthorizationLimits defaults() {
        return new PendingAuthorizationLimits(DEFAULT_LIFETIME, DEFAULT_MAX_PER_SOURCE, DEFAULT_MAX_TOTAL);
    }
}
