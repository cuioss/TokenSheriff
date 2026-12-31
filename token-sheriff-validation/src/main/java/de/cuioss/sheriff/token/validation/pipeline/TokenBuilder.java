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
package de.cuioss.sheriff.token.validation.pipeline;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.StrictStringMapper;
import de.cuioss.sheriff.token.validation.domain.token.AccessTokenContent;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.exception.ClaimMappingException;
import de.cuioss.sheriff.token.validation.exception.TokenValidationException;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import org.jspecify.annotations.Nullable;

import java.util.*;

/**
 * Builder for creating token content objects from decoded JWT tokens.
 * <p>
 * This class is responsible for transforming decoded JWT tokens into strongly-typed
 * token content objects for further processing in the application.
 * <p>
 * It supports creating different types of tokens:
 * <ul>
 *   <li>Access Tokens - via {@link #createAccessToken}</li>
 *   <li>ID Tokens - via {@link #createIdToken}</li>
 * </ul>
 * <p>
 * {@link #mapClaims} maps the claims alone, without building a token content object, for the
 * signature-only verification entry.
 * <p>
 * During token creation, the builder extracts and maps claims from the token body
 * using appropriate claim mappers based on the issuer configuration or standard claim names.
 * <p>
 * For more details on the token building process, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#token-validation-pipeline">Token Validation Pipeline</a>
 *
 * @apiNote This class is internal to Token-Sheriff and not part of the public API.
 * @since 1.0
 * @author Oliver Wolff
 */
public class TokenBuilder {

    // Raises the typed non-string rejection for a subject whose raw JSON type is not a string,
    // whatever mapper the issuer configures for it
    private static final ClaimMapper STRICT_STRING_GUARD = new StrictStringMapper();

    // The authentication methods references claim (OIDC Core 1.0, section 2), a JSON array of strings
    // that no ClaimName maps
    private static final String AUTHENTICATION_METHODS_CLAIM = "amr";

    // Combined mapper lookup to avoid runtime checks
    private final Map<String, ClaimMapper> allMappers;

    // The mappers that read another top-level claim than the one they are registered for
    // (ClaimMapper#sourceClaim), each asked once for that claim, when the builder is created
    private final List<MapperOfAnotherClaim> mappersOfAnotherClaim;

    /** A mapper registered for {@code target} that reads the top-level claim {@code source}. */
    private record MapperOfAnotherClaim(String target, String source, ClaimMapper mapper) {
    }

    // Counts a claim mapper's failure: MISSING_CLAIM for an arbitrary runtime exception, and the
    // carried event type for a TokenValidationException the mapper throws itself
    private final SecurityEventCounter securityEventCounter;

    /**
     * Constructs a TokenBuilder with the specified IssuerConfig.
     *
     * @param issuerConfig         the issuer configuration
     * @param securityEventCounter the counter for security events, incremented with
     *                             {@link SecurityEventCounter.EventType#MISSING_CLAIM} when a claim
     *                             mapper fails on a malformed claim value with a runtime exception,
     *                             and with the event type a mapper-thrown
     *                             {@link TokenValidationException} carries when the mapper rejects
     *                             the claim itself
     */
    public TokenBuilder(IssuerConfig issuerConfig, SecurityEventCounter securityEventCounter) {
        this.securityEventCounter = securityEventCounter;
        // IssuerConfig.claimMappers is never null (defaults to Map.of() in constructor)
        Map<String, ClaimMapper> customMappers = Map.copyOf(issuerConfig.getClaimMappers());

        Map<String, ClaimMapper> tempMappers = new HashMap<>();

        for (ClaimName claimName : ClaimName.values()) {
            tempMappers.put(claimName.getName(), claimName.getClaimMapper());
        }

        // Add custom mappers, which override standard ones
        tempMappers.putAll(customMappers);

        this.allMappers = Map.copyOf(tempMappers);
        this.mappersOfAnotherClaim = allMappers.entrySet().stream()
                .map(entry -> new MapperOfAnotherClaim(entry.getKey(),
                        Objects.requireNonNullElse(entry.getValue().sourceClaim(entry.getKey()), entry.getKey()),
                        entry.getValue()))
                .filter(sourced -> !sourced.target().equals(sourced.source()))
                // The subject is never filled from another claim: the strict check of its raw JSON
                // type reads the claim sub itself and would not reach a value taken from elsewhere
                .filter(sourced -> !ClaimName.SUBJECT.getName().equals(sourced.target()))
                .toList();
    }

