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

import io.quarkus.test.QuarkusExtensionTest;
import io.quarkus.test.common.http.TestHTTPResource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A login start through a proxy, with {@code quarkus.http.proxy.proxy-address-forwarding} on: the warning
 * about a forwarding header follows what the server did with the header, not what is configured.
 */
abstract class ForwardingHeaderContract {

    private static final String WARNING = "TokenSheriffBff-107:";

    @TestHTTPResource("/auth/login")
    URL login;

    /**
     * @param trustedProxy the one address the server trusts; the test connects from {@code 127.0.0.1}
     * @param warns        whether the log must hold the warning
     */
    static QuarkusExtensionTest behindProxy(String trustedProxy, boolean warns) {
        return BffBootSupport.enabledApplication()
                .withApplicationRoot(jar -> jar.addClasses(BffBootSupport.class, ForwardingHeaderContract.class))
                .overrideConfigKey("quarkus.http.proxy.proxy-address-forwarding", "true")
                .overrideConfigKey("quarkus.http.proxy.trusted-proxies", trustedProxy)
                .setLogRecordPredicate(logged -> String.valueOf(logged.getMessage()).contains(WARNING))
                .assertLogRecords(records -> assertEquals(warns ? 1 : 0, records.size(), WARNING));
    }

    @Test
    @DisplayName("serves the login start, and the log says whether the header was applied")
    void shouldServeLoginStart() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(login.toString())).timeout(Duration.ofSeconds(20))
                .header("X-Forwarded-For", "203.0.113.9").build();

        HttpResponse<Void> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.discarding());
        }

        assertEquals(502, response.statusCode(), "the identity provider of this application does not answer");
    }
}
