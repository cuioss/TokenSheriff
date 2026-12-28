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
package de.cuioss.sheriff.token.client.internal;

import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.commons.events.SecurityEventCounter.EventType;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;

import org.jspecify.annotations.Nullable;

import java.util.Objects;

/**
 * The one place that compares what a provider hands the client with the provider the client is configured
 * for ({@code CLIENT-16}): the issuer of a provider document before the first request of an operation, and
 * the {@code iss} of a token a grant returned.
 * <p>
 * Every comparison is exact, character by character. Nothing is normalised: neither letter case nor a
 * default port nor a trailing slash (OpenID Connect Core 1.0 section 3.1.3.7, OpenID Connect Discovery 1.0
 * section 4.3, RFC 9207 section 2.4). No refusal repeats a value the provider sent.
 *
 * @since 1.0
 * @author Oliver Wolff
 */
public final class ProviderBinding {

    private static final String SLASH = "/";

    private ProviderBinding() {
        // utility class
    }

    /**
     * Refuses a provider document that names another issuer than the configuration. It is called before the
     * first request of an operation, so no code, token or client credential reaches the other provider.
     * <p>
     * A document that names no issuer is accepted: it is one a caller built by hand, since the discovery
     * resolver never returns one, and there is nothing to compare.
     *
     * @param configuration  the client configuration; must not be {@code null}
     * @param documentIssuer the {@code issuer} of the provider document the operation was handed, or
     *                       {@code null} when the document names none
     * @throws ClientProtocolException if the document names an issuer that is not exactly the configured one
     */
    public static void requireDocumentOf(ClientConfiguration configuration, @Nullable String documentIssuer) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        if (documentIssuer == null || documentIssuer.equals(configuration.getIssuer())) {
            return;
        }
        throw new ClientProtocolException("provider metadata names another issuer than the client configuration"
                + slashHint(configuration.getIssuer(), documentIssuer) + "; nothing was sent");
    }

    /**
     * Refuses a validated token whose {@code iss} is not the configured issuer. The validator behind the
     * bridges may trust several issuers, so that a token it accepted can still belong to another provider.
     *
     * @param configuration the client configuration; must not be {@code null}
     * @param token         the validated token; must not be {@code null}
     * @param tokenName     how the refusal names the token, for example {@code "access token"}; must not be
     *                      {@code null}
     * @throws TokenValidationException with {@link EventType#ISSUER_MISMATCH} if the token names another
     *                                  issuer or none
     */
    public static void requireIssuedByConfiguredIssuer(ClientConfiguration configuration, TokenContent token,
            String tokenName) {
        Objects.requireNonNull(configuration, "configuration must not be null");
        Objects.requireNonNull(token, "token must not be null");
        Objects.requireNonNull(tokenName, "tokenName must not be null");
        if (!configuration.getIssuer().equals(issuerOf(token))) {
            throw new TokenValidationException(EventType.ISSUER_MISMATCH,
                    tokenName + " was not issued by the issuer of the configured client");
        }
    }

    /**
     * Says whether two issuers that differ do so by one trailing slash only, as a hint for the message of a
     * refusal: such a difference is a mistake of the configuration and not an attack.
     *
     * @param configured the configured issuer; must not be {@code null}
     * @param other      the issuer it was compared with; must not be {@code null}
     * @return the hint, starting with a space, or an empty text when the difference is another one
     */
    public static String slashHint(String configured, String other) {
        boolean slashOnly = (configured + SLASH).equals(other) || (other + SLASH).equals(configured);
        return slashOnly
                ? " (the two differ by a trailing slash only; the comparison is exact, so configure the issuer"
                        + " exactly as the provider names itself)"
                : "";
    }

    private static String issuerOf(TokenContent token) {
        // TokenContent.getIssuer() throws for a token without the claim; such a token is refused as one of
        // another issuer.
        var issuer = token.getClaims().get(ClaimName.ISSUER.getName());
        return issuer == null ? "" : Objects.requireNonNullElse(issuer.getOriginalString(), "");
    }
}
