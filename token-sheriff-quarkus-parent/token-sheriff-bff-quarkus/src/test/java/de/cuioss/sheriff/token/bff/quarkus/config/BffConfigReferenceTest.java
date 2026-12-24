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
package de.cuioss.sheriff.token.bff.quarkus.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * Holds the configuration reference {@code META-INF/quarkus-config-doc.adoc} to the keys the extension
 * knows: a key that is added, renamed or removed in {@link BffRuntimeConfig} without the reference fails
 * here.
 */
@DisplayName("BFF configuration reference")
class BffConfigReferenceTest {

    private static final String REFERENCE = "/META-INF/quarkus-config-doc.adoc";

    /** A table row of the reference: it starts with the key in backticks. */
    private static final Pattern ROW_KEY = Pattern.compile("^\\|`(sheriff\\.bff\\.[a-z0-9.-]+)`", Pattern.MULTILINE);

    @Test
    @DisplayName("Should describe exactly the keys the extension knows")
    void shouldDescribeExactlyTheKnownKeys() throws IOException {
        Set<String> described = new TreeSet<>();
        Matcher row = ROW_KEY.matcher(reference());
        while (row.find()) {
            described.add(row.group(1));
        }

        assertFalse(described.isEmpty(), "the reference must hold table rows that start with a key");
        assertEquals(new TreeSet<>(BffRuntimeConfig.KNOWN_KEYS), described,
                "the reference and BffRuntimeConfig.KNOWN_KEYS must name the same keys");
    }

    private static String reference() throws IOException {
        try (InputStream stream = BffConfigReferenceTest.class.getResourceAsStream(REFERENCE)) {
            assertNotNull(stream, "the reference must be on the classpath at " + REFERENCE);
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
