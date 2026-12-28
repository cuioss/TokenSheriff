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
package de.cuioss.sheriff.token.client;

import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;

/**
 * The one issuer of the client tests: the configuration, the provider document and the tokens of a test
 * name the same issuer, as they do for a real provider. A grant refuses a token of another issuer than the
 * configured one ({@code CLIENT-16}), so a fixture that mixed two would test the refusal only.
 */
public final class ClientFixtures {

    /** The issuer the configuration, the provider document and the tokens of a test share. */
    public static final String ISSUER = "https://issuer.example.com";

    private ClientFixtures() {
        // utility class
    }

    /** @return a generated access token of {@link #ISSUER} */
    public static TestTokenHolder accessToken() {
        return issuedBy(TestTokenGenerators.accessTokens().next(), ISSUER);
    }

    /** @return a generated ID token of {@link #ISSUER} */
    public static TestTokenHolder idToken() {
        return issuedBy(TestTokenGenerators.idTokens().next(), ISSUER);
    }

    /**
     * @param holder the token to change
     * @param issuer the issuer it names from now on
     * @return {@code holder}
     */
    public static TestTokenHolder issuedBy(TestTokenHolder holder, String issuer) {
        return holder.withClaim(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(issuer));
    }
}
