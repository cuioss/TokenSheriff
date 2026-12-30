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
package de.cuioss.sheriff.token.quarkus.metrics;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Keeps the event list of the metrics guide complete: every {@link EventType} is a value of the
 * {@code event_type} tag of one of the two counters, so the guide names each of them under the
 * category the counter reports, and names no event that does not exist.
 */
@DisplayName("The metrics guide lists every security event under its category")
class MetricsGuideEventListTest {

    /** Relative to the module directory, which is the working directory of the tests. */
    private static final Path GUIDE = Path.of("..", "doc", "integration", "metrics-integration.adoc");

    private static final String SECTION = "=== Supported Event Types";

    /** The heading the guide gives the events without a category, counted by the success counter. */
    private static final String SUCCESS_HEADING = "Success (no category)";

    /** A list item of the section starts with its heading in bold: {@code * **Heading**: events}. */
    private static final String ITEM_START = "* **";

    private static final String HEADING_END = "**: ";

    private static final Pattern EVENT_NAME = Pattern.compile("`([A-Z0-9_]+)`");

    @Test
    @DisplayName("The documented events equal the events of SecurityEventCounter, category by category")
    void guideListsEveryEventUnderItsCategory() throws Exception {
        Map<String, TreeSet<String>> expected = Arrays.stream(EventType.values())
                .collect(Collectors.groupingBy(MetricsGuideEventListTest::headingOf, TreeMap::new,
                        Collectors.mapping(Enum::name, Collectors.toCollection(TreeSet::new))));

        Map<String, TreeSet<String>> documented = documentedEvents();

        assertEquals(expected, documented,
                "%s, section '%s', must list every SecurityEventCounter.EventType under its category"
                        .formatted(GUIDE, SECTION));
    }

    private static String headingOf(EventType eventType) {
        return eventType.getCategory() == null ? SUCCESS_HEADING : eventType.getCategory().name();
    }

    private static Map<String, TreeSet<String>> documentedEvents() throws IOException {
        List<String> lines = Files.readAllLines(GUIDE);
        int start = lines.indexOf(SECTION);
        assertFalse(start < 0, "%s must have the section '%s'".formatted(GUIDE, SECTION));

        Map<String, TreeSet<String>> documented = new TreeMap<>();
        for (String line : lines.subList(start + 1, lines.size())) {
            if (line.startsWith("=")) {
                break;
            }
            int headingEnd = line.indexOf(HEADING_END);
            if (line.startsWith(ITEM_START) && headingEnd > ITEM_START.length()) {
                String heading = line.substring(ITEM_START.length(), headingEnd);
                TreeSet<String> events = documented.computeIfAbsent(heading, _ -> new TreeSet<>());
                Matcher name = EVENT_NAME.matcher(line.substring(headingEnd + HEADING_END.length()));
                while (name.find()) {
                    events.add(name.group(1));
                }
            }
        }
        return documented;
    }
}
