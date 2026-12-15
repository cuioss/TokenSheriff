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

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * Enforces the boundary of the session module (ADR-0033 Q12).
 * <p>
 * The session layer is pure Java: it must not depend on any CDI, Jakarta REST, Servlet, MicroProfile,
 * Quarkus or Vert.x API, so the BFF extension or the consumer application binds it to a runtime. It
 * builds on the client engine and the validation module through their published packages only, never
 * through an {@code internal} package of either.
 */
@AnalyzeClasses(packages = "de.cuioss.sheriff.token.session", importOptions = ImportOption.DoNotIncludeTests.class)
class SessionArchitectureTest {

    @ArchTest
    static final ArchRule session_is_framework_agnostic = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.session..")
            .should().dependOnClassesThat().resideInAnyPackage(
            "jakarta.enterprise..",
            "jakarta.inject..",
            "jakarta.ws.rs..",
            "jakarta.servlet..",
            "org.eclipse.microprofile..",
            "io.quarkus..",
            "io.vertx..")
            .because("the session module must stay framework-agnostic — no CDI/JAX-RS/Servlet/MicroProfile/"
                    + "Quarkus/Vert.x (ADR-0033 Q12)");

    @ArchTest
    static final ArchRule session_uses_published_packages_only = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.session..")
            .should().dependOnClassesThat().resideInAnyPackage(
            "de.cuioss.sheriff.token.client..internal..",
            "de.cuioss.sheriff.token.validation..internal..",
            "de.cuioss.sheriff.token.commons..internal..")
            .because("the session module builds on the published client and validation packages only, never on"
                    + " an internal package of another module (ADR-0033 Q5)");

    @ArchTest
    static final ArchRule session_slices_are_free_of_cycles = slices()
            .matching("de.cuioss.sheriff.token.session.(*)..")
            .should().beFreeOfCycles();
}
