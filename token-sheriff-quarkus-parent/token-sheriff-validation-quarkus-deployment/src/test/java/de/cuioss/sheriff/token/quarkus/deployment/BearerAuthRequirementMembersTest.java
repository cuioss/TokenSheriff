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
package de.cuioss.sheriff.token.quarkus.deployment;

import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Pins that {@link BearerAuthEnforcement} compares every requirement {@link BearerAuth} can state when it
 * looks for a repetition that asks for less: a member added to the annotation fails this test until the
 * comparison knows it.
 */
@DisplayName("The requirements BearerAuthEnforcement compares")
class BearerAuthRequirementMembersTest {

    @Test
    @DisplayName("are the members of @BearerAuth")
    void shouldCompareEveryMemberOfTheAnnotation() {
        Set<String> members = Arrays.stream(BearerAuth.class.getDeclaredMethods()).map(Method::getName)
                .collect(Collectors.toSet());

        assertEquals(members, Set.copyOf(BearerAuthEnforcement.REQUIREMENT_MEMBERS));
    }
}
