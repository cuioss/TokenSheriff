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

import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import io.smallrye.config.SmallRyeConfigBuilder;
import org.eclipse.microprofile.config.Config;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The key sets of {@code BFF-8} against the key constants {@link BffRuntimeConfig} declares: a key that is
 * declared but missing from a set would be refused as unknown, or accepted while its feature is off. The
 * constants are read from the class, so a new one is checked without an edit here.
 */
@DisplayName("BFF configuration keys")
class BffRuntimeConfigTest {

    private static final String KEY_PREFIX = BffRuntimeConfig.PREFIX + ".";

    /** Every key the class declares: its static String constants under the prefix. */
    private static Set<String> declaredKeys() {
        Set<String> keys = new TreeSet<>();
        for (Field field : BffRuntimeConfig.class.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == String.class) {
                String value = assertDoesNotThrow(() -> (String) field.get(null), field.getName());
                if (value.startsWith(KEY_PREFIX)) {
                    keys.add(value);
                }
            }
        }
        assertFalse(keys.isEmpty(), "the class declares its keys as static String constants");
        return keys;
    }

    private static Config enabled(Map<String, String> more) {
        Map<String, String> properties = new HashMap<>();
        properties.put(BffRuntimeConfig.ENABLED, "true");
        properties.put(ClientRuntimeConfig.ISSUER, "https://issuer.example.com");
        properties.put(ClientRuntimeConfig.CLIENT_ID, "bff-client");
        properties.put(ClientRuntimeConfig.CLIENT_SECRET, "bff-client-secret-for-tests");
        properties.put(ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback");
        properties.put(ClientRuntimeConfig.SCOPES, "openid");
        properties.putAll(more);
        return new SmallRyeConfigBuilder().withDefaultValues(properties).build();
    }

    @Test
    @DisplayName("knows every key it declares, and no other")
    void shouldKnowEveryDeclaredKey() {
        assertEquals(declaredKeys(), new TreeSet<>(BffRuntimeConfig.KNOWN_KEYS));
    }

    static Stream<Arguments> features() {
        return Stream.of(
                Arguments.of(BffRuntimeConfig.STEP_UP_ENABLED, BffRuntimeConfig.STEP_UP_KEYS),
                Arguments.of(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, BffRuntimeConfig.BACK_CHANNEL_LOGOUT_KEYS),
                Arguments.of(BffRuntimeConfig.PRIVATE_KEY_JWT_KEY_FILE, BffRuntimeConfig.PRIVATE_KEY_JWT_KEYS));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("features")
    @DisplayName("ties every key of a feature's group to the feature, the switch itself excepted")
    void shouldTieGroupToFeature(String keyOfGroup, Set<String> featureKeys) {
        String group = keyOfGroup.substring(0, keyOfGroup.lastIndexOf('.') + 1);

        Set<String> declaredInGroup = declaredKeys().stream()
                .filter(key -> key.startsWith(group) && !key.endsWith(".enabled"))
                .collect(Collectors.toCollection(TreeSet::new));

        assertEquals(declaredInGroup, new TreeSet<>(featureKeys));
    }

    @Test
    @DisplayName("reads a list key that is written element by element")
    void shouldAcceptIndexedListKeys() {
        Map<String, String> indexed = new HashMap<>();
        BffRuntimeConfig.LIST_KEYS.forEach(key -> indexed.put(key + "[0]",
                BffRuntimeConfig.CSRF_TRUSTED_ORIGINS.equals(key) ? "https://admin.example.com" : "name"));
        Config config = enabled(indexed);

        BffSettings settings = BffConfigMapper.map(config);

        assertEquals(Set.of("name"), settings.sessionInfoClaims().allowedClaims());
        assertEquals(List.of("name"), settings.sessionInfoClaims().defaultView());
        assertEquals(Set.of("https://app.example.com", "https://admin.example.com"), settings.csrf().trustedOrigins());
        assertDoesNotThrow(() -> BffConfigMapper.validate(config));
    }

    static Stream<String> singleValuedKeys() {
        List<String> keys = declaredKeys().stream().filter(key -> !BffRuntimeConfig.LIST_KEYS.contains(key)).toList();
        assertFalse(keys.isEmpty(), "most keys hold one value");
        return keys.stream();
    }

    @ParameterizedTest(name = "{0}[0]")
    @MethodSource("singleValuedKeys")
    @DisplayName("refuses the indexed spelling of a single-valued key instead of ignoring it")
    void shouldRefuseIndexedSingleValuedKey(String key) {
        Config config = enabled(Map.of(key + "[0]", "1"));

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> BffConfigMapper.validate(config));

        assertTrue(failure.getMessage().contains("Unknown"), failure.getMessage());
        assertTrue(failure.getMessage().contains(key + "[0]"), failure.getMessage());
    }
}
