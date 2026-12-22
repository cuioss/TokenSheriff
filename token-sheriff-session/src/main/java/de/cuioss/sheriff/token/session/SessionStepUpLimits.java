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

import lombok.Builder;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;
import org.jspecify.annotations.Nullable;

import java.time.Duration;

/**
 * The validated limits of step-up transactions ({@code SESSION-8}).
 * <p>
 * A step-up transaction is bounded like a pending login (the client engine's {@code CLIENT-37}): it lives
 * for minutes, and a limit is configurable only inside a fixed range. A limit left unset on the
 * {@link #builder() builder} takes its default:
 * <table>
 *   <caption>Limits, defaults and ranges</caption>
 *   <tr><th>Limit</th><th>Default</th><th>Range</th><th>Meaning</th></tr>
 *   <tr><td>{@code lifetime}</td><td>5 minutes</td><td>1 to 15 minutes</td><td>how long a started step-up
 *       can be completed</td></tr>
 *   <tr><td>{@code maxTransactions}</td><td>10,000</td><td>1 to 100,000</td><td>started step-ups held in
 *       total; at this bound a new one is refused</td></tr>
 *   <tr><td>{@code maxTransactionsPerSubject}</td><td>4</td><td>1 to {@code maxTransactions}</td>
 *       <td>started step-ups one end-user holds, over all of that user's sessions; at this bound a new one drops
 *       that user's oldest</td></tr>
 *   <tr><td>{@code maxPendingActionLength}</td><td>2,048</td><td>1 to 65,536</td><td>the longest pending
 *       action accepted, in {@code char} units</td></tr>
 * </table>
 * A value outside its range is refused at construction with an {@link IllegalArgumentException} naming the
 * limit; no value is clamped. The total bound times the longest pending action bounds what the started
 * step-ups can hold in memory.
 * <p>
 * Instances are immutable and thread-safe.
 *
 * @since 1.0
 */
@Getter
@EqualsAndHashCode
@ToString
public final class SessionStepUpLimits {

    /** The default lifetime of a step-up transaction: that of a pending login. */
    public static final Duration DEFAULT_LIFETIME = Duration.ofMinutes(5);

    /** The shortest lifetime accepted. */
    public static final Duration MIN_LIFETIME = Duration.ofMinutes(1);

    /** The longest lifetime accepted. */
    public static final Duration MAX_LIFETIME = Duration.ofMinutes(15);

    /** The default number of step-up transactions held in total. */
    public static final int DEFAULT_MAX_TRANSACTIONS = 10_000;

    /** The largest total bound accepted. */
    public static final int MAX_TRANSACTIONS_CEILING = 100_000;

    /** The default number of step-up transactions one end-user holds. */
    public static final int DEFAULT_MAX_TRANSACTIONS_PER_SUBJECT = 4;

    /** The default longest pending action, in {@code char} units. */
    public static final int DEFAULT_MAX_PENDING_ACTION_LENGTH = 2_048;

    /** The largest pending-action bound accepted, in {@code char} units. */
    public static final int MAX_PENDING_ACTION_LENGTH_CEILING = 65_536;

    /** How long a started step-up can be completed. */
    private final Duration lifetime;

    /** How many started step-ups are held in total before a new one is refused. */
    private final int maxTransactions;

    /** How many started step-ups one end-user holds, over all sessions, before a new one drops the oldest. */
    private final int maxTransactionsPerSubject;

    /** The longest pending action accepted, in {@code char} units. */
    private final int maxPendingActionLength;

    /**
     * Applies the defaults to unset limits and validates the result.
     *
     * @param lifetime                  the transaction lifetime, {@code null} for {@link #DEFAULT_LIFETIME}
     * @param maxTransactions           the total bound, {@code null} for {@link #DEFAULT_MAX_TRANSACTIONS}
     * @param maxTransactionsPerSubject the bound per end-user, {@code null} for
     *                                  {@link #DEFAULT_MAX_TRANSACTIONS_PER_SUBJECT}, or for the total bound
     *                                  when that is smaller
     * @param maxPendingActionLength    the pending-action bound, {@code null} for
     *                                  {@link #DEFAULT_MAX_PENDING_ACTION_LENGTH}
     * @throws IllegalArgumentException if a limit lies outside its range
     */
    @Builder
    private SessionStepUpLimits(@Nullable Duration lifetime, @Nullable Integer maxTransactions,
            @Nullable Integer maxTransactionsPerSubject, @Nullable Integer maxPendingActionLength) {
        this.lifetime = lifetime == null ? DEFAULT_LIFETIME : lifetime;
        if (this.lifetime.compareTo(MIN_LIFETIME) < 0 || this.lifetime.compareTo(MAX_LIFETIME) > 0) {
            throw new IllegalArgumentException("lifetime must lie between %s and %s, but was %s"
                    .formatted(MIN_LIFETIME, MAX_LIFETIME, this.lifetime));
        }
        this.maxTransactions = requireInRange(
                maxTransactions == null ? DEFAULT_MAX_TRANSACTIONS : maxTransactions,
                MAX_TRANSACTIONS_CEILING, "maxTransactions");
        this.maxTransactionsPerSubject = requireInRange(
                maxTransactionsPerSubject == null
                        ? Math.min(DEFAULT_MAX_TRANSACTIONS_PER_SUBJECT, this.maxTransactions)
                        : maxTransactionsPerSubject,
                this.maxTransactions, "maxTransactionsPerSubject");
        this.maxPendingActionLength = requireInRange(
                maxPendingActionLength == null ? DEFAULT_MAX_PENDING_ACTION_LENGTH : maxPendingActionLength,
                MAX_PENDING_ACTION_LENGTH_CEILING, "maxPendingActionLength");
    }

    /**
     * @return the limits with every default: 5 minutes, 10,000 transactions in total, 4 per end-user and a
     *         pending action of at most 2,048 {@code char} units
     */
    public static SessionStepUpLimits defaults() {
        return builder().build();
    }

    private static int requireInRange(int value, int ceiling, String name) {
        if (value < 1 || value > ceiling) {
            throw new IllegalArgumentException("%s must lie between 1 and %s, but was %s"
                    .formatted(name, ceiling, value));
        }
        return value;
    }
}
