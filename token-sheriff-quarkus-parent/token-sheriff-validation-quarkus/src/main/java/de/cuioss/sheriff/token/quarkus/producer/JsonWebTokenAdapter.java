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
package de.cuioss.sheriff.token.quarkus.producer;

import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.TokenContent;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.tools.logging.CuiLogger;
import org.eclipse.microprofile.jwt.JsonWebToken;

import java.time.OffsetDateTime;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Adapter that wraps a {@link TokenContent} to provide the
 * {@link JsonWebToken} interface for MicroProfile JWT Auth compatibility.
 * <p>
 * This enables standard MP-JWT CDI injection:
 * <pre>{@code
 * @Inject JsonWebToken callerPrincipal;
 * @Inject Principal principal;
 * }</pre>
 * <p>
 * {@link #getName()} returns the first claim present of {@code upn}, {@code preferred_username} and
 * {@code sub}. With many identity providers a user can change {@code preferred_username}, and a name
 * given up by one user can be taken by another. Use {@code getName()} for display only, and key stored
 * data by the issuer ({@link #getIssuer()}) together with the subject ({@link #getSubject()}).
 * {@code getSubject()} is {@code null} for a token without {@code sub}, which an issuer configured with
 * {@code claim-sub-optional} accepts: refuse such a token before the key is used, or two users of that
 * issuer share one key.
 *
 * @since 1.0
 */
public final class JsonWebTokenAdapter implements JsonWebToken {

    private static final CuiLogger LOGGER = new CuiLogger(JsonWebTokenAdapter.class);

    private final TokenContent delegate;
    private final Supplier<Map<String, Object>> payloadSource;
    private final AtomicReference<Map<String, Object>> payload = new AtomicReference<>();

    /**
     * An adapter that knows the claims of the token content only. A claim without a known type is then
     * returned as text, also when the token holds a boolean, a number or an object.
     *
     * @param delegate the validated token
     */
    public JsonWebTokenAdapter(TokenContent delegate) {
        this(delegate, Map::of);
    }

    /**
     * An adapter that returns a claim without a known type as the JSON value the token holds.
     *
     * @param delegate      the validated token
     * @param payloadSource gives the payload of that token as native JSON values, as
     *                      {@code TokenValidator#getRawClaims} does; it is asked when such a claim is
     *                      first read, and its answer is kept. Two threads that read at the same moment
     *                      may both ask it
     */
    public JsonWebTokenAdapter(TokenContent delegate, Supplier<Map<String, Object>> payloadSource) {
        this.delegate = Objects.requireNonNull(delegate);
        this.payloadSource = Objects.requireNonNull(payloadSource);
    }

    /**
     * Returns the principal name using the MP-JWT fallback chain:
     * {@code upn} -> {@code preferred_username} -> {@code sub}.
     */
    @Override
    public String getName() {
        return delegate.getClaimOption(ClaimName.UPN)
                .map(ClaimValue::getOriginalString)
                .or(() -> delegate.getClaimOption(ClaimName.PREFERRED_USERNAME).map(ClaimValue::getOriginalString))
                .or(delegate::getSubject)
                .orElse(null);
    }

    @Override
    public String getRawToken() {
        return delegate.getRawToken();
    }

    @Override
    public String getIssuer() {
        return delegate.getIssuer();
    }

    @Override
    public String getSubject() {
        return delegate.getSubject()
                .orElse(null);
    }

    @Override
    public Set<String> getAudience() {
        return delegate.getClaimOption(ClaimName.AUDIENCE)
                .map(ClaimValue::getAsList)
                .<Set<String>>map(list -> new LinkedHashSet<>(list))
                .orElse(Set.of());
    }

    @Override
    public String getTokenID() {
        return delegate.getClaimOption(ClaimName.TOKEN_ID)
                .map(ClaimValue::getOriginalString)
                .orElse(null);
    }

    @Override
    public long getExpirationTime() {
        return delegate.getExpirationDateTime().toEpochSecond();
    }

    @Override
    public long getIssuedAtTime() {
        return delegate.getIssuedAtDateTime().toEpochSecond();
    }

    @Override
    public Set<String> getGroups() {
        return delegate.getClaimOption(ClaimName.GROUPS)
                .map(ClaimValue::getAsList)
                .<Set<String>>map(list -> new LinkedHashSet<>(list))
                .orElse(Set.of());
    }

    @Override
    public Set<String> getClaimNames() {
        return delegate.getClaimNames();
    }

    @Override
    public boolean containsClaim(String claimName) {
        return delegate.getClaims().containsKey(claimName);
    }

    /**
     * Returns a claim in the type the interface names for it, where the claim has one: a date as seconds
     * since the epoch ({@code Long}), a list of strings as {@code Set<String>}, a string as {@code String}.
     * <p>
     * A claim without a known type is returned as the JSON value the token holds: a {@code Boolean}, a
     * {@code Number} as the parser read it, a {@code String}, an unmodifiable {@code Map<String, Object>}
     * for an object and an unmodifiable {@code List<Object>} for an array. These are plain Java values,
     * not the {@code jakarta.json} types. Where the payload does not hold the claim, as for one a claim
     * mapper added, or cannot be read, the claim is returned as text.
     * <p>
     * A claim mapper of the application changes what {@code TokenContent} holds, not what this method
     * returns for a claim without a known type: where the token holds a claim of that name, its JSON
     * value is returned, also when a mapper gave the claim another value. {@link #containsClaim} and
     * {@link #getClaimNames} follow the token content. Read a mapped claim from the token content.
     *
     * @param claimName the name of the claim
     * @return the value, or {@code null} when the token has no such claim
     */
    @Override
    @SuppressWarnings("unchecked")
    public <T> T getClaim(String claimName) {
        var claimValue = delegate.getClaims().get(claimName);
        if (claimValue == null) {
            return null;
        }
        var knownClaim = ClaimName.fromString(claimName);
        if (knownClaim.isPresent()) {
            var type = knownClaim.get().getValueType();
            return (T) switch (type) {
                case DATETIME -> Optional.ofNullable(claimValue.getDateTime()).map(OffsetDateTime::toEpochSecond).orElse(null);
                case STRING_LIST -> new LinkedHashSet<>(claimValue.getAsList());
                default -> claimValue.getOriginalString();
            };
        }
        Object jsonValue = payload().get(claimName);
        return (T) (jsonValue == null ? claimValue.getOriginalString() : jsonValue);
    }

    private Map<String, Object> payload() {
        Map<String, Object> known = payload.get();
        if (known == null) {
            known = readPayload();
            payload.set(known);
        }
        return known;
    }

    private Map<String, Object> readPayload() {
        try {
            return payloadSource.get();
        } catch (TokenValidationException e) {
            // The token was validated before; a payload that cannot be read again leaves the text form
            LOGGER.debug("Payload of the validated token could not be read again, claims are returned as text (%s)",
                    e.getEventType());
            return Map.of();
        }
    }

}
