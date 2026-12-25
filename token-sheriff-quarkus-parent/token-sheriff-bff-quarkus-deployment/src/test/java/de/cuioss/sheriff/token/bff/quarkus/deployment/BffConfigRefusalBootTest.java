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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * The configuration refusals of {@code BFF-8} at the start of a real application: a key the extension does
 * not know, a key whose feature is absent, a limit outside its bounds, a key set while the extension is off,
 * and the misconfigured default view of {@code BFF-9}.
 * <p>
 * One {@link QuarkusExtensionTest} boots one application, so each refusal is its own nested class. The test
 * method of each is never invoked: {@code assertException} asserts the failed start.
 */
@Tag("quarkus-boot")
@DisplayName("A misconfigured BFF extension fails the start")
class BffConfigRefusalBootTest {

    private static final String UNKNOWN_KEY = "sheriff.bff.sesion.lifetime";

    private static void shouldNotHaveStarted() {
        fail("the application should not have started");
    }

    @Nested
    @DisplayName("A key the extension does not know")
    class UnknownKey {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
                .overrideConfigKey(UNKNOWN_KEY, "PT1H")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown, UNKNOWN_KEY));

        @Test
        @DisplayName("fails the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("Client scopes without openid")
    class ScopesWithoutOpenid {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
                .overrideConfigKey(ClientRuntimeConfig.SCOPES, "profile,email")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown, ClientRuntimeConfig.SCOPES));

        @Test
        @DisplayName("fail the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("The printed issuer entry without its audience decision")
    class IssuerWithoutAudienceDecision {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = PrintedConfiguration
                .application(key -> !key.endsWith(PrintedConfiguration.AUDIENCE_DECISION))
                .assertException(thrown -> PrintedConfiguration.assertCause(thrown, IllegalArgumentException.class,
                        "expectedAudience must be non-empty for issuer"));

        @Test
        @DisplayName("fails the start, with the message the guide names")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("A key whose feature is absent")
    class KeyOfAbsentFeature {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
                .overrideConfigKey(BffRuntimeConfig.STEP_UP_LIFETIME, "PT3M")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown,
                        BffRuntimeConfig.STEP_UP_LIFETIME));

        @Test
        @DisplayName("fails the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("A limit outside its bounds")
    class LimitOutOfBounds {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
                .overrideConfigKey(BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL, "5")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown,
                        BffRuntimeConfig.PENDING_LOGIN_MAX_TOTAL));

        @Test
        @DisplayName("fails the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("A default view that names a claim outside the allowlist")
    class MisconfiguredDefaultView {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
                .overrideConfigKey(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS, "name")
                .overrideConfigKey(BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW, "name,email")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown,
                        BffRuntimeConfig.SESSION_INFO_DEFAULT_VIEW));

        @Test
        @DisplayName("fails the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("A list key written element by element while the extension is not switched on")
    class IndexedKeyWhileOff {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
                .withEmptyApplication()
                .overrideConfigKey(BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS + "[0]", "email")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown,
                        "'" + BffRuntimeConfig.SESSION_INFO_ALLOWED_CLAIMS + "' is set"));

        @Test
        @DisplayName("fails the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }

    @Nested
    @DisplayName("A key of the extension while the extension is not switched on")
    class KeyWhileOff {

        @RegisterExtension
        static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
                .withEmptyApplication()
                .overrideConfigKey(BffRuntimeConfig.ROOT_PATH, "/bff")
                .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown, BffRuntimeConfig.ROOT_PATH));

        @Test
        @DisplayName("fails the start, naming the key")
        void shouldFailStart() {
            shouldNotHaveStarted();
        }
    }
}
