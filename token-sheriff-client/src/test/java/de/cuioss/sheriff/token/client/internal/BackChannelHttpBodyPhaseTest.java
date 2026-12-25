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
package de.cuioss.sheriff.token.client.internal;

import de.cuioss.http.client.handler.HttpHandler;
import de.cuioss.sheriff.token.client.config.ClientAuthMethod;
import de.cuioss.sheriff.token.client.config.ClientConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the time bounds of a back-channel exchange that {@link BackChannelHttp#exchange} states: the request
 * timeout bounds the wait for the response headers, and the deadline of the whole exchange bounds a body that
 * stalls after them, on every JDK, whether or not the JDK's own request timeout covers the body read.
 * <p>
 * A loopback server sends the status line, the headers and the first part of the body, then holds the rest
 * until the test ends. {@link RawHttpServer} writes its whole answer at once and cannot hold part of it, so
 * the stalling server is local to this class. The failure of the stalled call is an {@link IOException}: that
 * of the deadline, or, on a JDK whose request timeout covers the body read, the JDK's own, which arrives
 * first. No test sleeps: the bounded waits are the subject of the test.
 */
@DisplayName("BackChannelHttp body phase")
class BackChannelHttpBodyPhaseTest {

    private static final int READ_TIMEOUT_SECONDS = 1;
    private static final long BOUNDED_WAIT_SECONDS = 2L * READ_TIMEOUT_SECONDS;
    private static final long SIGNAL_WAIT_SECONDS = 30;
    private static final String FIRST_PART = "first-part-of-the-body;";
    private static final String REST = "rest-of-the-body";

    private final CountDownLatch headSent = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final ExecutorService serverThread = Executors.newSingleThreadExecutor();
    private final ExecutorService callerThread = Executors.newSingleThreadExecutor();
    private ServerSocket serverSocket;

    @AfterEach
    void tearDown() throws Exception {
        release.countDown();
        if (serverSocket != null) {
            serverSocket.close();
        }
        serverThread.shutdownNow();
        callerThread.shutdownNow();
        assertAll("Teardown",
                () -> assertTrue(serverThread.awaitTermination(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS),
                        "The server thread stops"),
                () -> assertTrue(callerThread.awaitTermination(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS),
                        "The caller thread stops"));
    }

    @Test
    @DisplayName("should end a call whose body stalls after the headers, at the deadline of the whole exchange")
    void shouldBoundStalledBodyRead() throws Exception {
        String endpoint = startServer(true);

        Future<HttpResponse<String>> call = callerThread.submit(() -> send(endpoint));
        assertTrue(headSent.await(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS),
                "The server sent the status line, the headers and the first part of the body");

        ExecutionException ended = assertThrows(ExecutionException.class,
                () -> call.get(SIGNAL_WAIT_SECONDS, TimeUnit.SECONDS),
                "The call ends although the server never sends the rest of the body");
        Throwable cause = ended.getCause();
        assertInstanceOf(IOException.class, cause, "The caller's IOException handling covers it");
        assertNotEquals(BackChannelHttp.EXCHANGE_FAILED, cause.getMessage(),
                "Not the fixed text of an unrecognised failure");
        assertNotEquals(BackChannelHttp.EXCHANGE_CANCELLED, cause.getMessage(),
                "Not the fixed text of a cancelled exchange");
    }

    @Test
    @DisplayName("positive control: a server that holds the headers ends the call through the request timeout")
    void shouldBoundHeadersWaitByRequestTimeout() throws Exception {
        String endpoint = startServer(false);

        Future<HttpResponse<String>> call = callerThread.submit(() -> send(endpoint));
        ExecutionException failure = assertThrows(ExecutionException.class,
                () -> call.get(BOUNDED_WAIT_SECONDS, TimeUnit.SECONDS),
                "The call ends within twice the read timeout");

        assertInstanceOf(HttpTimeoutException.class, failure.getCause(),
                "The wait for the headers ends with the request timeout, not with an answer");
    }

    private static HttpResponse<String> send(String endpoint) throws IOException, InterruptedException {
        BackChannelHttp backChannel = new BackChannelHttp(config(endpoint), 1024,
                BackChannelHttp.FIXED_PARSER_CONFIG_ORIGIN);
        HttpHandler handler = backChannel.validatedHandler(endpoint, "test endpoint request failed");
        HttpClient client = backChannel.sharedClient(handler);
        HttpRequest request = handler.requestBuilder().GET().build();
        return backChannel.send(client, request, "test endpoint request failed");
    }

    private static ClientConfiguration config(String issuer) {
        return ClientConfiguration.builder()
                .issuer(issuer)
                .clientId("test-client")
                .clientSecret("test-secret")
                .authMethod(ClientAuthMethod.CLIENT_SECRET_BASIC)
                .allowInsecureHttp(true)
                .allowLoopbackEgress(true)
                .readTimeoutSeconds(READ_TIMEOUT_SECONDS)
                .build();
    }

    /**
     * Starts a loopback server that serves one connection: it reads the request head, then, when
     * {@code sendHead} is set, writes the status line, the headers and the first part of the body and signals
     * {@link #headSent}. Either way it then holds the connection until the test counts {@link #release} down
     * or {@link #tearDown()} stops the thread, and never closes it on its own, so a failure the client sees
     * cannot come from the fixture. When {@code sendHead} is set it writes the rest of the body after the
     * release.
     *
     * @return the URL of the {@code /endpoint} path on the server
     */
    private String startServer(boolean sendHead) throws IOException {
        serverSocket = new ServerSocket(0, 50, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        byte[] head = ("HTTP/1.1 200 OK\r\n"
                + "Content-Type: text/plain\r\n"
                + "Content-Length: " + (FIRST_PART.length() + REST.length()) + "\r\n"
                + "\r\n"
                + FIRST_PART).getBytes(StandardCharsets.US_ASCII);
        byte[] rest = REST.getBytes(StandardCharsets.US_ASCII);
        serverThread.execute(() -> {
            try (Socket socket = serverSocket.accept()) {
                readRequestHead(socket.getInputStream());
                OutputStream out = socket.getOutputStream();
                if (sendHead) {
                    out.write(head);
                    out.flush();
                    headSent.countDown();
                }
                // No bound on this wait: a connection the fixture closed on its own would end the client's
                // body read with a premature-EOF IOException, which is not the bound under test.
                release.await();
                if (sendHead) {
                    out.write(rest);
                    out.flush();
                }
            } catch (IOException connectionEnded) {
                // The client ended the connection, or teardown closed the server socket.
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        return "http://127.0.0.1:" + serverSocket.getLocalPort() + "/endpoint";
    }

    /** Reads up to and including the blank line that ends the request head; a GET carries no body. */
    private static void readRequestHead(InputStream raw) throws IOException {
        InputStream in = new BufferedInputStream(raw);
        int matched = 0;
        int current;
        while (matched < 4 && (current = in.read()) != -1) {
            boolean expected = current == (matched % 2 == 0 ? '\r' : '\n');
            matched = expected ? matched + 1 : (current == '\r' ? 1 : 0);
        }
    }
}
