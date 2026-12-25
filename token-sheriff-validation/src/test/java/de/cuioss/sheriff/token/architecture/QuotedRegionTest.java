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

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The snippets of the BFF integrator's guide equal the tagged regions of the test application they are taken
 * from, so the guide shows what the integration tests run. GitHub renders no AsciiDoc include, so the guide holds
 * copies: the text names a region, and the next listing is its content.
 */
@DisplayName("The integrator's guide quotes the test application")
class QuotedRegionTest {

    private static final String GUIDE = "doc/bff/integrator-guide.adoc";
    private static final String TEST_APPLICATION =
            "token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/main";

    /** A region as it is named in the text, and the next listing. */
    private static final Pattern QUOTE = Pattern.compile("[Rr]egion\\s+`([a-z0-9-]+)`(.*?)\\n----\\n(.*?)\\n----\\n",
            Pattern.DOTALL);
    private static final Pattern REGION = Pattern.compile(
            "[^\\n]*tag::([a-z0-9-]+)\\[]\\n(.*?)\\n[^\\n]*end::\\1\\[]", Pattern.DOTALL);

    private static final Map<String, String> QUOTED = new HashMap<>();
    private static final Map<String, String> TAGGED = new HashMap<>();

    @BeforeAll
    static void readGuideAndApplication() throws IOException {
        Path root = RequirementIdSources.resolveRepositoryRoot(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));
        collect(QUOTE, 3, root.resolve(GUIDE), QUOTED);
        List<Path> sources;
        try (Stream<Path> files = Files.walk(root.resolve(TEST_APPLICATION))) {
            sources = files.filter(file -> file.toString().matches(".*\\.(java|properties)")).sorted().toList();
        }
        sources.forEach(file -> collect(REGION, 2, file, TAGGED));
    }

    static Set<String> regions() {
        Set<String> names = new TreeSet<>(QUOTED.keySet());
        names.addAll(TAGGED.keySet());
        return names;
    }

    @ParameterizedTest
    @MethodSource("regions")
    @DisplayName("Should quote the region as it is")
    void shouldQuoteTheRegion(String region) {
        assertAll(region,
                () -> assertTrue(TAGGED.containsKey(region), "the guide names a region the application does not tag"),
                () -> assertTrue(QUOTED.containsKey(region), "the application tags a region the guide does not quote"),
                () -> assertEquals(TAGGED.get(region), QUOTED.get(region), "the listing differs from its region"));
    }

    @Test
    @DisplayName("Should have found the regions")
    void shouldFindRegions() {
        assertTrue(regions().contains("step-up-requirement") && regions().contains("bff-client"),
                "the guide or the application was not read: " + regions());
    }

    private static void collect(Pattern pattern, int content, Path file, Map<String, String> target) {
        Matcher matcher = pattern.matcher(String.join("\n", RequirementIdSources.readLines(file)) + "\n");
        while (matcher.find()) {
            assertNull(target.put(matcher.group(1), matcher.group(content).stripTrailing().stripIndent()),
                    "region " + matcher.group(1) + " is given twice, the second time in " + file);
        }
    }
}
