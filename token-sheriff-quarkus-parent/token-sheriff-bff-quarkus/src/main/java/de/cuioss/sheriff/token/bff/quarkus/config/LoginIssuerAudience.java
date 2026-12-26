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
package de.cuioss.sheriff.token.bff.quarkus.config;

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.client.quarkus.config.ClientRuntimeConfig;
import de.cuioss.sheriff.token.quarkus.config.ConfigValueParser;
import de.cuioss.sheriff.token.quarkus.config.IssuerConfigResolver;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import lombok.experimental.UtilityClass;
import org.eclipse.microprofile.config.Config;

import java.util.List;
import java.util.Optional;

/**
 * Keeps the client id out of the audiences of bearer tokens ({@code BFF-12}).
 * <p>
 * The ID token of a login names the client as its audience. Where the audience list of access tokens of
 * the login's issuer holds the client id as well, every endpoint that takes a bearer token accepts that ID
 * token. The list is {@code expected-access-token-audience} of the issuer entry when that key names a value,
 * and {@code expected-audience} otherwise ({@code VALIDATION-8.8}). It is read whatever
 * {@code audience-validation-disabled} says: that key lets an entry go without a list, and a list that is set
 * is checked all the same.
 * <p>
 * The entries read are the enabled ones whose {@code issuer-identifier} is {@code sheriff.client.issuer}.
 * {@link LoginIssuerAudienceDefault} gives the same entries their ID-token audience.
 *
 * @since 1.0
 */
@UtilityClass
class LoginIssuerAudience {

    /**
     * Reads the audience list of access tokens of every issuer entry of the login.
     *
     * @param config the application's configuration
     * @param client the client the extension logs users in with
     * @return the names of the entries whose list holds the client id and that accept it with
     *         {@code shared-token-audience-allowed=true}; empty when no list holds it
     * @throws IllegalStateException if a list holds the client id and the entry does not accept it; the
     *                               message names the key of the list and the ways out
     */
    static List<String> entriesAcceptingClientId(Config config, ClientConfiguration client) {
        Optional<String> issuer = Optional.of(client.getIssuer());
        return IssuerConfigResolver.enabledIssuerNames(config).stream()
                .filter(entry -> issuer.equals(config.getOptionalValue(
                        JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(entry), String.class)))
                .filter(entry -> acceptsClientId(config, entry, client.getClientId()))
                .toList();
    }

    /**
     * @return whether the list of access tokens of {@code entry} holds the client id, which the entry accepts
     * @throws IllegalStateException if the list holds it and the entry does not accept it
     */
    private static boolean acceptsClientId(Config config, String entry, String clientId) {
        String listKey = keyOfAccessTokenAudience(config, entry);
        if (!values(config, listKey).contains(clientId)) {
            return false;
        }
        String switchKey = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(entry);
        if (!config.getOptionalValue(switchKey, Boolean.class).orElse(Boolean.FALSE)) {
            throw refusal(entry, listKey, switchKey);
        }
        return true;
    }

    /** The key of the list an access token of the entry is checked against. */
    private static String keyOfAccessTokenAudience(Config config, String entry) {
        String ownList = JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(entry);
        return values(config, ownList).isEmpty() ? JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(entry) : ownList;
    }

    private static List<String> values(Config config, String listKey) {
        return config.getOptionalValue(listKey, String.class).map(ConfigValueParser::splitCsv).orElseGet(List::of);
    }

    private static IllegalStateException refusal(String entry, String listKey, String switchKey) {
        return new IllegalStateException("'" + listKey + "' holds the client id of '" + ClientRuntimeConfig.CLIENT_ID
                + "' as an audience of access tokens. The ID token of a login names the client as its audience, so"
                + " every endpoint that takes a bearer token would accept it. Remove the client id from the list:"
                + " the BFF extension checks the ID token of a login against the client by itself, and the list"
                + " names the audience of your API alone. If the audience of your API is the client id, accept it"
                + " with '" + switchKey + "=true'. An application that takes no bearer tokens sets '"
                + JwtPropertyKeys.ISSUERS.AUDIENCE_VALIDATION_DISABLED.formatted(entry) + "=true' in place of the list;"
                + " one that takes them must not, because the ID token of a login then passes without an audience"
                + " check.");
    }
}
