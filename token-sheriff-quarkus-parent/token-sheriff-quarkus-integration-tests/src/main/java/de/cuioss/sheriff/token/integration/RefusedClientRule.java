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
package de.cuioss.sheriff.token.integration;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.quarkus.validation.DiscoverableTokenValidationRule;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.pipeline.validator.TokenValidationRule;
import jakarta.enterprise.context.ApplicationScoped;

/**
 * A validation rule of the test application: it refuses the access tokens issued to the client
 * {@value #REFUSED_CLIENT} and no other token.
 * <p>
 * The extension finds the rule as a CDI bean and hands it to the validator. The integration tests send
 * a token of that client and expect the refusal, which shows the wiring in the native application.
 *
 * @since 1.0
 */
@ApplicationScoped
public class RefusedClientRule implements DiscoverableTokenValidationRule {

    /** The authorized party ({@code azp}) whose access tokens the rule refuses. */
    public static final String REFUSED_CLIENT = "rule-refused-client";

    private static final String AUTHORIZED_PARTY = "azp";

    @Override
    public TokenValidationRule getRule() {
        return (token, context) -> {
            var authorizedParty = token.getClaims().get(AUTHORIZED_PARTY);
            if (authorizedParty != null && REFUSED_CLIENT.equals(authorizedParty.getOriginalString())) {
                throw new TokenValidationException(SecurityEventCounter.EventType.CUSTOM_RULE_REJECTED,
                        "Access tokens of the client %s are refused".formatted(REFUSED_CLIENT));
            }
        };
    }
}
