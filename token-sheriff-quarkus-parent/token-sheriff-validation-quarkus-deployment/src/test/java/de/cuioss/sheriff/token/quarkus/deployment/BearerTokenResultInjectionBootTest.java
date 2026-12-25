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

import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.inject.Provider;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.core.Response;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.IOException;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins that each permitted way to inject {@link BearerTokenResult} validates every request anew: in a booted
 * application two callers get their own identity, and a caller without a token or with a broken one is
 * refused, also after a successful call. The provider form is shown in a JAX-RS resource without a scope,
 * which RESTEasy makes a singleton.
 * <p>
 * {@link BearerTokenResultInjectionRefusalBootTest} pins that a direct injection into such a resource does not
 * build.
 */
@Tag("quarkus-boot")
@DisplayName("Every permitted injection of BearerTokenResult validates each request anew")
class BearerTokenResultInjectionBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String ISSUER = "https://test-auth.example.com";
    private static final String KEY_ID = "boot-test-key";
    private static final String SIGNING_KEY = "test.signing-key";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = application();

    @TestHTTPResource("/")
    URL base;

    /** The started application loads this class again, so the key of the first load is handed over as configuration. */
    @ConfigProperty(name = SIGNING_KEY)
    String signingKey;

    private static QuarkusExtensionTest application() {
        KeyPair keys = generateKeys();
        RSAPublicKey publicKey = (RSAPublicKey) keys.getPublic();
        String jwks = """
                {"keys":[{"kty":"RSA","use":"sig","alg":"RS256","kid":"%s","n":"%s","e":"%s"}]}""".formatted(KEY_ID,
                encode(unsigned(publicKey.getModulus())), encode(unsigned(publicKey.getPublicExponent())));
        return new QuarkusExtensionTest()
                .withApplicationRoot(jar -> jar.addClasses(ProviderResource.class, InstanceResource.class,
                        RequestScopedResource.class))
                .withConfigurationResource("application-integration.properties")
                .overrideConfigKey("quarkus.http.test-port", "0")
                .overrideConfigKey("sheriff.token.issuers.default.jwks.content", jwks)
                .overrideConfigKey(SIGNING_KEY, encode(keys.getPrivate().getEncoded()));
    }

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"provider", "instance", "request-scoped"})
    @DisplayName("Should answer each caller with the result of its own token")
    void shouldValidateEachRequest(String path) throws Exception {
        HttpResponse<String> alice = call(path, token("alice"));
        HttpResponse<String> nobody = call(path, null);
        HttpResponse<String> bob = call(path, token("bob"));
        HttpResponse<String> broken = call(path, token("alice") + "x");
        HttpResponse<String> aliceAgain = call(path, token("alice"));

        assertAll(
                () -> assertAnswer(200, "alice", alice),
                () -> assertAnswer(401, "NO_TOKEN_GIVEN", nobody),
                () -> assertAnswer(200, "bob", bob),
                () -> assertAnswer(401, "PARSING_ERROR", broken),
                () -> assertAnswer(200, "alice", aliceAgain));
    }

    private static void assertAnswer(int status, String body, HttpResponse<String> response) {
        assertEquals(status + " " + body, response.statusCode() + " " + response.body());
    }

    private HttpResponse<String> call(String path, String token) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(base.toString()).resolve(path)).timeout(TIMEOUT);
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private String token(String subject) throws GeneralSecurityException {
        long now = Instant.now().getEpochSecond();
        String signed = encode("""
                {"alg":"RS256","typ":"at+jwt","kid":"%s"}""".formatted(KEY_ID)) + "." + encode("""
                {"iss":"%s","sub":"%s","aud":"boot-test","azp":"boot-test","iat":%d,"exp":%d,"jti":"%s","scope":"read"}"""
                .formatted(ISSUER, subject, now, now + 600, UUID.randomUUID()));
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(KeyFactory.getInstance("RSA")
                .generatePrivate(new PKCS8EncodedKeySpec(Base64.getUrlDecoder().decode(signingKey))));
        signature.update(signed.getBytes(StandardCharsets.US_ASCII));
        return signed + "." + encode(signature.sign());
    }

    private static KeyPair generateKeys() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new AssertionError("every JDK has an RSA key pair generator", e);
        }
    }

    private static byte[] unsigned(BigInteger value) {
        byte[] bytes = value.toByteArray();
        return bytes[0] == 0 ? Arrays.copyOfRange(bytes, 1, bytes.length) : bytes;
    }

    private static String encode(String json) {
        return encode(json.getBytes(StandardCharsets.UTF_8));
    }

    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** Answers with the subject of the caller, or with the status of the refusal. */
    static Response answer(BearerTokenResult result) {
        if (result.isNotSuccessfullyAuthorized()) {
            return Response.status(Response.Status.UNAUTHORIZED).entity(result.getStatus().name()).build();
        }
        return Response.ok(result.getAccessTokenContent().orElseThrow().getSubject().orElseThrow()).build();
    }

    /** The form the documentation shows. */
    @Path("/provider")
    public static class ProviderResource {

        @Inject
        @BearerToken
        Provider<BearerTokenResult> bearerToken;

        @GET
        public Response get() {
            return answer(bearerToken.get());
        }
    }

    @Path("/instance")
    @ApplicationScoped
    public static class InstanceResource {

        private final Instance<BearerTokenResult> bearerToken;

        @Inject
        public InstanceResource(@BearerToken Instance<BearerTokenResult> bearerToken) {
            this.bearerToken = bearerToken;
        }

        @GET
        public Response get() {
            return answer(bearerToken.get());
        }
    }

    @Path("/request-scoped")
    @RequestScoped
    public static class RequestScopedResource {

        @Inject
        @BearerToken
        BearerTokenResult tokenResult;

        @GET
        public Response get() {
            return answer(tokenResult);
        }
    }
}
