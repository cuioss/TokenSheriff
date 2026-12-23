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

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.library.dependencies.SliceAssignment;
import com.tngtech.archunit.library.dependencies.SliceIdentifier;
import de.cuioss.sheriff.token.client.flow.RefreshFailureClassification;

import java.util.Set;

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
    static final ArchRule session_never_depends_on_bff = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.session..")
            .should().dependOnClassesThat().resideInAPackage("de.cuioss.sheriff.token.bff..")
            .because("the BFF extension depends on the session module, never the reverse (ADR-0033 Q12)");

    @ArchTest
    static final ArchRule session_slices_are_free_of_cycles = slices()
            .matching("de.cuioss.sheriff.token.session.(*)..")
            .should().beFreeOfCycles();

    /**
     * The refusal of a refresh is classified by the client engine, and what each classification owes the
     * session is decided by the engine's {@code RefreshDisposition} table ({@code SESSION-5}). No session
     * class may depend on {@link RefreshFailureClassification} or its {@code Kind} — the structural form of
     * "no switch over {@code RefreshFailureClassification.Kind}" in this module: a switch over an enum
     * compiles to a dependency on it, so a second disposition table here would be reported.
     */
    @ArchTest
    static final ArchRule session_does_not_classify_refresh_refusals = noClasses()
            .that().resideInAPackage("de.cuioss.sheriff.token.session..")
            .should().dependOnClassesThat().belongToAnyOf(RefreshFailureClassification.class)
            .because("the client engine's RefreshDisposition table decides what a refused refresh owes the"
                    + " session; the session module observes the token store and classifies nothing (SESSION-5)");

    /**
     * The root package and {@code internal} reference each other — the binding uses the store, and the
     * store uses the root value types — so a rule over package slices alone either skips the root package
     * or reports that mutual use as a cycle. The real units are finer: the published value types and the
     * seam ({@code api}), the in-memory store ({@code store}) and the binding over it ({@code binding}). The
     * binding is the server-mode {@code ServerSessionBinding} together with the
     * {@code SessionRefreshCoordinator}, which calls package-private hooks of the binding and is therefore
     * part of the same unit, and {@code SessionStepUp}, which keeps its transactions in the store package and
     * rebuilds the record through the coordinator. The intended direction is {@code binding -> store -> api} and
     * {@code binding -> api}; any edge back — the store reaching the binding, or a value type reaching the
     * store or the binding — is a cycle this rule reports. {@code SessionArchitectureNegativeControlTest}
     * shows it can fail.
     */
    @ArchTest
    static final ArchRule session_layers_are_free_of_cycles =
            layersFreeOfCycles("de.cuioss.sheriff.token.session", "ServerSessionBinding",
                    "SessionRefreshCoordinator", "SessionStepUp");

    /**
     * Builds the layer cycle rule for a session-shaped package: {@code root.internal..} is the store,
     * the top-level classes {@code bindingSimpleNames} in {@code root} (with their nested classes) are the
     * binding, and every other class in {@code root} is the API.
     *
     * @param root               the root package
     * @param bindingSimpleNames the simple names of the classes in the root package that form the binding;
     *                           at least one
     * @return the rule
     */
    static ArchRule layersFreeOfCycles(String root, String... bindingSimpleNames) {
        if (bindingSimpleNames.length == 0) {
            throw new IllegalArgumentException("at least one binding class name is required");
        }
        return slices()
                .assignedFrom(new SessionLayers(root, Set.of(bindingSimpleNames)))
                .should().beFreeOfCycles()
                .because("the binding builds on the store and the API, and the store on the API only; an edge "
                        + "back is a cycle between the session module's units (ADR-0033 Q12)");
    }

    /**
     * Assigns the classes of a session-shaped package to the {@code api}, {@code store} and
     * {@code binding} slices.
     */
    private record SessionLayers(String root, Set<String> bindingSimpleNames) implements SliceAssignment {

        @Override
        public SliceIdentifier getIdentifierOf(JavaClass javaClass) {
            String packageName = javaClass.getPackageName();
            String internal = root + ".internal";
            if (packageName.equals(internal) || packageName.startsWith(internal + ".")) {
                return SliceIdentifier.of("store");
            }
            if (!packageName.equals(root)) {
                return SliceIdentifier.ignore();
            }
            String topLevelName = javaClass.getName().substring(root.length() + 1).split("\\$", 2)[0];
            return SliceIdentifier.of(bindingSimpleNames.contains(topLevelName) ? "binding" : "api");
        }

        @Override
        public String getDescription() {
            return "the api, store and binding units of " + root;
        }
    }
}
