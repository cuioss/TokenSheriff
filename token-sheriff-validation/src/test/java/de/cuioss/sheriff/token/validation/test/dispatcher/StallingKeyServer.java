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
package de.cuioss.sheriff.token.validation.test.dispatcher;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * A plain-socket HTTP server on the loopback interface for answers MockWebServer cannot give: it
 * serves one document, and on demand it sends the response headers and half of the body and then
 * keeps the connection open without sending the rest, or sends bytes of the test's choice, such as
 * a status 204 without a body.
 * <p>
 * The stalled body is the case that an exchange deadline exists for: the read timeout of the HTTP
 * client ends at the response headers. Every accepted request is counted, so a test can tell
 * whether a caller asked again. {@link #close()} closes the listening socket and every stalled
 * connection, which releases a client that still waits.
 */
public final class StallingKeyServer implements AutoCloseable {

    private static final String NO_CONTENT = "HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n";

    private static final String UNAVAILABLE = "HTTP/1.1 503 Service Unavailable\r\nContent-Length: 0\r\nConnection: close\r\n\r\n";

    private final ServerSocket server;
    private final byte[] document;
    private final AtomicInteger requests = new AtomicInteger();
    private final List<Socket> stalled = new CopyOnWriteArrayList<>();
    private volatile boolean stalling;
    private volatile byte[] rawAnswer;

    /**
     * Starts the server.
     *
     * @param document the document served with status 200 while the server does not stall
     */
    public StallingKeyServer(String document) {
        this.document = document.getBytes(StandardCharsets.UTF_8);
        try {
            // The address url() names, whatever address family the JVM prefers
            server = new ServerSocket(0, 50, InetAddress.getByAddress(new byte[]{127, 0, 0, 1}));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Thread.ofPlatform().daemon().name("stalling-key-server").start(this::acceptLoop);
    }

    /**
     * @param path the request path, starting with a slash
     * @return the cleartext URL of the path on this server
     */
    public String url(String path) {
        return "http://127.0.0.1:%d%s".formatted(server.getLocalPort(), path);
    }

    /**
     * @param stall {@code true} to answer every further request with the headers and half of the
     *              body only, {@code false} to serve the whole document again
     */
    public void stall(boolean stall) {
        stalling = stall;
    }

    /**
     * @param answer the bytes sent for every further request in place of a response, after which
     *               the connection is closed
     */
    public void answerWith(byte[] answer) {
        rawAnswer = answer.clone();
    }

    /** Answers every further request with status 204 and no body. */
    public void answerNoContent() {
        rawAnswer = NO_CONTENT.getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Answers every further request with status 503 and no body. */
    public void answerUnavailable() {
        rawAnswer = UNAVAILABLE.getBytes(StandardCharsets.ISO_8859_1);
    }

    /**
     * Answers every further request with a redirect.
     *
     * @param location the value of the {@code Location} header
     */
    public void answerRedirectTo(String location) {
        rawAnswer = ("HTTP/1.1 302 Found\r\nLocation: " + location + "\r\nContent-Length: 0\r\nConnection: close\r\n\r\n")
                .getBytes(StandardCharsets.ISO_8859_1);
    }

    /** Serves the document again, after {@link #answerWith(byte[])} or {@link #stall(boolean)}. */
    public void serveDocument() {
        rawAnswer = null;
        stalling = false;
    }

    /** @return the number of requests accepted so far */
    public int requests() {
        return requests.get();
    }

    private void acceptLoop() {
        while (!server.isClosed()) {
            try {
                Socket connection = server.accept();
                Thread.ofPlatform().daemon().start(() -> answer(connection));
            } catch (IOException e) {
                // closed by the test
                return;
            }
        }
    }

    private void answer(Socket connection) {
        try {
            if (connection.getInputStream().read(new byte[8192]) < 0) {
                connection.close();
                return;
            }
            requests.incrementAndGet();
            OutputStream out = connection.getOutputStream();
            byte[] raw = rawAnswer;
            if (raw != null) {
                out.write(raw);
                out.flush();
                connection.close();
                return;
            }
            String head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + document.length
                    + "\r\n" + (stalling ? "" : "Connection: close\r\n") + "\r\n";
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            if (stalling) {
                out.write(document, 0, document.length / 2);
                out.flush();
                stalled.add(connection);
                // close() may have gone through the list before this connection was in it
                if (server.isClosed()) {
                    connection.close();
                }
                return;
            }
            out.write(document);
            out.flush();
            connection.close();
        } catch (IOException e) {
            // the client gave up or the test closed the server: nothing to answer any more
        }
    }

    @Override
    public void close() {
        try {
            server.close();
            for (Socket connection : stalled) {
                connection.close();
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
