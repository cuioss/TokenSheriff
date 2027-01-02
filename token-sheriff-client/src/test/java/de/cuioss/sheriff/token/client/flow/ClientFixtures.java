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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.test.TestTokenHolder;
import de.cuioss.sheriff.token.validation.test.generator.TestTokenGenerators;
import de.cuioss.test.generator.Generators;
import mockwebserver3.RecordedRequest;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * The one issuer of the client tests: the configuration, the provider document and the tokens of a test
 * name the same issuer, as they do for a real provider. A grant refuses a token of another issuer than the
 * configured one ({@code CLIENT-8}), so a fixture that mixed two would test the refusal only.
 * <p>
 * It also holds the one configuration factory of the flow tests and the one copy of the default
 * authorization URL the request tests pin.
 */
public final class ClientFixtures {

    /** The issuer the configuration, the provider document and the tokens of a test share. */
    public static final String ISSUER = "https://issuer.example.com";

    /** The single, exact redirect URI of the client {@link #confidentialClient()} builds. */
    public static final String REDIRECT_URI = "https://rp.example.com/callback";

    /** The authorization endpoint the request tests build their URLs for. */
    public static final String AUTHORIZATION_ENDPOINT = ISSUER + "/authorize";

    /** The client id {@link #defaultAuthorizationUrl(FlowContext)} is written for. */
    public static final String GOLDEN_CLIENT_ID = "client-1";

    private ClientFixtures() {
        // utility class
    }

    /**
     * The one configuration factory of the flow tests: a confidential client of {@link #ISSUER} with a
     * generated id and secret, {@code client_secret_basic}, the scope {@code openid} and
     * {@link #REDIRECT_URI}. It allows neither cleartext nor loopback; a test against the mock server adds
     * what it needs to the returned builder.
     *
     * @return the builder, for the caller to extend and build
     */
    public static ClientConfiguration.ClientConfigurationBuilder confidentialClient() {
        return ClientConfiguration.builder()
                .issuer(ISSUER)
                .clientId(Generators.letterStrings(4, 16).next())
                .clientSecret(Generators.letterStrings(8, 20).next())
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .scope("openid")
                .redirectUri(REDIRECT_URI);
    }

    /**
     * The authorization URL of a default request, in the documented parameter order and encoding, for
     * the client {@code confidentialClient().clientId(GOLDEN_CLIENT_ID).scope("profile")} at
     * {@link #AUTHORIZATION_ENDPOINT}. The literal is the contract, so it is written here once.
     *
     * @param context the flow context whose {@code state}, {@code nonce} and challenge the URL carries
     * @return the expected URL
     */
    public static String defaultAuthorizationUrl(FlowContext context) {
        return AUTHORIZATION_ENDPOINT
                + "?scope=openid+profile"
                + "&response_type=code"
                + "&redirect_uri=https%3A%2F%2Frp.example.com%2Fcallback"
                + "&state=" + context.state()
                + "&code_challenge_method=S256"
                + "&nonce=" + context.nonce()
                + "&client_id=" + GOLDEN_CLIENT_ID
                + "&code_challenge=" + context.pkceChallenge().codeChallenge()
                + "&response_mode=form_post";
    }

    /**
     * @param request a recorded request with a form body
     * @return the decoded form parameters, every value of a name in the order it was sent
     */
    public static Map<String, List<String>> formParameters(RecordedRequest request) {
        return Arrays.stream(Objects.requireNonNull(request.getBody(), "the request has a body").utf8().split("&"))
                .map(pair -> pair.split("=", 2))
                .collect(Collectors.groupingBy(pair -> URLDecoder.decode(pair[0], StandardCharsets.UTF_8),
                        Collectors.mapping(pair -> URLDecoder.decode(pair[1], StandardCharsets.UTF_8),
                                Collectors.toList())));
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
