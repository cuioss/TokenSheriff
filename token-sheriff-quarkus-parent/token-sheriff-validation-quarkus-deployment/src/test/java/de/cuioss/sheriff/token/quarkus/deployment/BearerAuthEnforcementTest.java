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
import jakarta.ws.rs.GET;
import org.jboss.jandex.DotName;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The cases of {@link BearerAuthEnforcement} that depend on what the container intercepts, given here by
 * hand: a booted application shows only what ArC does for the shapes it is given.
 */
@DisplayName("BearerAuthEnforcement: the method a bean runs, from an index and the intercepted methods")
class BearerAuthEnforcementTest {

    private static final Function<DotName, byte[]> CLASS_FILES = BearerAuthRefusals::classFile;

    private static List<String> refusals(Map<Class<?>, Set<String>> beans, Function<DotName, byte[]> classFiles,
            Class<?>... others) throws IOException {
        return BearerAuthRefusals.of(beans, classFiles, others);
    }

    @Nested
    @DisplayName("A method of Object")
    class ObjectMethods {

        @Test
        @DisplayName("Should check a toString() that is a resource method through the annotation of an interface")
        void shouldCheckObjectMethodAnnotatedInInterface() throws Exception {
            List<String> refusals = refusals(Map.of(DescribedBean.class, Set.of("get()")), CLASS_FILES,
                    Described.class);

            assertAll(
                    () -> assertEquals(1, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.getFirst().contains(
                                    "the container does not intercept the method toString of that bean"),
                            refusals::toString));
        }

        @Test
        @DisplayName("Should accept that toString() once the container intercepts it")
        void shouldAcceptInterceptedObjectMethod() throws Exception {
            assertEquals(List.of(), refusals(Map.of(DescribedBean.class, Set.of("get()", "toString()")),
                    CLASS_FILES, Described.class));
        }

        @Test
        @DisplayName("Should leave a toString() without any annotation alone: no caller of the application reaches it")
        void shouldSkipPlainObjectMethod() throws Exception {
            assertEquals(List.of(), refusals(Map.of(PlainBean.class, Set.of("get()")), CLASS_FILES));
        }
    }

    @Nested
    @DisplayName("A private method of a superclass with the signature of a secured default method")
    class HiddenDefaultMethod {

        @Test
        @DisplayName("Should take the default method for the one that runs when the container intercepts it")
        void shouldTakeDefaultMethodForTheOneThatRuns() throws Exception {
            assertEquals(List.of(), refusals(Map.of(HiddenDefaultBean.class, Set.of("get()")), CLASS_FILES,
                    PrivateGetBase.class, AdminDefault.class));
        }

        @Test
        @DisplayName("Should refuse and name the private method when the container does not intercept the default method")
        void shouldNameThePrivateMethodThatKeepsTheContainerFromIntercepting() throws Exception {
            List<String> refusals = refusals(Map.of(HiddenDefaultBean.class, Set.of()), CLASS_FILES,
                    PrivateGetBase.class, AdminDefault.class);

            assertAll(
                    () -> assertEquals(1, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.getFirst().contains("the private method get of "
                                    + PrivateGetBase.class.getName() + " has the same name and parameters"),
                            refusals::toString));
        }
    }

    @Nested
    @DisplayName("A generic supertype")
    class GenericSupertype {

        @Test
        @DisplayName("Should take the override of a bean with type arguments for the one method that runs")
        void shouldTakeOverrideForTheMethodThatRuns() throws Exception {
            assertEquals(List.of(), refusals(Map.of(StringFinderBean.class, Set.of("find(java.lang.String)")),
                    CLASS_FILES, Finder.class));
        }

        @Test
        @DisplayName("Should take the array of a type argument for the parameter of the override")
        void shouldResolveArrayOfTypeArgument() throws Exception {
            assertEquals(List.of(), refusals(Map.of(ArrayFinderBean.class, Set.of("all(java.lang.String[])")),
                    CLASS_FILES, ArrayFinder.class));
        }

        @Test
        @DisplayName("Should resolve a type argument through a generic class between the bean and the declaration")
        void shouldResolveThroughIntermediateClass() throws Exception {
            assertEquals(List.of(), refusals(Map.of(NarrowedFinderBean.class, Set.of("find(java.lang.Integer)")),
                    CLASS_FILES, Finder.class, NumberFinder.class));
        }

        @Test
        @DisplayName("Should refuse a raw supertype whose method the bean overloads and does not override")
        void shouldKeepBothMethodsBelowRawSupertype() throws Exception {
            List<String> refusals = refusals(Map.of(RawFinderBean.class, Set.of("find(java.lang.String)")),
                    CLASS_FILES, Finder.class);

            assertAll(
                    () -> assertEquals(1, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.getFirst().contains(
                            "the container does not intercept the method find of that bean"), refusals::toString));
        }

