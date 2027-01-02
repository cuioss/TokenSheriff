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
import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An application of a consumer without a REST stack: it validates one token through the injected
 * {@link TokenValidator}, asks its health endpoint, calls its own Vert.x routes in front of a {@link BearerAuth}
 * method without a token, with an altered one and with the valid one, writes one line for each outcome and ends.
 */
@QuarkusMain
public class NoRestStackApplication implements QuarkusApplication {

    /** The key the signed token is configured under. */
    public static final String TOKEN = "test.token";

    /** The file in the working directory this application writes its outcomes to, one line each. */
    public static final Path OUTCOMES = Path.of("outcomes.txt");

    private static final String GUARDED_PATH = "/guarded";
    private static final String PLAIN_PATH = "/plain";

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    private final TokenValidator validator;
    private final HttpServer server;
    private final Guarded guarded;
    private final String token;

    NoRestStackApplication(TokenValidator validator, HttpServer server, Guarded guarded,
            @ConfigProperty(name = TOKEN) String token) {
        this.validator = validator;
        this.server = server;
        this.guarded = guarded;
        this.token = token;
    }

    @Override
    public int run(String... args) throws Exception {
        report("validated " + validator.createAccessToken(AccessTokenRequest.of(token)).getSubject().orElseThrow());
        HttpResponse<String> health = call("/q/health", null);
        report("health " + health.statusCode());
        reportCall("without token", GUARDED_PATH, null);
        reportCall("with altered token", GUARDED_PATH, alterSignature(token));
        reportCall("with token", GUARDED_PATH, token);
        reportCall("with token on a plain route", PLAIN_PATH, token);
        return 0;
    }

    /** Writes the status of the answer and how often the protected method has run since the start. */
    private void reportCall(String name, String path, String bearer) throws IOException, InterruptedException {
        int status = call(path, bearer).statusCode();
        report(name + ": " + status + ", runs: " + guarded.runs());
    }

    /** Changes the first character of the signature, all of whose bits count. */
    private static String alterSignature(String jws) {
        int start = jws.lastIndexOf('.') + 1;
        return jws.substring(0, start) + (jws.charAt(start) == 'A' ? 'B' : 'A') + jws.substring(start + 1);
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

    private static void report(String outcome) throws IOException {
        Files.writeString(OUTCOMES, outcome + System.lineSeparator(), StandardOpenOption.CREATE,
                StandardOpenOption.APPEND);
    }

    /** A bean the interceptor of the extension protects. */
    @ApplicationScoped
    public static class Guarded {

        private final AtomicInteger runs = new AtomicInteger();

        @BearerAuth
        public String answer() {
            runs.incrementAndGet();
            return "guarded";
        }

        int runs() {
            return runs.get();
        }
    }

    /**
     * Calls the protected bean from two Vert.x routes: one hands the request to CDI first, which a REST stack does
     * for its resources, the other does not.
     */
    @ApplicationScoped
    public static class Route {

        private final Guarded guarded;
        private final CurrentVertxRequest currentRequest;

        Route(Guarded guarded, CurrentVertxRequest currentRequest) {
            this.guarded = guarded;
            this.currentRequest = currentRequest;
        }

        void register(@Observes Router router) {
            router.get(GUARDED_PATH).blockingHandler(this::handle);
            router.get(PLAIN_PATH).blockingHandler(context -> context.end(guarded.answer()));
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
