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

/**
 * DSL-style {@link LogRecord} catalogue for the Token-Sheriff session module.
 * <p>
 * Structured {@code INFO} / {@code WARN} / {@code ERROR} messages carry the {@code TokenSheriffSession}
 * prefix and a stable numeric identifier inside the prefix's per-severity range (INFO 1-99, WARN 100-199,
 * ERROR 200-299), so they are greppable and assertable via {@code LogAsserts}. {@code DEBUG} /
 * {@code TRACE} diagnostics use the logger directly and are not catalogued here.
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
    }

    /**
     * Warn-level messages (WARN range 100-199).
     */
    @UtilityClass
    public static final class WARN {

        /**
         * Logged once when a session binding is constructed with a session total above the number of
         * refresh-token rotation families the client engine's token lifecycle manager tracks. Families
         * beyond that cap are evicted, and with them the client-side detection of refresh-token reuse.
         * The first argument is the configured session total, the second the tracked family cap.
         */
        public static final LogRecord SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES = LogRecordModel.builder()
                .prefix(PREFIX)
                .identifier(100)
                .template("Configured session total %s exceeds the %s rotation families the token lifecycle manager tracks; client-side refresh-token reuse detection is lost for evicted families")
                .build();
    }
}