        @Test
        @DisplayName("Should accept the raw supertype once the container intercepts both methods")
        void shouldAcceptRawSupertypeWithBothIntercepted() throws Exception {
            assertEquals(List.of(), refusals(Map.of(RawFinderBean.class,
                    Set.of("find(java.lang.String)", "find(java.lang.Object)")), CLASS_FILES, Finder.class));
        }

        @Test
        @DisplayName("Should keep the type variable of a method apart from the one of its class")
        void shouldNotResolveTypeVariableOfMethod() throws Exception {
            List<String> refusals = refusals(Map.of(ShadowingBean.class, Set.of("pick(java.lang.String)")),
                    CLASS_FILES, Shadowing.class);

            assertAll(
                    () -> assertEquals(1, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.getFirst().contains(
                            "the container does not intercept the method pick of that bean"), refusals::toString));
        }
    }

    @Nested
    @DisplayName("An inherited method that creates an annotated class")
    class InheritedLocator {

        private static final String CREATED_BY_BASE = "that method " + LocatorBase.class.getName()
                + "#sub, which bean class ";

        private Map<Class<?>, Set<String>> beans(Class<?> locator) {
            return Map.of(locator, Set.of(), Sub.class, Set.of("get()"));
        }

        @Test
        @DisplayName("Should refuse the method of a superclass and name the bean and the declaring class")
        void shouldRefuseInheritedMethod() throws Exception {
            List<String> refusals = refusals(beans(InheritingLocator.class), CLASS_FILES, LocatorBase.class);

            assertAll(
                    () -> assertEquals(1, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.getFirst().contains(CREATED_BY_BASE
                                    + InheritingLocator.class.getName() + " inherits, creates with new"),
                            refusals::toString));
        }

        @Test
        @DisplayName("Should not refuse for a method the bean overrides without calling it")
        void shouldNotRefuseOverriddenMethod() throws Exception {
            assertEquals(List.of(), refusals(beans(OverridingLocator.class), CLASS_FILES, LocatorBase.class));
        }

        @Test
        @DisplayName("Should refuse for an overridden method the override calls")
        void shouldRefuseOverriddenMethodTheOverrideCalls() throws Exception {
            List<String> refusals = refusals(beans(SuperCallingLocator.class), CLASS_FILES, LocatorBase.class);

            assertEquals(1, refusals.size(), refusals::toString);
        }

        @Test
        @DisplayName("Should refuse for a method that an override with another return type replaces only by name")
        void shouldRefuseMethodOverloadedInBean() throws Exception {
            List<String> refusals = refusals(beans(OverloadingLocator.class), CLASS_FILES, LocatorBase.class);

            assertEquals(1, refusals.size(), refusals::toString);
        }

        @Test
        @DisplayName("Should refuse for a private and a static method of a superclass: its other methods call them")
        void shouldRefusePrivateAndStaticMethodOfSuperclass() throws Exception {
            List<String> refusals = refusals(beans(HelperLocator.class), CLASS_FILES, HelperBase.class);

            assertAll(
                    () -> assertEquals(2, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.stream().anyMatch(refusal -> refusal.contains("#create,")),
                            refusals::toString),
                    () -> assertTrue(refusals.stream().anyMatch(refusal -> refusal.contains("#createStatic,")),
                            refusals::toString));
        }

        @Test
        @DisplayName("Should refuse the default method of an interface that an interface of the bean extends")
        void shouldRefuseDefaultMethodOfSuperinterface() throws Exception {
            List<String> refusals = refusals(beans(ContractLocator.class), CLASS_FILES, LocatorContract.class,
                    ExtendedContract.class);

            assertAll(
                    () -> assertEquals(1, refusals.size(), refusals::toString),
                    () -> assertTrue(refusals.getFirst().contains("that method " + LocatorContract.class.getName()
                                    + "#sub, which bean class " + ContractLocator.class.getName() + " inherits,"),
                            refusals::toString));
        }

        @Test
        @DisplayName("Should not refuse for a default method that a nearer interface or a class overrides")
        void shouldNotRefuseOverriddenDefaultMethod() {
            assertAll(
                    () -> assertEquals(List.of(), refusals(beans(NarrowedContractLocator.class), CLASS_FILES,
                            LocatorContract.class, NarrowedContract.class)),
                    () -> assertEquals(List.of(), refusals(beans(ClassWinsLocator.class), CLASS_FILES,
                            LocatorContract.class, PlainLocatorBase.class)));
        }

        @Test
        @DisplayName("Should read the superclass of a bean whose own class file cannot be read")
        void shouldReadSuperclassOfBeanWithoutClassFile() throws Exception {
            Function<DotName, byte[]> withoutBean = type -> type
                    .equals(BearerAuthRefusals.name(InheritingLocator.class)) ? new byte[0]
                    : BearerAuthRefusals.classFile(type);

            List<String> refusals = refusals(beans(InheritingLocator.class), withoutBean, LocatorBase.class);

            assertEquals(1, refusals.size(), refusals::toString);
        }

