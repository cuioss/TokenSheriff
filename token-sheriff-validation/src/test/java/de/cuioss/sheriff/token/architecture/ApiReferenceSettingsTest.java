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

import de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The API reference of this module holds one table of settings for each of the two builders an
 * application configures. The table of a builder names every public setter of it and no other: a
 * setting that weakens a check and is missing from the reference is how an integrator came to miss
 * it.
 */
@DisplayName("The API reference lists every setting of the builders")
class ApiReferenceSettingsTest {

    private static final String REFERENCE = "token-sheriff-validation/doc/api-reference.adoc";
    /** The first cell of a row: the setter in backticks, with its parentheses. */
    private static final Pattern ROW = Pattern.compile("(?m)^\\|`([A-Za-z]+)\\(\\)`$");

    @ParameterizedTest
    @CsvSource({
            "IssuerConfig, de.cuioss.sheriff.token.validation.IssuerConfig$IssuerConfigBuilder",
            "ParserConfig, de.cuioss.sheriff.token.commons.transport.ParserConfig$ParserConfigBuilder",
            "HttpJwksLoaderConfig, de.cuioss.sheriff.token.commons.transport.HttpJwksLoaderConfig$HttpJwksLoaderConfigBuilder"
    })
    @DisplayName("The table of a builder names its public setters, all of them and no other")
    void shouldListEverySetter(String section, String builderClass) throws Exception {
        Path root = RequirementIdSources.resolveRepositoryRoot(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));

        Set<String> listed = settersListed(sectionOf(Files.readString(root.resolve(REFERENCE)), section));

        assertEquals(settersOf(Class.forName(builderClass)), listed, "the table of " + section);
    }

    @Test
    @DisplayName("The setters are read from the builders, the weakening ones included")
    void shouldReadTheSetters() {
        Set<String> issuer = settersOf(IssuerConfig.builder().getClass());
        Set<String> loader = settersOf(HttpJwksLoaderConfig.builder().getClass());

        assertTrue(issuer.containsAll(Set.of("expectedAudience", "audienceValidationDisabled", "claimSubOptional")),
                issuer::toString);
        assertTrue(loader.containsAll(Set.of("jwksUrl", "allowInsecureHttp", "allowLoopbackEgress")), loader::toString);
        assertFalse(issuer.contains("build"), "build() is no setting");
    }

    @Test
    @DisplayName("A section ends at the next heading, and a row is read by its first cell")
    void shouldReadASection() {
        String text = """
                === Other

                |`other()`
                |x

                === IssuerConfig

                |===
                |Setter |Default

                |`first()`
                |none

                |`second()`
                |`true`, see `third()`
                |===

                == Next

                |`fourth()`
                """;

        assertEquals(Set.of("first", "second"), settersListed(sectionOf(text, "IssuerConfig")));
        assertThrows(AssertionError.class, () -> sectionOf(text, "Missing"));
    }

    /** The public methods of the builder that return the builder. */
    static Set<String> settersOf(Class<?> builder) {
        return Arrays.stream(builder.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()) && !method.isSynthetic())
                .filter(method -> method.getReturnType().equals(builder))
                .map(Method::getName)
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** The text from the heading {@code === name} to the next heading of that or a higher level. */
    static String sectionOf(String text, String name) {
        String heading = "\n=== " + name + "\n";
        int start = text.indexOf(heading);
        assertTrue(start >= 0, "the reference has no section " + name);
        Matcher next = Pattern.compile("(?m)^={2,3} ").matcher(text);
        int end = next.find(start + heading.length()) ? next.start() : text.length();
        return text.substring(start, end);
    }

    static Set<String> settersListed(String section) {
        Set<String> listed = new TreeSet<>();
        Matcher row = ROW.matcher(section);
        while (row.find()) {
            listed.add(row.group(1));
        }
        return listed;
    }
}
