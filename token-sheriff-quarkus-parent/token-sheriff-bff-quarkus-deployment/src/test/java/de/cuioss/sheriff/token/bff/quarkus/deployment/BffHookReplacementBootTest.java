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

import de.cuioss.sheriff.token.bff.quarkus.BffRequest;
import de.cuioss.sheriff.token.bff.quarkus.ReturnAddressPolicy;
import de.cuioss.sheriff.token.bff.quarkus.StepUpRequirement;
import de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig;
import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.client.lifecycle.StoredToken;
import de.cuioss.sheriff.token.session.ServerSessionCookieBinding;
import de.cuioss.sheriff.token.session.SessionRecord;
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An application that supplies its own {@link ReturnAddressPolicy} and {@link StepUpRequirement}
 * ({@code BFF-6}): the started application uses them in place of the extension's. Were the extension's beans
 * no reserves, the injection points would be ambiguous and this test would not start.
 */
@Tag("quarkus-boot")
@DisplayName("An application's return-address policy and step-up requirement replace the extension's")
class BffHookReplacementBootTest {

    private static final String SUBJECT = "sub-alice";

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = BffBootSupport.enabledApplication()
            .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, ApplicationAddresses.class,
                    ApplicationRequirement.class))
            .overrideConfigKey(BffRuntimeConfig.STEP_UP_ENABLED, "true");

    @TestHTTPResource("/")
    URL base;

    @Inject
    ServerSessionCookieBinding sessions;

    @Inject
    StepUpRequirement requirement;

    @Test
    @DisplayName("the endpoints send the browser where the application's policy says")
    void shouldRedirectByApplicationPolicy() throws Exception {
        SessionRecord sessionRecord = SessionRecord.builder().iss(BffBootSupport.UNREACHABLE_ISSUER).sub(SUBJECT)
                .acr("acr-1").amr(List.of("pwd")).groups(List.of()).build();
        String setCookie = sessions.bind(null, sessionRecord,
                new StoredToken("at-1", null, null, null, null, SUBJECT)).orElseThrow().setCookieHeaders().getFirst();
        // The session satisfies the challenge, so the browser is sent to the return address at once.
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString())
                .resolve("/auth/step-up?acr_values=acr-1&return=%2Finbox")).timeout(Duration.ofSeconds(20))
                .header("Cookie", setCookie.substring(0, setCookie.indexOf(';')))
                .header(BffRequest.SEC_FETCH_SITE, "same-origin").build();

        HttpResponse<Void> response;
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            response = client.send(request, HttpResponse.BodyHandlers.discarding());
        }

        assertEquals(302, response.statusCode());
        assertEquals(List.of("/canonical/inbox"), response.headers().allValues("Location"));
    }

    @Test
    @DisplayName("the application is injected its own requirement")
    void shouldInjectApplicationRequirement() {
        assertEquals("/sign-in-again?next=/inbox",
                requirement.stepUpAddress(new StepUpChallenge("acr-2", null), "/inbox"));
    }

    /** The application's canonical addresses. */
    @ApplicationScoped
    static class ApplicationAddresses implements ReturnAddressPolicy {

        @Override
        public String allowed(@Nullable String requested) {
            return "/canonical" + (requested == null ? "/" : requested);
        }
    }

    /** The application's own page in front of the step-up. */
    @ApplicationScoped
    static class ApplicationRequirement implements StepUpRequirement {

        @Override
        public String stepUpAddress(StepUpChallenge challenge, String pendingAction) {
            return "/sign-in-again?next=" + pendingAction;
        }
    }
}
