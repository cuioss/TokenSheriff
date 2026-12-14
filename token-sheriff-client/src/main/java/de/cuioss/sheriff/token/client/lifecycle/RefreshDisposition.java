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
package de.cuioss.sheriff.token.client.lifecycle;

import de.cuioss.sheriff.token.client.flow.RefreshFailureClassification;
import de.cuioss.sheriff.token.client.flow.RefreshRedemption;
import de.cuioss.sheriff.token.client.internal.ClientLogMessages;
import de.cuioss.tools.logging.LogRecord;
import org.jspecify.annotations.Nullable;

import java.util.Objects;
import java.util.Optional;

/**
 * The published refresh disposition table: what a refused or unwritable refresh means for the session,
 * for the presented refresh token and for its successor.
 * <p>
 * One row answers four questions at once: whether the session is {@linkplain SessionFate kept or ended},
 * which token is {@linkplain RevocationTarget revoked} at the authorization server (best effort, RFC 7009),
 * which refresh token is still live after the event, and what is {@linkplain LogLevel logged}. A row is
 * selected by one of two inputs:
 * <ul>
 *   <li>{@link #dispose(RefreshFailureClassification)} — the token exchange was refused, as
 *       {@link de.cuioss.sheriff.token.client.flow.RefreshFlow#classify(Throwable)} decides it;</li>
 *   <li>{@link #dispose(WriteOutcome)} — the exchange succeeded, but its result could not be written to
 *       the session.</li>
 * </ul>
 * The rows:
 * <table>
 *   <caption>Refresh disposition rows</caption>
 *   <tr><th>Input</th><th>Session</th><th>Revoke</th><th>Surviving token</th><th>Log</th></tr>
 *   <tr><td>{@code PRE_REDEMPTION}</td><td>kept</td><td>none</td><td>presented</td><td>DEBUG</td></tr>
 *   <tr><td>{@code SCOPE_REFUSED}</td><td>kept</td><td>none</td><td>presented</td><td>DEBUG</td></tr>
 *   <tr><td>{@code CREDENTIAL_REJECTED}</td><td>ended</td><td>none</td><td>none</td>
 *       <td>WARN {@code TokenSheriffClient-114}</td></tr>
 *   <tr><td>{@code REDEEMED}, rotated</td><td>ended</td><td>successor</td><td>successor</td>
 *       <td>WARN {@code TokenSheriffClient-112}</td></tr>
 *   <tr><td>{@code REDEEMED}, rotation unknown</td><td>ended</td><td>none</td><td>none</td>
 *       <td>WARN {@code TokenSheriffClient-113}</td></tr>
 *   <tr><td>{@code REDEEMED}, not rotated</td><td>kept</td><td>none</td><td>presented</td><td>none</td></tr>
 *   <tr><td>persist failed, rotated</td><td>ended</td><td>successor</td><td>successor</td>
 *       <td>WARN {@code TokenSheriffClient-118}</td></tr>
 *   <tr><td>persist failed, not rotated</td><td>kept</td><td>none</td><td>presented</td><td>DEBUG</td></tr>
 *   <tr><td>session already terminated, rotated</td><td>ended</td><td>successor</td><td>successor</td>
 *       <td>DEBUG</td></tr>
 *   <tr><td>session already terminated, not rotated</td><td>ended</td><td>presented</td><td>presented</td>
 *       <td>DEBUG</td></tr>
 * </table>
 * The surviving token is the refresh token that is still live at the authorization server before any
 * revocation the row asks for; an ended session whose surviving token is also its revocation target is
 * therefore one that leaves no live token behind once that revocation succeeds. The {@code REDEEMED} rows
 * take their surviving token from {@link RefreshRedemption#survivingRefreshToken(String)}, so that answer
 * has one home.
 * <p>
 * <strong>A deliberate difference from API Sheriff.</strong> API Sheriff ends the session and revokes the
 * presented token on a redemption that did not burn it (ADR-0046). This table does not adopt that: a
 * redemption that did not rotate leaves the presented token demonstrably usable, so the session is kept
 * and nothing is revoked (ADR-0010).
 * <p>
 * The dispatch over {@link RefreshFailureClassification.Kind} is an exhaustive switch expression: a
 * further constant fails to compile here, and a separately compiled constant fails at run time with a
 * {@link MatchException} instead of falling through to a session-preserving default.
 * <p>
 * Instances are immutable and thread-safe. No token value is ever rendered: {@link #toString()} shows only
 * whether a successor is known, like {@link RefreshRedemption#toString()}, and no log record of the table
 * carries a token.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://www.rfc-editor.org/rfc/rfc7009">RFC 7009 - OAuth 2.0 Token Revocation</a>
 */
public final class RefreshDisposition {

    /**
     * Whether the session survives the event.
     *
     * @since 1.0
     */
    public enum SessionFate {

        /** The session keeps the bundle it holds; nothing is cleared. */
        KEPT,

        /** The session is cleared fail-closed, together with its rotation family. */
        ENDED
    }

    /**
     * Which refresh token is revoked at the authorization server, best effort.
     *
     * @since 1.0
     */
    public enum RevocationTarget {

