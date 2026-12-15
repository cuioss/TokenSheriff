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

import de.cuioss.test.juli.LogAsserts;
import de.cuioss.test.juli.TestLogLevel;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.logging.LogRecord;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards the {@link SessionLogMessages} catalogue: every record carries the {@code TokenSheriffSession}
 * prefix, a rendered identifier no other record uses, and an identifier inside the range of its severity
 * class (INFO 1-99, WARN 100-199, ERROR 200-299, as {@code doc/LogMessages.adoc} documents per prefix).
 * The records are derived from the catalogue by reflection, so a record added later is covered without
 * being registered here; each record is also emitted once and asserted in the captured log under its
 * documented identifier, which is written without leading zeros.
 */
@EnableTestLogger
@DisplayName("SessionLogMessages identifiers")
class SessionLogMessagesIdentifierTest {

    private static final CuiLogger LOGGER = new CuiLogger(SessionLogMessagesIdentifierTest.class);

    private static final String PREFIX = "TokenSheriffSession";

    private static final Map<String, int[]> SEVERITY_RANGES = Map.of(
            "INFO", new int[]{1, 99},
            "WARN", new int[]{100, 199},
            "ERROR", new int[]{200, 299});

    private static final Map<String, TestLogLevel> SEVERITY_LEVELS = Map.of(
            "INFO", TestLogLevel.INFO,
            "WARN", TestLogLevel.WARN,
            "ERROR", TestLogLevel.ERROR);

    private record NamedRecord(String severity, String name, LogRecord logRecord) {
    }

    @Test
    @DisplayName("The catalogue exposes the records the session module emits today")
    void shouldCollectTheKnownRecords() {
        List<NamedRecord> records = collectRecords();

        List<LogRecord> collected = records.stream().map(NamedRecord::logRecord).toList();
        assertAll("known records",
                () -> assertTrue(collected.contains(SessionLogMessages.INFO.SESSIONS_PROCESS_LOCAL),
                        "INFO.SESSIONS_PROCESS_LOCAL must be collected"),
                () -> assertTrue(collected.contains(SessionLogMessages.WARN.SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES),
                        "WARN.SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES must be collected"),
                () -> assertEquals(1, SessionLogMessages.INFO.SESSIONS_PROCESS_LOCAL.getIdentifier(),
                        "the boot record is INFO-1"),
                () -> assertEquals(100, SessionLogMessages.WARN.SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES.getIdentifier(),
                        "the rotation-family record is WARN-100"));
    }

    @Test
    @DisplayName("Every record carries the TokenSheriffSession prefix")
    void shouldCarryTheSessionPrefix() {
        List<String> violations = collectRecords().stream()
                .filter(namedRecord -> !PREFIX.equals(namedRecord.logRecord().getPrefix()))
                .map(namedRecord -> namedRecord.name() + " has prefix " + namedRecord.logRecord().getPrefix())
                .toList();

        assertTrue(violations.isEmpty(), "Records without the session prefix: " + violations);
    }

    @Test
    @DisplayName("Every rendered identifier is used by exactly one record")
    void shouldUseEveryIdentifierOnce() {
        Map<String, List<String>> namesByIdentifier = new TreeMap<>();
        for (NamedRecord namedRecord : collectRecords()) {
            namesByIdentifier.computeIfAbsent(namedRecord.logRecord().resolveIdentifierString(), key -> new ArrayList<>())
                    .add(namedRecord.name());
        }

        String duplicates = namesByIdentifier.entrySet().stream()
                .filter(entry -> entry.getValue().size() > 1)
                .map(entry -> entry.getKey() + " used by " + entry.getValue())
                .collect(Collectors.joining("; "));

        assertTrue(duplicates.isEmpty(), "Duplicate log identifiers: " + duplicates);
    }

    @Test
    @DisplayName("Every identifier lies in the range of its severity class")
    void shouldKeepEveryIdentifierInItsSeverityRange() {
        List<String> violations = new ArrayList<>();
        for (NamedRecord namedRecord : collectRecords()) {
            int[] range = SEVERITY_RANGES.get(namedRecord.severity());
            if (range == null) {
                violations.add(namedRecord.name() + " belongs to a severity class without a documented range");
                continue;
            }
            int identifier = namedRecord.logRecord().getIdentifier();
            if (identifier < range[0] || identifier > range[1]) {
                violations.add("%s has identifier %s outside %s-%s".formatted(
                        namedRecord.name(), identifier, range[0], range[1]));
            }
        }

        assertTrue(violations.isEmpty(), "Identifiers outside their severity range: " + violations);
    }

    static Stream<Arguments> records() {
        List<NamedRecord> records = collectRecords();
        assertFalse(records.isEmpty(), "the catalogue must expose at least one record");
        return records.stream().map(namedRecord -> Arguments.of(namedRecord.name(), namedRecord));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("records")
    @DisplayName("Should emit every record under TokenSheriffSession-<identifier> without leading zeros")
    void shouldEmitIdentifierWithoutLeadingZeros(String name, NamedRecord namedRecord) {
        LogRecord logRecord = namedRecord.logRecord();
        String expected = PREFIX + "-" + logRecord.getIdentifier();
        TestLogLevel level = SEVERITY_LEVELS.get(namedRecord.severity());
        assertNotNull(level, () -> name + " belongs to a severity class without a log level");

        emit(namedRecord.severity(), logRecord);

        String formatted = logRecord.format("first", "second");
        assertAll(name,
                () -> assertEquals(expected, logRecord.resolveIdentifierString(),
                        "the documented identifier of the record"),
                () -> assertTrue(formatted.startsWith(expected),
                        () -> "the formatted record must start with " + expected + ": " + formatted));
        LogAsserts.assertSingleLogMessagePresentContaining(level, expected);
    }

    @Test
    @DisplayName("Should render the combined configured total and the tracked family cap into WARN-100")
    void shouldRenderRotationFamilyArguments() {
        LOGGER.warn(SessionLogMessages.WARN.SESSION_TOTAL_EXCEEDS_ROTATION_FAMILIES, 20000, 10000);

        LogAsserts.assertSingleLogMessagePresentContaining(TestLogLevel.WARN,
                "Configured session total 20000 across the session bindings sharing one token lifecycle manager "
                        + "exceeds the 10000 rotation families");
    }

    private static void emit(String severity, LogRecord logRecord) {
        switch (severity) {
            case "INFO" -> LOGGER.info(logRecord, "first", "second");
            case "WARN" -> LOGGER.warn(logRecord, "first", "second");
            case "ERROR" -> LOGGER.error(logRecord, "first", "second");
            default -> fail("No emission for severity class " + severity);
        }
    }

    private static List<NamedRecord> collectRecords() {
        List<NamedRecord> records = new ArrayList<>();
        for (Class<?> severityClass : SessionLogMessages.class.getDeclaredClasses()) {
            for (Field field : severityClass.getDeclaredFields()) {
                if (isPublicConstantLogRecord(field)) {
                    records.add(new NamedRecord(severityClass.getSimpleName(),
                            severityClass.getSimpleName() + "." + field.getName(), readRecord(field)));
                }
            }
        }
        return records;
    }

    private static boolean isPublicConstantLogRecord(Field field) {
        int modifiers = field.getModifiers();
        return Modifier.isPublic(modifiers) && Modifier.isStatic(modifiers) && Modifier.isFinal(modifiers)
                && LogRecord.class.isAssignableFrom(field.getType());
    }

    private static LogRecord readRecord(Field field) {
        try {
            return (LogRecord) field.get(null);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read log record " + field.getName(), e);
        }
    }
}
