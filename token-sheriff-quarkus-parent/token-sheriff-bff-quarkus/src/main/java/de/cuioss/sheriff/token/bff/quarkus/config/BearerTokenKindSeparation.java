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
import de.cuioss.sheriff.token.quarkus.config.ConfigValueParser;
import de.cuioss.sheriff.token.quarkus.config.IssuerConfigResolver;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.validation.TokenType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import lombok.experimental.UtilityClass;
import org.eclipse.microprofile.config.Config;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Refuses an application whose bearer endpoints cannot tell an access token from the ID token of a login
 * ({@code BFF-12}).
 * <p>
 * The ID token of a login is signed by the issuer the access tokens come from. An endpoint that takes a
 * bearer token tells the two apart by one of these, and by nothing else:
 * <ul>
 *   <li>the audience of access tokens, {@code expected-access-token-audience} or {@code expected-audience} of
 *       the issuer entry, which names the API and not the client ({@link LoginIssuerAudience} keeps the client
 *       id out of it);</li>
 *   <li>a scope the endpoint requires, which an ID token does not carry;</li>
 *   <li>{@code access-token-required-claims} of the entry, when it names a claim other than the five every ID
 *       token carries;</li>
 *   <li>{@code expected-token-type} of the entry, when it names more than the general type {@code JWT}, which
 *       an identity provider gives its ID tokens as well.</li>
 * </ul>
 * An entry of the login that has none of them, in an application with a place that takes a bearer token
 * without a required scope, fails the start, unless it accepts that with
 * {@code shared-token-audience-allowed=true}. The entries read are those {@link LoginIssuerAudience} reads:
 * the enabled ones whose {@code issuer-identifier} is {@code sheriff.client.issuer}.
 *
 * @since 1.0
 */
@UtilityClass
class BearerTokenKindSeparation {

    private static final String MEDIA_TYPE_PREFIX = "application/";

    /** The type RFC 7519, section 5.1, gives every JWT: it names no kind. */
    private static final String GENERAL_TYPE = "jwt";

    /**
     * The claims OpenID Connect Core 1.0, section 2, requires of every ID token, as the validation requires
     * them of one: requiring one of them of an access token refuses no ID token. Any other claim is taken at
     * its word.
     */
    /** How the build describes a place an injected {@code JsonWebToken} or {@code Principal} is. */
    private static final String INJECTED_TOKEN = "an injected ";

    /** How the build describes a place an injected {@code Principal} is. */
    private static final String INJECTED_PRINCIPAL = INJECTED_TOKEN + "Principal at ";

    private static final Set<String> CLAIMS_OF_EVERY_ID_TOKEN = TokenType.ID_TOKEN.getMandatoryClaims().stream()
            .map(ClaimName::getName)
            .collect(Collectors.toUnmodifiableSet());

    /**
     * Reads the settings that separate the kinds of every issuer entry of the login.
     *
     * @param config    the application's configuration
     * @param client    the client the extension logs users in with
     * @param endpoints the places that take a bearer token without a required scope, as the build found them
     * @return the names of the entries that separate the kinds by nothing and accept that with
     *         {@code shared-token-audience-allowed=true}; empty when there is no such place or every entry
     *         separates them
     * @throws IllegalStateException if an entry separates the kinds by nothing and does not accept it; the
     *                               message names the entry, one of the places and the ways out
     */
    static List<String> entriesAcceptingIdTokens(Config config, ClientConfiguration client, List<String> endpoints) {
        if (endpoints.isEmpty()) {
            return List.of();
        }
        Optional<String> issuer = Optional.of(client.getIssuer());
        return IssuerConfigResolver.enabledIssuerNames(config).stream()
                .filter(entry -> issuer.equals(config.getOptionalValue(
                        JwtPropertyKeys.ISSUERS.ISSUER_IDENTIFIER.formatted(entry), String.class)))
                .filter(entry -> !separatesKinds(config, entry))
                .filter(entry -> acceptsIdTokens(config, entry, endpoints))
                .toList();
    }

    private static boolean separatesKinds(Config config, String entry) {
        return namesValue(config, JwtPropertyKeys.ISSUERS.EXPECTED_ACCESS_TOKEN_AUDIENCE.formatted(entry))
                || namesValue(config, JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(entry))
                || requiresClaimOfAccessTokens(config, entry)
                || expectsTypeOfAccessTokens(config, entry);
    }

    private static boolean namesValue(Config config, String listKey) {
        return !values(config, listKey).isEmpty();
    }

    private static List<String> values(Config config, String listKey) {
        return config.getOptionalValue(listKey, String.class).map(ConfigValueParser::splitCsv).orElseGet(List::of);
    }

