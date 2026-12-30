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
package de.cuioss.sheriff.token.integration.token;

import de.cuioss.sheriff.token.integration.BaseIntegrationTest;
import de.cuioss.sheriff.token.integration.TestRealm;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;

import java.time.Duration;

import static de.cuioss.sheriff.token.integration.token.RefusedGenuineTokenSpecIT.assertAccepted;
import static de.cuioss.sheriff.token.integration.token.RefusedGenuineTokenSpecIT.assertRefusedAsInvalidToken;
import static de.cuioss.sheriff.token.integration.token.RefusedGenuineTokenSpecIT.call;
import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A genuine token whose expiry has passed is refused by the running application (RFC 7519 section
 * 4.1.4: a token must not be accepted on or after its expiration time).
 * <p>
 * The token is one Keycloak issued with a lifetime of 35 seconds, and the application accepts it
 * first. The application allows a clock skew of 60 seconds
 * ({@code IssuerConfig.DEFAULT_CLOCK_SKEW_SECONDS}), so the refusal is due about 95 seconds after
 * issue. The token is not sent again before that, so the class adds one accepted token and no cache
 * hit to the counters the other classes read.
 * <p>
 * The class runs concurrently with the others, as {@code RefreshProductionPathSpecIT} does, so that its
 * wait does not hold the whole run.
 */
@DisplayName("An expired genuine token is refused")
@Execution(ExecutionMode.CONCURRENT)
class ExpiredTokenSpecIT extends BaseIntegrationTest {

    /** Lifetime of 35 seconds plus the clock skew of 60 seconds, with a margin for a loaded machine. */
    private static final Duration EXPIRY_BUDGET = Duration.ofSeconds(180);

    /** {@code IssuerConfig.DEFAULT_CLOCK_SKEW_SECONDS}: the issuer of the integration realm sets no other. */
    private static final long CLOCK_SKEW_SECONDS = 60;

    @Test
    @DisplayName("should accept a short-lived genuine token and refuse it once its expiry has passed")
    void shouldRefuseTokenAfterItsExpiry() {
        TestRealm.TokenResponse acquired = TestRealm.createShortLivedTokenRealm().obtainValidToken();
        assertNotNull(acquired.expiresInSeconds(), "Keycloak must report the access-token lifetime");
        String accessToken = acquired.accessToken();
        assertAccepted(accessToken);

        // Nothing is asked before the lifetime and the clock skew are over; from then on the application decides
        await("the application to refuse the expired token")
                .pollDelay(Duration.ofSeconds(acquired.expiresInSeconds() + CLOCK_SKEW_SECONDS))
                .atMost(EXPIRY_BUDGET)
                .pollInterval(Duration.ofSeconds(5))
                .until(() -> call(accessToken).extract().statusCode() == 401);

        assertRefusedAsInvalidToken(accessToken);
    }
}
