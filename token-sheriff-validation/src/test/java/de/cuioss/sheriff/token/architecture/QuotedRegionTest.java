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

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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

    /** A region as it is named in the text. */
    private static final Pattern NAMED = Pattern.compile("[Rr]egion\\s+`([a-z0-9-]+)`");
    private static final String FENCE = "\n----\n";
    private static final String TAG = "tag::";
    private static final String TAG_END = "[]";

    private static final Map<String, String> QUOTED = new HashMap<>();
    private static final Map<String, String> TAGGED = new HashMap<>();

    @BeforeAll
    static void readGuideAndApplication() throws IOException {
        Path root = RequirementIdSources.resolveRepositoryRoot(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));
        collectQuoted(root.resolve(GUIDE), QUOTED);
        List<Path> sources;
        try (Stream<Path> files = Files.walk(root.resolve(TEST_APPLICATION))) {
            sources = files.filter(file -> file.toString().matches(".*\\.(java|properties)")).sorted().toList();
        }
        sources.forEach(QuotedRegionTest::collectTagged);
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

    @ParameterizedTest
    @ValueSource(strings = {
            "Region `first`, and region `second`:\n\n----\ncontent\n----\n",
            "Region `first`:\n\n----\ncontent\n----\n\nRegion `second` has none.\n"
    })
    @DisplayName("Should report a named region without a listing of its own")
    void shouldReportARegionWithoutAListing(String text, @TempDir Path folder) throws IOException {
        Path guide = Files.writeString(folder.resolve("guide.adoc"), text);
        Map<String, String> quoted = new HashMap<>();

        assertThrows(AssertionError.class, () -> collectQuoted(guide, quoted));
    }

    /** Reads the first listing after each place that names a region. */
    private static void collectQuoted(Path guide, Map<String, String> quoted) {
        String text = String.join("\n", RequirementIdSources.readLines(guide)) + "\n";
        Matcher name = NAMED.matcher(text);
        int position = 0;
        while (name.find(position)) {
            int start = text.indexOf(FENCE, name.end());
            int end = start < 0 ? -1 : text.indexOf(FENCE, start + FENCE.length());
            assertTrue(end > 0, "no listing follows the region " + name.group(1) + " in " + guide);
            assertFalse(NAMED.matcher(text.substring(name.end(), start)).find(),
                    "another region is named before the listing of " + name.group(1) + " in " + guide);
            put(quoted, name.group(1), text.substring(start + FENCE.length(), end), guide);
            position = end;
        }
    }

    /** Reads the lines between {@code tag::name[]} and {@code end::name[]}. */
    private static void collectTagged(Path source) {
        String region = null;
        List<String> content = new ArrayList<>();
        for (String line : RequirementIdSources.readLines(source)) {
            if (region == null) {
                region = regionOpenedBy(line);
            } else if (line.contains("end::" + region + TAG_END)) {
                put(TAGGED, region, String.join("\n", content), source);
                region = null;
                content.clear();
            } else {
                content.add(line);
            }
        }
        assertNull(region, "a region of " + source + " does not end");
    }

    private static @Nullable String regionOpenedBy(String line) {
        int tag = line.indexOf(TAG);
        int end = tag < 0 ? -1 : line.indexOf(TAG_END, tag);
        return end < 0 ? null : line.substring(tag + TAG.length(), end);
    }

    private static void put(Map<String, String> target, String region, String content, Path file) {
        assertNull(target.put(region, content.stripTrailing().stripIndent()),
                "region " + region + " is given twice, the second time in " + file);
    }
}
