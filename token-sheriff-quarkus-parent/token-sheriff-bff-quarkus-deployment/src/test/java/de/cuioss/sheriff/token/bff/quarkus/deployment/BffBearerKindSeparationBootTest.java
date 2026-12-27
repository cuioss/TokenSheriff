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
 * An application whose bearer endpoints cannot tell an access token from the ID token of a login does not
 * start ({@code BFF-12}): the issuer entry of the login names no audience of access tokens and no other check
 * that separates the kinds, and a method takes a bearer token without a required scope. The build finds the
 * method and the start reads the settings, so this is the test of the two together.
 * <p>
 * The same entry starts an application with the switch that accepts it
 * ({@link BffBearerKindSeparationAcceptedBootTest}), with a required scope at every place that takes a bearer
 * token ({@link BffBearerKindSeparationScopeBootTest}), with {@code access-token-required-claims}
 * ({@link BffBearerKindSeparationRequiredClaimsBootTest}) and without a place that takes a bearer token
 * ({@link BffBearerKindSeparationLoginOnlyBootTest}).
 */
@Tag("quarkus-boot")
@DisplayName("Bearer endpoints without a check that separates the kinds of token")
class BffBearerKindSeparationBootTest {

    private static final String ENTRY = BffBootSupport.LOGIN_ENTRY;
    /** The method of {@link UnscopedBearerBean}, as the build describes it. */
    private static final String UNSCOPED_ENDPOINT = "@BearerAuth on method " + UnscopedBearerBean.class.getName()
            + "#call";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.loginEntryWithoutSeparation(UnscopedBearerBean.class)
            .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown, "Issuer entry '" + ENTRY + "' of the login",
                    UNSCOPED_ENDPOINT + " takes a bearer token without a required scope.",
                    JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(ENTRY) + "=true"));

    @Test
    @DisplayName("fails the start, naming the entry, the endpoint and the switch")
    void shouldFailStart() {
        fail("the application should not have started");
    }
}
