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
package de.cuioss.sheriff.token.quarkus.deployment;

import de.cuioss.sheriff.token.commons.events.SecurityEventCounter;
import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Pins that the parser limits and the cache setting of the configuration reach the validator of the
 * booted application.
 * <p>
 * The application sets a token size limit below the default and switches the access-token cache off.
 * A token between the two limits is refused for its size, and a token sent twice is validated twice.
 * With the defaults, that is, with either setting not handed to the validator, the first token is
 * accepted and the second request is a cache hit.
 */
@Tag("quarkus-boot")
@DisplayName("The parser limits and the cache setting reach the validator of the application")
class ParserAndCacheSettingsBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String ISSUER = "https://test-auth.example.com";
    private static final String SIGNING_KEY = "test.signing-key";
    /** Below the default of 8192 bytes, above the size of a token without padding. */
    private static final int MAX_TOKEN_SIZE = 2048;
    /** Makes a token larger than {@link #MAX_TOKEN_SIZE} and smaller than the default limit. */
    private static final int PADDING_BETWEEN_THE_LIMITS = 2500;

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = application();

    @TestHTTPResource("/")
    URL base;

    /** The started application loads this class again, so the key of the first load is handed over as configuration. */
    @ConfigProperty(name = SIGNING_KEY)
    String signingKey;

    private static QuarkusExtensionTest application() {
        KeyPair keys = BootTestTokens.generateKeys();
        return new QuarkusExtensionTest()
                .withApplicationRoot(jar -> jar.addClasses(BootTestTokens.class, CountingResource.class))
                .withConfigurationResource("application-integration.properties")
                .overrideConfigKey("quarkus.http.test-port", "0")
                .overrideConfigKey("sheriff.token.issuers.default.jwks.content", BootTestTokens.jwks(keys))
                .overrideConfigKey("sheriff.token.parser.max-token-size", String.valueOf(MAX_TOKEN_SIZE))
                .overrideConfigKey("sheriff.token.cache.access-token.max-size", "0")
                .overrideConfigKey(SIGNING_KEY, BootTestTokens.signingKey(keys));
    }

    @Test
    @DisplayName("Should refuse a token above the configured size limit that the default limit would accept")
    void shouldApplyConfiguredTokenSizeLimit() throws Exception {
        String small = token(0);
        String betweenTheLimits = token(PADDING_BETWEEN_THE_LIMITS);

        HttpResponse<String> accepted = call(small);
        HttpResponse<String> refused = call(betweenTheLimits);

        assertTrue(small.length() < MAX_TOKEN_SIZE, "the token without padding is below the limit");
        assertTrue(betweenTheLimits.length() > MAX_TOKEN_SIZE && betweenTheLimits.length() < 8192,
                "the padded token lies between the configured and the default limit: " + betweenTheLimits.length());
        assertEquals(200, accepted.statusCode(), "the token below the limit is accepted: " + accepted.body());
        assertEquals("401 PARSING_ERROR TOKEN_SIZE_EXCEEDED", refused.statusCode() + " " + refused.body());
    }

    @Test
    @DisplayName("Should validate a token again on its second request, because the cache is switched off")
    void shouldApplyDisabledCache() throws Exception {
        String token = token(0);

        HttpResponse<String> first = call(token);
        HttpResponse<String> second = call(token);

        assertEquals(200, first.statusCode());
        assertEquals("200 cache hits: 0", second.statusCode() + " " + second.body());
    }

    private HttpResponse<String> call(String token) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve("counting")).timeout(TIMEOUT)
                .header("Authorization", "Bearer " + token).build();
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    private String token(int padding) throws GeneralSecurityException {
        long now = Instant.now().getEpochSecond();
        return BootTestTokens.sign(signingKey, """
                {"alg":"RS256","typ":"at+jwt","kid":"%s"}""".formatted(BootTestTokens.KEY_ID), """
                {"iss":"%s","sub":"alice","aud":"boot-test","azp":"boot-test","iat":%d,"exp":%d,"jti":"%s","scope":"read","padding":"%s"}"""
                .formatted(ISSUER, now, now + 600, UUID.randomUUID(), "p".repeat(padding)));
    }

    /** Answers with the number of cache hits the validator counted, or with the status and event of the refusal. */
    @Path("/counting")
    public static class CountingResource {

        @Inject
        @BearerToken
        Provider<BearerTokenResult> bearerToken;

        @Inject
        SecurityEventCounter securityEventCounter;

        @GET
        public Response get() {
            BearerTokenResult result = bearerToken.get();
            if (result.isNotSuccessfullyAuthorized()) {
                String event = result.getErrorEventType().map(Enum::name).orElse("no event");
                return Response.status(Response.Status.UNAUTHORIZED)
                        .entity(result.getStatus().name() + " " + event).build();
            }
            return Response.ok("cache hits: "
                    + securityEventCounter.getCount(SecurityEventCounter.EventType.ACCESS_TOKEN_CACHE_HIT)).build();
        }
    }
}
