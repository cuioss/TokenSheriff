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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.commons.error.TransportException;
import org.junit.jupiter.api.function.Executable;

import java.nio.channels.ClosedChannelException;
import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Names the reason a TLS handshake was refused for.
 * <p>
 * A timeout reaches the caller in the same exception type as a refused certificate, and the server answers no
 * request in either case. Only the text of the cause tells them apart, so a test of a refusal reads it.
 *
 * @since 1.0
 */
public final class TlsRefusals {

    /** How often an exchange runs at most until its failure names a reason. */
    static final int MAX_ATTEMPTS = 5;

    /**
     * The message of a closed channel. The client chains no exception of the JDK but a replacement, whose message is
     * the class name of an exception without a message ({@code BackChannelHttp.sanitised}).
     */
    private static final String CLOSED_CHANNEL = ClosedChannelException.class.getSimpleName();

    private TlsRefusals() {
        // utility class
    }

    /**
     * Runs an exchange that must be refused and returns its failure.
     * <p>
     * The JDK client now and then reports the channel the refusal closed instead of the refusal itself. Such a
     * failure names no reason, so the exchange runs again, {@value #MAX_ATTEMPTS} times at most. Every other
     * failure, a timeout among them, is returned as it is.
     *
     * @param exchange the exchange; it runs once per attempt, so it creates its single-use context itself
     * @param message  what it means when the exchange is not refused
     * @return the failure of the last attempt
     */
    public static TransportException assertRefused(Executable exchange, String message) {
        TransportException failure = assertThrows(TransportException.class, exchange, message);
        for (int attempt = 1; attempt < MAX_ATTEMPTS && isClosedChannel(failure); attempt++) {
            failure = assertThrows(TransportException.class, exchange, message);
        }
        return failure;
    }

    private static boolean isClosedChannel(Throwable failure) {
        for (Throwable current = failure; current != null;
             current = current.getCause() == current ? null : current.getCause()) {
            if (CLOSED_CHANNEL.equals(current.getMessage())) {
                return true;
            }
        }
        return false;
    }

    /**
     * @param failure the failure of an exchange with a server whose certificate names another host
     */
    public static void assertHostNameRefused(Throwable failure) {
        String causes = causeChain(failure);
        assertTrue(causes.contains("no subject alternative"),
                "the host name must be what is refused, but the cause chain was: " + causes);
    }

    /**
     * @param failure the failure of an exchange with a server whose certificate the client does not trust
     */
    public static void assertChainRefused(Throwable failure) {
        String causes = causeChain(failure);
        assertTrue(causes.contains("pkix") || causes.contains("unable to find valid certification path"),
                "the certificate chain must be what is refused, but the cause chain was: " + causes);
    }

    /**
     * @param throwable the failure to read
     * @return the messages of {@code throwable} and its causes in one lower-case string
     */
    public static String causeChain(Throwable throwable) {
        StringBuilder builder = new StringBuilder();
        for (Throwable current = throwable; current != null;
             current = current.getCause() == current ? null : current.getCause()) {
            if (current.getMessage() != null) {
                builder.append(current.getMessage()).append(" | ");
            }
        }
        return builder.toString().toLowerCase(Locale.ROOT);
    }
}
