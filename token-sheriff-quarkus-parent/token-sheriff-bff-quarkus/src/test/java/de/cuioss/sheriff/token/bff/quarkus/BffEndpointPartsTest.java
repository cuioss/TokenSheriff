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

import de.cuioss.sheriff.token.session.SessionRecord;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The small parts the endpoints are built from: the return-address check, the pending-login cookie of
 * {@code BFF-2}, the source key of the pending-login store and the login record of a session.
 */
@EnableGeneratorController
@DisplayName("BFF endpoint parts")
class BffEndpointPartsTest {

    @Nested
    @DisplayName("ReturnAddresses")
    class Returns {

        @ParameterizedTest
        @ValueSource(strings = {"/", "/app", "/app/inbox?tab=2&x=y#top", "/a/../b", "/%2F%2Fevil.example"})
        @DisplayName("keeps a path of this origin")
        void shouldKeepSameOriginPath(String candidate) {
            assertEquals(candidate, ReturnAddresses.checked(candidate, "/"));
        }

        @ParameterizedTest
        @NullAndEmptySource
        @ValueSource(strings = {"https://evil.example/", "//evil.example/", "/\\evil.example", "app", "/a b",
                "/a\r\nSet-Cookie: x=1", "/a\u0000", "/caf\u00e9", "javascript:alert(1)", "/a\\b"})
        @DisplayName("replaces everything else by the root path")
        void shouldReplaceForeignAddress(String candidate) {
            assertEquals("/", ReturnAddresses.checked(candidate, "/"));
        }

        @Test
        @DisplayName("keeps a path of the highest length and replaces a longer one")
        void shouldBoundLength() {
            String longest = "/" + "a".repeat(ReturnAddresses.MAX_LENGTH - 1);

            assertEquals(longest, ReturnAddresses.checked(longest, "/"));
            assertEquals("/", ReturnAddresses.checked(longest + "a", "/"));
        }
    }

    @Nested
    @DisplayName("PendingLoginCookie")
    class Pending {

        private static PendingLoginCookie cookie(String state, String returnAddress) {
            return new PendingLoginCookie(Generators.letterStrings(16, 32).next(),
                    PendingLoginCookie.newBinding(new SecureRandom()), PendingLoginCookie.digestOf(state),
                    Generators.booleans().next(), returnAddress);
        }

        private static String pairOf(String setCookieHeader) {
            return setCookieHeader.substring(0, setCookieHeader.indexOf(';'));
        }

        @ParameterizedTest(name = "{0} characters over the limit: fits {1}")
        @CsvSource({"0, true", "1, false"})
        @DisplayName("fits exactly when its value is one the reader accepts")
        void shouldFitExactlyWhatIsRead(int over, boolean fits) {
            PendingLoginCookie shortest = new PendingLoginCookie("", PendingLoginCookie.newBinding(new SecureRandom()),
                    PendingLoginCookie.digestOf("state"), false, "/app");
            int fixed = pairOf(shortest.setCookieHeader(Duration.ofMinutes(5))).length()
                    - PendingLoginCookie.NAME.length() - 1;
            PendingLoginCookie cookie = new PendingLoginCookie(
                    "r".repeat(PendingLoginCookie.MAX_VALUE_LENGTH - fixed + over), shortest.binding(),
                    shortest.stateDigest(), false, shortest.returnAddress());

            Optional<PendingLoginCookie> read = PendingLoginCookie.read(
                    pairOf(cookie.setCookieHeader(Duration.ofMinutes(5))));

            assertEquals(fits, cookie.fits());
            assertEquals(fits, read.isPresent(), "what is written is read back exactly when it fits");
        }

        @Test
        @DisplayName("survives the round trip through its Set-Cookie value")
        void shouldRoundTrip() {
            PendingLoginCookie cookie = cookie(Generators.letterStrings(20, 40).next(), "/app?a=b&c=d");

            Optional<PendingLoginCookie> read = PendingLoginCookie.read(
                    "other=1; " + pairOf(cookie.setCookieHeader(Duration.ofMinutes(5))) + "; third=3");

            assertEquals(Optional.of(cookie), read);
        }

