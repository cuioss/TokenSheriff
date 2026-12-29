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
import de.cuioss.sheriff.token.quarkus.deployment.otherpackage.PackageVisibleBase;
import de.cuioss.sheriff.token.quarkus.deployment.otherpackage.PlainPackageBase;
import de.cuioss.sheriff.token.quarkus.deployment.otherpackage.WideningMid;
import jakarta.annotation.PostConstruct;
import org.jboss.jandex.DotName;
import org.jboss.jandex.Index;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.lang.classfile.Annotation;
import java.lang.classfile.ClassFile;
import java.lang.classfile.CodeBuilder;
import java.lang.classfile.attribute.RuntimeVisibleAnnotationsAttribute;
import java.lang.constant.ClassDesc;
import java.lang.constant.ConstantDescs;
import java.lang.constant.MethodTypeDesc;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The cases in which {@link BearerAuthEnforcement} must not take two methods for one, or one method for
 * checked that is not: each would let a method pass that the container does not intercept.
 */
@DisplayName("BearerAuthEnforcement: two methods are one only where a bridge method joins them")
class BearerAuthEnforcementOverrideTest {

    private static final String NOT_INTERCEPTED = "the container does not intercept the method ";

    private static List<String> refusals(Class<?> bean, Set<String> intercepted, Class<?>... others)
            throws IOException {
        return BearerAuthRefusals.of(Map.of(bean, intercepted), BearerAuthRefusals::classFile, others);
    }

    @Test
    @DisplayName("Should keep two overloads apart that get the same parameter types only through a type argument")
    void shouldKeepOverloadsWithoutBridgeApart() throws Exception {
        List<String> refusals = refusals(ListStoreBean.class, Set.of("put(java.lang.Object)"), Store.class);

        assertAll(
                () -> assertEquals(1, refusals.size(), refusals::toString),
                () -> assertTrue(refusals.getFirst().contains(NOT_INTERCEPTED + "put of that bean"),
                        refusals::toString));
    }

    @Test
    @DisplayName("Should accept those two overloads once the container intercepts both")
    void shouldAcceptOverloadsThatAreBothIntercepted() throws Exception {
        assertEquals(List.of(), refusals(ListStoreBean.class,
                Set.of("put(java.lang.Object)", "put(java.util.List)"), Store.class));
    }

    @Test
    @DisplayName("Should take an override for the method that runs when its type variable is bounded by a type argument")
    void shouldResolveMethodVariableBoundedByClassVariable() throws Exception {
        assertEquals(List.of(), refusals(NumberRepositoryBean.class, Set.of("save(java.lang.Number)"),
                Repository.class));
    }

    @Test
    @DisplayName("Should not join a method of another package that only its package sees with a bridge method of the bean")
    void shouldNotJoinPackageVisibleMethodOfAnotherPackage() throws Exception {
        List<String> refusals = refusals(HandlerBean.class, Set.of("handle(java.lang.String)"),
                PackageVisibleBase.class, Handler.class);

        assertAll(
                () -> assertEquals(1, refusals.size(), refusals::toString),
                () -> assertTrue(refusals.getFirst().contains(PackageVisibleBase.class.getName() + "#handle"),
                        refusals::toString));
    }

    @Test
    @DisplayName("Should not take a method of the bean for one of another package that only its package sees")
    void shouldNotJoinPackageVisibleMethodWithoutBridge() throws Exception {
        List<String> refusals = refusals(PlainHandlerBean.class, Set.of("handle(java.lang.Object)"),
                PlainPackageBase.class);

        assertAll(
                () -> assertEquals(1, refusals.size(), refusals::toString),
                () -> assertTrue(refusals.getFirst().contains(PlainPackageBase.class.getName() + "#handle"),
                        refusals::toString));
    }

    @Test
    @DisplayName("Should take the override of the bean for a package-visible method that a class of its package made public")
    void shouldJoinPackageVisibleMethodThroughWideningOverride() throws Exception {
        assertEquals(List.of(), refusals(WidenedBean.class, Set.of("handle(java.lang.String)"),
                PackageVisibleBase.class, WideningMid.class));
    }

    @Test
    @DisplayName("Should refuse an overriding callback of the life cycle that asks for fewer scopes")
    void shouldCompareRequirementsOfOverridingCallback() throws Exception {
        List<String> refusals = refusals(CallbackBean.class, Set.of("init()"), ScopedBase.class);

        assertAll(
                () -> assertEquals(1, refusals.size(), refusals::toString),
                () -> assertTrue(refusals.getFirst().contains("#init declares requiredScopes that bean class "
                                + CallbackBean.class.getName() + " does not require at its method init: read."),
                        refusals::toString));
    }

