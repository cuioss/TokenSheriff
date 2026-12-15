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
import java.time.Instant;

/**
 * The validated limits of the session layer ({@code SESSION-1}, {@code SESSION-2}).
 * <p>
 * Every limit is configurable; a limit left unset on the {@link #builder() builder} takes its ADR-0033
 * Q4 default:
 * <table>
 *   <caption>Limits and defaults</caption>
 *   <tr><th>Limit</th><th>Default</th><th>Meaning</th></tr>
 *   <tr><td>{@code lifetime}</td><td>1 hour</td><td>absolute deadline after creation, never
 *       extended</td></tr>
 *   <tr><td>{@code idleTimeout}</td><td>30 minutes</td><td>deadline after the last recorded access</td></tr>
 *   <tr><td>{@code maxSessions}</td><td>10,000</td><td>live sessions the process holds; at this bound a
 *       new session is refused</td></tr>
 *   <tr><td>{@code maxSessionsPerSubject}</td><td>10</td><td>live sessions one subject holds; at this
 *       bound a new session of the subject ends its oldest one</td></tr>
 * </table>
 * A non-positive value, a duration longer than {@link #MAX_DURATION}, or an idle timeout longer than the
 * lifetime, is refused at construction with an {@link IllegalArgumentException} naming the limit. A value is
 * never clamped. Every accepted duration yields a session deadline at any instant: a deadline that the
 * duration would carry past {@link Instant#MAX} is held at {@link Instant#MAX}, so no accepted lifetime or
 * idle timeout makes a creation fail.
 * <p>
 * Instances are immutable and thread-safe.
 *
 * @since 1.0
 */
@Getter
@EqualsAndHashCode
@ToString
public final class SessionConfiguration {

    /** The default absolute lifetime of a session (ADR-0033 Q4). */
    public static final Duration DEFAULT_LIFETIME = Duration.ofHours(1);

    /** The default idle timeout of a session (ADR-0033 Q4). */
    public static final Duration DEFAULT_IDLE_TIMEOUT = Duration.ofMinutes(30);

    /** The default number of live sessions the process holds (ADR-0033 Q4). */
    public static final int DEFAULT_MAX_SESSIONS = 10_000;

    /** The default number of live sessions one subject holds (ADR-0033 Q4). */
    public static final int DEFAULT_MAX_SESSIONS_PER_SUBJECT = 10;

    /**
     * The longest lifetime or idle timeout accepted: the span from the epoch to {@link Instant#MAX}. A longer
     * duration is refused at construction. An accepted duration whose deadline would lie past
     * {@link Instant#MAX} — as this one does for every instant after the epoch — gives the session the
     * deadline {@link Instant#MAX} instead, so its creation never fails.
     */
    public static final Duration MAX_DURATION = Duration.between(Instant.EPOCH, Instant.MAX);

    /** How long a session lives after its creation, whatever its activity. */
    private final Duration lifetime;

    /** How long a session lives after its last recorded access. */
    private final Duration idleTimeout;

    /** How many live sessions the process holds before a new one is refused. */
    private final int maxSessions;

    /** How many live sessions one subject holds before a new one ends the subject's oldest. */
    private final int maxSessionsPerSubject;

    /**
     * Applies the defaults to unset limits and validates the result.
     *
     * @param lifetime              the absolute lifetime, {@code null} for {@link #DEFAULT_LIFETIME}
     * @param idleTimeout           the idle timeout, {@code null} for {@link #DEFAULT_IDLE_TIMEOUT}
     * @param maxSessions           the total bound, {@code null} for {@link #DEFAULT_MAX_SESSIONS}
     * @param maxSessionsPerSubject the per-subject bound, {@code null} for
     *                              {@link #DEFAULT_MAX_SESSIONS_PER_SUBJECT}
     * @throws IllegalArgumentException if a limit is not positive, if a duration exceeds
     *                                  {@link #MAX_DURATION}, or if the idle timeout exceeds the lifetime
     */
    @Builder
    private SessionConfiguration(@Nullable Duration lifetime, @Nullable Duration idleTimeout,
            @Nullable Integer maxSessions, @Nullable Integer maxSessionsPerSubject) {
        this.lifetime = requireRepresentable(lifetime == null ? DEFAULT_LIFETIME : lifetime, "lifetime");
        this.idleTimeout = requireRepresentable(idleTimeout == null ? DEFAULT_IDLE_TIMEOUT : idleTimeout,
                "idleTimeout");
        this.maxSessions = requirePositive(maxSessions == null ? DEFAULT_MAX_SESSIONS : maxSessions,
                "maxSessions");
        this.maxSessionsPerSubject = requirePositive(
                maxSessionsPerSubject == null ? DEFAULT_MAX_SESSIONS_PER_SUBJECT : maxSessionsPerSubject,
                "maxSessionsPerSubject");
        if (this.idleTimeout.compareTo(this.lifetime) > 0) {
            throw new IllegalArgumentException("idleTimeout must not exceed lifetime (%s), but was %s"
                    .formatted(this.lifetime, this.idleTimeout));
        }
    }

    /**
     * @return the configuration with every ADR-0033 Q4 default: 1 hour lifetime, 30 minutes idle timeout,
     *         10,000 sessions in total and 10 per subject
     */
    public static SessionConfiguration defaults() {
        return builder().build();
    }

    private static Duration requireRepresentable(Duration value, String name) {
        if (value.isZero() || value.isNegative()) {
            throw new IllegalArgumentException(name + " must be positive, but was " + value);
        }
        if (value.compareTo(MAX_DURATION) > 0) {
            throw new IllegalArgumentException("%s must not exceed %s, but was %s".formatted(name, MAX_DURATION,
                    value));
        }
        return value;
    }

    private static int requirePositive(int value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive, but was " + value);
        }
        return value;
    }
}