        @Test
        @DisplayName("is set with the __Host- prefix, Path=/, Secure, HttpOnly and SameSite=Lax")
        void shouldCarryAttributes() {
            String setCookie = cookie("s", "/").setCookieHeader(Duration.ofSeconds(90));

            assertTrue(setCookie.startsWith("__Host-sheriff-login="), setCookie);
            assertTrue(setCookie.endsWith("; Max-Age=90; Path=/; Secure; HttpOnly; SameSite=Lax"), setCookie);
        }

        @Test
        @DisplayName("belongs to the state it was set for, and to no other")
        void shouldBelongToItsState() {
            String state = Generators.letterStrings(20, 40).next();
            PendingLoginCookie cookie = cookie(state, "/");

            assertAll(
                    () -> assertTrue(cookie.belongsTo(state)),
                    () -> assertFalse(cookie.belongsTo(state + "x")),
                    () -> assertFalse(cookie.belongsTo(null)));
        }

        @Test
        @DisplayName("draws a fresh binding of 256 bits for every login")
        void shouldDrawFreshBinding() {
            SecureRandom random = new SecureRandom();

            String first = PendingLoginCookie.newBinding(random);

            assertEquals(43, first.length(), "32 bytes in base64url without padding");
            assertNotEquals(first, PendingLoginCookie.newBinding(random));
        }

        @Test
        @DisplayName("reads a store's reference that holds dots: the four fields after it are counted from the end")
        void shouldReadReferenceWithDots() {
            PendingLoginCookie read = PendingLoginCookie.read("__Host-sheriff-login=ref.v1.x.b.d.f.L2FwcA").orElseThrow();

            assertAll(
                    () -> assertEquals("ref.v1.x", read.reference()),
                    () -> assertEquals("b", read.binding()),
                    () -> assertEquals("d", read.stateDigest()),
                    () -> assertTrue(read.foreign()),
                    () -> assertEquals("/app", read.returnAddress()));
        }

        @Test
        @DisplayName("keeps the return address as it is, for the policy to decide, and bounds its length both ways")
        void shouldCarryReturnAddressUpToItsBound() {
            String absolute = "https://portal.example/";
            String overlong = "/" + "a".repeat(ReturnAddresses.MAX_LENGTH);
            String written = pairOf(cookie("s", absolute).setCookieHeader(Duration.ofMinutes(1)));
            String writtenOverlong = pairOf(cookie("s", overlong).setCookieHeader(Duration.ofMinutes(1)));
            String forgedOverlong = "__Host-sheriff-login=r.b.d.o." + Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(overlong.getBytes(StandardCharsets.UTF_8));

            assertEquals(absolute, PendingLoginCookie.read(written).orElseThrow().returnAddress());
            assertEquals("", PendingLoginCookie.read(writtenOverlong).orElseThrow().returnAddress());
            assertEquals("", PendingLoginCookie.read(forgedOverlong).orElseThrow().returnAddress());
        }

        @ParameterizedTest(name = "{0}")
        @ValueSource(strings = {"other=1", "__Host-sheriff-login=", "__Host-sheriff-login=a.b.c.o",
                "__Host-sheriff-login=.b.c.o.Lw", "__Host-sheriff-login=a..c.o.Lw",
                "__Host-sheriff-login=a.b..o.Lw", "__Host-sheriff-login=a.b.c..Lw", "__Host-sheriff-login=a.b.c.x.Lw",
                "__Host-sheriff-login=a.b.c.o.!!!",
                "__Host-sheriff-login=a.b.c.o.Lw; __Host-sheriff-login=a.b.c.o.Lw", "=x", "novalue"})
        @DisplayName("reads nothing from a cookie header that carries no single well-formed cookie")
        void shouldReadNothingFromMalformedHeader(String cookieHeader) {
            assertEquals(Optional.empty(), PendingLoginCookie.read(cookieHeader));
        }

        @Test
        @DisplayName("reads nothing without a cookie header or from an oversized value")
        void shouldReadNothingWithoutHeaderOrFromOversizedValue() {
            String oversized = "__Host-sheriff-login=a.b.c." + "A".repeat(PendingLoginCookie.MAX_VALUE_LENGTH);

            assertEquals(Optional.empty(), PendingLoginCookie.read(null));
            assertEquals(Optional.empty(), PendingLoginCookie.read(oversized));
        }

        @Test
        @DisplayName("keeps its fields out of toString")
        void shouldRedactToString() {
            assertEquals("PendingLoginCookie[redacted]", cookie("s", "/").toString());
        }

