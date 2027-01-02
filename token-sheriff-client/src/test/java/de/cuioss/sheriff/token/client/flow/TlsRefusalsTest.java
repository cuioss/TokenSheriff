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

import de.cuioss.sheriff.token.client.internal.BackChannelHttp;
import de.cuioss.sheriff.token.commons.error.TransportException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import javax.net.ssl.SSLHandshakeException;
import java.io.IOException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.ClosedChannelException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("TlsRefusals runs an exchange again only while its failure names no reason")
class TlsRefusalsTest {

    private static final String MESSAGE = "the exchange must be refused";

    @Test
    @DisplayName("a closed channel is followed by another attempt, whose reason is returned")
    void shouldRepeatAfterClosedChannel() {
        var refusal = failure(new SSLHandshakeException("No subject alternative names matching IP address"));
        Deque<TransportException> failures = new ArrayDeque<>(
                List.of(failure(new ClosedChannelException()), refusal));

        var result = TlsRefusals.assertRefused(failing(failures), MESSAGE);

        assertSame(refusal, result, "the failure that names the reason must be returned");
        assertDoesNotThrow(() -> TlsRefusals.assertHostNameRefused(result));
    }

    @Test
    @DisplayName("a timeout is returned at once and is no refusal")
    void shouldNotRepeatAfterTimeout() {
        var timeout = failure(new HttpTimeoutException("request timed out"));
        Deque<TransportException> failures = new ArrayDeque<>(List.of(timeout));

        var result = TlsRefusals.assertRefused(failing(failures), MESSAGE);

        assertSame(timeout, result, "a timeout must not start another attempt");
        assertThrows(AssertionError.class, () -> TlsRefusals.assertHostNameRefused(result),
                "a timeout must not pass for a refused host name");
    }

    @Test
    @DisplayName("a channel that is closed in every attempt is no refusal")
    void shouldGiveUpWhenNoAttemptNamesAReason() {
        Deque<TransportException> failures = new ArrayDeque<>(
                Collections.nCopies(TlsRefusals.MAX_ATTEMPTS, failure(new ClosedChannelException())));

        var result = TlsRefusals.assertRefused(failing(failures), MESSAGE);

        assertTrue(failures.isEmpty(), "every attempt must have been made");
        assertThrows(AssertionError.class, () -> TlsRefusals.assertChainRefused(result),
                "a closed channel alone must not pass for a refused certificate chain");
    }

    private static Executable failing(Deque<TransportException> failures) {
        return () -> {
            throw failures.pop();
        };
    }

    /** The failure as the client throws it: {@link BackChannelHttp#sanitised} replaces the exception of the JDK. */
    private static TransportException failure(IOException reported) {
        IOException cause = BackChannelHttp.sanitised(reported);
        return new TransportException("Token endpoint request failed: " + cause.getMessage(), cause);
    }
}
