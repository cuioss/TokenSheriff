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
import org.junit.jupiter.api.Named;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Stream;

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
 * in place of a runtime test.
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

    /** Which generated token a row expects, resolved against the tokens of the current case. */
    enum Token {
        NONE, PRESENTED, SUCCESSOR
    }

    /**
     * Every row of the table. The input is a function of the generated successor, so a row that names a
     * successor is built with the one this case generated.
     */
    static Stream<Arguments> rows() {
        return Stream.of(
                row("PRE_REDEMPTION keeps the session, revokes nothing and keeps the presented token",
                        s -> RefreshDisposition.dispose(RefreshFailureClassification.preRedemption()),
                        SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, Token.NONE, Token.PRESENTED),
                row("SCOPE_REFUSED keeps the session, revokes nothing and keeps the presented token",
                        s -> RefreshDisposition.dispose(RefreshFailureClassification.scopeRefused()),
                        SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, Token.NONE, Token.PRESENTED),
                row("CREDENTIAL_REJECTED ends the session, revokes nothing and leaves no live token",
                        s -> RefreshDisposition.dispose(RefreshFailureClassification.credentialRejected()),
                        SessionFate.ENDED, RevocationTarget.NONE, LogLevel.WARN,
                        ClientLogMessages.WARN.REFRESH_CREDENTIAL_REJECTED_QUARANTINE, Token.NONE, Token.NONE),
                row("REDEEMED and rotated ends the session and revokes the surviving successor",
                        s -> RefreshDisposition.dispose(
                                RefreshFailureClassification.redeemed(RefreshRedemption.rotated(s))),
                        SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.WARN,
                        ClientLogMessages.WARN.REFRESH_IDENTITY_REJECTED_QUARANTINE, Token.SUCCESSOR, Token.SUCCESSOR),
                row("REDEEMED with rotation unknown ends the session, revokes nothing and leaves no live token",
                        s -> RefreshDisposition.dispose(
                                RefreshFailureClassification.redeemed(RefreshRedemption.rotationUnknown())),
                        SessionFate.ENDED, RevocationTarget.NONE, LogLevel.WARN,
                        ClientLogMessages.WARN.REFRESH_REDEMPTION_UNVERIFIABLE_QUARANTINE, Token.NONE, Token.NONE),
                row("REDEEMED and not rotated keeps the session, logs nothing and keeps the presented token",
                        s -> RefreshDisposition.dispose(
                                RefreshFailureClassification.redeemed(RefreshRedemption.notRotated())),
                        SessionFate.KEPT, RevocationTarget.NONE, LogLevel.NONE, null, Token.NONE, Token.PRESENTED),
                row("Persist failed after a rotation ends the session and revokes the successor with WARN 118",
                        s -> RefreshDisposition.dispose(WriteOutcome.persistFailed(s)),
                        SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.WARN,
                        ClientLogMessages.WARN.REFRESH_PERSIST_FAILED_QUARANTINE, Token.SUCCESSOR, Token.SUCCESSOR),
                row("Persist failed without a rotation keeps the session and revokes nothing",
                        s -> RefreshDisposition.dispose(WriteOutcome.persistFailed(null)),
                        SessionFate.KEPT, RevocationTarget.NONE, LogLevel.DEBUG, null, Token.NONE, Token.PRESENTED),
                row("Session already terminated after a rotation ends it and revokes the successor",
                        s -> RefreshDisposition.dispose(WriteOutcome.sessionTerminated(s)),
                        SessionFate.ENDED, RevocationTarget.SUCCESSOR, LogLevel.DEBUG, null,
                        Token.SUCCESSOR, Token.SUCCESSOR),
                row("Session already terminated without a rotation ends it and revokes the presented token",
                        s -> RefreshDisposition.dispose(WriteOutcome.sessionTerminated(null)),
                        SessionFate.ENDED, RevocationTarget.PRESENTED, LogLevel.DEBUG, null,
                        Token.PRESENTED, Token.PRESENTED));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("rows")
    @DisplayName("Every table row answers its four questions")
    void tableRow(Function<String, RefreshDisposition> input, SessionFate fate, RevocationTarget target,
            LogLevel level, @Nullable LogRecord logRecord, Token expectedRevoke, Token expectedSurviving) {
        assertRow(input.apply(successor), fate, target, level, logRecord, resolve(expectedRevoke),
                resolve(expectedSurviving));
    }

    @Test
    @DisplayName("REDEEMED and rotated carries the known successor")
    void redeemedRotatedCarriesSuccessor() {
        var disposition = RefreshDisposition.dispose(
                RefreshFailureClassification.redeemed(RefreshRedemption.rotated(successor)));

        assertEquals(Optional.of(successor), disposition.successor(), "the known successor is carried");
    }

    @Nested
    @DisplayName("Write outcome rows")
    class WriteOutcomes {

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

    private static Arguments row(String name, Function<String, RefreshDisposition> input, SessionFate fate,
            RevocationTarget target, LogLevel level, @Nullable LogRecord logRecord, Token expectedRevoke,
            Token expectedSurviving) {
        return Arguments.of(Named.of(name, input), fate, target, level, logRecord, expectedRevoke,
                expectedSurviving);
    }

    private @Nullable String resolve(Token token) {
        return switch (token) {
            case NONE -> null;
            case PRESENTED -> presented;
            case SUCCESSOR -> successor;
        };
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