        @Test
        @DisplayName("is cleared with the attributes it was set with")
        void shouldClearWithSameAttributes() {
            assertEquals("__Host-sheriff-login=; Max-Age=0; Path=/; Secure; HttpOnly; SameSite=Lax",
                    PendingLoginCookie.clearingSetCookieHeader());
        }
    }

    @Nested
    @DisplayName("SourceKeys")
    class Sources {

        @ParameterizedTest(name = "{0} -> {1}")
        @CsvSource(value = {"192.0.2.7, 192.0.2.7", "2001:db8:1:2:3:4:5:6, 20010db800010002/64",
                "2001:db8:1:2::1, 20010db800010002/64", "::1, 0000000000000000/64", "not-an-address, unknown",
                "'', unknown", "NIL, unknown", "example.com, unknown"}, nullValues = "NIL")
        @DisplayName("keys an IPv4 address by itself and an IPv6 address by its /64")
        void shouldKeySource(String hostAddress, String expected) {
            assertEquals(expected, SourceKeys.of(hostAddress));
        }
    }

    @Nested
    @DisplayName("LoginRecords")
    class Records {

        private static Map<String, Object> claims() {
            Map<String, Object> claims = new HashMap<>();
            claims.put("iss", BffFixture.ISSUER);
            claims.put("sub", BffFixture.SUBJECT);
            return claims;
        }

        @Test
        @DisplayName("reads the session's claims in their JSON types")
        void shouldReadClaims() {
            Map<String, Object> claims = claims();
            claims.put("sid", "sid-9");
            claims.put("acr", "acr-high");
            claims.put("amr", List.of("pwd", "otp"));
            claims.put("auth_time", 1_800_000_000L);

            SessionRecord sessionRecord = LoginRecords.from(claims, List.of("g1"));

            assertAll(
                    () -> assertEquals(BffFixture.ISSUER, sessionRecord.iss()),
                    () -> assertEquals(BffFixture.SUBJECT, sessionRecord.sub()),
                    () -> assertEquals("sid-9", sessionRecord.sid()),
                    () -> assertEquals("acr-high", sessionRecord.acr()),
                    () -> assertEquals(List.of("pwd", "otp"), sessionRecord.amr()),
                    () -> assertEquals(Instant.ofEpochSecond(1_800_000_000L), sessionRecord.authTime()),
                    () -> assertEquals(List.of("g1"), sessionRecord.groups()));
        }

        @Test
        @DisplayName("leaves optional claims absent and reads a single amr string as one value")
        void shouldLeaveOptionalClaimsAbsent() {
            Map<String, Object> claims = claims();

            SessionRecord minimal = LoginRecords.from(claims, List.of());
            claims.put("amr", "pwd");
            SessionRecord singleAmr = LoginRecords.from(claims, List.of());

            assertAll(
                    () -> assertNull(minimal.sid()),
                    () -> assertNull(minimal.acr()),
                    () -> assertNull(minimal.authTime()),
                    () -> assertEquals(List.of(), minimal.amr()),
                    () -> assertEquals(List.of("pwd"), singleAmr.amr()));
        }

        static Stream<Arguments> unreadableClaims() {
            return Stream.of(
                    Arguments.of("iss", null),
                    Arguments.of("sub", null),
                    Arguments.of("sub", " "),
                    Arguments.of("iss", 7),
                    Arguments.of("sid", List.of("a")),
                    Arguments.of("acr", 5),
                    Arguments.of("amr", 5),
                    Arguments.of("amr", " "),
                    Arguments.of("amr", List.of("pwd", 2)),
                    Arguments.of("auth_time", "yesterday"),
                    Arguments.of("auth_time", Double.MAX_VALUE));
        }

        @ParameterizedTest(name = "{0}={1}")
        @MethodSource("unreadableClaims")
        @DisplayName("refuses a claim of another JSON type, naming the claim and never its value")
        void shouldRefuseUnreadableClaim(String name, Object value) {
            Map<String, Object> claims = claims();
            claims.put(name, value);

            List<String> noGroups = List.of();

            IllegalStateException failure = assertThrows(IllegalStateException.class,
                    () -> LoginRecords.from(claims, noGroups));

            assertTrue(failure.getMessage().contains("'" + name + "'"), failure.getMessage());
            assertFalse(failure.getMessage().contains("yesterday"),
                    "the message does not quote the claim's value: " + failure.getMessage());
        }
    }
}