    /**
     * Creates an AccessTokenContent from a decoded JWT.
     *
     * @param decodedJwt the decoded JWT
     * @return an Optional containing the AccessTokenContent if it could be created, empty otherwise
     * @throws TokenValidationException if a claim value is malformed and cannot be mapped
     */
    public Optional<AccessTokenContent> createAccessToken(DecodedJwt decodedJwt) {
        MapRepresentation body = decodedJwt.body();
        // Design Decision: Optional.empty() is the correct return for empty body.
        // Caller (AccessTokenValidationPipeline) handles this case explicitly.
        if (body.isEmpty()) {
            return Optional.empty();
        }

        Map<String, ClaimValue> claims = extractClaims(body);

        return Optional.of(new AccessTokenContent(claims, decodedJwt.rawToken()));
    }

    /**
     * Creates an IdTokenContent from a decoded JWT whose signature was verified.
     *
     * @param decodedJwt         the decoded JWT
     * @param signatureAlgorithm the fully specified name of the algorithm the signature was verified with,
     *                           as {@code TokenSignatureValidator#validateSignature(DecodedJwt)} returns it;
     *                           {@code null} when the signature was not verified
     * @return an Optional containing the IdTokenContent if it could be created, empty otherwise
     * @throws TokenValidationException if a claim value is malformed and cannot be mapped
     */
    public Optional<IdTokenContent> createIdToken(DecodedJwt decodedJwt, @Nullable String signatureAlgorithm) {
        MapRepresentation body = decodedJwt.body();
        if (body.isEmpty()) {
            return Optional.empty();
        }

        Map<String, ClaimValue> claims = extractClaims(body);

        return Optional.of(new IdTokenContent(claims, decodedJwt.rawToken(), signatureAlgorithm));
    }

    /**
     * Maps the claims of a decoded JWT without building a token content object.
     * <p>
     * Maps every claim exactly as {@link #createIdToken(DecodedJwt, String)} and
     * {@link #createAccessToken(DecodedJwt)} do: with the same claim mappers, including the strict
     * string guard on {@code sub}, and the same fallback for a claim no mapper is configured for. That
     * fallback keeps such a claim as a plain string, except an {@code amr} claim whose value is a JSON
     * array of strings only, which it maps to a
     * {@link de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType#STRING_LIST} claim value —
     * in this method and in both create methods alike. No claim is validated: expiry, audience and
     * every other claim rule are left to the caller.
     *
     * @param decodedJwt the decoded JWT
     * @return an unmodifiable map of claim names to mapped claim values, empty for an empty body
     * @throws TokenValidationException if a claim value is malformed and cannot be mapped
     */
    public Map<String, ClaimValue> mapClaims(DecodedJwt decodedJwt) {
        return Map.copyOf(extractClaims(decodedJwt.body()));
    }


    /**
     * Extracts claims from a MapRepresentation using proper claim mappers.
     *
     * @param mapRepresentation the MapRepresentation containing claims
     * @return a map of claim names to claim values
     */
    private Map<String, ClaimValue> extractClaims(MapRepresentation mapRepresentation) {
        Map<String, ClaimValue> claims = HashMap.newHashMap(mapRepresentation.size());

        for (String key : mapRepresentation.keySet()) {
            // Try to find a configured claim mapper for this key
            ClaimMapper mapper = allMappers.get(key);

            if (mapper != null) {
                if (ClaimName.SUBJECT.getName().equals(key)) {
                    // The raw JSON type of sub is checked before a custom mapper replaces the strict one:
                    // IdentityMapper would otherwise stringify a numeric sub into a valid subject
                    mapClaim(STRICT_STRING_GUARD, mapRepresentation, key);
                }
                ClaimValue claimValue = mapClaim(mapper, mapRepresentation, key);
                if (claimValue != null) {
                    claims.put(key, claimValue);
                }
            } else {
                mapUnknownClaim(mapRepresentation, key).ifPresent(value -> claims.put(key, value));
            }
        }

        addClaimsReadFromAnotherClaim(mapRepresentation, claims);

        return claims;
    }

    /**
     * Asks each mapper that reads another claim although its own claim is absent, when the claim it
     * reads is there. A mapper is never asked while both are absent.
     *
     * @param mapRepresentation the claims of the token
     * @param claims            the mapped claims, to which the result is added
     */
    private void addClaimsReadFromAnotherClaim(MapRepresentation mapRepresentation, Map<String, ClaimValue> claims) {
        for (MapperOfAnotherClaim sourced : mappersOfAnotherClaim) {
            if (!mapRepresentation.containsKey(sourced.target()) && mapRepresentation.containsKey(sourced.source())) {
                ClaimValue claimValue = mapClaim(sourced.mapper(), mapRepresentation, sourced.target());
                if (claimValue != null) {
                    claims.put(sourced.target(), claimValue);
                }
            }
        }
    }

