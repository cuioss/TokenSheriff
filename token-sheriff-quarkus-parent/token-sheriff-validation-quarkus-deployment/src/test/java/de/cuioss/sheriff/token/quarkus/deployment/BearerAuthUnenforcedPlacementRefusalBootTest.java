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
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.annotation.PostConstruct;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins that an application does not build when a {@code @BearerAuth} annotation stands where no interceptor
 * runs for it ({@link BearerAuthEnforcement}), and that the error names the annotated element, the bean and
 * the fix.
 * <p>
 * Without the build rule this application starts, and each of its resources answers a caller without a token
 * with 200. {@link BearerAuthEnforcedPlacementBootTest} holds the placements that build.
 */
@Tag("quarkus-boot")
@DisplayName("An application with a @BearerAuth annotation that is not enforced fails augmentation")
class BearerAuthUnenforcedPlacementRefusalBootTest {

    private static final String PREFIX = "@BearerAuth on ";

    private static final String NOT_ENFORCED = " is not enforced in bean class ";

    /** One expected error per placement: its start, and a part of the reason or the fix. */
    private static final List<Expected> EXPECTED = List.of(
            new Expected("method " + name(Contract.class) + "#get" + NOT_ENFORCED + name(ContractResource.class) + ":",
                    "abstract interface method"),
            new Expected("class " + name(SecuredBase.class) + NOT_ENFORCED + name(BaseClassResource.class) + ":",
                    "the method get of that bean runs without it"),
            new Expected("method " + name(MethodBase.class) + "#get" + NOT_ENFORCED + name(OverridingResource.class)
                    + ":", "overrides the method without the annotation"),
            new Expected("method " + name(PrivateResource.class) + "#guarded" + NOT_ENFORCED
                    + name(PrivateResource.class) + ":", "ArC intercepts no private method"),
            new Expected("method " + name(CallbackResource.class) + "#init" + NOT_ENFORCED
                    + name(CallbackResource.class) + ":", "callback of the life cycle"),
            new Expected("class " + name(SubResource.class) + " is not enforced for the instance of "
                    + name(SubResource.class) + " that method " + name(LocatorResource.class) + "#sub creates with new:",
                    "take the instance from the container"),
            new Expected("class " + name(NoBean.class) + " is never enforced for class " + name(NoBean.class) + ":",
                    "Give the class a scope annotation"),
            new Expected("method " + name(PrivateStaticResource.class) + "#guarded is never enforced:",
                    "a private static method is not intercepted"),
            new Expected("method " + name(PlainContract.class) + "#read is never enforced for class "
                    + name(PlainImplementor.class) + ":", "Give the class a scope annotation"),
            new Expected("method " + name(AdminDefault.class) + "#get declares requiredRoles that bean class "
                    + name(WeakerDefaultResource.class) + " does not require at its method get: admin.",
                    "Repeat every requirement there."),
            new Expected("method " + name(AdminDefault.class) + "#get declares requiredRoles that bean class "
                    + name(BothDefaultsResource.class) + " does not require at its method get: admin.",
                    "Repeat every requirement there."),
            new Expected("method " + name(PrivateBase.class) + "#guarded" + NOT_ENFORCED
                    + name(ShadowingResource.class) + ":", "ArC intercepts no private method"),
            new Expected("method " + name(RoleContract.class) + "#get declares requiredRoles that bean class "
                    + name(WeakerResource.class) + " does not require at its method get: admin.",
                    "Repeat every requirement there."));

