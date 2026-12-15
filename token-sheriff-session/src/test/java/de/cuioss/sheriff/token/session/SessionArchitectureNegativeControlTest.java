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

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Shows that the session layer cycle rule of {@link SessionArchitectureTest} can fail: applied to a
 * fixture package whose store reaches back to its binding, it reports the cycle. A rule that passes on
 * the module and cannot fail on a known cycle would guard nothing.
 */
@DisplayName("Session layer cycle rule, negative control")
class SessionArchitectureNegativeControlTest {

    private static final String FIXTURE_ROOT = "de.cuioss.sheriff.token.sessionarchfixture";

    @Test
    @DisplayName("Should report a store that reaches back to its binding")
    void shouldReportBindingStoreCycle() {
        JavaClasses fixture = new ClassFileImporter().importPackages(FIXTURE_ROOT);
        ArchRule rule = SessionArchitectureTest.layersFreeOfCycles(FIXTURE_ROOT, "FixtureBinding");

        AssertionError violation = assertThrows(AssertionError.class, () -> rule.check(fixture));

        assertAll("reported cycle",
                () -> assertTrue(violation.getMessage().contains("Cycle detected"), violation.getMessage()),
                () -> assertTrue(violation.getMessage().contains("FixtureStore"), violation.getMessage()),
                () -> assertTrue(violation.getMessage().contains("FixtureBinding"), violation.getMessage()));
    }

    @Test
    @DisplayName("Should find the fixture classes it checks")
    void shouldImportTheFixture() {
        JavaClasses fixture = new ClassFileImporter().importPackages(FIXTURE_ROOT);

        assertTrue(fixture.contain(FIXTURE_ROOT + ".FixtureBinding"), "precondition: the binding is imported");
        assertTrue(fixture.contain(FIXTURE_ROOT + ".internal.FixtureStore"), "precondition: the store is imported");
    }
}
