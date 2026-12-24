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
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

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
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The back-channel logout endpoint of a started application under Quarkus's default form limits, whose
 * form-attribute limit is 2048 characters: a logout token is a signed JWT and commonly longer, so the endpoint
 * reads its body itself, up to its own limit.
 */
@Tag("quarkus-boot")
@DisplayName("A started application reads a long logout token")
class BffBackChannelLogoutBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String SUBJECT = "sub-alice";

    /** The started application loads this class again: the key travels as a property, not as a static field. */
    private static final String PRIVATE_KEY = "test.logout-token.private-key";
    private static final KeyPair KEY_PAIR = keyPair();

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .overrideConfigKey(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "true")
            .overrideConfigKey(PRIVATE_KEY, Base64.getEncoder().encodeToString(KEY_PAIR.getPrivate().getEncoded()))
            .overrideConfigKey("sheriff.token.issuers.default.enabled", "true")
            .overrideConfigKey("sheriff.token.issuers.default.issuer-identifier", BffBootSupport.UNREACHABLE_ISSUER)
            .overrideConfigKey("sheriff.token.issuers.default.audience-validation-disabled", "true")
            .overrideConfigKey("sheriff.token.issuers.default.jwks.content", keySet());

    @TestHTTPResource("/")
    URL base;

    @Inject
    ServerSessionCookieBinding sessions;

    @ConfigProperty(name = PRIVATE_KEY)
    String privateKey;

    private static KeyPair keyPair() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC");
            generator.initialize(new ECGenParameterSpec("secp256r1"));
            return generator.generateKeyPair();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("no key pair", e);
        }
    }

    private static String keySet() {
        ECPoint point = ((ECPublicKey) KEY_PAIR.getPublic()).getW();
        return "{\"keys\":[{\"kty\":\"EC\",\"crv\":\"P-256\",\"use\":\"sig\",\"alg\":\"ES256\",\"kid\":\"k1\",\"x\":\""
                + coordinate(point.getAffineX()) + "\",\"y\":\"" + coordinate(point.getAffineY()) + "\"}]}";
    }

    private static String coordinate(BigInteger value) {
        byte[] signed = value.toByteArray();
        byte[] fixed = new byte[32];
        int length = Math.min(signed.length, fixed.length);
        System.arraycopy(signed, signed.length - length, fixed, fixed.length - length, length);
        return encoded(fixed);
    }

    private static String encoded(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** A signed logout token of the session {@code sid-1}, padded over the server's form-attribute limit. */
    private String longLogoutToken() throws GeneralSecurityException {
        long now = Instant.now().getEpochSecond();
        String content = encoded("{\"alg\":\"ES256\",\"typ\":\"logout+jwt\",\"kid\":\"k1\"}".getBytes(StandardCharsets.UTF_8))
                + "." + encoded(("{\"iss\":\"" + BffBootSupport.UNREACHABLE_ISSUER + "\",\"aud\":\"bff-boot-client\",\"iat\":" + now
                + ",\"exp\":" + (now + 60) + ",\"jti\":\"jti-long\",\"sid\":\"sid-1\",\"sub\":\"" + SUBJECT + "\",\"events\":"
                + "{\"http://schemas.openid.net/event/backchannel-logout\":{}},\"padding\":\"" + "a".repeat(3000)
                + "\"}").getBytes(StandardCharsets.UTF_8));
        Signature signature = Signature.getInstance("SHA256withECDSAinP1363Format");
        signature.initSign(KeyFactory.getInstance("EC").generatePrivate(
                new PKCS8EncodedKeySpec(Base64.getDecoder().decode(privateKey))));
        signature.update(content.getBytes(StandardCharsets.US_ASCII));
        return content + "." + encoded(signature.sign());
    }

    private HttpResponse<String> post(String body) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve("/auth/backchannel-logout"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }

    @Test
    @DisplayName("reads a signed logout token over 2048 characters and ends the session it names")
    void shouldReadTokenBeyondTheFormAttributeLimit() throws Exception {
        SessionRecord sessionRecord = SessionRecord.builder().iss(BffBootSupport.UNREACHABLE_ISSUER).sub(SUBJECT)
                .sid("sid-1").amr(List.of("pwd")).groups(List.of()).build();
        String setCookie = sessions.bind(null, sessionRecord,
                new StoredToken("at-1", null, null, null, null, SUBJECT)).orElseThrow().setCookieHeaders().getFirst();
        String cookie = setCookie.substring(0, setCookie.indexOf(';'));
        String token = longLogoutToken();

        HttpResponse<String> response = post("logout_token=" + token);

        assertAll(
                () -> assertTrue(token.length() > 2048, "the token is over the server's limit of one attribute"),
                () -> assertEquals(200, response.statusCode(), response.body()),
                () -> assertTrue(sessions.resolve(cookie).isEmpty(), "the token was read: its session is ended"));
    }

    @Test
    @DisplayName("refuses a body over the endpoint's own limit with 413")
    void shouldRefuseBodyOverOwnLimit() throws Exception {
        HttpResponse<String> response = post("logout_token=" + "a".repeat(70_000));

        assertEquals(413, response.statusCode());
    }
}
