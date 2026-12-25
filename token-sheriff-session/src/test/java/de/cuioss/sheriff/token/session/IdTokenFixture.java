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
package de.cuioss.sheriff.token.session;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.commons.transport.ParserConfig;
import de.cuioss.sheriff.token.validation.IssuerConfig;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValueType;
import de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import de.cuioss.sheriff.token.validation.json.JwtHeader;
import de.cuioss.sheriff.token.validation.json.MapRepresentation;
import de.cuioss.sheriff.token.validation.pipeline.DecodedJwt;
import de.cuioss.sheriff.token.validation.pipeline.TokenBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.StringJoiner;
import java.util.stream.Collectors;

/**
 * The ID tokens the tests of the record's claims read: claims mapped as the validation pipeline maps them, over
 * a raw token whose body holds the same claims.
 */
final class IdTokenFixture {

    static final String ISS = "https://issuer.example.com";

    private IdTokenFixture() {
    }

    static Map<String, ClaimValue> idTokenClaims() {
        Map<String, ClaimValue> claims = new HashMap<>();
        claims.put(ClaimName.ISSUER.getName(), ClaimValue.forPlainString(ISS));
        claims.put(ClaimName.SUBJECT.getName(), ClaimValue.forPlainString("sub1"));
        return claims;
    }

    /**
     * An ID token carrying {@code claims}, whose raw token is a real compact JWS over the JSON body those
     * claims are mapped from, so {@link RefreshedClaims#rebuild} reads the same JSON types from it.
     */
    static IdTokenContent idToken(Map<String, ClaimValue> claims) {
        return new IdTokenContent(claims, jwt(jsonBodyOf(claims)));
    }

    /** An ID token as the validation pipeline builds it from {@code jsonBody}: its mapped claims and raw token. */
    static IdTokenContent idTokenFromBody(String jsonBody) {
        return new IdTokenContent(pipelineClaims(jsonBody), jwt(jsonBody));
    }

    /**
     * A compact JWS over {@code jsonBody}. Its signature is a placeholder: {@code rebuild} decodes the body of
     * a token the engine has already validated and checks no signature.
     */
    static String jwt(String jsonBody) {
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString(jsonBody.getBytes(StandardCharsets.UTF_8))
                + "." + encoder.encodeToString("signature".getBytes(StandardCharsets.UTF_8));
    }

    /** The JSON body mapped claims come from: a list claim as an array of strings, every other as a string. */
    static String jsonBodyOf(Map<String, ClaimValue> claims) {
        StringJoiner members = new StringJoiner(",", "{", "}");
        claims.forEach((name, value) -> members.add(jsonString(name) + ":"
                + (value.getType() == ClaimValueType.STRING_LIST
                ? value.getAsList().stream().map(IdTokenFixture::jsonString)
                .collect(Collectors.joining(",", "[", "]"))
                : jsonString(value.getOriginalString()))));
        return members.toString();
    }

    static String jsonString(String text) {
        return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** The JSON body of a token of the session's end-user, with {@code members} added. */
    static String endUserBody(String members) {
        return "{\"iss\":\"" + ISS + "\",\"sub\":\"sub1\"," + members + "}";
    }

    /**
     * The claims the validation pipeline maps from a JSON token body, under the default claim mappers, so a
     * claim reaches {@link RefreshedClaims#rebuild} in the shape a validated ID token carries it.
     */
    static Map<String, ClaimValue> pipelineClaims(String jsonBody) {
        return pipelineClaims(jsonBody, ParserConfig.builder().build());
    }

    /** The claims the validation pipeline maps from a JSON token body parsed under {@code parserConfig}. */
    static Map<String, ClaimValue> pipelineClaims(String jsonBody, ParserConfig parserConfig) {
        return pipelineClaims(jsonBody, parserConfig, Map.of());
    }

    /**
     * The claims the validation pipeline maps from a JSON token body for an issuer that configures
     * {@code claimMappers}, by claim name, in place of the default mappers.
     */
    static Map<String, ClaimValue> pipelineClaims(String jsonBody, Map<String, ClaimMapper> claimMappers) {
        return pipelineClaims(jsonBody, ParserConfig.builder().build(), claimMappers);
    }

    static Map<String, ClaimValue> pipelineClaims(String jsonBody, ParserConfig parserConfig,
            Map<String, ClaimMapper> claimMappers) {
        MapRepresentation body;
        try {
            body = MapRepresentation.fromJson(parserConfig.getDslJson(), jsonBody);
        } catch (IOException e) {
            throw new AssertionError("the scripted token body is not JSON", e);
        }
        JwtHeader header = new JwtHeader(null, null, null, null, null, null, null, null, null, null);
        DecodedJwt decodedJwt = new DecodedJwt(header, body, null, new String[]{"", "", ""}, jwt(jsonBody));
        var issuerConfig = IssuerConfig.builder()
                .issuerIdentifier(ISS)
                .jwksContent("{\"keys\":[]}")
                .audienceValidationDisabled(true);
        claimMappers.forEach(issuerConfig::claimMapper);
        return new TokenBuilder(issuerConfig.build(), new SecurityEventCounter()).mapClaims(decodedJwt);
    }
}
