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
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards the https-scheme check of {@link DiscoveryResolver} against drift of the
 * {@link ProviderMetadata} fields: a field added to {@link ProviderMetadata} is either among the endpoints
 * {@link DiscoveryResolver#checkedEndpoints(ProviderMetadata)} returns or named here as one that holds no
 * endpoint, and otherwise fails this test.
 * <p>
 * Nothing about the field decides whether it is looked at, neither its type nor its JSON name, so a URL field
 * without a {@code @JsonAttribute}, one named {@code service_documentation} and one of the type {@link URI} are
 * all found. Which fields the check reads is found out by giving each its own value.
 */
@DisplayName("DiscoveryResolver endpoint-scheme check coverage")
class EndpointSchemeCoverageTest {

    /**
     * The fields that hold no endpoint. The issuer is compared with the configured one, whose scheme is checked;
     * the others are capability lists and flags.
     */
    private static final Set<String> NO_ENDPOINT = Set.of("issuer", "codeChallengeMethodsSupported",
            "tokenEndpointAuthMethodsSupported", "dpopSigningAlgValuesSupported",
            "authorizationResponseIssParameterSupported");

    private static final DslJson<Object> DSL_JSON = ParserConfig.builder().build().getDslJson();

    @Test
    @DisplayName("Should check every field of ProviderMetadata that is not known to hold no endpoint")
    void shouldCheckEveryEndpointField() throws Exception {
        Set<String> checked = checkedFields().keySet();

        assertFalse(checked.isEmpty(), "the check must read fields, otherwise the guard is vacuous");
        assertAll("every field is accounted for",
                () -> assertEquals(Set.of(), unaccounted(ProviderMetadata.class, checked, NO_ENDPOINT),
                        "add the field to DiscoveryResolver.checkedEndpoints, or here when it holds no endpoint"),
                () -> assertTrue(names(ProviderMetadata.class).containsAll(NO_ENDPOINT),
                        "a name in NO_ENDPOINT is no field of ProviderMetadata any more"),
                () -> assertTrue(checked.stream().noneMatch(NO_ENDPOINT::contains), "a field is one or the other"));
    }

    @Test
    @DisplayName("Should name each checked endpoint as the discovery document does")
    void shouldNameEndpointsAsTheDocument() throws Exception {
        for (Map.Entry<String, String> field : checkedFields().entrySet()) {
            assertEquals(jsonNameOf(field.getKey()), field.getValue(), "the label of " + field.getKey());
        }
    }

    @Test
    @DisplayName("Should report a new field whatever its type and name")
    void shouldReportNewField() {
        assertEquals(Set.of("serviceDocumentation", "policy", "mirrors"),
                unaccounted(DriftedMetadata.class, Set.of("tokenEndpoint"), Set.of("issuer")),
                "a URL field without a JSON name, one of another type and a list of URLs");
    }

    /** What {@link ProviderMetadata} may grow: a checked and an exempt field, and three nobody accounted for. */
    @SuppressWarnings("unused") // read by reflection
    private static final class DriftedMetadata {

        public static final String CONSTANT = "not a field of the document";
        public String issuer;
        public String tokenEndpoint;
        public String serviceDocumentation;
        public URI policy;
        public List<String> mirrors;
    }

    private static Set<String> unaccounted(Class<?> metadata, Set<String> checked, Set<String> exempt) {
        Set<String> fields = names(metadata);
        fields.removeAll(checked);
        fields.removeAll(exempt);
        return fields;
    }

    private static Set<String> names(Class<?> metadata) {
        Set<String> names = new TreeSet<>();
        Arrays.stream(metadata.getDeclaredFields())
                .filter(field -> Modifier.isPublic(field.getModifiers()) && !Modifier.isStatic(field.getModifiers()))
                .map(Field::getName).forEach(names::add);
        return names;
    }

    /** The name of each field whose value the check returns, with the label it is returned under. */
    private static Map<String, String> checkedFields() throws IllegalAccessException {
        var metadata = new ProviderMetadata();
        for (Field field : ProviderMetadata.class.getDeclaredFields()) {
            if (field.getType() == String.class && !Modifier.isStatic(field.getModifiers())) {
                field.set(metadata, field.getName());
            }
        }
        Map<String, String> labels = new LinkedHashMap<>();
        DiscoveryResolver.checkedEndpoints(metadata).forEach((label, field) -> assertNull(labels.put(field, label),
                "two endpoints are read from the field " + field));
        return labels;
    }

    /**
     * The name of a field in the document, read from the compiled DSL-JSON mapping by serializing a document in
     * which only that field is set: the annotation is not retained at run time.
     */
    private static String jsonNameOf(String fieldName) throws ReflectiveOperationException, IOException {
        String marker = "marker-" + fieldName;
        var metadata = new ProviderMetadata();
        ProviderMetadata.class.getField(fieldName).set(metadata, marker);
        var out = new ByteArrayOutputStream();
        DSL_JSON.serialize(metadata, out);
        String json = out.toString(StandardCharsets.UTF_8);
        Matcher matcher = Pattern.compile("\"([^\"]+)\"\\s*:\\s*\"" + Pattern.quote(marker) + "\"").matcher(json);
        assertTrue(matcher.find(), "Field " + fieldName + " must be serialized by the DSL-JSON mapping: " + json);
        return matcher.group(1);
    }
}
