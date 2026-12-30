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
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("EgressPolicy SSRF egress guard")
class EgressPolicyTest {

    private static final String ATTACKER_URL = "https://attacker.example.com/.well-known/jwks.json";

    /**
     * A deterministic resolver that maps every host to a fixed set of literal IPs, so the
     * DNS-rebinding re-check can be exercised without touching real DNS.
     */
    private static EgressPolicy.HostResolver fixedResolver(String... ips) {
        return host -> {
            InetAddress[] addresses = new InetAddress[ips.length];
            for (int i = 0; i < ips.length; i++) {
                addresses[i] = InetAddress.getByName(ips[i]);
            }
            return addresses;
        };
    }

    @Nested
    @DisplayName("Blocked address ranges (default posture)")
    class BlockedRanges {

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "127.0.0.1",        // IPv4 loopback
                "::1",              // IPv6 loopback
                "169.254.169.254",  // cloud metadata (IPv4 link-local)
                "169.254.0.1",      // IPv4 link-local
                "fe80::1",          // IPv6 link-local
                "10.0.0.1",         // site-local 10/8
                "172.16.0.1",       // site-local 172.16/12
                "192.168.1.1",      // site-local 192.168/16
                "fc00::1",          // IPv6 unique-local (ULA)
                "fd12:3456::1",     // IPv6 unique-local (ULA)
                "0.0.0.0"           // wildcard / any-local
        })
        @DisplayName("Should reject each internal/metadata address")
        @SuppressWarnings("java:S5778") // URI.create(ATTACKER_URL) is a fixed constant that never throws
        void shouldRejectBlockedAddress(String blockedIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(blockedIp))
                    .build();

            TransportException exception = assertThrows(TransportException.class,
                    () -> policy.check(URI.create(ATTACKER_URL)),
                    "Egress to " + blockedIp + " must be blocked");
            assertTrue(exception.getMessage().contains("SSRF egress blocked"),
                    "Rejection must use the typed SSRF-blocked branch");
        }

        @Test
        @DisplayName("Should allow a public routable address")
        void shouldAllowPublicAddress() {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver("93.184.216.34"))
                    .build();

            assertDoesNotThrow(() -> policy.check(URI.create(ATTACKER_URL)),
                    "Public addresses must be permitted");
        }

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "100.64.0.1",       // shared address space 100.64/10, lower edge
                "100.127.255.254",  // shared address space 100.64/10, upper edge
                "0.0.0.1",          // "this network" 0/8
                "0.255.255.255",    // "this network" 0/8, upper edge
                "255.255.255.255"   // limited broadcast
        })
        @DisplayName("Should reject the IPv4 ranges the JDK predicates do not cover")
        @SuppressWarnings("java:S5778") // URI.create(ATTACKER_URL) is a fixed constant that never throws
        void shouldRejectRangesBeyondJdkPredicates(String blockedIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(blockedIp))
                    .build();

            TransportException exception = assertThrows(TransportException.class,
                    () -> policy.check(URI.create(ATTACKER_URL)),
                    "Egress to " + blockedIp + " must be blocked");
            assertTrue(exception.getMessage().contains(blockedIp),
                    "Rejection must name the blocked address, but was: " + exception.getMessage());
        }

        @ParameterizedTest(name = "allows {0}")
        @ValueSource(strings = {
                "100.63.255.255",   // just below 100.64/10
                "100.128.0.1",      // just above 100.64/10
                "1.0.0.1"           // just above 0/8
        })
        @DisplayName("Should allow the public neighbours of the newly blocked ranges")
        void shouldAllowBoundaryNeighbours(String publicIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(publicIp))
                    .build();

            assertDoesNotThrow(() -> policy.check(URI.create(ATTACKER_URL)),
                    "Egress to " + publicIp + " must be permitted");
        }
    }

    @Nested
    @DisplayName("Loopback opt-in")
    class LoopbackOptIn {

        @Test
        @DisplayName("Should permit loopback when allowLoopback(true)")
        void shouldPermitLoopbackWhenOptedIn() {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowLoopback(true)
                    .resolver(fixedResolver("127.0.0.1"))
                    .build();

            assertDoesNotThrow(() -> policy.check(URI.create(ATTACKER_URL)),
                    "Loopback must be permitted under the explicit opt-in");
        }

        @Test
        @DisplayName("Should block non-loopback internal ranges under loopback opt-in")
        @SuppressWarnings("java:S5778") // URI.create(ATTACKER_URL) is a fixed constant that never throws
        void shouldBlockSiteLocalUnderLoopbackOptIn() {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowLoopback(true)
                    .resolver(fixedResolver("10.0.0.1"))
                    .build();

            assertThrows(TransportException.class,
                    () -> policy.check(URI.create(ATTACKER_URL)),
                    "Loopback opt-in must not relax site-local blocking");
        }

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {"100.64.0.1", "0.0.0.1", "255.255.255.255"})
        @DisplayName("Should block shared address space, 0/8 and limited broadcast under loopback opt-in")
        @SuppressWarnings("java:S5778") // URI.create(ATTACKER_URL) is a fixed constant that never throws
        void shouldBlockNewRangesUnderLoopbackOptIn(String blockedIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowLoopback(true)
                    .resolver(fixedResolver(blockedIp))
                    .build();

            assertThrows(TransportException.class,
                    () -> policy.check(URI.create(ATTACKER_URL)),
                    "Loopback opt-in must not relax blocking of " + blockedIp);
        }
    }

    @Nested
    @DisplayName("Host allow-list")
    class HostAllowList {

        @Test
        @DisplayName("Should bypass address checks for an allow-listed host")
        void shouldBypassForAllowedHost() {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowedHost("internal.example.com")
                    .resolver(fixedResolver("10.0.0.1"))
                    .build();

            assertDoesNotThrow(
                    () -> policy.check(URI.create("https://internal.example.com/jwks")),
                    "Allow-listed hosts must bypass address-range checks");
        }

        @Test
        @DisplayName("Should match allow-listed host case-insensitively")
        void shouldMatchAllowedHostCaseInsensitively() {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowedHost("Internal.Example.Com")
                    .resolver(fixedResolver("10.0.0.1"))
                    .build();

            assertDoesNotThrow(
                    () -> policy.check(URI.create("https://INTERNAL.example.com/jwks")),
                    "Allow-list matching must be case-insensitive");
        }

        @ParameterizedTest(name = "bypasses {0}")
        @ValueSource(strings = {"100.64.0.1", "0.0.0.1", "255.255.255.255"})
        @DisplayName("Should let an allow-listed host bypass the newly blocked ranges")
        void shouldBypassNewRangesForAllowedHost(String blockedIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowedHost("internal.example.com")
                    .resolver(fixedResolver(blockedIp))
                    .build();

            assertDoesNotThrow(
                    () -> policy.check(URI.create("https://internal.example.com/jwks")),
                    "Allow-listed hosts must bypass every address-range check");
        }

        @ParameterizedTest(name = "entry {0} matches https://[::1]/")
        @ValueSource(strings = {"::1", "[::1]"})
        @DisplayName("Should match an allow-listed IPv6 entry, bare or bracketed, against the bracketed URL host")
        void shouldMatchAllowedIpv6Entry(String entry) {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowedHost(entry)
                    .resolver(fixedResolver("::1"))
                    .build();

            assertDoesNotThrow(
                    () -> policy.check(URI.create("https://[::1]/jwks")),
                    "URI.getHost() reports [::1], so the stored canonical entry must be bracketed");
        }

        @Test
        @DisplayName("Should refuse a null allow-list entry")
        void shouldRefuseNullEntry() {
            var builder = EgressPolicy.builder();

            var exception = assertThrows(IllegalArgumentException.class, () -> builder.allowedHost(null));
            assertEquals(EgressHostValidator.Refusal.NULL_ENTRY.text(), exception.getMessage());
        }

        @ParameterizedTest(name = "refuses [{0}]")
        @ValueSource(strings = {"", "   ", "internal.example.com:8443", "[::1]:443", "https://internal.example.com"})
        @DisplayName("Should refuse a blank, port-carrying or URL-shaped allow-list entry without echoing it")
        void shouldRefuseMalformedEntry(String entry) {
            var builder = EgressPolicy.builder();

            var exception = assertThrows(IllegalArgumentException.class, () -> builder.allowedHost(entry));
            assertEquals(EgressHostValidator.refusal(entry).orElseThrow(), exception.getMessage());
            if (!entry.isBlank()) {
                assertFalse(exception.getMessage().contains(entry),
                        "the refusal must not echo the entry, but was: " + exception.getMessage());
            }
        }

        @ParameterizedTest(name = "refuses [{0}] with its fixed text")
        @MethodSource("de.cuioss.sheriff.token.commons.transport.EgressHostValidatorTest#builderRefusalClasses")
        @DisplayName("Should refuse every refusal class of the validator with its fixed text, never echoing the entry")
        void shouldRefuseEveryRefusalClass(@Nullable String entry, String expectedRefusal) {
            var builder = EgressPolicy.builder();

            var exception = assertThrows(IllegalArgumentException.class, () -> builder.allowedHost(entry),
                    "the allow-list setter must refuse the entry");
            EgressHostValidatorTest.assertFixedRefusal(exception, entry, expectedRefusal);
        }
    }

    @Nested
    @DisplayName("Post-DNS re-check (DNS-rebinding defense)")
    class PostDnsRecheck {

        @Test
        @DisplayName("Should reject when any resolved address is internal")
        @SuppressWarnings("java:S5778") // URI.create(ATTACKER_URL) is a fixed constant that never throws
        void shouldRejectWhenAnyResolvedAddressIsInternal() {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver("93.184.216.34", "169.254.169.254"))
                    .build();

            assertThrows(TransportException.class,
                    () -> policy.check(URI.create(ATTACKER_URL)),
                    "A benign first record must not mask an internal second record");
        }
    }

    @Nested
    @DisplayName("Malformed / unresolvable inputs")
    class MalformedInputs {

        @Test
        @DisplayName("Should reject a URI without a host")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldRejectUriWithoutHost() {
            EgressPolicy policy = EgressPolicy.secureDefault();

            assertThrows(TransportException.class,
                    () -> policy.check(URI.create("file:///etc/passwd")),
                    "A host-less URI cannot be egress-checked and must be rejected");
        }

        @Test
        @DisplayName("Should pass through an unresolvable host to the fetch path")
        void shouldPassThroughUnresolvableHost() {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(host -> {
                        throw new UnknownHostException(host);
                    })
                    .build();

            assertDoesNotThrow(
                    () -> policy.check(URI.create(ATTACKER_URL)),
                    "An unresolvable host reaches no internal resource; the fetch path handles the failure");
        }
    }

    @Nested
    @DisplayName("Translated and special-purpose addresses")
    class TranslatedAndSpecialPurposeAddresses {

        @ParameterizedTest(name = "rejects {0}")
        @ValueSource(strings = {
                "64:ff9b::a9fe:a9fe", // NAT64 form of 169.254.169.254, cloud metadata
                "64:ff9b::7f00:1", // NAT64 form of 127.0.0.1
                "64:ff9b:1::a00:1", // local-use NAT64 prefix, 10.0.0.1 in the last four bytes
                "64:ff9b:1:a00:1:0:808:808", // local-use NAT64 prefix of 48 bits: 10.0.0.1, with 8.8.8.8 in the last four bytes
                "64:ff9b:1::808:808", // local-use NAT64 prefix with a public address: refused as a whole
                "2002:a9fe:a9fe::1", // 6to4 form of 169.254.169.254
                "2002:c0a8:101::", // 6to4 form of 192.168.1.1
                "::127.0.0.1", // IPv4-compatible loopback
                "::ffff:0:7f00:1", "::ffff:0:a9fe:a9fe", // IPv4-translated forms of 127.0.0.1 and 169.254.169.254
                "::10.0.0.1", // IPv4-compatible site-local
                "192.0.0.192", // protocol assignments 192.0.0.0/24
                "198.18.0.1", "198.19.255.254", // benchmarking 198.18.0.0/15
                "240.0.0.1", "254.255.255.254", // reserved 240.0.0.0/4
                "168.63.129.16" // the platform address of Azure
        })
        @DisplayName("Should reject an address that reaches an internal one through a translation, and the special ranges")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldRejectTranslatedAndSpecialAddresses(String blockedIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(blockedIp))
                    .build();

            TransportException ex = assertThrows(TransportException.class,
                    () -> policy.check(URI.create(ATTACKER_URL)));
            assertTrue(ex.getMessage().startsWith("SSRF egress blocked: URL " + ATTACKER_URL
                    + " resolves to disallowed address "), ex.getMessage());
        }

        @ParameterizedTest(name = "allows {0}")
        @ValueSource(strings = {
                "64:ff9b::5db8:d822", // NAT64 form of the public 93.184.216.34
                "2002:5db8:d822::1", // 6to4 form of the public 93.184.216.34
                "::ffff:0:5db8:d822", // IPv4-translated form of the public 93.184.216.34
                "192.0.1.1", "192.1.0.1", // beside 192.0.0.0/24
                "198.17.255.255", "198.20.0.0", // beside 198.18.0.0/15
                "223.255.255.255", // below multicast and 240.0.0.0/4
                "168.63.129.15", "168.63.129.17" // beside the platform address of Azure
        })
        @DisplayName("Should allow a translated public address and the neighbours of the new ranges")
        void shouldAllowTranslatedPublicAddressesAndNeighbours(String publicIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(publicIp))
                    .build();

            assertDoesNotThrow(() -> policy.check(URI.create(ATTACKER_URL)));
        }

        @ParameterizedTest(name = "rejects {0} with loopback allowed")
        @ValueSource(strings = {"64:ff9b::7f00:1", "2002:7f00:1::", "::127.0.0.1", "64:ff9b::a9fe:a9fe"})
        @DisplayName("Should reject a translated address with loopback allowed, the translated loopback address included")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldNotApplyTheLoopbackOptInToTheEmbeddedAddress(String translatedIp) {
            EgressPolicy policy = EgressPolicy.builder().allowLoopback(true)
                    .resolver(fixedResolver(translatedIp)).build();

            assertThrows(TransportException.class, () -> policy.check(URI.create(ATTACKER_URL)));
        }

        @Test
        @DisplayName("Should allow ::1 with loopback allowed, alone and beside 127.0.0.1, and reject it without")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldTreatTheIpv6LoopbackAsLoopback() {
            EgressPolicy alone = EgressPolicy.builder().allowLoopback(true).resolver(fixedResolver("::1")).build();
            EgressPolicy dualStack = EgressPolicy.builder().allowLoopback(true)
                    .resolver(fixedResolver("127.0.0.1", "::1")).build();
            EgressPolicy secure = EgressPolicy.builder().resolver(fixedResolver("::1")).build();

            assertDoesNotThrow(() -> alone.check(URI.create(ATTACKER_URL)));
            assertDoesNotThrow(() -> dualStack.check(URI.create(ATTACKER_URL)));
            assertThrows(TransportException.class, () -> secure.check(URI.create(ATTACKER_URL)));
        }
    }

    @Nested
    @DisplayName("Cases the ranges had no test for")
    class UntestedRanges {

        @ParameterizedTest(name = "rejects multicast {0}")
        @ValueSource(strings = {"224.0.0.1", "239.255.255.250", "ff02::1", "ff0e::1"})
        @DisplayName("Should reject a multicast address")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldRejectMulticast(String multicastIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(multicastIp))
                    .build();

            assertThrows(TransportException.class, () -> policy.check(URI.create(ATTACKER_URL)));
        }

        @ParameterizedTest(name = "allowLoopback={0}")
        @ValueSource(booleans = {false, true})
        @DisplayName("Should reject the IPv6 wildcard ::, which reaches a service on the loopback interface")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldRejectTheIpv6Wildcard(boolean allowLoopback) {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowLoopback(allowLoopback)
                    .resolver(fixedResolver("::"))
                    .build();

            assertThrows(TransportException.class, () -> policy.check(URI.create(ATTACKER_URL)));
        }

        @ParameterizedTest(name = "rejects {0} with loopback allowed")
        @ValueSource(strings = {"fc00::1", "fd12:3456:789a::1"})
        @DisplayName("Should reject a unique-local address when loopback is allowed")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void shouldRejectUniqueLocalUnderLoopbackOptIn(String uniqueLocalIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .allowLoopback(true)
                    .resolver(fixedResolver(uniqueLocalIp))
                    .build();

            assertThrows(TransportException.class, () -> policy.check(URI.create(ATTACKER_URL)));
        }

        @ParameterizedTest(name = "allows {0}")
        @ValueSource(strings = {"2606:2800:220:1:248:1893:25c8:1946", "2001:4860:4860::8888", "fe00::1", "fbff::1"})
        @DisplayName("Should allow a public IPv6 address, also right beside the unique-local range")
        void shouldAllowPublicIpv6(String publicIp) {
            EgressPolicy policy = EgressPolicy.builder()
                    .resolver(fixedResolver(publicIp))
                    .build();

            assertDoesNotThrow(() -> policy.check(URI.create(ATTACKER_URL)));
        }
    }

    @Nested
    @DisplayName("Secure default posture")
    class SecureDefaultPosture {

        @Test
        @DisplayName("Should reject loopback with the production default resolver")
        @SuppressWarnings("java:S5778") // URI.create(...) is a fixed constant literal that never throws
        void secureDefaultRejectsLoopback() {
            EgressPolicy policy = EgressPolicy.secureDefault();

            assertThrows(TransportException.class,
                    () -> policy.check(URI.create("https://127.0.0.1/jwks")),
                    "secureDefault() must reject loopback egress");
        }
    }
}
