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
package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.bff.quarkus.BffIdentityProvider;
import io.quarkus.security.runtime.QuarkusPrincipal;
import io.quarkus.security.runtime.QuarkusSecurityIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The limit of the step-up example of the integrator's guide, at its edge. The extension compares whole seconds, so
 * an action that counts fractions would refuse a session the step-up finds recent enough, and the browser would be
 * sent back and forth.
 */
@DisplayName("Step-up requirement of the test application")
class BffApplicationResourceTest {

    @ParameterizedTest(name = "{0} seconds")
    @CsvSource({"9, 200", "10, 200", "11, 403"})
    @DisplayName("Should compare the age of the authentication in whole seconds")
    void shouldCompareWholeSeconds(int age, int status) {
        long second;
        int answered;
        do {
            // Asked again when the second changed meanwhile, which changes the age
            second = Instant.now().getEpochSecond();
            answered = answerFor(Instant.ofEpochSecond(second - age));
        } while (Instant.now().getEpochSecond() != second);

        assertEquals(status, answered);
    }

    private static int answerFor(Instant authTime) {
        var identity = QuarkusSecurityIdentity.builder().setPrincipal(new QuarkusPrincipal("bff-user"))
                .addAttribute(BffIdentityProvider.AUTH_TIME, authTime).build();
        var resource = new BffApplicationResource(identity, (challenge, pendingAction) -> "/auth/step-up");
        try (var answer = resource.sensitive()) {
            return answer.getStatus();
        }
    }
}
