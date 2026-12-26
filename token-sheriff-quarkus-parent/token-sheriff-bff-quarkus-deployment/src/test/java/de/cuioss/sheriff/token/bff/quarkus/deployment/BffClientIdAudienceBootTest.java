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

import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import io.quarkus.test.QuarkusExtensionTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * The client id is no audience of bearer tokens ({@code BFF-12}): an application that lists it beside the
 * audience of its API does not start, and the refusal is that of the extension, which names the key of the
 * list, and not that of the validation library. {@link BffClientIdAudienceAcceptedBootTest} starts the same
 * application with the switch that accepts the client id.
 */
@Tag("quarkus-boot")
@DisplayName("The client id in the audience list of the login's issuer")
class BffClientIdAudienceBootTest {

    static final String ENTRY = "main";
    static final String API = "https://api";
    /** The client id of {@link BffBootSupport#enabledApplication()}. */
    static final String CLIENT_ID = "bff-boot-client";
    private static final String EXPECTED_AUDIENCE = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(ENTRY);

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = clientIdBesideApi()
            .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown, "'" + EXPECTED_AUDIENCE + "'"));

    /** An application whose login issuer has the entry {@code main}, which expects the client id and the API. */
    static QuarkusExtensionTest clientIdBesideApi() {
        return BffBootSupport.enabledApplication()
                .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, BffClientIdAudienceBootTest.class))
                .overrideConfigKey(JwtPropertyKeys.ISSUERS.ENABLED.formatted(ENTRY), "true")
                .overrideConfigKey(JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(ENTRY),
                        BffBootSupport.UNREACHABLE_ISSUER)
                .overrideConfigKey(JwtPropertyKeys.ISSUERS.JWKS_CONTENT.formatted(ENTRY), "{\"keys\":[]}")
                .overrideConfigKey(EXPECTED_AUDIENCE, CLIENT_ID + "," + API);
    }

    @Test
    @DisplayName("fails the start, naming the list")
    void shouldFailStart() {
        fail("the application should not have started");
    }
}
