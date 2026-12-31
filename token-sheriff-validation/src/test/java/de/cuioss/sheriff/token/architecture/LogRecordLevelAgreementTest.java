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
package de.cuioss.sheriff.token.architecture;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A log record is logged at the level of the class that holds it: a record of the class {@code ERROR}
 * with {@code LOGGER.error}, one of {@code WARN} with {@code LOGGER.warn}, one of {@code INFO} with
 * {@code LOGGER.info}. An alert on the level ERROR otherwise never sees a record the catalogue lists
 * under ERROR (VALIDATION-7.1).
 * <p>
 * The test reads the main sources as text. A logging call is every {@code LOGGER.info(}, {@code LOGGER.warn(}
 * and {@code LOGGER.error(} up to the semicolon that ends the statement; the records are the references
 * {@code INFO.NAME}, {@code WARN.NAME} and {@code ERROR.NAME} inside it.
 */
@DisplayName("Record class and log level agree")
class LogRecordLevelAgreementTest {

    private static final Path MAIN_SOURCES = Path.of("src/main/java");

    private static final Pattern CALL = Pattern.compile("\\bLOGGER\\.(info|warn|error)\\(");
    private static final Pattern RECORD = Pattern.compile("\\b(INFO|WARN|ERROR)\\.[A-Z][A-Z0-9_]*\\b");

    @Test
    @DisplayName("Every record in the main sources is logged at the level of its class")
    void shouldLogEveryRecordAtTheLevelOfItsClass() {
        List<String> calls = new ArrayList<>();
        List<String> disagreements = new ArrayList<>();
        for (Path source : javaSources()) {
            collect(source.getFileName().toString(), read(source), calls, disagreements);
        }

        assertTrue(calls.size() >= 100,
                "the scan must find the logging calls of the module, found " + calls.size());
        assertEquals(List.of(), disagreements, "records logged at another level than their class");
    }

    @Test
    @DisplayName("A record logged at another level is found, also behind an exception argument and a line break")
    void shouldFindADisagreement() {
        String source = """
                LOGGER.warn(e, JWTValidationLogMessages.ERROR.SIGNATURE_VALIDATION_FAILED,
                        sanitize(e.getMessage()));
                LOGGER.error(ERROR.JWKS_LOAD_FAILED, issuer);
                LOGGER.info(
                        WARN.RELAXED, issuer);
                """;
        List<String> calls = new ArrayList<>();
        List<String> disagreements = new ArrayList<>();

        collect("Sample.java", source, calls, disagreements);

        assertEquals(3, calls.size());
        assertEquals(List.of("Sample.java: ERROR.SIGNATURE_VALIDATION_FAILED logged with LOGGER.warn",
                "Sample.java: WARN.RELAXED logged with LOGGER.info"), disagreements);
    }

    private static void collect(String fileName, String source, List<String> calls, List<String> disagreements) {
        Matcher call = CALL.matcher(source);
        while (call.find()) {
            int end = source.indexOf(';', call.end());
            String statement = source.substring(call.end(), end < 0 ? source.length() : end);
            String level = call.group(1).toUpperCase(Locale.ROOT);
            Matcher logged = RECORD.matcher(statement);
            if (logged.find()) {
                calls.add(logged.group());
                if (!logged.group(1).equals(level)) {
                    disagreements.add("%s: %s logged with LOGGER.%s".formatted(fileName, logged.group(), call.group(1)));
                }
            }
        }
    }

    private static List<Path> javaSources() {
        try (Stream<Path> files = Files.walk(MAIN_SOURCES)) {
            return files.filter(file -> file.toString().endsWith(".java")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String read(Path source) {
        try {
            return Files.readString(source);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
