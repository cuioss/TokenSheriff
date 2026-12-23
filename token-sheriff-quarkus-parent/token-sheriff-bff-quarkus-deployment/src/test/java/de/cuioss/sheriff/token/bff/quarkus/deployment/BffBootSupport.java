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

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import io.quarkus.test.QuarkusExtensionTest;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * What the boot tests of the BFF extension share: an application with the extension switched on over a
 * client whose identity provider does not answer, and the assertion on a refused start.
 */
final class BffBootSupport {

    /** An issuer on the loopback interface that refuses every connection. */
    static final String UNREACHABLE_ISSUER = "http://127.0.0.1:1";

    private BffBootSupport() {
    }

    /** An application without beans of its own, with the extension switched on over a shared-secret client. */
    static QuarkusExtensionTest enabledApplication() {
        // The started application loads the test class again, and with it this class: it is part of the root.
        return new QuarkusExtensionTest()
                .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class))
                .overrideConfigKey("quarkus.http.test-port", "0")
                .overrideConfigKey(BffRuntimeConfig.ENABLED, "true")
                .overrideConfigKey(ClientRuntimeConfig.ISSUER, UNREACHABLE_ISSUER)
                .overrideConfigKey(ClientRuntimeConfig.CLIENT_ID, "bff-boot-client")
                .overrideConfigKey(ClientRuntimeConfig.CLIENT_SECRET, "bff-boot-client-secret")
                .overrideConfigKey(ClientRuntimeConfig.REDIRECT_URI, "https://app.example.com/auth/callback")
                .overrideConfigKey(ClientRuntimeConfig.SCOPES, "openid")
                .overrideConfigKey(ClientRuntimeConfig.ALLOW_INSECURE_HTTP, "true")
                .overrideConfigKey(ClientRuntimeConfig.ALLOW_LOOPBACK_EGRESS, "true");
    }

    /**
     * Asserts that {@code thrown}, or an exception in its cause chain, is the
     * {@link IllegalStateException} of the configuration check that names {@code key}, wherever Quarkus
     * wrapped it.
     *
     * @param thrown the failure of the start
     * @param key    the configuration key the failure must name
     */
    static void assertRefusedNaming(Throwable thrown, String key) {
        assertNotNull(thrown, "the application must not start");
        Throwable current = thrown;
        while (current != null) {
            if (current instanceof IllegalStateException && current.getMessage() != null
                    && current.getMessage().contains(key)) {
                return;
            }
            current = current.getCause();
        }
        fail("the failure must be an IllegalStateException naming " + key + ", but the cause chain was: " + thrown);
    }
}
