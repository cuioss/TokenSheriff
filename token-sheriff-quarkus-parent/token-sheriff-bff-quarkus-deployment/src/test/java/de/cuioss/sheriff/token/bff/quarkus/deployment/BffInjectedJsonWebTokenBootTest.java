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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * An application that injects the {@code JsonWebToken} of the validation extension does not start with the
 * entry {@link BffBearerKindSeparationBootTest} refuses ({@code BFF-12}): the producer validates the bearer
 * token of the request without a required scope, so the ID token of a login would pass there. The refusal
 * names the injection point and the qualifier that requires a scope.
 */
@Tag("quarkus-boot")
@DisplayName("An injected JsonWebToken without a check that separates the kinds of token")
class BffInjectedJsonWebTokenBootTest {

    /** The field of {@link InjectedJsonWebTokenBean}, as the build describes it. */
    private static final String INJECTED = "an injected JsonWebToken at field " + InjectedJsonWebTokenBean.class.getName()
            + "#token";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.loginEntryWithoutSeparation(InjectedJsonWebTokenBean.class)
            .assertException(thrown -> BffBootSupport.assertRefusedNaming(thrown,
                    INJECTED + " takes a bearer token without a required scope.",
                    "inject @BearerToken(requiredScopes = ...) instead"));

    @Test
    @DisplayName("fails the start, naming the injection point and the ways out")
    void shouldFailStart() {
        fail("the application should not have started");
    }
}
