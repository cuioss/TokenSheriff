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
package de.cuioss.sheriff.token.bff.quarkus;

import lombok.experimental.UtilityClass;
import org.jspecify.annotations.Nullable;

import java.net.Inet6Address;
import java.net.InetAddress;
import java.util.HexFormat;

/**
 * Derives the key the pending-login store counts started logins by ({@code CLIENT-37}) from the address a
 * request came from.
 * <p>
 * An IPv4 address is its own key. An IPv6 address is reduced to its {@code /64} prefix: one subscriber
 * commonly holds a whole {@code /64}, so the full address would give a single source as many keys as it
 * likes. The address is the one the server reports for the connection — behind a reverse proxy that is the
 * proxy's, unless Quarkus is configured to take the client's address from the forwarding headers of a
 * proxy it trusts ({@code quarkus.http.proxy.*}). A request header is never read here.
 *
 * @since 1.0
 */
@UtilityClass
class SourceKeys {

    /** The key of a request whose address is not known, as over a domain socket. */
    static final String UNKNOWN = "unknown";

    private static final int PREFIX_BYTES = 8;

    /**
     * @param hostAddress the literal IP address of the request's remote end, may be absent
     * @return the key: the IPv4 address, the {@code /64} prefix of an IPv6 address, or {@value #UNKNOWN} for
     *         an absent value and for one that is no IP literal
     */
    static String of(@Nullable String hostAddress) {
        if (hostAddress == null || hostAddress.isBlank()) {
            return UNKNOWN;
        }
        InetAddress address;
        try {
            address = InetAddress.ofLiteral(hostAddress);
        } catch (IllegalArgumentException _) {
            return UNKNOWN;
        }
        if (address instanceof Inet6Address) {
            return HexFormat.of().formatHex(address.getAddress(), 0, PREFIX_BYTES) + "/64";
        }
        return address.getHostAddress();
    }
}