        /** No revocation is attempted. */
        NONE,

        /** The refresh token the exchange presented is revoked. */
        PRESENTED,

        /** The successor the authorization server issued on the exchange is revoked. */
        SUCCESSOR
    }

    /**
     * At which level the event is logged.
     *
     * @since 1.0
     */
    public enum LogLevel {

        /** Nothing is logged. */
        NONE,

        /** A diagnostic {@code DEBUG} line without a catalogued record. */
        DEBUG,

        /** The catalogued {@code WARN} record returned by {@link #logRecord()}. */
        WARN
    }

    /**
     * Which refresh token survives the event. Private: callers resolve the concrete value through
     * {@link #survivingRefreshToken(String)}.
     */
    private enum Survivor {
        NONE, PRESENTED, SUCCESSOR, PER_REDEMPTION
    }

    /**
     * The outcome of writing a successful exchange's result to the session.
     * <p>
     * A non-{@code null} {@code rotatedSuccessor} means the authorization server rotated the refresh token
     * and issued that successor; {@code null} means it did not rotate.
     *
     * @param kind             what happened to the write; never {@code null}
     * @param rotatedSuccessor the successor the authorization server issued, or {@code null} when it did not
     *                         rotate; never blank
     * @since 1.0
     */
    public record WriteOutcome(Kind kind, @Nullable String rotatedSuccessor) {

        /**
         * What happened to the write.
         *
         * @since 1.0
         */
        public enum Kind {

            /** Saving the refreshed bundle failed with an unchecked exception. */
            PERSIST_FAILED,

            /** The session was removed while the exchange was in flight, so there was nothing to write to. */
            SESSION_TERMINATED
        }

        /**
         * @throws NullPointerException     when {@code kind} is {@code null}
         * @throws IllegalArgumentException when {@code rotatedSuccessor} is blank
         */
        public WriteOutcome {
            Objects.requireNonNull(kind, "kind must not be null");
            if (rotatedSuccessor != null && rotatedSuccessor.isBlank()) {
                throw new IllegalArgumentException("rotatedSuccessor must not be blank");
            }
        }

        /**
         * @param rotatedSuccessor the successor the authorization server issued, or {@code null} when it did
         *                         not rotate; must not be blank
         * @return the outcome of a save that failed with an unchecked exception
         * @throws IllegalArgumentException when {@code rotatedSuccessor} is blank
         */
        public static WriteOutcome persistFailed(@Nullable String rotatedSuccessor) {
            return new WriteOutcome(Kind.PERSIST_FAILED, rotatedSuccessor);
        }

        /**
         * @param rotatedSuccessor the successor the authorization server issued, or {@code null} when it did
         *                         not rotate; must not be blank
         * @return the outcome of a write that found the session already removed
         * @throws IllegalArgumentException when {@code rotatedSuccessor} is blank
         */
        public static WriteOutcome sessionTerminated(@Nullable String rotatedSuccessor) {
            return new WriteOutcome(Kind.SESSION_TERMINATED, rotatedSuccessor);
        }

        /**
         * Renders the outcome without the successor's value, which is a live credential.
         *
         * @return a redacted string representation carrying no token material
         */
        @Override
        public String toString() {
            return "WriteOutcome[kind=" + kind + ", rotatedSuccessor="
                    + (rotatedSuccessor == null ? "null" : "<redacted>") + "]";
        }
    }

    private final SessionFate sessionFate;
    private final RevocationTarget revocationTarget;
    private final LogLevel logLevel;
    private final @Nullable LogRecord logRecord;
    private final @Nullable String successor;
    private final Survivor survivor;
    private final @Nullable RefreshRedemption redemption;

    @SuppressWarnings("java:S107") // one private constructor carrying every column of a table row
    private RefreshDisposition(SessionFate sessionFate, RevocationTarget revocationTarget, LogLevel logLevel,
            @Nullable LogRecord logRecord, @Nullable String successor, Survivor survivor,
            @Nullable RefreshRedemption redemption) {
        this.sessionFate = sessionFate;
        this.revocationTarget = revocationTarget;
        this.logLevel = logLevel;
        this.logRecord = logRecord;
        this.successor = successor;
        this.survivor = survivor;
        this.redemption = redemption;
    }

    /**
     * Selects the row for a refused token exchange.
     *
     * @param classification the classification of the refusal; must not be {@code null}
     * @return the disposition the refusal owes the session
     * @throws NullPointerException when {@code classification} is {@code null}
     */
    public static RefreshDisposition dispose(RefreshFailureClassification classification) {
        Objects.requireNonNull(classification, "classification must not be null");
        return switch (classification.kind()) {
            case PRE_REDEMPTION, SCOPE_REFUSED -> new RefreshDisposition(SessionFate.KEPT,
                    RevocationTarget.NONE, LogLevel.DEBUG, null, null, Survivor.PRESENTED, null);
            case CREDENTIAL_REJECTED -> new RefreshDisposition(SessionFate.ENDED, RevocationTarget.NONE,
                    LogLevel.WARN, ClientLogMessages.WARN.REFRESH_CREDENTIAL_REJECTED_QUARANTINE, null,
                    Survivor.NONE, null);
            case REDEEMED -> disposeRedeemed(Objects.requireNonNull(classification.redemption(),
                    "a REDEEMED classification carries the redemption it was raised under"));
        };
    }

