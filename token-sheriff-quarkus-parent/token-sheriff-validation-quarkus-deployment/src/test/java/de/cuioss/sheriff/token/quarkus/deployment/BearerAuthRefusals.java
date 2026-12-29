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
package de.cuioss.sheriff.token.quarkus.deployment;

import jakarta.enterprise.inject.spi.DeploymentException;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Reads the refusals of {@link BearerAuthEnforcement}: from a failed augmentation, compared with the expected
 * ones, each once and no other; and from an index with the intercepted methods given by hand.
 */
final class BearerAuthRefusals {

    static final String PREFIX = "@BearerAuth on ";

    private BearerAuthRefusals() {
    }

    /** One expected error: its start after {@link #PREFIX}, and a part of the reason or the fix. */
    record Expected(String start, String part) {

        boolean matches(String message) {
            return message.startsWith(PREFIX + start) && message.contains(part);
        }
    }

    static void assertRefusals(Throwable thrown, List<Expected> expected) {
        List<String> refusals = refusals(thrown);
        assertAll("refusals: " + refusals + " of " + thrown,
                () -> assertAll(expected.stream().map(one -> () -> assertEquals(1,
                        refusals.stream().filter(one::matches).count(), "one refusal must be " + one))),
                () -> assertEquals(expected.size(), refusals.size(), "nothing else may be refused"));
    }

    /** Collects the refusals from the cause chain and the suppressed exceptions Quarkus attaches. */
    static List<String> refusals(Throwable thrown) {
        List<String> refusals = new ArrayList<>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> pending = new ArrayDeque<>();
        pending.push(thrown);
        while (!pending.isEmpty()) {
            Throwable current = pending.pop();
            if (!seen.add(current)) {
                continue;
            }
            if (current instanceof DeploymentException && current.getMessage() != null
                    && current.getMessage().startsWith(PREFIX)) {
                refusals.add(current.getMessage());
            }
            if (current.getCause() != null) {
                pending.push(current.getCause());
            }
            for (Throwable suppressed : current.getSuppressed()) {
                pending.push(suppressed);
            }
        }
        return refusals;
    }

    /** The class file of a class of the test class path, empty where there is none. */
    static byte[] classFile(DotName name) {
        String resource = name.toString().replace('.', '/') + ".class";
        try (InputStream stream = BearerAuthRefusals.class.getClassLoader().getResourceAsStream(resource)) {
            return stream == null ? new byte[0] : stream.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static DotName name(Class<?> type) {
        return DotName.createSimple(type.getName());
    }

    /**
     * The refusals for the given classes.
     *
     * @param beans      each bean class with the signatures of the methods the container intercepts for it
     * @param classFiles gives the class file of a class
     * @param others     the classes that are indexed and are no bean
     */
    static List<String> of(Map<Class<?>, Set<String>> beans, Function<DotName, byte[]> classFiles,
            Class<?>... others) throws IOException {
        List<Class<?>> indexed = new ArrayList<>(beans.keySet());
        indexed.addAll(List.of(others));
        Map<DotName, Set<String>> intercepted = new HashMap<>();
        beans.forEach((bean, signatures) -> intercepted.put(name(bean), signatures));
        return BearerAuthEnforcement.findUnenforced(Index.of(indexed.toArray(Class<?>[]::new)), intercepted,
                intercepted.keySet(), classFiles);
    }
}
