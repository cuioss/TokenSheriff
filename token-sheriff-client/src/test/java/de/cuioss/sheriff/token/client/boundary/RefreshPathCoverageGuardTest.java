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
package de.cuioss.sheriff.token.client.boundary;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaModifier;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Guards the hand-maintained {@code <includes>} list of the {@code refresh-path-coverage-check}
 * JaCoCo execution in {@code token-sheriff-client/pom.xml}.
 * <p>
 * The gate that list drives is <em>fail-silent</em>: JaCoCo's {@code BundleChecker} never evaluates a
 * limit for an include that matches no class, and {@code jacoco:check} then reports
 * "All coverage checks have been met." An edit to the list can therefore disable the gate while the
 * build stays green. This guard converts both drift directions into a build failure:
 * <ul>
 *   <li><strong>Leg (a) — non-vacuity.</strong> Every include entry resolves to a production type,
 *       top-level or nested, that carries executable code, so no entry can be inert.</li>
 *   <li><strong>Leg (b) — drift.</strong> Every production class that looks like a refresh-path
 *       class — it resides in one of the packages the list already names and its first camel-case
 *       word equals one the list already uses — is present in the list, or is named with its reason
 *       in {@link #NOT_REFRESH_PATH}. Only top-level classes are judged: a nested class is measured
 *       on its own by JaCoCo and is listed by hand.</li>
 *   <li><strong>Leg (c) — no stale exemption.</strong> Every class named in {@link #NOT_REFRESH_PATH}
 *       exists, is not listed, and would be demanded by leg (b) without its exemption.</li>
 * </ul>
 * Leg (b)'s expected set is derived from the list's own shape, so it detects a sibling added beside
 * an already-guarded class. Because leg (b) demands both conditions together, a class escapes it as
 * soon as <em>either</em> one fails on its own: a refresh-path class named outside that shape,
 * <em>or</em> placed in a package the list does not name, is the accepted residual gap (see
 * ADR-0003); leg (a) is unaffected by it.
 * <p>
 * The production classes are imported once, by {@link AnalyzeClasses}, and handed to every leg.
 */
@AnalyzeClasses(packages = RefreshPathCoverageGuardTest.PRODUCTION_ROOT_PACKAGE,
        importOptions = ImportOption.DoNotIncludeTests.class)
class RefreshPathCoverageGuardTest {

    /**
     * The import scope. It is the scope {@link ClientArchitectureTest} and
     * {@link CommonsTransportReuseTest} declare, so the three classes share one import through
     * ArchUnit's class cache instead of scanning the production classes once more.
     */
    static final String PRODUCTION_ROOT_PACKAGE = "de.cuioss.sheriff.token.client";

    private static final String EXECUTION_ID = "refresh-path-coverage-check";
    private static final String JACOCO_GROUP_ID = "org.jacoco";
    private static final String JACOCO_ARTIFACT_ID = "jacoco-maven-plugin";

    /**
     * The classes that share a package and a first word with a guarded class and are still not on the
     * refresh path, each with the reason. A new {@code Token*} class is not in this map, so leg (b)
     * demands a decision for it.
     */
    private static final Map<String, String> NOT_REFRESH_PATH = Map.of(
            PRODUCTION_ROOT_PACKAGE + ".flow.TokenEndpointClient",
            "sends the token request of every grant and decides nothing about a refresh",
            PRODUCTION_ROOT_PACKAGE + ".token.TokenResponse",
            "parses the token response of every grant",
            PRODUCTION_ROOT_PACKAGE + ".token.TokenErrorResponse",
            "a data holder; RefreshFailureClassification and CredentialRejectedException decide",
            PRODUCTION_ROOT_PACKAGE + ".token.TokenValidationBridge",
            "validates the access token of every grant");

    /**
     * What every leg judges.
     *
     * @param includeEntries  the {@code <include>} entries of the guarded execution, in pom order
     * @param productionTypes every named production class, nested ones included, keyed by its dotted
     *                        qualified name (JaCoCo's own form)
     */
    private record GuardInput(List<String> includeEntries, Map<String, JavaClass> productionTypes) {

        static GuardInput of(JavaClasses imported) throws Exception {
            Map<String, JavaClass> productionTypes = new LinkedHashMap<>();
            for (JavaClass type : imported) {
                if (isNamedProductionType(type)) {
                    productionTypes.put(dottedQualifiedName(type), type);
                }
            }
            return new GuardInput(readIncludeEntries(moduleBaseDir().resolve("pom.xml")), productionTypes);
        }
    }

    /** The guarded execution is found and contributes at least one include entry. */
    @ArchTest
    static void shouldExtractANonEmptyIncludeList(JavaClasses imported) throws Exception {
        GuardInput input = GuardInput.of(imported);
        List<String> includeEntries = input.includeEntries();
        Map<String, JavaClass> productionTypes = input.productionTypes();

        assertFalse(includeEntries.isEmpty(),
                "no <include> entry was extracted for execution id '" + EXECUTION_ID + "' in "
                        + moduleBaseDir().resolve("pom.xml")
                        + " — a renamed or removed execution id would make this whole guard vacuous");
        assertFalse(productionTypes.isEmpty(),
                "no production classes were imported from " + PRODUCTION_ROOT_PACKAGE
                        + " — the guard cannot judge the include list against an empty universe");
    }

    /** Leg (a): every include entry binds to a type that carries executable code. */
    @ArchTest
    static void shouldRejectAnInertIncludeEntry(JavaClasses imported) throws Exception {
        GuardInput input = GuardInput.of(imported);
        List<String> includeEntries = input.includeEntries();
        Map<String, JavaClass> productionTypes = input.productionTypes();

        List<String> unresolved = new ArrayList<>();
        List<String> withoutExecutableCode = new ArrayList<>();
        for (String entry : includeEntries) {
            JavaClass type = productionTypes.get(entry);
            if (type == null) {
                unresolved.add(entry);
            } else if (!carriesExecutableCode(type)) {
                withoutExecutableCode.add(entry);
            }
        }
        assertTrue(unresolved.isEmpty(),
                "include entries of execution '" + EXECUTION_ID + "' that match no production class: "
                        + unresolved + ". JaCoCo evaluates no limit for such an entry and still reports"
                        + " \"All coverage checks have been met\", so the gate would silently stop"
                        + " covering it. Entries must be dotted FQCNs (Outer.Inner, never Outer$Inner).");
        assertTrue(withoutExecutableCode.isEmpty(),
                "include entries of execution '" + EXECUTION_ID + "' that carry no executable code: "
                        + withoutExecutableCode + ". A type with no constructor, no static initializer"
                        + " and no non-abstract method has zero JaCoCo INSTRUCTION and BRANCH counters,"
                        + " so a COVEREDRATIO limit can never bind it — the entry looks like coverage"
                        + " while measuring nothing.");
    }

    /** Leg (b): no refresh-path sibling is missing from the include list. */
    @ArchTest
    static void shouldRejectARefreshPathClassMissingFromTheIncludeList(JavaClasses imported) throws Exception {
        GuardInput input = GuardInput.of(imported);
        List<String> includeEntries = input.includeEntries();
        Map<String, JavaClass> productionTypes = input.productionTypes();

        Set<String> missing = refreshPathSiblings(includeEntries, productionTypes);
        includeEntries.forEach(missing::remove);
        NOT_REFRESH_PATH.keySet().forEach(missing::remove);

        assertTrue(missing.isEmpty(),
                "production classes on the refresh path that are absent from the <includes> list of"
                        + " execution '" + EXECUTION_ID + "': " + missing
                        + ". They reside in a guarded package and share their first camel-case word with"
                        + " a guarded class, so they must be added to the list, or be named with a reason"
                        + " in NOT_REFRESH_PATH — or the gate silently stops covering them.");
    }

    /** Leg (c): an exemption names an existing sibling that the list does not hold. */
    @ArchTest
    static void shouldRejectAStaleExemption(JavaClasses imported) throws Exception {
        GuardInput input = GuardInput.of(imported);
        Set<String> demanded = refreshPathSiblings(input.includeEntries(), input.productionTypes());
        input.includeEntries().forEach(demanded::remove);

        Set<String> stale = new TreeSet<>(NOT_REFRESH_PATH.keySet());
        stale.removeAll(demanded);

        assertTrue(stale.isEmpty(),
                "classes exempted in NOT_REFRESH_PATH that leg (b) would not demand: " + stale
                        + ". They were renamed, removed or added to the <includes> list of execution '"
                        + EXECUTION_ID + "'; remove the exemption.");
    }

    /**
     * @return the dotted names of every top-level class with executable code that resides in a package
     *         of the list and whose first camel-case word is one the list uses, listed or not
     */
    private static Set<String> refreshPathSiblings(List<String> includeEntries,
            Map<String, JavaClass> productionTypes) {
        Set<String> guardedPackages = new TreeSet<>();
        Set<String> guardedWords = new TreeSet<>();
        for (String entry : includeEntries) {
            JavaClass type = productionTypes.get(entry);
            if (type != null && isTopLevel(type)) {
                guardedPackages.add(type.getPackageName());
                guardedWords.add(firstCamelWord(type.getSimpleName()));
            }
        }

        Set<String> siblings = new TreeSet<>();
        for (Map.Entry<String, JavaClass> candidate : productionTypes.entrySet()) {
            JavaClass type = candidate.getValue();
            if (isTopLevel(type)
                    && guardedPackages.contains(type.getPackageName())
                    && guardedWords.contains(firstCamelWord(type.getSimpleName()))
                    && carriesExecutableCode(type)) {
                siblings.add(candidate.getKey());
            }
        }
        return siblings;
    }

    /**
     * Resolves the guarded execution strictly along the element chain
     * {@code project/build/plugins/plugin[org.jacoco:jacoco-maven-plugin]/executions/execution}, matches
     * it by a <em>direct child</em> {@code <id>}, and reads the {@code <include>} entries of that
     * execution's own rules only.
     * <p>
     * Every hop is a direct-child lookup on purpose. A document-wide
     * {@code getElementsByTagName("execution")} search binds to whichever element happens to come first
     * in document order, so a second plugin declaring the same execution id, a {@code <pluginManagement>}
     * declaration, or a nested {@code <id>} belonging to some unrelated element would silently retarget
     * this guard at the wrong include list — it would then validate something else and still report
     * success. Scoping removes that failure mode structurally.
     *
     * @return the {@code <include>} texts of the {@link #EXECUTION_ID} execution, in document order, or
     *         an empty list when the plugin, the execution, or its rules cannot be resolved — which
     *         {@link #shouldExtractANonEmptyIncludeList(JavaClasses)} turns into a build failure
     */
    private static List<String> readIncludeEntries(Path pom) throws Exception {
        assertTrue(Files.isRegularFile(pom), "module pom not found at " + pom);
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
        factory.setXIncludeAware(false);
        factory.setExpandEntityReferences(false);

        Document document = factory.newDocumentBuilder().parse(pom.toFile());
        return firstChildElement(document.getDocumentElement(), "build")
                .flatMap(build -> firstChildElement(build, "plugins"))
                .flatMap(RefreshPathCoverageGuardTest::jacocoPlugin)
                .flatMap(plugin -> firstChildElement(plugin, "executions"))
                .flatMap(RefreshPathCoverageGuardTest::guardedExecution)
                .map(RefreshPathCoverageGuardTest::ruleIncludesOf)
                .orElseGet(List::of);
    }

    /** @return the {@code <plugin>} child declaring {@value #JACOCO_GROUP_ID}:{@value #JACOCO_ARTIFACT_ID} */
    private static Optional<Element> jacocoPlugin(Element plugins) {
        return childElements(plugins, "plugin").stream()
                .filter(plugin -> JACOCO_GROUP_ID.equals(directChildText(plugin, "groupId")))
                .filter(plugin -> JACOCO_ARTIFACT_ID.equals(directChildText(plugin, "artifactId")))
                .findFirst();
    }

    /** @return the {@code <execution>} child whose direct-child {@code <id>} is {@link #EXECUTION_ID} */
    private static Optional<Element> guardedExecution(Element executions) {
        return childElements(executions, "execution").stream()
                .filter(execution -> EXECUTION_ID.equals(directChildText(execution, "id")))
                .findFirst();
    }

    /**
     * @return the {@code <include>} texts reachable from the execution's own
     *         {@code configuration/rules/rule/includes} chain, in document order
     */
    private static List<String> ruleIncludesOf(Element execution) {
        List<String> includes = new ArrayList<>();
        for (Element configuration : childElements(execution, "configuration")) {
            for (Element rules : childElements(configuration, "rules")) {
                for (Element rule : childElements(rules, "rule")) {
                    for (Element includesElement : childElements(rule, "includes")) {
                        for (Element include : childElements(includesElement, "include")) {
                            includes.add(include.getTextContent().trim());
                        }
                    }
                }
            }
        }
        return includes;
    }

    /** @return the DIRECT child elements of {@code parent} named {@code tagName}, in document order */
    private static List<Element> childElements(Element parent, String tagName) {
        List<Element> children = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getNodeType() == Node.ELEMENT_NODE && tagName.equals(node.getNodeName())) {
                children.add((Element) node);
            }
        }
        return children;
    }

    private static Optional<Element> firstChildElement(Element parent, String tagName) {
        return childElements(parent, tagName).stream().findFirst();
    }

    /** @return the trimmed text of the first DIRECT child named {@code tagName}, or {@code null} */
    private static String directChildText(Element parent, String tagName) {
        return firstChildElement(parent, tagName)
                .map(child -> child.getTextContent().trim())
                .orElse(null);
    }

    /**
     * @return the module base directory; Surefire exports it as {@code basedir}, and a plain JVM run
     *         falls back to the working directory
     */
    private static Path moduleBaseDir() {
        String basedir = System.getProperty("basedir");
        if (basedir == null || basedir.isBlank()) {
            basedir = System.getProperty("user.dir");
        }
        if (basedir == null || basedir.isBlank()) {
            return fail("neither the 'basedir' nor the 'user.dir' system property is set,"
                    + " so the module pom cannot be located");
        }
        return Path.of(basedir).toAbsolutePath().normalize();
    }

    /**
     * Excludes anonymous and local types, which no list entry can name in a stable way, as well as
     * {@code package-info} synthetics.
     */
    private static boolean isNamedProductionType(JavaClass type) {
        String binaryName = type.getName();
        return !type.isAnonymousClass()
                && !type.isLocalClass()
                && !binaryName.endsWith(".package-info")
                && !binaryName.endsWith(".module-info")
                && binaryName.startsWith(PRODUCTION_ROOT_PACKAGE + ".");
    }

    private static boolean isTopLevel(JavaClass type) {
        return !type.getName().contains("$");
    }

    /** @return the name JaCoCo's {@code JavaNames.getQualifiedClassName} would render for the type */
    private static String dottedQualifiedName(JavaClass type) {
        return type.getName().replace('$', '.');
    }

    /**
     * A type carries executable code when JaCoCo can measure at least one counter for it: any
     * constructor, a static initializer, or at least one non-abstract method.
     */
    private static boolean carriesExecutableCode(JavaClass type) {
        if (!type.getConstructors().isEmpty()) {
            return true;
        }
        Optional<?> staticInitializer = type.getStaticInitializer();
        if (staticInitializer.isPresent()) {
            return true;
        }
        return type.getMethods().stream()
                .anyMatch(method -> !method.getModifiers().contains(JavaModifier.ABSTRACT));
    }

    /**
     * @return the leading camel-case word of a simple name — {@code InMemoryTokenStore} yields
     *         {@code In}, {@code RotationResult} yields {@code Rotation}. Word equality, not prefix
     *         matching, is what keeps {@code IssValidator} ({@code Iss}) out of the {@code In} bucket
     */
    private static String firstCamelWord(String simpleName) {
        int end = 1;
        while (end < simpleName.length() && !Character.isUpperCase(simpleName.charAt(end))) {
            end++;
        }
        return simpleName.substring(0, end);
    }
}
