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

import de.cuioss.sheriff.token.quarkus.test.TestConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The names of the issuer entries a check outside the resolver reads, which are those the resolver builds. */
@DisplayName("The names of the enabled issuer entries")
class IssuerConfigResolverEnabledNamesTest {

    private static List<String> enabledNames(Map<String, String> properties) {
        return List.copyOf(IssuerConfigResolver.enabledIssuerNames(new TestConfig(properties)));
    }

    @Test
    @DisplayName("are those with enabled=true")
    void shouldNameEnabledEntries() {
        Map<String, String> properties = new LinkedHashMap<>();
        properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted("main"), "true");
        properties.put(JwtPropertyKeys.ISSUERS.ENABLED.formatted("other"), "false");
        properties.put(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted("without-switch"), "https://example.com");

        assertEquals(List.of("main"), enabledNames(properties), "Only an entry with enabled=true is built");
    }

    @Test
    @DisplayName("hold no entry for an empty namespace")
    void shouldNameNoEntryWithoutIssuers() {
        assertEquals(List.of(), enabledNames(Map.of()), "An empty namespace has no enabled entry");
    }
}
