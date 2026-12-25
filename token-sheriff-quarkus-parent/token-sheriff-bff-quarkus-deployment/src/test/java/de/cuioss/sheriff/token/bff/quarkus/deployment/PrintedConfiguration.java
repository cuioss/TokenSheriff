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
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import io.quarkus.test.QuarkusExtensionTest;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * The minimal configuration the integrator's guide and the configuration reference print, and an application that
 * is configured with it.
 */
final class PrintedConfiguration {

    private static final String HEADING = "== Minimal ";
    private static final String FENCE = "\n----\n";
    static final String GUIDE = "doc/bff/integrator-guide.adoc";
    static final String REFERENCE = "token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/resources/"
            + "META-INF/quarkus-config-doc.adoc";
    static final String ISSUER_ENTRY = "sheriff.token.issuers.";
    static final String AUDIENCE_DECISION = "audience-validation-disabled";

    private PrintedConfiguration() {
    }

    /** The first listing below the heading of the minimal configuration, as it is printed. */
    static String printed(String document) {
        Path root = Path.of("").toAbsolutePath();
        while (!Files.exists(root.resolve(GUIDE))) {
            root = root.getParent();
        }
        try {
            String text = Files.readString(root.resolve(document)).replace("\r\n", "\n");
            int start = text.indexOf(FENCE, text.indexOf(HEADING)) + FENCE.length();
            return text.substring(start, text.indexOf(FENCE, start));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** An application with the printed keys {@code kept} accepts, and the secret the listing refers to. */
    static QuarkusExtensionTest application(Predicate<String> kept) {
        Properties properties = new Properties();
        try {
            properties.load(new StringReader(printed(GUIDE)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return configured(new QuarkusExtensionTest()
                .withApplicationRoot(jar -> jar.addClasses(PrintedConfiguration.class))
                .overrideConfigKey("quarkus.http.test-port", "0")
                .overrideConfigKey("BFF_CLIENT_SECRET", "boot-client-secret"), properties, kept);
    }

    private static QuarkusExtensionTest configured(QuarkusExtensionTest application, Properties properties,
            Predicate<String> kept) {
        properties.stringPropertyNames().stream().filter(kept)
                .forEach(key -> application.overrideConfigKey(key, properties.getProperty(key)));
        return application;
    }

    static void assertCause(Throwable thrown, Class<? extends Throwable> type, String text) {
        for (Throwable current = thrown; current != null; current = current.getCause()) {
            if (type.isInstance(current) && String.valueOf(current.getMessage()).contains(text)) {
                return;
            }
        }
        fail("expected a " + type.getSimpleName() + " with '" + text + "' in the cause chain", thrown);
    }
}