    private static RefreshDisposition disposeRedeemed(RefreshRedemption redemption) {
        String rotated = redemption.rotatedRefreshToken();
        if (rotated != null) {
            return new RefreshDisposition(SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE, rotated, Survivor.PER_REDEMPTION,
                    redemption);
        }
        if (!redemption.rotationKnown()) {
            return new RefreshDisposition(SessionFate.ENDED, RevocationTarget.NONE, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE, null,
                    Survivor.PER_REDEMPTION, redemption);
        }
        return new RefreshDisposition(SessionFate.KEPT, RevocationTarget.NONE, LogLevel.NONE, null, null,
                Survivor.PER_REDEMPTION, redemption);
    }

    /**
     * Selects the row for a successful exchange whose result could not be written to the session.
     *
     * @param outcome what happened to the write; must not be {@code null}
     * @return the disposition the unwritten result owes the session
     * @throws NullPointerException when {@code outcome} is {@code null}
     */
    public static RefreshDisposition dispose(WriteOutcome outcome) {
        Objects.requireNonNull(outcome, "outcome must not be null");
        String rotated = outcome.rotatedSuccessor();
        return switch (outcome.kind()) {
            case PERSIST_FAILED -> rotated != null
                    ? new RefreshDisposition(SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE, rotated, Survivor.SUCCESSOR,
                    null)
                    : new RefreshDisposition(SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, null,
                    Survivor.PRESENTED, null);
            case SESSION_TERMINATED -> rotated != null
                    ? new RefreshDisposition(SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.DEBUG, null,
                    rotated, Survivor.SUCCESSOR, null)
                    : new RefreshDisposition(SessionFate.ENDED, RevocationTarget.PRESENTED, LogLevel.DEBUG, null,
                    null, Survivor.PRESENTED, null);
        };
    }

    /**
     * @return whether the session is kept or ended; never {@code null}
     */
    public SessionFate sessionFate() {
        return sessionFate;
    }

    /**
     * @return which token is revoked; never {@code null}. Resolve the concrete value through
     *         {@link #tokenToRevoke(String)}
     */
    public RevocationTarget revocationTarget() {
        return revocationTarget;
    }

    /**
     * @return at which level the event is logged; never {@code null}
     */
    public LogLevel logLevel() {
        return logLevel;
    }

    /**
     * @return the catalogued record logged at {@code WARN}, present exactly when {@link #logLevel()} is
     *         {@link LogLevel#WARN}
     */
    public Optional<LogRecord> logRecord() {
        return Optional.ofNullable(logRecord);
    }

    /**
     * @return the successor the authorization server issued, present exactly when the row knows one
     */
    public Optional<String> successor() {
        return Optional.ofNullable(successor);
    }

    /**
     * Resolves the token to revoke for the refresh token the exchange presented.
     *
     * @param presented the refresh token the exchange presented; must not be {@code null} or blank
     * @return the token to revoke, or {@link Optional#empty()} when the row revokes nothing
     * @throws NullPointerException     when {@code presented} is {@code null}
     * @throws IllegalArgumentException when {@code presented} is blank
     */
    public Optional<String> tokenToRevoke(String presented) {
        requirePresented(presented);
        return switch (revocationTarget) {
            case NONE -> Optional.empty();
            case PRESENTED -> Optional.of(presented);
            case SUCCESSOR -> successor();
        };
    }

    /**
     * Resolves the refresh token that is still live at the authorization server after the event, before any
     * revocation the row asks for.
     *
     * @param presented the refresh token the exchange presented; must not be {@code null} or blank
     * @return the surviving refresh token, or {@link Optional#empty()} when none survives
     * @throws NullPointerException     when {@code presented} is {@code null}
     * @throws IllegalArgumentException when {@code presented} is blank
     */
    public Optional<String> survivingRefreshToken(String presented) {
        requirePresented(presented);
        return switch (survivor) {
            case NONE -> Optional.empty();
            case PRESENTED -> Optional.of(presented);
            case SUCCESSOR -> successor();
            case PER_REDEMPTION -> Objects.requireNonNull(redemption, "a redemption row carries its redemption")
                    .survivingRefreshToken(presented);
        };
    }

    private static void requirePresented(String presented) {
        Objects.requireNonNull(presented, "presented must not be null");
        if (presented.isBlank()) {
            throw new IllegalArgumentException("presented must not be blank");
        }
    }

    /**
     * Renders the row without exposing token material: only whether a successor is known is shown.
     *
     * @return a redacted string representation carrying no token material
     */
    @Override
    public String toString() {
        return "RefreshDisposition[sessionFate=" + sessionFate
                + ", revocationTarget=" + revocationTarget
                + ", logLevel=" + logLevel
                + ", logRecord=" + (logRecord == null ? "null" : logRecord.resolveIdentifierString())
                + ", successor=" + (successor == null ? "null" : "<redacted>") + "]";
    }
}
