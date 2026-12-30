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
package de.cuioss.sheriff.token.quarkus.health;

import de.cuioss.sheriff.token.commons.transport.JwksType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Holds the health-check guide to the code: the kinds of key source it names for
 * {@code issuer.N.jwksType} are the values of {@link JwksType}, which the check writes.
 */
@DisplayName("The health-check guide names every kind of key source")
class HealthCheckGuideTest {

    /** Relative to the module directory, which is the working directory of the tests. */
    private static final Path GUIDE = Path.of("..", "doc", "integration", "health-checks.adoc");

    private static final String ROW_START = "|`issuer.N.jwksType` |";

    /** The row names the kinds first and, after a semicolon, the value of an issuer without a readable loader. */
    private static final String FALLBACK_SEPARATOR = ";";

    private static final Pattern VALUE = Pattern.compile("`([a-z-]+)`");

    @Test
    @DisplayName("The row of issuer.N.jwksType lists the values of JwksType")
    void guideListsEveryJwksType() throws IOException {
        List<String> lines = Files.readAllLines(GUIDE);
        String row = lines.stream()
                .filter(line -> line.startsWith(ROW_START))
                .findFirst()
                .orElseThrow(() -> new AssertionError("%s has no row %s".formatted(GUIDE, ROW_START)));
        String kinds = row.substring(ROW_START.length()).split(FALLBACK_SEPARATOR, 2)[0];

        TreeSet<String> documented = new TreeSet<>();
        Matcher value = VALUE.matcher(kinds);
        while (value.find()) {
            documented.add(value.group(1));
        }

        TreeSet<String> expected = Arrays.stream(JwksType.values())
                .map(JwksType::toString)
                .collect(Collectors.toCollection(TreeSet::new));
        assertEquals(expected, documented,
                "%s must name every JwksType in the row of issuer.N.jwksType".formatted(GUIDE));
    }
}
