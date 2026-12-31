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
package de.cuioss.sheriff.token.integration.health;

import io.restassured.RestAssured;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The request of {@link HealthCheckResponsivenessIT} against an endpoint that takes the connection and
 * never answers. It needs no stack, so it runs with the unit tests.
 */
@DisplayName("The health request against an endpoint that never answers")
class HealthCheckTimeoutTest {

    private String baseUri;
    private int port;
    private ServerSocket silent;

    @BeforeEach
    void pointRequestsAtASilentEndpoint() throws IOException {
        baseUri = RestAssured.baseURI;
        port = RestAssured.port;
        // The backlog takes the connection; nothing accepts it, so no byte is ever sent
        silent = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        RestAssured.baseURI = "http://" + InetAddress.getLoopbackAddress().getHostAddress();
        RestAssured.port = silent.getLocalPort();
    }

    @AfterEach
    void restoreRequests() throws IOException {
        RestAssured.baseURI = baseUri;
        RestAssured.port = port;
        silent.close();
    }

    @Test
    @DisplayName("Should give up after the response-time limit")
    void shouldGiveUpAfterTheLimit() {
        Duration limit = HealthCheckResponsivenessIT.MAX_ACCEPTABLE_RESPONSE_TIME;

        SocketTimeoutException timeout = assertTimeoutPreemptively(limit.multipliedBy(3),
                () -> assertThrows(SocketTimeoutException.class,
                        () -> HealthCheckResponsivenessIT.timedHealthCheck("/q/health/live")),
                "a request without a timeout waits for ever");

        assertEquals("Read timed out", timeout.getMessage());
    }
}
