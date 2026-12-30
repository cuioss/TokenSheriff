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
package de.cuioss.sheriff.token.commons.transport;

import de.cuioss.sheriff.token.commons.error.TransportException;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.ToString;

import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Server-Side Request Forgery (SSRF) egress guard for IdP-controlled URLs.
 * <p>
 * IdP-advertised endpoints (discovery {@code jwks_uri}, well-known documents) are
 * attacker-influenceable: a spoofed discovery document can advertise a {@code jwks_uri}
 * pointing at an internal, loopback, or cloud-metadata address
 * (e.g. {@code http://169.254.169.254/...}). This guard resolves a URL's host to its
 * {@link InetAddress}(es) immediately before the fetch and rejects any resolution that
 * lands in a disallowed range, closing the SSRF vector for the addresses it sees.
 * <p>
 * <strong>DNS rebinding:</strong> resolving fresh at the fetch site rather than trusting an
 * earlier resolution narrows the DNS-rebinding window, but does not close it: the HTTP client
 * resolves the host again on its own when it connects, so a DNS answer that changes between this
 * check and that connection is not seen by the guard.
 * <p>
 * The default posture is secure ({@link #secureDefault()}). These addresses are rejected:
 * <ul>
 *   <li>loopback ({@code 127.0.0.0/8}, {@code ::1})</li>
 *   <li>link-local ({@code 169.254.0.0/16}, which covers the IPv4 cloud-metadata range, and
 *       {@code fe80::/10})</li>
 *   <li>site-local ({@code 10.0.0.0/8}, {@code 172.16.0.0/12}, {@code 192.168.0.0/16})</li>
 *   <li>IPv6 unique-local ({@code fc00::/7})</li>
 *   <li>shared address space / carrier-grade NAT ({@code 100.64.0.0/10})</li>
 *   <li>"this network" ({@code 0.0.0.0/8}, including the wildcard {@code 0.0.0.0}) and the IPv6
 *       wildcard {@code ::}</li>
 *   <li>the reserved block {@code 240.0.0.0/4}, which holds the limited broadcast address
 *       {@code 255.255.255.255}</li>
 *   <li>multicast ({@code 224.0.0.0/4}, {@code ff00::/8})</li>
 *   <li>the protocol assignments {@code 192.0.0.0/24} and the benchmarking range
 *       {@code 198.18.0.0/15}, which networks use internally</li>
 *   <li>{@code 168.63.129.16}, the address under which a virtual machine on Azure reaches the
 *       platform, a public address that the ranges above do not hold</li>
 *   <li>an IPv6 address that carries an IPv4 address of one of these ranges: the NAT64 form
 *       {@code 64:ff9b::/96}, the 6to4 form {@code 2002::/16}, the IPv4-translated form
 *       {@code ::ffff:0:0:0/96} and the IPv4-compatible form {@code ::/96}. A translator or a dual-stack host delivers such an address to the IPv4
 *       address it carries, so that address is checked by the same rules, a loopback address
 *       included: what a translator makes of {@code 127.0.0.1} is not the loopback interface of
 *       this host, so allowing loopback does not allow it. The IPv4-mapped form
 *       {@code ::ffff:0:0/96} needs no rule of its own: the JDK reports it as the IPv4 address</li>
 *   <li>the local-use NAT64 prefix {@code 64:ff9b:1::/48} as a whole: where the IPv4 address sits
 *       in such an address depends on the prefix length the network chose, and no public server
 *       has an address there</li>
 * </ul>
 * A translated form of a public IPv4 address is allowed, as that address is. A NAT64 prefix a
 * network chose for itself is not known to this guard: an address in it is judged as the IPv6
 * address it is. The same holds for a Teredo ({@code 2001::/32}) and an ISATAP address, which need a
 * tunnel interface on this host to reach the IPv4 address they name.
 * <p>
 * <strong>Outbound proxy:</strong> the guard checks the addresses this process resolves. When the
 * Java process sends its requests through an HTTP proxy, the proxy resolves the name and opens the
 * connection, so the address this guard saw is not the one that is reached, and a name this
 * process cannot resolve passes the guard and is fetched all the same. With a proxy, the proxy has
 * to filter the targets.
 * Both relaxations are explicit, discoverable inputs, never an implicit test-mode:
 * <ul>
 *   <li>{@link EgressPolicyBuilder#allowLoopback(boolean) allowLoopback} — permit
 *       loopback resolutions (for local development and MockWebServer-based tests
 *       fetching from {@code localhost}); all other blocked ranges still apply.</li>
 *   <li>{@link EgressPolicyBuilder#allowedHost(String) allowedHost} — an explicit
 *       host allow-list whose entries bypass address-range checks entirely.</li>
 * </ul>
 * <p>
 * <strong>Allow-list entries are bare hosts.</strong> Each entry must pass
 * {@link EgressHostValidator}: a host name, a dotted IPv4 literal or an IPv6 literal, with no
 * scheme, port, path, user-info or other URL syntax. A malformed entry is refused when it is added,
 * with a fixed text that does not echo it, rather than stored as an entry that can never match.
 * Entries are stored in canonical form — lower-case, an IPv6 literal bracketed — because
 * {@link URI#getHost()} reports an IPv6 host as {@code [::1]}; a bare {@code ::1} entry therefore
 * matches {@code http://[::1]/}. Matching against the checked URL's host is case-insensitive and
 * textual, so an IPv6 entry matches only the same textual form of the address.
 * <p>
 * A rejection raises the typed {@link TransportException} SSRF-blocked branch.
 *
 * @since 1.0
 */
@ToString
@EqualsAndHashCode
public final class EgressPolicy {

    /**
     * Resolves a host name to its IP addresses. Abstracted so the DNS-rebinding
     * re-check can be exercised deterministically in tests; the production default is
     * {@link InetAddress#getAllByName(String)}.
     */
    @FunctionalInterface
    public interface HostResolver {

        /**
         * @param host the host name or literal IP to resolve
         * @return the resolved addresses, never empty
         * @throws UnknownHostException if the host cannot be resolved
         */
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    private static final HostResolver DEFAULT_RESOLVER = InetAddress::getAllByName;

    /** {@code 64:ff9b::/96}, the well-known NAT64 prefix. */
    private static final byte[] NAT64_PREFIX = {0x00, 0x64, (byte) 0xff, (byte) 0x9b, 0, 0, 0, 0, 0, 0, 0, 0};
    /** {@code 64:ff9b:1::/48}, the local-use NAT64 prefix. */
    private static final byte[] LOCAL_USE_NAT64_PREFIX = {0x00, 0x64, (byte) 0xff, (byte) 0x9b, 0x00, 0x01};
    /** {@code 2002::/16}. */
    private static final byte[] SIX_TO_FOUR_PREFIX = {0x20, 0x02};
    /** {@code ::ffff:0:0:0/96}, the IPv4-translated form of a stateless translator (RFC 7915). */
    private static final byte[] IPV4_TRANSLATED_PREFIX = {0, 0, 0, 0, 0, 0, 0, 0, (byte) 0xff, (byte) 0xff, 0, 0};
    /** {@code ::/96}. */
    private static final byte[] IPV4_COMPATIBLE_PREFIX = new byte[12];

    /** Whether an address of the loopback range is allowed; {@code false} in the secure default. */
    @Getter
    private final boolean allowLoopback;
    /**
     * The hosts whose address is not checked, in the canonical form of the allow-list: lower
     * case, an IPv6 literal in brackets. Part of {@code equals} and of the text form, so a policy
     * that opens a host neither equals the secure default nor prints as it.
     */
    @Getter
    private final Set<String> allowedHosts;
    @ToString.Exclude
    @EqualsAndHashCode.Exclude
    private final HostResolver resolver;

    private EgressPolicy(boolean allowLoopback, Set<String> allowedHosts, HostResolver resolver) {
        this.allowLoopback = allowLoopback;
        this.allowedHosts = allowedHosts;
        this.resolver = resolver;
    }

    /**
     * @return a secure-by-default policy: loopback and all internal ranges rejected,
     * empty host allow-list, production DNS resolver
     */
    public static EgressPolicy secureDefault() {
        return builder().build();
    }

    /**
     * @return a new builder pre-set to the secure default posture
     */
    public static EgressPolicyBuilder builder() {
        return new EgressPolicyBuilder();
    }

    /**
     * Resolves {@code uri}'s host and rejects the request if any resolved address falls
     * in a disallowed range. Resolving here — immediately before the fetch rather than
     * relying on a cached earlier resolution — narrows the DNS-rebinding window. It does not
     * close it: the HTTP client resolves the host again when it connects, and that second
     * resolution is not checked.
     *
     * @param uri the IdP-advertised or configured URL about to be fetched
     * @throws TransportException if the URI has no host or resolves to a disallowed
     *                            address (the SSRF-blocked branch)
     */
    public void check(URI uri) {
        String host = uri.getHost();
        if (host == null || host.isEmpty()) {
            throw new TransportException("SSRF egress blocked: URL has no resolvable host: " + uri);
        }
        if (allowedHosts.contains(host.toLowerCase(Locale.ROOT))) {
            return;
        }
        InetAddress[] resolved;
        try {
            resolved = resolver.resolve(host);
        } catch (UnknownHostException e) {
            // No address to check. Without a proxy the fetch fails on the same lookup, with
            // the normal network-error semantics, which a refusal here would mask as an
            // egress block. With an outbound proxy the proxy resolves the name, so the host
            // may well be reached: there the proxy has to filter the targets (class Javadoc).
            return;
        }
        for (InetAddress address : resolved) {
            rejectIfBlocked(uri, address);
        }
    }

    private void rejectIfBlocked(URI uri, InetAddress address) {
        // The embedded address is judged without the loopback opt-in: a translated 127.0.0.1 is not
        // the loopback interface of this host. ::1 lies in ::/96 and is no translated address.
        boolean carriesBlockedAddress = !address.isLoopbackAddress()
                && embeddedIpv4(address).filter(embedded -> isBlocked(embedded, false)).isPresent();
        if (isBlocked(address, allowLoopback) || isLocalUseNat64(address) || carriesBlockedAddress) {
            throw new TransportException(
                    "SSRF egress blocked: URL %s resolves to disallowed address %s"
                            .formatted(uri, address.getHostAddress()));
        }
    }

    private static boolean isBlocked(InetAddress address, boolean loopbackAllowed) {
        if (loopbackAllowed && address.isLoopbackAddress()) {
            return false;
        }
        return address.isLoopbackAddress()
                || address.isLinkLocalAddress()
                || address.isSiteLocalAddress()
                || address.isAnyLocalAddress()
                || address.isMulticastAddress()
                || isUniqueLocalIpv6(address)
                || isBlockedIpv4Range(address);
    }

    /**
     * The IPv4 address an IPv6 address carries when a translator or a dual-stack host delivers it
     * to that address: NAT64 in the well-known prefix {@code 64:ff9b::/96} (RFC 6052, the address
     * in the last four bytes), 6to4 {@code 2002::/16} (RFC 3056, bytes 2 to 5), the
     * IPv4-translated form {@code ::ffff:0:0:0/96} (RFC 7915) and the IPv4-compatible form
     * {@code ::/96} (RFC 4291). The wildcard {@code ::} and the loopback
     * {@code ::1} lie in {@code ::/96} too: the caller judges them as the IPv6 addresses they are
     * and does not ask for the address {@code ::1} would carry.
     */
    private static Optional<InetAddress> embeddedIpv4(InetAddress address) {
        if (!(address instanceof Inet6Address)) {
            return Optional.empty();
        }
        byte[] bytes = address.getAddress();
        int offset;
        if (startsWith(bytes, NAT64_PREFIX) || startsWith(bytes, IPV4_COMPATIBLE_PREFIX)
                || startsWith(bytes, IPV4_TRANSLATED_PREFIX)) {
            offset = 12;
        } else if (startsWith(bytes, SIX_TO_FOUR_PREFIX)) {
            offset = 2;
        } else {
            return Optional.empty();
        }
        try {
            return Optional.of(InetAddress.getByAddress(Arrays.copyOfRange(bytes, offset, offset + 4)));
        } catch (UnknownHostException e) {
            // Thrown for an array that is not 4 or 16 bytes long only, and this one is 4 bytes long
            throw new IllegalStateException("Four bytes are an IPv4 address", e);
        }
    }

    /**
     * The local-use NAT64 prefix {@code 64:ff9b:1::/48} (RFC 8215). A network may run it with a
     * prefix length of 48, 56, 64 or 96 bits, and the IPv4 address sits at another place for each,
     * so the range is refused as a whole.
     */
    private static boolean isLocalUseNat64(InetAddress address) {
        return address instanceof Inet6Address && startsWith(address.getAddress(), LOCAL_USE_NAT64_PREFIX);
    }

    private static boolean startsWith(byte[] address, byte[] prefix) {
        return Arrays.equals(address, 0, prefix.length, prefix, 0, prefix.length);
    }

    /**
     * IPv6 unique-local addresses ({@code fc00::/7}) are the IPv6 counterpart of the
     * IPv4 private ranges and are not covered by {@link InetAddress#isSiteLocalAddress()}
     * (which only matches the deprecated {@code fec0::/10} site-local prefix).
     */
    private static boolean isUniqueLocalIpv6(InetAddress address) {
        return address instanceof Inet6Address && (address.getAddress()[0] & 0xfe) == 0xfc;
    }

    /**
     * IPv4 ranges the JDK predicates do not cover: the shared address space
     * {@code 100.64.0.0/10} (carrier-grade NAT), the "this network" block {@code 0.0.0.0/8}
     * ({@link InetAddress#isAnyLocalAddress()} only matches {@code 0.0.0.0}), the protocol
     * assignments {@code 192.0.0.0/24}, the benchmarking range {@code 198.18.0.0/15}, the reserved
     * block {@code 240.0.0.0/4} with the limited broadcast address {@code 255.255.255.255}, and
     * the platform address of Azure, {@code 168.63.129.16}.
     */
    private static boolean isBlockedIpv4Range(InetAddress address) {
        if (!(address instanceof Inet4Address)) {
            return false;
        }
        byte[] octets = address.getAddress();
        int first = octets[0] & 0xff;
        int second = octets[1] & 0xff;
        int third = octets[2] & 0xff;
        boolean sharedAddressSpace = first == 100 && second >= 64 && second <= 127;
        boolean thisNetwork = first == 0;
        boolean protocolAssignments = first == 192 && second == 0 && third == 0;
        boolean benchmarking = first == 198 && (second == 18 || second == 19);
        boolean reserved = first >= 240;
        boolean azurePlatform = first == 168 && second == 63 && third == 129 && (octets[3] & 0xff) == 16;
        return sharedAddressSpace || thisNetwork || protocolAssignments || benchmarking || reserved || azurePlatform;
    }

    /**
     * Builder for {@link EgressPolicy}, pre-set to the secure default posture.
     */
    public static final class EgressPolicyBuilder {

        private boolean allowLoopback;
        private final Set<String> allowedHosts = new HashSet<>();
        private HostResolver resolver = DEFAULT_RESOLVER;

        private EgressPolicyBuilder() {
        }

        /**
         * Permits resolutions to loopback addresses. Defaults to {@code false}. All other
         * blocked ranges (link-local, site-local, ULA, metadata, shared address space,
         * {@code 0.0.0.0/8}, limited broadcast, multicast) still apply.
         *
         * @param allowLoopback {@code true} to allow loopback egress (local dev / tests)
         * @return this builder instance
         */
        public EgressPolicyBuilder allowLoopback(boolean allowLoopback) {
            this.allowLoopback = allowLoopback;
            return this;
        }

        /**
         * Adds a host to the explicit allow-list. Allow-listed hosts bypass address-range
         * checks entirely. Matching is case-insensitive.
         *
         * @param host the bare host to allow-list — a host name, a dotted IPv4 literal or an IPv6
         *             literal, bare or bracketed; stored in the canonical form
         *             {@link EgressHostValidator#requireBareHost(String)} returns
         * @return this builder instance
         * @throws IllegalArgumentException if {@code host} is {@code null}, blank or not a bare host;
         *                                  the message is a fixed text that does not echo the entry
         */
        public EgressPolicyBuilder allowedHost(String host) {
            this.allowedHosts.add(EgressHostValidator.requireBareHost(host));
            return this;
        }

        /**
         * Overrides the host resolver. Intended for deterministic DNS-rebinding tests;
         * production callers use the default {@link InetAddress#getAllByName(String)}.
         *
         * @param resolver the resolver to use
         * @return this builder instance
         */
        public EgressPolicyBuilder resolver(HostResolver resolver) {
            this.resolver = resolver;
            return this;
        }

        /**
         * @return a new immutable {@link EgressPolicy} with the configured posture
         */
        public EgressPolicy build() {
            return new EgressPolicy(allowLoopback, Set.copyOf(allowedHosts), resolver);
        }
    }
}
