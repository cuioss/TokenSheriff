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

import java.util.Locale;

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

    private TlsRefusals() {
        // utility class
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
