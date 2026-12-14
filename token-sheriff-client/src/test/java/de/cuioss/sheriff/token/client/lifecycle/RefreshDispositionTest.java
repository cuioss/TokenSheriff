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
import de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition.LogLevel;
import de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition.RevocationTarget;
import de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition.SessionFate;
import de.cuioss.sheriff.token.client.lifecycle.RefreshDisposition.WriteOutcome;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.tools.logging.LogRecord;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins every row of the published refresh disposition table: session fate, revocation
 * target, the concrete token to revoke and the concrete surviving refresh token for a presented token, and
 * the log level and record.
 * <p>
 * <strong>No runtime test exists for an unknown {@link RefreshFailureClassification.Kind}.</strong> The
 * enum cannot gain a constant inside a test, so a further kind is unreachable through the public API. The
 * dispatch is an exhaustive switch expression instead, which turns that edge into a compile error (and a
 * {@link MatchException} for a separately compiled constant); the operator accepted this compile-time guard
 * in place of a runtime test, as {@code RefreshInFlightFailureTest} documents for its unreachable branch.
 */
@EnableGeneratorController
@DisplayName("RefreshDisposition published refresh disposition table")
class RefreshDispositionTest {

    private String presented;
    private String successor;

    @BeforeEach
    void setUp() {
        // Disjoint length ranges keep the two generated tokens distinct.
        presented = Generators.letterStrings(20, 30).next();
        successor = Generators.letterStrings(31, 40).next();
    }

    @Nested
    @DisplayName("Refused exchange rows")
    class RefusedExchange {

        @Test
        @DisplayName("PRE_REDEMPTION keeps the session, revokes nothing and keeps the presented token")
        void preRedemption() {
            assertRow(RefreshDisposition.dispose(RefreshFailureClassification.preRedemption()),
                    SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, null, presented);
        }

        @Test
        @DisplayName("SCOPE_REFUSED keeps the session, revokes nothing and keeps the presented token")
        void scopeRefused() {
            assertRow(RefreshDisposition.dispose(RefreshFailureClassification.scopeRefused()),
                    SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, null, presented);
        }

        @Test
        @DisplayName("CREDENTIAL_REJECTED ends the session, revokes nothing and leaves no live token")
        void credentialRejected() {
            assertRow(RefreshDisposition.dispose(RefreshFailureClassification.credentialRejected()),
                    SessionFate.ENDED, RevocationTarget.NONE, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_CREDENTIAL_REJECTED_QUARANTINE, null, null);
        }

        @Test
        @DisplayName("REDEEMED and rotated ends the session and revokes the surviving successor")
        void redeemedRotated() {
            var disposition = RefreshDisposition.dispose(
                    RefreshFailureClassification.redeemed(RefreshRedemption.rotated(successor)));

            assertRow(disposition, SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE, successor, successor);
            assertEquals(Optional.of(successor), disposition.successor(), "the known successor is carried");
        }

        @Test
        @DisplayName("REDEEMED with rotation unknown ends the session, revokes nothing and leaves no live token")
        void redeemedRotationUnknown() {
            assertRow(RefreshDisposition.dispose(
                            RefreshFailureClassification.redeemed(RefreshRedemption.rotationUnknown())),
                    SessionFate.ENDED, RevocationTarget.NONE, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE, null, null);
        }

        @Test
        @DisplayName("REDEEMED and not rotated keeps the session, logs nothing and keeps the presented token")
        void redeemedNotRotated() {
            assertRow(RefreshDisposition.dispose(
                            RefreshFailureClassification.redeemed(RefreshRedemption.notRotated())),
                    SessionFate.KEPT, RevocationTarget.NONE, LogLevel.NONE, null, null, presented);
        }
    }

    @Nested
    @DisplayName("Write outcome rows")
    class WriteOutcomes {

        @Test
        @DisplayName("Persist failed after a rotation ends the session and revokes the successor with WARN 118")
        void persistFailedRotated() {
            assertRow(RefreshDisposition.dispose(WriteOutcome.persistFailed(successor)),
                    SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.WARN,
                    ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE, successor, successor);
        }

        @Test
        @DisplayName("Persist failed without a rotation keeps the session and revokes nothing")
        void persistFailedNotRotated() {
            assertRow(RefreshDisposition.dispose(WriteOutcome.persistFailed(null)),
                    SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, null, presented);
        }

        @Test
        @DisplayName("Session already terminated after a rotation ends it and revokes the successor")
        void sessionTerminatedRotated() {
            assertRow(RefreshDisposition.dispose(WriteOutcome.sessionTerminated(successor)),
                    SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.DEBUG, null, successor, successor);
        }

