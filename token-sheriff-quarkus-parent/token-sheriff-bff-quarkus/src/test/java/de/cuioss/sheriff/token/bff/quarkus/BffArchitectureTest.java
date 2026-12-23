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

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

/**
 * The module boundary of the BFF extension (ADR-0033 Q12): it builds on the published packages of the client
 * engine, the validation library and the session module only, and it brings no second OIDC stack.
 */
@AnalyzeClasses(packages = "de.cuioss.sheriff.token.bff", importOptions = ImportOption.DoNotIncludeTests.class)
class BffArchitectureTest {

    @ArchTest
    static final ArchRule bff_uses_published_packages_only = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.bff..")
            .should().dependOnClassesThat().resideInAnyPackage(
            "de.cuioss.sheriff.token.client..internal..",
            "de.cuioss.sheriff.token.validation..internal..",
            "de.cuioss.sheriff.token.commons..internal..",
            "de.cuioss.sheriff.token.session..internal..")
            .because("the BFF extension uses no internal package of the engine or of the session module"
                    + " (ADR-0033 Q12)");

    @ArchTest
    static final ArchRule bff_does_not_use_quarkus_oidc = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.bff..")
            .should().dependOnClassesThat().resideInAnyPackage("io.quarkus.oidc..")
            .because("the extension runs on Token-Sheriff's own client engine, never on quarkus-oidc");

    @ArchTest
    static final ArchRule bff_slices_are_free_of_cycles = slices()
            .matching("de.cuioss.sheriff.token.bff.quarkus.(*)..")
            .should().beFreeOfCycles();
}