    /** A list that names only claims every ID token carries separates nothing. */
    private static boolean requiresClaimOfAccessTokens(Config config, String entry) {
        return values(config, JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS.formatted(entry)).stream()
                .anyMatch(claim -> !CLAIMS_OF_EVERY_ID_TOKEN.contains(claim));
    }

    /** A blank type is no setting, and {@code JWT}, with or without {@code application/}, names no kind. */
    private static boolean expectsTypeOfAccessTokens(Config config, String entry) {
        String type = config.getOptionalValue(JwtPropertyKeys.ISSUERS.EXPECTED_TOKEN_TYPE.formatted(entry), String.class)
                .orElse("").strip().toLowerCase(Locale.ROOT);
        String shortForm = type.startsWith(MEDIA_TYPE_PREFIX) ? type.substring(MEDIA_TYPE_PREFIX.length()).strip() : type;
        return !shortForm.isEmpty() && !GENERAL_TYPE.equals(shortForm);
    }

    /**
     * @return {@code true}, the entry accepts that the ID token of a login passes as a bearer token
     * @throws IllegalStateException if it does not accept it
     */
    private static boolean acceptsIdTokens(Config config, String entry, List<String> endpoints) {
        String switchKey = JwtPropertyKeys.ISSUERS.SHARED_TOKEN_AUDIENCE_ALLOWED.formatted(entry);
        if (!config.getOptionalValue(switchKey, Boolean.class).orElse(Boolean.FALSE)) {
            throw refusal(entry, switchKey, endpoints);
        }
        return true;
    }

    private static IllegalStateException refusal(String entry, String switchKey, List<String> endpoints) {
        String audienceKey = JwtPropertyKeys.ISSUERS.EXPECTED_AUDIENCE.formatted(entry);
        String claimsKey = JwtPropertyKeys.ISSUERS.ACCESS_TOKEN_REQUIRED_CLAIMS.formatted(entry);
        String typeKey = JwtPropertyKeys.ISSUERS.EXPECTED_TOKEN_TYPE.formatted(entry);
        return new IllegalStateException("Issuer entry '" + entry + "' of the login cannot tell an access token from"
                + " the ID token of a login, which the same issuer signs: '" + audienceKey + "' names no audience"
                + " of access tokens, '" + claimsKey + "' no claim beyond those every ID token carries, '" + typeKey
                + "' no type of access tokens, and " + describe(endpoints) + " The ID token of a login would pass"
                + " there as a bearer token. Name the audience of your API in '" + audienceKey + "'; or require a"
                + " scope at every place that takes a bearer token; or set '" + claimsKey + "' to a claim only an"
                + " access token carries, or '" + typeKey + "' to the type of the access tokens of the issuer,"
                + " such as at+jwt (JWT names no kind)." + sentences(waysOutOfInjectedTokens(endpoints))
                + " If the ID token of a login is to pass as a bearer token,"
                + " accept it with '" + switchKey + "=true'.");
    }

    private static String sentences(List<String> sentences) {
        return sentences.stream().map(sentence -> " " + sentence + ".").collect(Collectors.joining());
    }

    /**
     * The ways out that hold for an injected {@code JsonWebToken} or {@code Principal} only. The producer of
     * the validation extension makes both from the bearer token of the request, also in an application that
     * logs users in: the {@code Principal} is never the logged-in user.
     *
     * @param endpoints the places without a required scope, as the build describes them
     * @return one sentence per way out, without the full stop; empty when no such type is injected
     */
    static List<String> waysOutOfInjectedTokens(List<String> endpoints) {
        if (endpoints.stream().noneMatch(endpoint -> endpoint.startsWith(INJECTED_TOKEN))) {
            return List.of();
        }
        String qualified = "Where a JsonWebToken or a Principal is injected, inject"
                + " @BearerToken(requiredScopes = ...) instead, which requires a scope";
        if (endpoints.stream().noneMatch(endpoint -> endpoint.startsWith(INJECTED_PRINCIPAL))) {
            return List.of(qualified);
        }
        return List.of(qualified, "An injected Principal is the one of the bearer token and not the logged-in"
                + " user: an application that only logs users in injects the SecurityIdentity of Quarkus");
    }

    /**
     * @param endpoints the places without a required scope, at least one
     * @return a clause that names the first of them and how many there are
     */
    static String describe(List<String> endpoints) {
        String first = endpoints.getFirst() + " takes a bearer token without a required scope";
        return endpoints.size() == 1 ? first + "." : first + " (" + endpoints.size() + " such places in all).";
    }
}