        @Test
        @DisplayName("Should refuse for a method that a class without a class file overrides: the override may call it")
        void shouldRefuseMethodOverriddenByClassWithoutClassFile() throws Exception {
            Function<DotName, byte[]> withoutBean = type -> type
                    .equals(BearerAuthRefusals.name(OverridingLocator.class)) ? new byte[0]
                    : BearerAuthRefusals.classFile(type);

            List<String> refusals = refusals(beans(OverridingLocator.class), withoutBean, LocatorBase.class);

            assertEquals(1, refusals.size(), refusals::toString);
        }

        @Test
        @DisplayName("Should see nothing in a supertype whose class file cannot be read: the limit of the scan")
        void shouldNotSeeSupertypeWithoutClassFile() throws Exception {
            Function<DotName, byte[]> withoutBase = type -> type.equals(BearerAuthRefusals.name(LocatorBase.class))
                    ? new byte[0]
                    : BearerAuthRefusals.classFile(type);

            assertEquals(List.of(), refusals(beans(InheritingLocator.class), withoutBase, LocatorBase.class));
        }
    }

    public interface Described {

        @GET
        String toString();
    }

    @BearerAuth
    public static class DescribedBean implements Described {

        public String get() {
            return "get";
        }

        @Override
        public String toString() {
            return "described";
        }
    }

    @BearerAuth
    public static class PlainBean {

        public String get() {
            return "get";
        }

        @Override
        public String toString() {
            return "plain";
        }
    }

    public abstract static class PrivateGetBase {

        @SuppressWarnings("unused") // only its name and its parameters matter
        private String get() {
            return "private";
        }
    }

    public interface AdminDefault {

        @BearerAuth(requiredRoles = "admin")
        default String get() {
            return "admin default";
        }
    }

    public static class HiddenDefaultBean extends PrivateGetBase implements AdminDefault {
    }

    public abstract static class Finder<T> {

        public String find(T id) {
            return "base " + id;
        }
    }

    @BearerAuth
    public static class StringFinderBean extends Finder<String> {

        @Override
        public String find(String id) {
            return "bean " + id;
        }
    }

    public abstract static class NumberFinder<N extends Number> extends Finder<N> {
    }

    @BearerAuth
    public static class NarrowedFinderBean extends NumberFinder<Integer> {

        @Override
        public String find(Integer id) {
            return "bean " + id;
        }
    }

    public interface ArrayFinder<T> {

        String all(T[] ids);
    }

    @BearerAuth
    public static class ArrayFinderBean implements ArrayFinder<String> {

        @Override
        public String all(String[] ids) {
            return String.join(",", ids);
        }
    }

    /** Extends the raw type: {@code find(String)} overloads {@code find(Object)}, and the bean runs both. */
    @BearerAuth
    @SuppressWarnings({"rawtypes", "java:S3740"}) // the raw type is the case under test
    public static class RawFinderBean extends Finder {

        public String find(String id) {
            return "bean " + id;
        }
    }

    public abstract static class Shadowing<T> {

        /** Its {@code T} is the one of the method, whatever the class is given. */
        @SuppressWarnings("java:S4977") // the hidden type variable is the case under test
        public <T> String pick(T value) {
            return "generic " + value;
        }
    }

    @BearerAuth
    public static class ShadowingBean extends Shadowing<String> {

        public String pick(String value) {
            return "bean " + value;
        }
    }

    @BearerAuth
    public static class Sub {

        public String get() {
            return "sub";
        }
    }

    public abstract static class LocatorBase {

        public Sub sub() {
            return new Sub();
        }
    }

    public static class InheritingLocator extends LocatorBase {
    }

    public static class OverridingLocator extends LocatorBase {

        @Override
        public Sub sub() {
            return null;
        }
    }

    public static class SuperCallingLocator extends LocatorBase {

        @Override
        public Sub sub() {
            return super.sub();
        }
    }

    /** Declares a method of the same name with another parameter list: the one of the superclass still runs. */
    public static class OverloadingLocator extends LocatorBase {

        public Sub sub(String name) {
            Objects.requireNonNull(name);
            return null;
        }
    }

    public abstract static class HelperBase {

        public Object get() {
            return create();
        }

        public Object other() {
            return createStatic();
        }

        private Sub create() {
            return new Sub();
        }

        static Sub createStatic() {
            return new Sub();
        }
    }

    public static class HelperLocator extends HelperBase {
    }

    public interface LocatorContract {

        default Sub sub() {
            return new Sub();
        }
    }

    public interface ExtendedContract extends LocatorContract {
    }

    public static class ContractLocator implements ExtendedContract {
    }

    public interface NarrowedContract extends LocatorContract {

        @Override
        default Sub sub() {
            return null;
        }
    }

    public static class NarrowedContractLocator implements NarrowedContract {
    }

    public abstract static class PlainLocatorBase {

        public Sub sub() {
            return null;
        }
    }

    /** Its superclass declares the method, so the default method of the interface is not the one that runs. */
    public static class ClassWinsLocator extends PlainLocatorBase implements LocatorContract {
    }
}
