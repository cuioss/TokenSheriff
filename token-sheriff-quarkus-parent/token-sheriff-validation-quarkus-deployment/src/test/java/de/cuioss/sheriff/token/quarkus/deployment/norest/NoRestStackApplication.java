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
package de.cuioss.sheriff.token.quarkus.deployment.norest;

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.sheriff.token.validation.domain.context.AccessTokenRequest;
import io.quarkus.arc.Arc;
import io.quarkus.arc.ManagedContext;
import io.quarkus.runtime.QuarkusApplication;
import io.quarkus.runtime.annotations.QuarkusMain;
import io.quarkus.vertx.http.HttpServer;
import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.Router;
import io.vertx.ext.web.RoutingContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.inject.Inject;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * An application of a consumer without a REST stack: it validates one token through the injected
 * {@link TokenValidator}, asks its health endpoint, calls its own Vert.x route in front of a {@link BearerAuth}
 * method without and with that token, writes one line for each outcome and ends.
 */
@QuarkusMain
public class NoRestStackApplication implements QuarkusApplication {

    /** The key the signed token is configured under. */
    public static final String TOKEN = "test.token";

    /** Starts every line this application writes for the test. */
    public static final String OUTCOME = "outcome: ";

    private static final String GUARDED_PATH = "/guarded";

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final TokenValidator validator;
    private final HttpServer server;
    private final String token;

    @Inject
    public NoRestStackApplication(TokenValidator validator, HttpServer server,
            @ConfigProperty(name = TOKEN) String token) {
        this.validator = validator;
        this.server = server;
        this.token = token;
    }

    @Override
    public int run(String... args) throws Exception {
        report("validated " + validator.createAccessToken(AccessTokenRequest.of(token)).getSubject().orElseThrow());
        HttpResponse<String> health = call("/q/health", null);
        report("health " + health.statusCode());
        HttpResponse<String> refused = call(GUARDED_PATH, null);
        report("without token " + refused.statusCode() + " " + refused.body().contains(Guarded.ANSWER));
        HttpResponse<String> accepted = call(GUARDED_PATH, token);
        report("with token " + accepted.statusCode() + " " + accepted.body().contains(Guarded.ANSWER));
        return 0;
    }

    private HttpResponse<String> call(String path, String bearer) throws IOException, InterruptedException {
        HttpRequest.Builder request = HttpRequest
                .newBuilder(URI.create("http://localhost:" + server.getPort() + path)).timeout(TIMEOUT);
        if (bearer != null) {
            request.header("Authorization", "Bearer " + bearer);
        }
        try (HttpClient client = HttpClient.newHttpClient()) {
            return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        }
    }

    @SuppressWarnings("java:S106") // the standard output is what the test reads
    private static void report(String outcome) {
        System.out.println(OUTCOME + outcome);
    }

    /** A bean the interceptor of the extension protects. */
    @ApplicationScoped
    public static class Guarded {

        static final String ANSWER = "guarded-answer";

        @BearerAuth
        public String answer() {
            return ANSWER;
        }
    }

    /** Hands the request to CDI, which a REST stack does for its resources, and calls the protected bean. */
    @ApplicationScoped
    public static class Route {

        private final Guarded guarded;
        private final CurrentVertxRequest currentRequest;

        @Inject
        public Route(Guarded guarded, CurrentVertxRequest currentRequest) {
            this.guarded = guarded;
            this.currentRequest = currentRequest;
        }

        void register(@Observes Router router) {
            router.get(GUARDED_PATH).blockingHandler(this::handle);
        }

        private void handle(RoutingContext context) {
            ManagedContext requestContext = Arc.container().requestContext();
            requestContext.activate();
            try {
                currentRequest.setCurrent(context);
                context.end(guarded.answer());
            } finally {
                requestContext.terminate();
            }
        }
    }
}
