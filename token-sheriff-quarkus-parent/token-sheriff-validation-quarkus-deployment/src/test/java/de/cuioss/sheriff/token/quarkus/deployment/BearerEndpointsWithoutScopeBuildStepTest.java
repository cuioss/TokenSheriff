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
import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.interceptor.BearerTokenInterceptor;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenProducer;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.RequestScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Vetoed;
import jakarta.inject.Inject;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import org.jboss.jandex.Index;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.Serial;
import java.io.Serializable;
import java.util.Iterator;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The places that take a bearer token without requiring a scope of it, as the build reads them from an index
 * ({@link TokenSheriffProcessor#findBearerEndpointsWithoutScope}). An extension that knows of tokens of another
 * kind signed by the same issuer, as the BFF extension does of the ID token of a login, refuses an application
 * that has such a place and no other check that separates the kinds.
 * <p>
 * The scopes count as the interceptor merges them: those of the method with those of the bean class that runs
 * it. Roles and groups do not count, since the claim they are read from is the issuer's choice.
 */
@DisplayName("Places that take a bearer token without a required scope")
class BearerEndpointsWithoutScopeBuildStepTest {

    private static final String ON_METHOD = "@BearerAuth on method ";

    private static String method(Class<?> declaring, String name) {
        return ON_METHOD + declaring.getName() + "#" + name;
    }

    static Stream<Arguments> placesWithoutScope() {
        return Stream.of(
                Arguments.of("method-level annotation without scopes", List.of(UnscopedMethod.class),
                        List.of(method(UnscopedMethod.class, "endpoint"))),
                Arguments.of("roles and groups are no scope", List.of(RolesAndGroupsOnly.class),
                        List.of(method(RolesAndGroupsOnly.class, "endpoint"))),
                Arguments.of("an empty scope list", List.of(EmptyScopeList.class),
                        List.of(method(EmptyScopeList.class, "endpoint"))),
                Arguments.of("class-level annotation without scopes", List.of(UnscopedClass.class),
                        List.of("@BearerAuth on class " + UnscopedClass.class.getName() + ", as at method first")),
                Arguments.of("class-level annotation, one method adds a scope and one does not",
                        List.of(UnscopedClassWithOneScopedMethod.class),
                        List.of("@BearerAuth on class " + UnscopedClassWithOneScopedMethod.class.getName()
                                + ", as at method open")),
                Arguments.of("class-level annotation, the method is inherited",
                        List.of(UnscopedClassInheriting.class, PlainBase.class),
                        List.of("@BearerAuth on class " + UnscopedClassInheriting.class.getName()
                                + ", as at method inherited")),
                Arguments.of("class-level annotation, the superclass is not in the index",
                        List.of(UnscopedClassInheriting.class),
                        List.of("@BearerAuth on class " + UnscopedClassInheriting.class.getName()
                                + ", whose supertype " + PlainBase.class.getName() + " is not in the index")),
                Arguments.of("class-level annotation, the default method of an interface adds no scope",
                        List.of(UnscopedClassWithDefaultMethod.class, PlainDefaultMethod.class),
                        List.of("@BearerAuth on class " + UnscopedClassWithDefaultMethod.class.getName()
                                + ", as at method inheritedDefault")),
                Arguments.of("class-level annotation, the default method comes from an interface of the interface",
                        List.of(UnscopedClassWithExtendedInterface.class, ExtendingInterface.class,
                                PlainDefaultMethod.class),
                        List.of("@BearerAuth on class " + UnscopedClassWithExtendedInterface.class.getName()
                                + ", as at method inheritedDefault")),
                Arguments.of("class-level annotation, the interface of a superclass has the default method",
                        List.of(UnscopedClassBelowDefaultMethod.class, ScopedBaseWithDefaultMethod.class,
                                PlainDefaultMethod.class),
                        List.of("@BearerAuth on class " + UnscopedClassBelowDefaultMethod.class.getName()
                                + ", as at method inheritedDefault")),
                Arguments.of("class-level annotation, the interface is not in the index",
                        List.of(UnscopedClassWithDefaultMethod.class),
                        List.of("@BearerAuth on class " + UnscopedClassWithDefaultMethod.class.getName()
                                + ", whose supertype " + PlainDefaultMethod.class.getName()
                                + " is not in the index")),
                Arguments.of("class-level annotation, a second interface declares the default method again"
                        + " without the scope of the first",
                        List.of(UnscopedClassWithTwoDefaults.class, ScopedDefaultMethod.class,
                                RedeclaringDefaultMethod.class),
                        List.of("@BearerAuth on class " + UnscopedClassWithTwoDefaults.class.getName()
                                + ", as at method scopedDefault")),
                Arguments.of("class-level annotation, an interface of the platform has a default method",
                        List.of(UnscopedIterable.class),
                        List.of("@BearerAuth on class " + UnscopedIterable.class.getName()
                                + ", as at method forEach")),
                Arguments.of("method inherited by a bean class without class-level scopes",
                        List.of(AbstractUnscopedBase.class, PlainBean.class),
                        List.of(method(AbstractUnscopedBase.class, "endpoint") + " in bean class "
                                + PlainBean.class.getName())),
                Arguments.of("method inherited by one bean class with scopes and one without",
                        List.of(AbstractUnscopedBase.class, PlainBean.class, ScopedBean.class),
                        List.of(method(AbstractUnscopedBase.class, "endpoint") + " in bean class "
                                + PlainBean.class.getName())),
                Arguments.of("method of an abstract class no bean class in the index runs",
                        List.of(AbstractUnscopedBase.class),
                        List.of(method(AbstractUnscopedBase.class, "endpoint"))),
                Arguments.of("default method of an interface", List.of(UnscopedDefaultMethod.class),
                        List.of(method(UnscopedDefaultMethod.class, "endpoint"))),
                Arguments.of("default method of an interface, one bean class with class-level scopes and one without",
                        List.of(UnscopedDefaultMethod.class, ScopedImplementor.class, PlainImplementor.class),
                        List.of(method(UnscopedDefaultMethod.class, "endpoint") + " in bean class "
                                + PlainImplementor.class.getName())),
                Arguments.of("default method of an interface, a subclass of the bean class with scopes adds none",
                        List.of(UnscopedDefaultMethod.class, ScopedImplementor.class, PlainBelowScopedImplementor.class),
                        List.of(method(UnscopedDefaultMethod.class, "endpoint") + " in bean class "
                                + PlainBelowScopedImplementor.class.getName())),
                Arguments.of("default method of an interface every bean class overrides",
                        List.of(UnscopedDefaultMethod.class, OverridingImplementor.class),
                        List.of(method(UnscopedDefaultMethod.class, "endpoint"))),
                Arguments.of("class-level annotation, a callback of the life cycle beside a method without a scope",
                        List.of(UnscopedClassWithCallbackAndPlace.class),
                        List.of("@BearerAuth on class " + UnscopedClassWithCallbackAndPlace.class.getName()
                                + ", as at method open")),
                Arguments.of("parameter of an initializer method without scopes", List.of(InitializerParameter.class),
                        List.of("@BearerToken on parameter 0 of method " + InitializerParameter.class.getName()
                                + "#init")),
                Arguments.of("parameter beside an observed event without scopes", List.of(ObserverParameter.class),
                        List.of("@BearerToken on parameter 1 of method " + ObserverParameter.class.getName()
                                + "#onEvent")),
                Arguments.of("parameter of a producer method without scopes", List.of(ProducerParameter.class),
                        List.of("@BearerToken on parameter 0 of method " + ProducerParameter.class.getName()
                                + "#produce")),
                Arguments.of("parameter of a method ArC takes for a producer by its scope",
                        List.of(AutoProducerParameter.class),
                        List.of("@BearerToken on parameter 0 of method " + AutoProducerParameter.class.getName()
                                + "#produce")),
                Arguments.of("injected field without scopes", List.of(UnscopedField.class),
                        List.of("@BearerToken on field " + UnscopedField.class.getName() + "#token")),
                Arguments.of("injected parameter without scopes", List.of(UnscopedParameter.class),
                        List.of("@BearerToken on parameter 0 of method " + UnscopedParameter.class.getName()
                                + "#<init>")),
                Arguments.of("several places, sorted and each once",
                        List.of(UnscopedField.class, UnscopedMethod.class, ScopedEverywhere.class),
                        List.of(method(UnscopedMethod.class, "endpoint"),
                                "@BearerToken on field " + UnscopedField.class.getName() + "#token")));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("placesWithoutScope")
    @DisplayName("Should list a place that requires no scope")
    void shouldListPlaceWithoutScope(String name, List<Class<?>> indexed, List<String> expected) throws Exception {
        List<String> endpoints = TokenSheriffProcessor
                .findBearerEndpointsWithoutScope(Index.of(indexed.toArray(Class<?>[]::new)));

        assertEquals(expected, endpoints, name);
    }

    static Stream<Arguments> placesThatAreNone() {
        return Stream.of(
                Arguments.of("a scope at every method, field and parameter", List.of(ScopedEverywhere.class)),
                Arguments.of("class-level scopes cover a method without its own", List.of(ScopedClass.class)),
                Arguments.of("class-level annotation without scopes, every method adds one",
                        List.of(UnscopedClassWithScopedMethods.class)),
                Arguments.of("class-level annotation without scopes on a class without a method to intercept",
                        List.of(UnscopedClassWithoutBusinessMethod.class)),
                Arguments.of("class-level annotation without scopes, the class adds a scope to the default method",
                        List.of(UnscopedClassOverridingDefaultMethod.class, PlainDefaultMethod.class)),
                Arguments.of("class-level annotation without scopes, a superclass adds a scope to the default method",
                        List.of(UnscopedClassBelowOverride.class, UnscopedClassOverridingDefaultMethod.class,
                                PlainDefaultMethod.class)),
                Arguments.of("class-level annotation without scopes, an interface of the platform without a"
                        + " default method", List.of(UnscopedSerializable.class)),
                Arguments.of("class-level annotation without scopes, the interface has no default method",
                        List.of(UnscopedClassWithAbstractInterface.class, AbstractMethodOnly.class)),
                Arguments.of("class-level annotation on an abstract class, which is no bean class",
                        List.of(AbstractUnscopedClass.class)),
                Arguments.of("class-level annotation on a vetoed class", List.of(VetoedUnscopedClass.class)),
                Arguments.of("method inherited by a bean class with class-level scopes only",
                        List.of(AbstractUnscopedBase.class, ScopedBean.class)),
                Arguments.of("default method of an interface, every bean class has class-level scopes",
                        List.of(UnscopedDefaultMethod.class, ScopedImplementor.class)),
                Arguments.of("class-level annotation without scopes, only the callbacks of the life cycle add none",
                        List.of(UnscopedClassWithCallbacks.class)),
                Arguments.of("a parameter of a method the container does not call",
                        List.of(PlainMethodParameter.class)),
                Arguments.of("an interceptor declares the annotation as its binding",
                        List.of(BindingInterceptor.class)),
                Arguments.of("the interceptor of the extension", List.of(BearerTokenInterceptor.class)),
                Arguments.of("a producer method declares the qualifier", List.of(QualifiedProducerMethod.class)),
                Arguments.of("a producer field declares the qualifier", List.of(QualifiedProducerField.class)),
                Arguments.of("the producer of the extension", List.of(BearerTokenProducer.class)),
                Arguments.of("an application without the annotations", List.of(PlainBase.class)));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @MethodSource("placesThatAreNone")
    @DisplayName("Should list nothing where a scope is required or no token is taken")
    void shouldListNothing(String name, List<Class<?>> indexed) throws Exception {
        List<String> endpoints = TokenSheriffProcessor
                .findBearerEndpointsWithoutScope(Index.of(indexed.toArray(Class<?>[]::new)));

        assertEquals(List.of(), endpoints, name);
    }

    @Test
    @DisplayName("Should read the places from both indexes")
    void shouldProduceBuildItem() throws Exception {
        Index beanArchiveIndex = Index.of(UnscopedField.class);
        Index combinedIndex = Index.of(UnscopedMethod.class, ScopedEverywhere.class);

        BearerEndpointsWithoutScopeBuildItem item = new BearerEndpointsWithoutScopeBuildItem(TokenSheriffProcessor
                .findBearerEndpointsWithoutScope(TokenSheriffProcessor.scannedIndex(beanArchiveIndex, combinedIndex)));

        assertEquals(List.of(method(UnscopedMethod.class, "endpoint"),
                "@BearerToken on field " + UnscopedField.class.getName() + "#token"), item.getEndpoints());
    }

    static class UnscopedMethod {

        @BearerAuth
        public String endpoint() {
            return "unscoped";
        }
    }

    static class RolesAndGroupsOnly {

        @BearerAuth(requiredRoles = "admin", requiredGroups = "staff")
        public String endpoint() {
            return "roles";
        }
    }

    static class EmptyScopeList {

        @BearerAuth(requiredScopes = {})
        public String endpoint() {
            return "empty";
        }
    }

    @BearerAuth
    static class UnscopedClass {

        public String second() {
            return "second";
        }

        String first() {
            return "first";
        }

        @SuppressWarnings("unused")
        private String hidden() {
            return "private methods are not intercepted";
        }

        static String shared() {
            return "static methods are not intercepted";
        }
    }

    @BearerAuth
    static class UnscopedClassWithOneScopedMethod {

        @BearerAuth(requiredScopes = "read")
        public String guarded() {
            return "guarded";
        }

        public String open() {
            return "open";
        }
    }

    @BearerAuth
    static class UnscopedClassWithScopedMethods {

        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "read";
        }

        @BearerAuth(requiredScopes = "write")
        public String write() {
            return "write";
        }
    }

    @BearerAuth
    static class UnscopedClassWithoutBusinessMethod {

        static String shared() {
            return "static";
        }
    }

    static class PlainBase {

        public String inherited() {
            return "inherited";
        }
    }

    @BearerAuth
    static class UnscopedClassInheriting extends PlainBase {
    }

    interface PlainDefaultMethod {

        default String inheritedDefault() {
            return "default";
        }
    }

    @BearerAuth
    static class UnscopedClassWithDefaultMethod implements PlainDefaultMethod {

        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "with default method";
        }
    }

    interface ExtendingInterface extends PlainDefaultMethod {
    }

    @BearerAuth
    static class UnscopedClassWithExtendedInterface implements ExtendingInterface {

        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "with extended interface";
        }
    }

    static class ScopedBaseWithDefaultMethod implements PlainDefaultMethod {

        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "base";
        }
    }

    @BearerAuth
    static class UnscopedClassBelowDefaultMethod extends ScopedBaseWithDefaultMethod {
    }

    @BearerAuth
    static class UnscopedClassOverridingDefaultMethod implements PlainDefaultMethod {

        @Override
        @BearerAuth(requiredScopes = "read")
        public String inheritedDefault() {
            return "overridden";
        }
    }

    /** Names the interface again, as a class may: the override of its superclass still runs. */
    @BearerAuth
    static class UnscopedClassBelowOverride extends UnscopedClassOverridingDefaultMethod
            implements PlainDefaultMethod {
    }

    interface ScopedDefaultMethod {

        @BearerAuth(requiredScopes = "read")
        default String scopedDefault() {
            return "scoped";
        }
    }

    interface RedeclaringDefaultMethod extends ScopedDefaultMethod {

        @Override
        default String scopedDefault() {
            return "declared again, without a scope";
        }
    }

    /** Names the first interface before the second, whose method is the one that runs. */
    @BearerAuth
    static class UnscopedClassWithTwoDefaults implements ScopedDefaultMethod, RedeclaringDefaultMethod {
    }

    /** {@code Iterable} is in no index and brings the default methods {@code forEach} and {@code spliterator}. */
    @BearerAuth
    static class UnscopedIterable implements Iterable<String> {

        @Override
        @BearerAuth(requiredScopes = "read")
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }
    }

    @BearerAuth
    static class UnscopedSerializable implements Serializable {

        @Serial
        private static final long serialVersionUID = 1L;

        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "serializable";
        }
    }

    interface AbstractMethodOnly {

        String read();
    }

    @BearerAuth
    static class UnscopedClassWithAbstractInterface implements AbstractMethodOnly {

        @Override
        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "implemented";
        }
    }

    @BearerAuth
    abstract static class AbstractUnscopedClass {

        public String endpoint() {
            return "abstract";
        }
    }

    @Vetoed
    @BearerAuth
    static class VetoedUnscopedClass {

        public String endpoint() {
            return "vetoed";
        }
    }

    abstract static class AbstractUnscopedBase {

        @BearerAuth
        public String endpoint() {
            return "base";
        }
    }

    static class PlainBean extends AbstractUnscopedBase {
    }

    @BearerAuth(requiredScopes = "read")
    static class ScopedBean extends AbstractUnscopedBase {
    }

    interface UnscopedDefaultMethod {

        @BearerAuth
        default String endpoint() {
            return "default";
        }
    }

    @BearerAuth(requiredScopes = "read")
    static class ScopedImplementor implements UnscopedDefaultMethod {
    }

    static class PlainImplementor implements UnscopedDefaultMethod {
    }

    /** {@code @BearerAuth} is not inherited: the scopes of the superclass do not count for this bean class. */
    static class PlainBelowScopedImplementor extends ScopedImplementor {
    }

    /** Runs its own method, which does not carry the annotation of the interface. */
    static class OverridingImplementor implements UnscopedDefaultMethod {

        @Override
        public String endpoint() {
            return "overridden";
        }
    }

    @BearerAuth
    static class UnscopedClassWithCallbacks {

        @PostConstruct
        public void init() {
            // no interceptor runs for a callback
        }

        @PreDestroy
        void close() {
            // no interceptor runs for a callback
        }

        @BearerAuth(requiredScopes = "read")
        public String read() {
            return "read";
        }
    }

    @BearerAuth
    static class UnscopedClassWithCallbackAndPlace {

        @PostConstruct
        public void init() {
            // no interceptor runs for a callback
        }

        public String open() {
            return "open";
        }
    }

    static class PlainMethodParameter {

        String helper(@BearerToken BearerTokenResult token) {
            return token.toString();
        }
    }

    static class InitializerParameter {

        @Inject
        void init(@BearerToken BearerTokenResult token) {
            // keeps nothing
        }
    }

    static class ObserverParameter {

        void onEvent(@Observes String event, @BearerToken BearerTokenResult token) {
            // keeps nothing
        }
    }

    static class ProducerParameter {

        @Produces
        String produce(@BearerToken BearerTokenResult token) {
            return token.toString();
        }
    }

    /** ArC adds {@code @Produces} to a method with a scope and a result, which the index does not show. */
    static class AutoProducerParameter {

        @RequestScoped
        String produce(@BearerToken BearerTokenResult token) {
            return token.toString();
        }
    }

    static class UnscopedField {

        @Inject
        @BearerToken
        BearerTokenResult token;
    }

    static class UnscopedParameter {

        @Inject
        UnscopedParameter(@BearerToken(requiredRoles = "admin") BearerTokenResult token) {
        }
    }

    @BearerAuth(requiredScopes = "read")
    static class ScopedClass {

        @BearerAuth
        public String endpoint() {
            return "class scopes";
        }

        public String other() {
            return "class scopes";
        }
    }

    static class ScopedEverywhere {

        @Inject
        @BearerToken(requiredScopes = "read")
        BearerTokenResult token;

        @Inject
        ScopedEverywhere(@BearerToken(requiredScopes = "read") BearerTokenResult token) {
            this.token = token;
        }

        @BearerAuth(requiredScopes = {"read", "write"})
        public String endpoint() {
            return "scoped";
        }
    }

    @BearerAuth
    @Interceptor
    static class BindingInterceptor {

        @AroundInvoke
        public Object intercept(InvocationContext context) throws Exception {
            return context.proceed();
        }
    }

    static class QualifiedProducerMethod {

        @Produces
        @BearerToken
        String produce() {
            return "produced";
        }
    }

    static class QualifiedProducerField {

        @Produces
        @BearerToken
        String produced = "produced";
    }
}
