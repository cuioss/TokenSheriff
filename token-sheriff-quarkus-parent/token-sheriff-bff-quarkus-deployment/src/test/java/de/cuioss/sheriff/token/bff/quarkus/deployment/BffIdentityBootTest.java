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

import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.security.identity.SecurityIdentity;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import io.quarkus.vertx.http.runtime.security.QuarkusHttpUser;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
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
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A started application whose own paths Quarkus protects: the extension's identity filter is the
 * authentication mechanism Quarkus asks ({@code BFF-5}), its groups decide a {@code roles-allowed} policy, a
 * request without a session is challenged, and the anti-CSRF check runs before the authentication
 * ({@code BFF-4}), so a request it refuses is no access to the session.
 */
@Tag("quarkus-boot")
@DisplayName("A started application protects its own paths with the session")
class BffIdentityBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final String SUBJECT = "sub-alice";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, ApiRoutes.class))
            .overrideConfigKey("quarkus.http.auth.permission.api.paths", "/api/*")
            .overrideConfigKey("quarkus.http.auth.permission.api.policy", "authenticated")
            .overrideConfigKey("quarkus.http.auth.policy.signers.roles-allowed", "g-signers")
            .overrideConfigKey("quarkus.http.auth.permission.sign.paths", "/api/sign/*")
            .overrideConfigKey("quarkus.http.auth.permission.sign.policy", "signers");

    @TestHTTPResource("/")
    URL base;

    @Inject
    ServerSessionCookieBinding sessions;

    /** Binds a session with these groups and answers its {@code Cookie} header. */
    private String session(String... groups) {
        SessionRecord sessionRecord = SessionRecord.builder().iss(BffBootSupport.UNREACHABLE_ISSUER).sub(SUBJECT)
                .acr("acr-1").amr(List.of("pwd")).groups(List.of(groups)).build();
        String setCookie = sessions.bind(null, sessionRecord,
                new StoredToken("at-1", null, null, null, null, SUBJECT)).orElseThrow().setCookieHeaders().getFirst();
        return setCookie.substring(0, setCookie.indexOf(';'));
    }

    private HttpRequest.Builder request(String path) {
        return HttpRequest.newBuilder(URI.create(base.toString()).resolve(path)).timeout(TIMEOUT);
    }

    private static HttpResponse<String> send(HttpRequest.Builder request) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    private Instant idleDeadline(String cookie) {
        return sessions.resolve(cookie).orElseThrow().idleDeadline();
    }

    @Test
    @DisplayName("gives a request with a session the subject as principal, the groups as roles, the identity values")
    void shouldAuthenticateBySession() throws Exception {
        String cookie = session("g-readers", "g-editors");
        Instant before = idleDeadline(cookie);

        HttpResponse<String> response = send(request("/api/me").header("Cookie", cookie));

        assertAll(
                () -> assertEquals(200, response.statusCode()),
                () -> assertEquals("sub=sub-alice;roles=[g-editors, g-readers];acr=acr-1", response.body()),
                () -> assertTrue(idleDeadline(cookie).isAfter(before), "the admitted request is an access"));
    }

    @Test
    @DisplayName("lets the groups of the session decide a roles-allowed policy")
    void shouldDecidePolicyByGroups() throws Exception {
        String reader = session("g-readers");
        String signer = session("g-signers");

        HttpResponse<String> refused = send(request("/api/sign/7").header("Cookie", reader));
        HttpResponse<String> served = send(request("/api/sign/7").header("Cookie", signer));

        assertEquals(403, refused.statusCode());
        assertEquals(200, served.statusCode());
    }

    @Test
    @DisplayName("challenges an API call without a session with 401 and the login address")
    void shouldChallengeApiCall() throws Exception {
        HttpResponse<String> response = send(request("/api/me").header("Accept", "application/json"));

        assertAll(
                () -> assertEquals(401, response.statusCode()),
                () -> assertTrue(response.body().contains("\"login\":\"/auth/login\""), response.body()),
                () -> assertEquals(List.of("application/problem+json"),
                        response.headers().allValues("Content-Type")));
    }

    @Test
    @DisplayName("redirects a navigation without a session to the login start")
    void shouldRedirectNavigation() throws Exception {
        HttpResponse<String> response = send(request("/api/me?tab=2").header("Sec-Fetch-Mode", "navigate"));

        assertEquals(302, response.statusCode());
        assertEquals(List.of("/auth/login?return=%2Fapi%2Fme%3Ftab%3D2"), response.headers().allValues("Location"));
    }

    @Test
    @DisplayName("refuses a cross-site POST of a session before it is authenticated, and passes a same-origin one")
    void shouldCheckCrossSiteBeforeAuthentication() throws Exception {
        String cookie = session("g-readers");
        Instant before = idleDeadline(cookie);

        HttpResponse<String> foreign = send(request("/api/me").header("Cookie", cookie)
                .header("Origin", "https://evil.example").POST(HttpRequest.BodyPublishers.ofString("x=1")));
        Instant afterRefusal = idleDeadline(cookie);
        HttpResponse<String> own = send(request("/api/me").header("Cookie", cookie)
                .header("Sec-Fetch-Site", "same-origin").POST(HttpRequest.BodyPublishers.ofString("x=1")));

        assertAll(
                () -> assertEquals(403, foreign.statusCode()),
                () -> assertTrue(foreign.body().contains("/problems/cross-site-request"), foreign.body()),
                () -> assertEquals(before, afterRefusal, "the refused request does not move the idle deadline"),
                () -> assertEquals(200, own.statusCode()));
    }

    @Test
    @DisplayName("serves the session-info view to a session without counting the read as an access")
    void shouldNotRenewSessionOnSessionInfoPath() throws Exception {
        String cookie = session("g-readers");
        Instant before = idleDeadline(cookie);

        HttpResponse<String> view = send(request("/auth/session").header("Cookie", cookie));

        assertEquals(200, view.statusCode());
        assertEquals(before, idleDeadline(cookie));
    }

    /** The application's own routes, which need an identity. */
    @ApplicationScoped
    public static class ApiRoutes {

        void register(@Observes Router router) {
            router.route("/api/*").handler(ApiRoutes::answer);
        }

        private static void answer(RoutingContext context) {
            SecurityIdentity identity = ((QuarkusHttpUser) context.user()).getSecurityIdentity();
            context.response().end("sub=" + identity.getPrincipal().getName() + ";roles="
                    + new TreeSet<>(identity.getRoles()) + ";acr=" + identity.getAttribute("acr"));
        }
    }
}
