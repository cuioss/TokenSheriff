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
package de.cuioss.sheriff.token.session.internal;

import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import lombok.experimental.UtilityClass;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * DSL-style {@link LogRecord} catalogue for the Token-Sheriff session module.
 * <p>
 * Structured {@code INFO} / {@code WARN} / {@code ERROR} messages carry the {@code TokenSheriffSession}
 * prefix and a stable numeric identifier inside the prefix's per-severity range (INFO 1-99, WARN 100-199,
 * ERROR 200-299), so they are greppable and assertable via {@code LogAsserts}. {@code DEBUG} /
 * {@code TRACE} diagnostics use the logger directly and are not catalogued here. An internal session id
 * reaches a log line only through {@link #mask(String)}.
 *
 * @since 1.0
 */
@UtilityClass
public final class SessionLogMessages {

    private static final String PREFIX = "TokenSheriffSession";

    /**
     * Info-level messages (INFO range 1-99).
     */
    @UtilityClass
    public static final class INFO {

        /**
         * Logged once when a server-mode session binding is constructed: sessions live in the memory of
         * this process only, so a deployment with more than one instance must route a browser to the
         * instance that holds its session (ADR-0033 Q7).
         */
        public static final LogRecord SESSIONS_PROCESS_LOCAL = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(1)
                .template("Sessions are held in this process only and are not shared across instances")
                .build();

        /**
         * Logged for each session a new session of the same subject ends because the subject holds its
         * per-subject bound of live sessions. The first argument is the masked internal session id (see
         * {@link SessionLogMessages#mask(String)}), the second the per-subject bound.
         */
        public static final LogRecord SESSION_ENDED_AT_SUBJECT_BOUND = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(2)
                .template("Ended session %s: its subject reached the per-subject bound of %s live sessions")
                .build();

        /**
         * Logged for each session a refresh ended because the refused refresh removed the session's tokens,
         * because the claims of the refreshed ID token could not be read, or because that token does not
         * name the session's issuer and subject. The argument is the masked internal session id (see
         * {@link SessionLogMessages#mask(String)}).
         */
        public static final LogRecord SESSION_ENDED_BY_REFRESH = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(3)
                .template("Ended session %s: a token refresh ended it")
                .build();
    }

    /**
     * Warn-level messages (WARN range 100-199).
     */
    @UtilityClass
    public static final class WARN {

        /**
         * Logged when a session binding is constructed and the configured session totals of every binding
         * constructed over the same token lifecycle manager, this one included, together exceed the number
         * of refresh-token rotation families that manager tracks. Families beyond that cap are evicted,
         * and with them the client-side detection of refresh-token reuse. The first argument is the
         * combined configured session total, the second the tracked family cap.
         */
        public static final LogRecord SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(100)
                .template("Configured session total %s across the session bindings sharing one token lifecycle manager exceeds the %s rotation families it tracks; client-side refresh-token reuse detection is lost for evicted families")
                .build();

        /**
         * Logged when clearing the tokens and rotation family of an ended session failed. The session itself
         * has ended; its tokens may still be held in the token store under an id no handle reaches any more.
         * The first argument is the masked internal session id, the second the class name of the failure —
         * never its message, which a custom token store may fill with token material.
         */
        public static final LogRecord SESSION_TOKEN_CLEAR_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(101)
                .template("Clearing the tokens of ended session %s failed: %s")
                .build();

        /**
         * Logged when a session-ended listener threw — a runtime exception, an error or an undeclared checked
         * exception — while it was told of an ended session. The session has ended all the same, the next
         * listener is still told, and the operation that ended the session is unaffected. The first argument
         * is the class name of the listener, the second the class name of the failure — never its message,
         * which may carry the claims of the session.
         */
        public static final LogRecord SESSION_ENDED_LISTENER_FAILED = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(102)
                .template("A session-ended listener failed: %s threw %s")
                .build();
    }

    /**
     * Masks an internal session id for logging: the id keys the session's tokens and must never appear in
     * a log line, so a stable, non-reversible correlation value is logged in its place — the first 8 hex
     * characters of its SHA-256 digest, the form the client engine's token lifecycle manager logs.
     *
     * @param internalSessionId the internal session id, never {@code null}
     * @return the masked id
     */
    public static String mask(String internalSessionId) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(internalSessionId.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (NoSuchAlgorithmException e) {
            return "********";
        }
    }
}