    /**
     * Whether the container holds the sub-resource as a bean depends on what RESTEasy registers for the
     * application: it was a bean in one build of this test and none in another. Where it is none, the
     * class is refused for that as well; the refusal of the {@code new} is there in both cases.
     */
    private static final Expected SUB_RESOURCE_IS_NO_BEAN = new Expected(
            "class " + name(SubResource.class) + " is never enforced for class " + name(SubResource.class) + ":",
            "Give the class a scope annotation");

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(Contract.class, ContractResource.class, SecuredBase.class,
                    BaseClassResource.class, MethodBase.class, OverridingResource.class, PrivateResource.class,
                    CallbackResource.class, LocatorResource.class, SubResource.class, NoBean.class,
                    RoleContract.class, WeakerResource.class, PrivateStaticResource.class, PlainContract.class,
                    PlainImplementor.class, AdminDefault.class, WeakerDefault.class, WeakerDefaultResource.class,
                    BothDefaultsResource.class,
                    PrivateBase.class, ShadowingResource.class))
            .withConfigurationResource("application-integration.properties")
            // With the default, ArC itself refuses the private method; with false it only warns
            .overrideConfigKey("quarkus.arc.fail-on-intercepted-private-method", "false")
            .assertException(BearerAuthUnenforcedPlacementRefusalBootTest::assertRefusals);

    private record Expected(String start, String part) {

        boolean matches(String message) {
            return message.startsWith(PREFIX + start) && message.contains(part);
        }
    }

    private static String name(Class<?> type) {
        return type.getName();
    }

    private static void assertRefusals(Throwable thrown) {
        List<String> refusals = new ArrayList<>(refusals(thrown));
        refusals.removeIf(SUB_RESOURCE_IS_NO_BEAN::matches);
        assertAll("refusals: " + refusals + " of " + thrown,
                () -> assertAll(EXPECTED.stream().map(expected -> () -> assertEquals(1,
                        refusals.stream().filter(expected::matches).count(), "one refusal must be " + expected))),
                () -> assertEquals(EXPECTED.size(), refusals.size(), "nothing else may be refused"));
    }

    /** Collects the refusals from the cause chain and the suppressed exceptions Quarkus attaches. */
    private static List<String> refusals(Throwable thrown) {
        List<String> refusals = new ArrayList<>();
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<Throwable> pending = new ArrayDeque<>();
        pending.push(thrown);
        while (!pending.isEmpty()) {
            Throwable current = pending.pop();
            if (!seen.add(current)) {
                continue;
            }
            if (current instanceof DeploymentException && current.getMessage() != null
                    && current.getMessage().startsWith(PREFIX)) {
                refusals.add(current.getMessage());
            }
            if (current.getCause() != null) {
                pending.push(current.getCause());
            }
            for (Throwable suppressed : current.getSuppressed()) {
                pending.push(suppressed);
            }
        }
        return refusals;
    }

    @Test
    @DisplayName("Should not build the application")
    void shouldFailAugmentation() {
        // Never invoked: QuarkusExtensionTest skips test methods once assertException is set, and the
        // augmentation failure itself is asserted in assertRefusals.
        fail("Augmentation should have failed for the annotations that are not enforced");
    }

    public interface Contract {

        @GET
        @BearerAuth
        String get();
    }

    /** Implements the annotated abstract method of an interface. */
    @Path("/contract")
    public static class ContractResource implements Contract {

        @Override
        public String get() {
            return "open";
        }
    }

    @BearerAuth
    public abstract static class SecuredBase {
    }

    /** Extends a base class that carries the annotation at class level. */
    @Path("/base-class")
    public static class BaseClassResource extends SecuredBase {

        @GET
        public String get() {
            return "open";
        }
    }

    public abstract static class MethodBase {

        @GET
        @BearerAuth
        public String get() {
            return "base";
        }
    }

    /** Overrides an annotated method. */
    @Path("/overriding")
    public static class OverridingResource extends MethodBase {

        @Override
        @GET
        public String get() {
            return "open";
        }
    }

    @Path("/private")
    public static class PrivateResource {

        @GET
        public String get() {
            return guarded();
        }

        @BearerAuth
        private String guarded() {
            return "open";
        }
    }

    @Path("/callback")
    public static class CallbackResource {

        String state = "none";

        @PostConstruct
        @BearerAuth
        void init() {
            state = "open";
        }

        @GET
        public String get() {
            return state;
        }
    }

    @Path("/locator")
    public static class LocatorResource {

        @Path("/sub")
        public SubResource sub() {
            return new SubResource();
        }
    }

    /** A class with a resource method; the locator creates the instance, so no interceptor runs for it. */
    @BearerAuth
    public static class SubResource {

        @GET
        public String get() {
            return "open";
        }
    }

    /** No bean: it has no scope and no resource method. */
    @BearerAuth
    public static class NoBean {

        public String get() {
            return "open";
        }
    }

    @Path("/private-static")
    public static class PrivateStaticResource {

        @GET
        public String get() {
            return guarded();
        }

        @BearerAuth
        private static String guarded() {
            return "open";
        }
    }

    public interface PlainContract {

        @BearerAuth
        String read();
    }

    /** No bean: it implements an annotated interface and is created by whoever needs it. */
    public static class PlainImplementor implements PlainContract {

        @Override
        public String read() {
            return "open";
        }
    }

    public interface AdminDefault {

        @GET
        @BearerAuth(requiredRoles = "admin")
        default String get() {
            return "admin default";
        }
    }

    /** Overrides the default method and drops the role it asks for. */
    public interface WeakerDefault extends AdminDefault {

        @Override
        @GET
        @BearerAuth
        default String get() {
            return "open to every token";
        }
    }

    @Path("/weaker-default")
    public static class WeakerDefaultResource implements WeakerDefault {
    }

    /** Names the parent interface before the child: the method that runs is still the child's. */
    @Path("/both-defaults")
    public static class BothDefaultsResource implements AdminDefault, WeakerDefault {
    }

    public abstract static class PrivateBase {

        @GET
        @Path("/helper")
        public String helper() {
            return guarded();
        }

        @BearerAuth
        private String guarded() {
            return "open";
        }
    }

    /** Declares a public method with the name of the private one of its base class: another method. */
    @Path("/shadowing")
    public static class ShadowingResource extends PrivateBase {

        @GET
        @BearerAuth
        public String guarded() {
            return "guarded";
        }
    }

    public interface RoleContract {

        @GET
        @BearerAuth(requiredRoles = "admin")
        String get();
    }

    /** Repeats the annotation of the interface without the role it asks for. */
    @Path("/weaker")
    public static class WeakerResource implements RoleContract {

        @Override
        @BearerAuth
        public String get() {
            return "open to every token";
        }
    }
}
