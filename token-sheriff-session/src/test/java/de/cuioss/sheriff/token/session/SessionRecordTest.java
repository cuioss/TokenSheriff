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
package de.cuioss.sheriff.token.session;

import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldImplementEqualsAndHashCode;
import de.cuioss.test.valueobjects.junit5.contracts.ShouldImplementToString;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.lang.reflect.RecordComponent;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the {@link SessionRecord} contract ({@code SESSION-1}): the record carries the claims a login
 * established and nothing else, rejects an absent mandatory component, holds both lists as unmodifiable
 * copies, compares every component (the equality {@code persist} relies on), and names no claim value in
 * {@link SessionRecord#toString()}.
 */
@EnableGeneratorController
@DisplayName("SessionRecord")
class SessionRecordTest implements ShouldImplementEqualsAndHashCode<SessionRecord>,
        ShouldImplementToString<SessionRecord> {

    private static final Instant AUTH_TIME = Instant.parse("2026-07-23T10:00:00Z");

    @Override
    public SessionRecord getUnderTest() {
        return fullRecord();
    }

    /** A generated claim value carrying a marker no redacted representation contains. */
    private static String claim(String name) {
        return name + "-value-" + Generators.nonBlankStrings().next();
    }

    private static SessionRecord fullRecord() {
        return SessionRecord.builder()
                .iss(claim("iss"))
                .sub(claim("sub"))
                .sid(claim("sid"))
                .acr(claim("acr"))
                .amr(List.of(claim("amr")))
                .authTime(AUTH_TIME)
                .groups(List.of(claim("group")))
                .build();
    }

    @Nested
    @DisplayName("Components")
    class Components {

        @Test
        @DisplayName("Should carry every component it was built with")
        void shouldCarryEveryComponent() {
            String iss = claim("iss");
            String sub = claim("sub");
            String sid = claim("sid");
            String acr = claim("acr");
            List<String> amr = List.of(claim("amr"), claim("amr"));
            List<String> groups = List.of(claim("group"));

            SessionRecord sessionRecord = new SessionRecord(iss, sub, sid, acr, amr, AUTH_TIME, groups);

            assertAll("components",
                    () -> assertEquals(iss, sessionRecord.iss()),
                    () -> assertEquals(sub, sessionRecord.sub()),
                    () -> assertEquals(sid, sessionRecord.sid()),
                    () -> assertEquals(acr, sessionRecord.acr()),
                    () -> assertEquals(amr, sessionRecord.amr()),
                    () -> assertEquals(AUTH_TIME, sessionRecord.authTime()),
                    () -> assertEquals(groups, sessionRecord.groups()));
        }

        @Test
        @DisplayName("Should accept an absent sid, acr and auth_time")
        void shouldAcceptAbsentOptionalComponents() {
            SessionRecord sessionRecord = new SessionRecord(claim("iss"), claim("sub"), null, null, List.of(), null,
                    List.of());

            assertAll("optional components",
                    () -> assertNull(sessionRecord.sid(), "an issuer without sid support sends none (ADR-0014)"),
                    () -> assertNull(sessionRecord.acr()),
                    () -> assertNull(sessionRecord.authTime()),
                    () -> assertTrue(sessionRecord.amr().isEmpty()),
                    () -> assertTrue(sessionRecord.groups().isEmpty()));
        }

        @Test
        @DisplayName("Should carry no token, session id, deadline or scope component")
        void shouldCarryNoTokenMaterial() {
            assertEquals(List.of("iss", "sub", "sid", "acr", "amr", "authTime", "groups"), declaredComponents(),
                    "token material, the internal id and the deadlines are store-side, never record components");
        }

        @Test
        @DisplayName("Should declare exactly sid, acr and authTime as nullable")
        void shouldDeclareOptionalComponentsNullable() {
            assertEquals(List.of("sid", "acr", "authTime"), nullableComponents(),
                    "the optional claims are the @Nullable components; every other one is mandatory");
        }
    }

    /** The names of the record's components, in declaration order, read from the declaration itself. */
    private static List<String> declaredComponents() {
        return Arrays.stream(SessionRecord.class.getRecordComponents())
                .map(RecordComponent::getName)
                .toList();
    }

    /** The names of the components the declaration marks {@link Nullable}, in declaration order. */
    private static List<String> nullableComponents() {
        return Arrays.stream(SessionRecord.class.getRecordComponents())
                .filter(component -> component.getAnnotatedType().isAnnotationPresent(Nullable.class))
                .map(RecordComponent::getName)
                .toList();
    }

    /** The names of the components the declaration does not mark {@link Nullable}, in declaration order. */
    private static List<String> mandatoryComponents() {
        List<String> nullable = nullableComponents();
        return declaredComponents().stream().filter(name -> !nullable.contains(name)).toList();
    }

    private static List<String> namesOf(Stream<Arguments> cases) {
        return cases.map(arguments -> (String) arguments.get()[0]).toList();
    }

    @Nested
    @DisplayName("Coverage of the declaration")
    class DeclarationCoverage {

        @Test
        @DisplayName("Should reject the absence of every mandatory component the declaration has")
        void shouldCoverEveryMandatoryComponent() {
            assertEquals(mandatoryComponents(), namesOf(NullHandling.missingMandatoryComponents()),
                    "a mandatory component added to SessionRecord needs its own null-rejection case");
        }

        @Test
        @DisplayName("Should compare every component the declaration has")
        void shouldCoverEveryComponentInEquality() {
            assertEquals(declaredComponents(), namesOf(Equality.singleComponentChanges()),
                    "a component added to SessionRecord needs its own equality case");
        }
    }

    @Nested
    @DisplayName("Null handling")
    class NullHandling {

        static Stream<Arguments> missingMandatoryComponents() {
            return Stream.of(
                    Arguments.of("iss", (UnaryOperator<SessionRecord.SessionRecordBuilder>) builder -> builder.iss(null)),
                    Arguments.of("sub", (UnaryOperator<SessionRecord.SessionRecordBuilder>) builder -> builder.sub(null)),
                    Arguments.of("amr", (UnaryOperator<SessionRecord.SessionRecordBuilder>) builder -> builder.amr(null)),
                    Arguments.of("groups",
                            (UnaryOperator<SessionRecord.SessionRecordBuilder>) builder -> builder.groups(null)));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("missingMandatoryComponents")
        @DisplayName("Should reject an absent mandatory component, naming it")
        void shouldRejectAbsentMandatoryComponent(String component,
                UnaryOperator<SessionRecord.SessionRecordBuilder> withoutComponent) {
            SessionRecord.SessionRecordBuilder builder = withoutComponent.apply(SessionRecord.builder()
                    .iss(claim("iss")).sub(claim("sub")).amr(List.of()).groups(List.of()));

            NullPointerException exception = assertThrows(NullPointerException.class, builder::build);

            assertEquals(component + " must not be null", exception.getMessage());
        }

        @Test
        @DisplayName("Should reject a null element in amr")
        void shouldRejectNullAmrElement() {
            List<String> amr = new ArrayList<>();
            amr.add(null);
            String iss = claim("iss");
            String sub = claim("sub");
            List<String> groups = List.of();

            assertThrows(NullPointerException.class,
                    () -> new SessionRecord(iss, sub, null, null, amr, null, groups));
        }

        @Test
        @DisplayName("Should reject a null element in groups")
        void shouldRejectNullGroupElement() {
            List<String> groups = new ArrayList<>();
            groups.add(null);
            String iss = claim("iss");
            String sub = claim("sub");
            List<String> amr = List.of();

            assertThrows(NullPointerException.class,
                    () -> new SessionRecord(iss, sub, null, null, amr, null, groups));
        }
    }

    @Nested
    @DisplayName("Immutability")
    class Immutability {

        @Test
        @DisplayName("Should hold amr and groups as copies the caller's lists cannot change")
        void shouldCopyBothLists() {
            String firstAmr = claim("amr");
            String firstGroup = claim("group");
            List<String> amr = new ArrayList<>(List.of(firstAmr));
            List<String> groups = new ArrayList<>(List.of(firstGroup));
            SessionRecord sessionRecord = new SessionRecord(claim("iss"), claim("sub"), null, null, amr, null, groups);

            amr.add(claim("amr"));
            groups.clear();

            assertEquals(List.of(firstAmr), sessionRecord.amr(), "a later change to the source amr is not seen");
            assertEquals(List.of(firstGroup), sessionRecord.groups(), "a later change to the source groups is not seen");
        }

        @Test
        @DisplayName("Should hand out unmodifiable lists")
        void shouldHandOutUnmodifiableLists() {
            SessionRecord sessionRecord = fullRecord();
            List<String> amr = sessionRecord.amr();
            List<String> groups = sessionRecord.groups();
            String extra = claim("extra");

            assertAll("unmodifiable lists",
                    () -> assertThrows(UnsupportedOperationException.class, () -> amr.add(extra)),
                    () -> assertThrows(UnsupportedOperationException.class, () -> groups.add(extra)));
        }
    }

    @Nested
    @DisplayName("Equality")
    class Equality {

        @Test
        @DisplayName("Should equal a separately built record with the same components")
        void shouldEqualRecordWithSameComponents() {
            SessionRecord original = fullRecord();
            SessionRecord copy = new SessionRecord(original.iss(), original.sub(), original.sid(), original.acr(),
                    new ArrayList<>(original.amr()), original.authTime(), new ArrayList<>(original.groups()));

            assertNotSame(original, copy);
            assertEquals(original, copy);
            assertEquals(original.hashCode(), copy.hashCode());
        }

        static Stream<Arguments> singleComponentChanges() {
            return Stream.of(
                    Arguments.of("iss", (UnaryOperator<SessionRecord>) r -> new SessionRecord(claim("iss"), r.sub(),
                            r.sid(), r.acr(), r.amr(), r.authTime(), r.groups())),
                    Arguments.of("sub", (UnaryOperator<SessionRecord>) r -> new SessionRecord(r.iss(), claim("sub"),
                            r.sid(), r.acr(), r.amr(), r.authTime(), r.groups())),
                    Arguments.of("sid", (UnaryOperator<SessionRecord>) r -> new SessionRecord(r.iss(), r.sub(),
                            null, r.acr(), r.amr(), r.authTime(), r.groups())),
                    Arguments.of("acr", (UnaryOperator<SessionRecord>) r -> new SessionRecord(r.iss(), r.sub(),
                            r.sid(), claim("acr"), r.amr(), r.authTime(), r.groups())),
                    Arguments.of("amr", (UnaryOperator<SessionRecord>) r -> new SessionRecord(r.iss(), r.sub(),
                            r.sid(), r.acr(), List.of(), r.authTime(), r.groups())),
                    Arguments.of("authTime", (UnaryOperator<SessionRecord>) r -> new SessionRecord(r.iss(), r.sub(),
                            r.sid(), r.acr(), r.amr(), AUTH_TIME.plusSeconds(1), r.groups())),
                    Arguments.of("groups", (UnaryOperator<SessionRecord>) r -> new SessionRecord(r.iss(), r.sub(),
                            r.sid(), r.acr(), r.amr(), r.authTime(), List.of())));
        }

        @ParameterizedTest(name = "{0}")
        @MethodSource("singleComponentChanges")
        @DisplayName("Should differ from a record that differs in one component")
        void shouldDifferInEveryComponent(String component, UnaryOperator<SessionRecord> change) {
            SessionRecord original = fullRecord();

            SessionRecord changed = change.apply(original);

            assertNotEquals(original, changed, () -> "a record whose " + component + " differs is another record");
        }
    }

    @Test
    @DisplayName("Should name no claim value in toString")
    void shouldNameNoClaimValueInToString() {
        SessionRecord sessionRecord = fullRecord();

        String rendered = sessionRecord.toString();

        assertAll("redacted representation",
                () -> assertFalse(rendered.contains(sessionRecord.iss()), "iss must not be rendered"),
                () -> assertFalse(rendered.contains(sessionRecord.sub()), "sub must not be rendered"),
                () -> assertFalse(rendered.contains(sessionRecord.sid()), "sid must not be rendered"),
                () -> assertFalse(rendered.contains(sessionRecord.acr()), "acr must not be rendered"),
                () -> assertFalse(rendered.contains(sessionRecord.amr().getFirst()), "amr must not be rendered"),
                () -> assertFalse(rendered.contains(sessionRecord.groups().getFirst()), "groups must not be rendered"),
                () -> assertFalse(rendered.contains(AUTH_TIME.toString()), "auth_time must not be rendered"));
    }
}
