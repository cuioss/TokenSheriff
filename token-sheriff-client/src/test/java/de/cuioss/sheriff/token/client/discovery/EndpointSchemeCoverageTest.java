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
package de.cuioss.sheriff.token.client.discovery;

import com.dslplatform.json.DslJson;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards the https-scheme check of {@link DiscoveryResolver} against drift of the
 * {@link ProviderMetadata} fields: every URL-valued field the discovery document maps must be among
 * the endpoints {@link DiscoveryResolver#checkedEndpoints(ProviderMetadata)} returns, so a field added
 * to {@link ProviderMetadata} without being added to the check fails this test.
 * <p>
 * A field counts as URL-valued when it is a public, non-static {@link String} field whose JSON name
 * ends in {@code _endpoint} or {@code _uri}. The JSON name is taken from the compiled DSL-JSON mapping
 * itself, by serializing a document in which only that field is set: the {@code @JsonAttribute}
 * annotation is not retained at runtime, so reflection alone cannot read it. The issuer identifier
 * maps to {@code issuer}, and the list and boolean capability fields are not {@link String}, so
 * neither is in the set.
 */
@DisplayName("DiscoveryResolver endpoint-scheme check coverage")
class EndpointSchemeCoverageTest {

    private static final DslJson<Object> DSL_JSON = ParserConfig.builder().build().getDslJson();

    @Test
    @DisplayName("Should check every URL-valued ProviderMetadata field, reading each from its own field")
    void shouldCheckEveryUrlValuedField() throws IllegalAccessException, IOException {
        Map<String, Field> urlFields = urlValuedFields();
        var metadata = new ProviderMetadata();
        for (Map.Entry<String, Field> entry : urlFields.entrySet()) {
            entry.getValue().set(metadata, "https://issuer.example.com/" + entry.getKey());
        }

        Map<String, String> checked = DiscoveryResolver.checkedEndpoints(metadata);

        assertFalse(urlFields.isEmpty(), "The mapping must yield URL-valued fields, otherwise the guard is vacuous");
        assertEquals(Set.of(), missingLabels(urlFields.keySet(), checked.keySet()),
                "Every URL-valued ProviderMetadata field must be covered by the https-scheme check");
        assertEquals(urlFields.keySet(), checked.keySet(),
                "The https-scheme check must cover exactly the URL-valued ProviderMetadata fields");
        for (Map.Entry<String, Field> entry : urlFields.entrySet()) {
            assertEquals(entry.getValue().get(metadata), checked.get(entry.getKey()),
                    "The checked value of " + entry.getKey() + " must be read from its own field");
        }
    }

    @Test
    @DisplayName("Should report a URL-valued field missing from an incomplete checked set")
    void shouldReportMissingLabelForIncompleteCheckedSet() throws IllegalAccessException, IOException {
        Set<String> reflected = urlValuedFields().keySet();
        Set<String> incomplete = new LinkedHashSet<>(reflected);
        String dropped = incomplete.iterator().next();
        incomplete.remove(dropped);

        Set<String> missing = missingLabels(reflected, incomplete);

        assertEquals(Set.of(dropped), missing, "The guard must name the label left out of the checked set");
    }

    private static Set<String> missingLabels(Set<String> reflected, Set<String> checked) {
        Set<String> missing = new LinkedHashSet<>(reflected);
        missing.removeAll(checked);
        return missing;
    }

    private static Map<String, Field> urlValuedFields() throws IllegalAccessException, IOException {
        Map<String, Field> fields = new LinkedHashMap<>();
        for (Field field : ProviderMetadata.class.getDeclaredFields()) {
            int modifiers = field.getModifiers();
            if (Modifier.isPublic(modifiers) && !Modifier.isStatic(modifiers) && field.getType() == String.class) {
                String jsonName = jsonNameOf(field);
                if (jsonName.endsWith("_endpoint") || jsonName.endsWith("_uri")) {
                    fields.put(jsonName, field);
                }
            }
        }
        return fields;
    }

    private static String jsonNameOf(Field field) throws IllegalAccessException, IOException {
        String marker = "marker-" + field.getName();
        var metadata = new ProviderMetadata();
        field.set(metadata, marker);
        var out = new ByteArrayOutputStream();
        DSL_JSON.serialize(metadata, out);
        String json = out.toString(StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"" + Pattern.quote(marker) + "\"").matcher(json);
        assertTrue(matcher.find(), "Field " + field.getName() + " must be serialized by the DSL-JSON mapping: " + json);
        return matcher.group(1);
    }
}
