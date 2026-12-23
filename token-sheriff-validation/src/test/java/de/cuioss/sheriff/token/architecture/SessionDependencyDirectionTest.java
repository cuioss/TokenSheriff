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
package de.cuioss.sheriff.token.architecture;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

/**
 * Enforces the dependency direction between the session module, the BFF extension above it and the
 * layers below them (ADR-0033 Q12).
 * <p>
 * {@code token-sheriff-session} depends on validation and the commons base layer, and the BFF extension
 * depends on the session module; neither validation nor commons may depend on the session or the BFF
 * packages. The client engine carries the same rules in its own {@code ClientArchitectureTest}.
 */
@AnalyzeClasses(packages = "de.cuioss.sheriff.token", importOptions = ImportOption.DoNotIncludeTests.class)
class SessionDependencyDirectionTest {

    @ArchTest
    static final ArchRule validation_never_depends_on_session = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.validation..")
            .should().dependOnClassesThat().resideInAPackage("de.cuioss.sheriff.token.session..")
            .because("the session layer depends on validation, never the reverse (ADR-0033 Q12)");

    @ArchTest
    static final ArchRule commons_never_depends_on_session = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.commons..")
            .should().dependOnClassesThat().resideInAPackage("de.cuioss.sheriff.token.session..")
            .because("the commons base layer depends on nothing above it, the session layer included"
                    + " (doc/commons/architecture.adoc)");

    @ArchTest
    static final ArchRule validation_and_commons_never_depend_on_bff = noClasses()
            .that().resideInAnyPackage("de.cuioss.sheriff.token.validation..", "de.cuioss.sheriff.token.commons..")
            .should().dependOnClassesThat().resideInAPackage("de.cuioss.sheriff.token.bff..")
            .because("the BFF extension is the top layer: it depends on the session module and the engine,"
                    + " never the reverse (ADR-0033 Q12)");
}