    @Test
    @DisplayName("Should name the private method when the class-level annotation of the bean is not enforced for a default method")
    void shouldNameHidingPrivateMethodForClassLevelAnnotation() throws Exception {
        List<String> refusals = refusals(HiddenDefaultBean.class, Set.of(), PrivateGetBase.class, PlainDefault.class);

        assertAll(
                () -> assertEquals(1, refusals.size(), refusals::toString),
                () -> assertTrue(refusals.getFirst().contains("the private method get of "
                                + PrivateGetBase.class.getName() + " has the same name and parameters"),
                        refusals::toString));
    }

    @Test
    @DisplayName("Should check a synthetic method that is no bridge: the container does not intercept it")
    void shouldCheckSyntheticMethodThatIsNoBridge() throws Exception {
        String beanName = "generated.SyntheticBean";
        byte[] bean = ClassFile.of().build(ClassDesc.of(beanName), type -> type.withFlags(ClassFile.ACC_PUBLIC)
                .withMethod("secret", MethodTypeDesc.of(ConstantDescs.CD_void),
                        ClassFile.ACC_PUBLIC | ClassFile.ACC_SYNTHETIC,
                        method -> method
                                .with(RuntimeVisibleAnnotationsAttribute.of(
                                        Annotation.of(ClassDesc.of(BearerAuth.class.getName()))))
                                .withCode(CodeBuilder::return_)));
        Indexer indexer = new Indexer();
        indexer.index(new ByteArrayInputStream(bean));
        Index index = indexer.complete();
        DotName name = DotName.createSimple(beanName);

        List<String> refusals = BearerAuthEnforcement.findUnenforced(index, Map.of(name, Set.of()), Set.of(name),
                type -> type.equals(name) ? bean : new byte[0]);

        assertAll(
                () -> assertEquals(1, refusals.size(), refusals::toString),
                () -> assertTrue(refusals.getFirst().startsWith("@BearerAuth on method " + beanName
                        + "#secret is not enforced in bean class " + beanName), refusals::toString));
    }

    public abstract static class Store<T> {

        public String put(T value) {
            return "value " + value;
        }

        public String put(List<Integer> numbers) {
            return "numbers " + numbers;
        }
    }

    /** Runs both methods of its superclass: for this bean each takes a list, and no bridge method joins them. */
    @BearerAuth
    public static class ListStoreBean extends Store<List<String>> {
    }

    public interface Handler<T> {

        String handle(T value);
    }

    /**
     * Implements the interface method, for which the compiler adds the bridge method {@code handle(Object)}. That
     * bridge method does not override the method of the superclass, which only the other package sees.
     */
    public static class HandlerBean extends PackageVisibleBase<String> implements Handler<String> {

        @BearerAuth
        @Override
        public String handle(String value) {
            return "bean " + value;
        }
    }

    /** Declares a method of the name and parameters of the one its superclass keeps to its package. */
    public static class PlainHandlerBean extends PlainPackageBase {

        @BearerAuth
        public String handle(Object value) {
            return "bean " + value;
        }
    }

    /** Overrides the method its superclass made public, and with it the one of the class above. */
    public static class WidenedBean extends WideningMid<String> {

        @BearerAuth
        @Override
        public String handle(String value) {
            return "bean " + value;
        }
    }

    public abstract static class Repository<T> {

        public <S extends T> S save(S entity) {
            return entity;
        }
    }

    @BearerAuth
    public static class NumberRepositoryBean extends Repository<Number> {

        @Override
        public <S extends Number> S save(S entity) {
            return entity;
        }
    }

    public abstract static class ScopedBase {

        @BearerAuth(requiredScopes = "read")
        public void init() {
            // only the annotation matters
        }
    }

    public static class CallbackBean extends ScopedBase {

        @Override
        @PostConstruct
        @BearerAuth
        public void init() {
            // only the annotations matter
        }
    }

    public abstract static class PrivateGetBase {

        @SuppressWarnings("unused") // only its name and its parameters matter
        private String get() {
            return "private";
        }
    }

    public interface PlainDefault {

        default String get() {
            return "default";
        }
    }

    @BearerAuth
    public static class HiddenDefaultBean extends PrivateGetBase implements PlainDefault {
    }
}
