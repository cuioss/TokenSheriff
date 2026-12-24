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
import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An application that asks for an authenticated request on every path. The endpoints a login runs through are
 * reached by a request without a session, so the extension opens its own paths and no other.
 */
abstract class WholeApplicationProtectedContract {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    /** The base address under which the application serves. */
    @TestHTTPResource("/")
    URL base;

    static QuarkusExtensionTest protectedApplication() {
        return BffBootSupport.enabledApplication()
                .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class,
                        WholeApplicationProtectedContract.class))
                .overrideConfigKey(BffRuntimeConfig.BACK_CHANNEL_LOGOUT_ENABLED, "false")
                .overrideConfigKey("quarkus.http.auth.permission.all.paths", "/*")
                .overrideConfigKey("quarkus.http.auth.permission.all.policy", "authenticated")
                // One of the extension's own paths, closed by the application for every method.
                .overrideConfigKey("quarkus.http.auth.permission.closed.paths", "auth/login/return")
                .overrideConfigKey("quarkus.http.auth.permission.closed.policy", "deny");
    }

    private int status(String path) throws IOException, InterruptedException {
        return status("GET", path);
    }

    private int status(String method, String path) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve(path))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .timeout(TIMEOUT).header("Accept", "application/json").build();
        try (HttpClient client = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build()) {
            return client.send(request, HttpResponse.BodyHandlers.ofString()).statusCode();
        }
    }

    @Test
    @DisplayName("reaches the login start and the callback without a session")
    void shouldReachLogin() throws Exception {
        int login = status("auth/login");
        int callback = status("auth/callback");

        assertAll(
                // The identity provider of the test answers nothing: the endpoint ran and could not reach it.
                () -> assertEquals(502, login, "the login start is not locked"),
                () -> assertEquals(400, callback, "the callback refuses the request itself"));
    }

    @Test
    @DisplayName("opens its paths for the methods it serves only, so another method there needs a session")
    void shouldProtectOtherMethodsOfItsPaths() throws Exception {
        int put = status("PUT", "auth/session");
        int delete = status("DELETE", "auth/login");
        int logout = status("PUT", "auth/logout");

        assertAll(
                () -> assertEquals(401, put, "the application may serve this method itself"),
                () -> assertEquals(401, delete),
                () -> assertEquals(405, logout, "the logout endpoint answers every method itself"));
    }

    @Test
    @DisplayName("leaves a permission in force that the application sets on one of these exact paths")
    void shouldKeepThePermissionOnTheSamePath() throws Exception {
        assertEquals(401, status("auth/login/return"));
    }

    @Test
    @DisplayName("still protects every path that is not the extension's, a switched-off feature's included")
    void shouldProtectOtherPaths() throws Exception {
        int own = status("anything");
        int belowLogin = status("auth/login/more");
        int switchedOff = status("auth/step-up");

        assertAll(
                () -> assertEquals(401, own),
                () -> assertEquals(401, belowLogin),
                () -> assertEquals(401, switchedOff));
    }
}