        @Test
        @DisplayName("Session already terminated without a rotation ends it and revokes the presented token")
        void sessionTerminatedNotRotated() {
            assertRow(RefreshDisposition.dispose(WriteOutcome.sessionTerminated(null)),
                    SessionFate.ENDED, RevocationTarget.PRESENTED, LogLevel.DEBUG, null, presented, presented);
        }

        @Test
        @DisplayName("Should carry no successor on a write outcome without a rotation")
        void shouldCarryNoSuccessorWithoutRotation() {
            assertAll("not rotated",
                    () -> assertNull(WriteOutcome.persistFailed(null).rotatedSuccessor()),
                    () -> assertTrue(RefreshDisposition.dispose(WriteOutcome.sessionTerminated(null))
                            .successor().isEmpty(), "no successor is invented for a non-rotating exchange"));
        }
    }

    @Nested
    @DisplayName("Guards and rendering")
    class Guards {

        @Test
        @DisplayName("Should reject a null input on both entry points")
        void shouldRejectNullInput() {
            assertAll("null input",
                    () -> assertThrows(NullPointerException.class,
                            () -> RefreshDisposition.dispose((RefreshFailureClassification) null)),
                    () -> assertThrows(NullPointerException.class,
                            () -> RefreshDisposition.dispose((WriteOutcome) null)),
                    () -> assertThrows(NullPointerException.class, () -> new WriteOutcome(null, successor)));
        }

        @Test
        @DisplayName("Should reject a blank successor on both write-outcome factories")
        void shouldRejectBlankSuccessor() {
            assertAll("blank successor",
                    () -> assertThrows(IllegalArgumentException.class, () -> WriteOutcome.persistFailed("  ")),
                    () -> assertThrows(IllegalArgumentException.class, () -> WriteOutcome.sessionTerminated("")));
        }

        @Test
        @DisplayName("Should reject a null or blank presented token on both resolvers")
        void shouldRejectUnusablePresentedToken() {
            var disposition = RefreshDisposition.dispose(RefreshFailureClassification.preRedemption());

            assertAll("presented token",
                    () -> assertThrows(NullPointerException.class, () -> disposition.tokenToRevoke(null)),
                    () -> assertThrows(IllegalArgumentException.class, () -> disposition.tokenToRevoke(" ")),
                    () -> assertThrows(NullPointerException.class, () -> disposition.survivingRefreshToken(null)),
                    () -> assertThrows(IllegalArgumentException.class,
                            () -> disposition.survivingRefreshToken("")));
        }

        @Test
        @DisplayName("Should never render a token value in toString")
        void shouldRedactTokensInToString() {
            String rendered = RefreshDisposition.dispose(WriteOutcome.persistFailed(successor)).toString();
            String outcome = WriteOutcome.sessionTerminated(successor).toString();

            assertAll("redaction",
                    () -> assertFalse(rendered.contains(successor), "the disposition must not leak the successor"),
                    () -> assertTrue(rendered.contains("<redacted>"), "the successor's presence stays visible"),
                    () -> assertTrue(rendered.contains("TokenSheriffClient-118"), "the record is identified"),
                    () -> assertFalse(outcome.contains(successor), "the write outcome must not leak the successor"),
                    () -> assertTrue(outcome.contains("<redacted>"), "the successor's presence stays visible"),
                    () -> assertTrue(WriteOutcome.persistFailed(null).toString().contains("rotatedSuccessor=null"),
                            "an absent successor renders as absent"));
        }
    }

    private void assertRow(RefreshDisposition disposition, SessionFate fate, RevocationTarget target,
            LogLevel level, @Nullable LogRecord logRecord, @Nullable String expectedRevoke,
            @Nullable String expectedSurviving) {
        assertAll(disposition.toString(),
                () -> assertEquals(fate, disposition.sessionFate(), "session fate"),
                () -> assertEquals(target, disposition.revocationTarget(), "revocation target"),
                () -> assertEquals(level, disposition.logLevel(), "log level"),
                () -> assertEquals(Optional.ofNullable(logRecord), disposition.logRecord(), "log record"),
                () -> assertEquals(Optional.ofNullable(expectedRevoke), disposition.tokenToRevoke(presented),
                        "token to revoke"),
                () -> assertEquals(Optional.ofNullable(expectedSurviving),
                        disposition.survivingRefreshToken(presented), "surviving refresh token"));
    }
}
