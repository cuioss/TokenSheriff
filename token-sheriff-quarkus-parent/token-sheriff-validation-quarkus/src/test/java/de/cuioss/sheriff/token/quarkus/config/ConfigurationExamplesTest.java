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
package de.cuioss.sheriff.token.quarkus.config;

import de.cuioss.http.client.adapter.RetryConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.smallrye.config.source.yaml.YamlConfigSource;
import org.eclipse.microprofile.config.spi.ConfigSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * Holds the configuration examples of the guides to the code: each one passes {@link ConfigurationGuard} and
 * {@link IssuerConfigResolver} builds every issuer it names.
 * <p>
 * An example is a {@code yaml} or {@code properties} listing that sets a key of the extension. One that names
 * an {@code issuer-identifier} is complete and is resolved as it stands. One that does not shows single keys:
 * it is resolved on top of the last complete example before it in the same document.
 * <p>
 * A {@code jwks.file-path} of an example names a file of the deployment, which the resolver reads. The test
 * puts a key set of its own in that place; every other value is resolved as printed.
 */
@DisplayName("The configuration examples of the guides resolve")
class ConfigurationExamplesTest {

    /** Relative to the module directory, which is the working directory of the tests. */
    private static final List<Path> DOCUMENTS = List.of(
            Path.of("README.adoc"),
            Path.of("..", "doc", "integration", "quarkus-integration.adoc"),
            Path.of("src", "main", "resources", "META-INF", "quarkus-config-doc.adoc"));

    private static final Pattern LISTING_START = Pattern.compile("^\\[source, ?(yaml|properties)]$");

    private static final String DELIMITER = "----";

    private static final String NAMESPACE = JwtPropertyKeys.PREFIX + ".";

    private static final Pattern ISSUER_IDENTIFIER =
            Pattern.compile("^sheriff\\.token\\.issuers\\.([^.]+)\\.issuer-identifier$");

    private static final String FILE_PATH_KEY = ".jwks.file-path";

    private static final String EMPTY_JWKS = "{\"keys\":[]}";

    @TempDir
    Path tempDir;

    /** An example with the place it was read from and the settings it is resolved with. */
    record Example(String place, Map<String, String> settings) {

        Set<String> issuers() {
            return settings.keySet().stream()
                    .map(ISSUER_IDENTIFIER::matcher)
                    .filter(Matcher::matches)
                    .map(matcher -> matcher.group(1))
                    .collect(Collectors.toCollection(TreeSet::new));
        }

        @Override
        public String toString() {
            return place;
        }
    }

    static List<Example> examples() throws IOException {
        List<Example> examples = new ArrayList<>();
        for (Path document : DOCUMENTS) {
            examples.addAll(examplesOf(document));
        }
        return examples;
    }

    private static List<Example> examplesOf(Path document) throws IOException {
        List<String> lines = Files.readAllLines(document);
        List<Example> examples = new ArrayList<>();
        Map<String, String> lastComplete = Map.of();
        int index = 0;
        while (index < lines.size()) {
            Matcher start = LISTING_START.matcher(lines.get(index));
            int first = index + 2;
            index++;
            if (start.matches() && DELIMITER.equals(lines.get(index))) {
                int end = first + lines.subList(first, lines.size()).indexOf(DELIMITER);
                Map<String, String> printed = read(start.group(1), String.join("\n", lines.subList(first, end)));
                Example example = exampleOf("%s:%s".formatted(document, first - 1), printed, lastComplete);
                if (example != null) {
                    examples.add(example);
                    lastComplete = new Example("", printed).issuers().isEmpty() ? lastComplete : printed;
                }
                index = end + 1;
            }
        }
        return examples;
    }

    /**
     * @return the example of a listing, {@code null} for a listing that sets no key of the extension
     */
    private static @Nullable Example exampleOf(String place, Map<String, String> printed,
            Map<String, String> lastComplete) {
        if (printed.keySet().stream().noneMatch(key -> key.startsWith(NAMESPACE))) {
            return null;
        }
        Example complete = new Example(place, printed);
        if (!complete.issuers().isEmpty()) {
            return complete;
        }
        Map<String, String> merged = new HashMap<>(lastComplete);
        merged.putAll(printed);
        return new Example(place, merged);
    }

    private static Map<String, String> read(String language, String listing) throws IOException {
        Map<String, String> settings = new HashMap<>();
        if ("yaml".equals(language)) {
            settings.putAll(new YamlConfigSource("example", listing).getProperties());
        } else {
            Properties properties = new Properties();
            properties.load(new StringReader(listing));
            properties.stringPropertyNames().forEach(name -> settings.put(name, properties.getProperty(name)));
        }
        return settings;
    }

    @Test
    @DisplayName("The documents hold examples to resolve")
    void documentsHoldExamples() throws IOException {
        for (Path document : DOCUMENTS) {
            assertFalse(examplesOf(document).isEmpty(), "%s holds no configuration example".formatted(document));
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("examples")
    @DisplayName("An example passes the guard and resolves every issuer it names")
    void exampleResolves(Example example) throws IOException {
        Path keySet = Files.writeString(tempDir.resolve("jwks.json"), EMPTY_JWKS);
        Map<String, String> settings = new HashMap<>(example.settings());
        settings.replaceAll((key, value) -> key.endsWith(FILE_PATH_KEY) ? keySet.toString() : value);
        ConfigSource source = new PropertiesConfigSource(settings, example.place(), 100);
        SmallRyeConfig config = new SmallRyeConfigBuilder().withSources(source).build();

        assertDoesNotThrow(() -> ConfigurationGuard.check(config, Set.of()),
                "The guard refuses the example at " + example.place());
        List<IssuerConfig> resolved = assertDoesNotThrow(
                () -> new IssuerConfigResolver(config, RetryConfig.defaults(), null, null).resolveIssuerConfigs(),
                "The example at %s does not resolve".formatted(example.place()));

        assertFalse(example.issuers().isEmpty(), "The example at %s names no issuer".formatted(example.place()));
        assertEquals(example.issuers().size(), resolved.size(),
                "Every issuer of the example at %s is enabled and built".formatted(example.place()));
    }
}