    /**
     * Maps a claim with its configured mapper (either built-in or custom).
     * <p>
     * Mappers (including custom SPI implementations) can throw arbitrary runtime
     * exceptions on malformed claim values (e.g. a string-typed 'exp'). These are translated
     * to a {@link ClaimMappingException} naming the claim, a {@link TokenValidationException}, to honor
     * the documented contract of TokenValidator, and counted as
     * {@link SecurityEventCounter.EventType#MISSING_CLAIM}. A
     * {@link TokenValidationException} thrown by a mapper is counted under its own event type
     * and rethrown unchanged.
     *
     * @param mapper            the mapper configured for the claim
     * @param mapRepresentation the MapRepresentation containing the claim
     * @param key               the claim name
     * @return the mapped claim value, or {@code null} if the mapper reports the claim as absent
     * @throws TokenValidationException if the mapper fails on a malformed claim value
     */
    private @Nullable ClaimValue mapClaim(ClaimMapper mapper, MapRepresentation mapRepresentation, String key) {
        try {
            return mapper.map(mapRepresentation, key);
        } catch (TokenValidationException e) {
            // A mapper cannot count its own rejection (the SPI hands it no counter), so it is
            // counted here under the event type it carries, and rethrown unchanged.
            securityEventCounter.increment(e.getEventType());
            throw e;
        }
        // cui-rewrite:disable InvalidExceptionUsageRecipe
        // Custom SPI mappers can throw arbitrary runtime exceptions — the broad
        // catch is deliberate; TokenValidationException is rethrown above.
        catch (RuntimeException e) {
            securityEventCounter.increment(SecurityEventCounter.EventType.MISSING_CLAIM);
            throw new ClaimMappingException(key, "Malformed claim '" + key + "': " + e.getMessage(), e);
        }
    }

    /**
     * Fallback for claims no mapper is configured for - uses identity mapping, converting non-string
     * values to string.
     * <p>
     * One claim is read as a list: an {@code amr} claim whose value is a JSON array of strings only
     * becomes a {@link de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType#STRING_LIST}
     * claim value carrying every element, so a multi-valued {@code amr} (OIDC Core 1.0, section 2) is
     * not collapsed into one string. Its original string is the same string the plain-string fallback
     * produces. An {@code amr} array with a non-string element stays a plain string, and a mapper
     * configured for {@code amr} is used instead of this fallback.
     *
     * @param mapRepresentation the MapRepresentation containing the claim
     * @param key               the claim name
     * @return the claim as a plain-string claim value, as a string-list claim value for an {@code amr}
     *         array of strings, or empty if the claim has no value
     */
    private static Optional<ClaimValue> mapUnknownClaim(MapRepresentation mapRepresentation, String key) {
        Optional<String> stringValue = mapRepresentation.getString(key);
        if (stringValue.isPresent()) {
            return Optional.of(ClaimValue.forPlainString(stringValue.get()));
        }
        if (AUTHENTICATION_METHODS_CLAIM.equals(key)) {
            Optional<List<Object>> array = mapRepresentation.getList(key);
            if (array.isPresent() && array.get().stream().allMatch(String.class::isInstance)) {
                List<String> methods = array.get().stream().map(String.class::cast).toList();
                return Optional.of(ClaimValue.forList(array.get().toString(), methods));
            }
        }
        // Handle non-string values by converting to string
        return mapRepresentation.getValue(key).map(o -> ClaimValue.forPlainString(o.toString()));
    }


    /**
     * Extracts claims for a Refresh-Token from a MapRepresentation.
     *
     * @param mapRepresentation the MapRepresentation containing claims
     * @return a map of claim names to claim values
     */
    public static Map<String, ClaimValue> extractClaimsForRefreshToken(MapRepresentation mapRepresentation) {
        Map<String, ClaimValue> claims = HashMap.newHashMap(mapRepresentation.size());

        for (String key : mapRepresentation.keySet()) {
            // Convert Map entry to ClaimValue
            Optional<Object> value = mapRepresentation.getValue(key);
            if (value.isPresent()) {
                Object valueObj = value.get();
                if (valueObj instanceof String stringValue) {
                    claims.put(key, ClaimValue.forPlainString(stringValue));
                } else {
                    claims.put(key, ClaimValue.forPlainString(valueObj.toString()));
                }
            }
        }

        return claims;
    }
}
