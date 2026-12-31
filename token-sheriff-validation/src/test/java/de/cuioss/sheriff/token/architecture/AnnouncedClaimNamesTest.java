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

import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/**
 * {@code IssuerConfig} announces a custom mapper for a claim that a check reads. For the standard
 * claims that list is {@link ClaimName}; the others are the claim names the client and the session
 * layer keep as constants of their own, which the validation module cannot see. This test reads
 * them from their sources, so that a claim they start to read, or stop to read, fails the build
 * until the list of {@code IssuerConfig} follows.
 */
@DisplayName("The claims announced beside ClaimName are those the client and the session layer read")
class AnnouncedClaimNamesTest {

    private static final List<String> READERS = List.of(
            "token-sheriff-client/src/main/java", "token-sheriff-session/src/main/java");
    /** A constant that names a claim: {@code CLAIM_X} or {@code X_CLAIM}. */
    private static final Pattern CLAIM_CONSTANT =
            Pattern.compile("String (?:CLAIM_[A-Z0-9_]+|[A-Z0-9_]+_CLAIM) = \"([a-z0-9_]+)\";");

    @Test
    void shouldListTheClaimsOfTheClientAndTheSessionLayer() throws Exception {
        Path root = RequirementIdSources.resolveRepositoryRoot(
                Path.of(System.getProperty("basedir", System.getProperty("user.dir"))));
        Set<String> standard = Arrays.stream(ClaimName.values()).map(ClaimName::getName).collect(Collectors.toSet());
        Set<String> read = new TreeSet<>();
        for (String reader : READERS) {
            read.addAll(claimConstantsOf(root.resolve(reader)));
        }
        read.removeAll(standard);

        assertFalse(read.isEmpty(), "no claim constant was found: the pattern no longer matches the sources");
        assertEquals(read, new TreeSet<>(announcedBesideClaimName()));
    }

    private static Set<String> claimConstantsOf(Path sources) throws IOException {
        Set<String> names = new TreeSet<>();
        List<Path> files;
        try (Stream<Path> walk = Files.walk(sources)) {
            files = walk.filter(file -> file.toString().endsWith(".java")).toList();
        }
        for (Path file : files) {
            CLAIM_CONSTANT.matcher(Files.readString(file)).results().forEach(match -> names.add(match.group(1)));
        }
        return names;
    }

    @SuppressWarnings("unchecked")
    private static Set<String> announcedBesideClaimName() throws ReflectiveOperationException {
        Field field = IssuerConfig.builder().getClass().getDeclaredField("READ_BY_CHECKS_OUTSIDE_CLAIM_NAME");
        field.setAccessible(true);
        return (Set<String>) field.get(null);
    }
}
