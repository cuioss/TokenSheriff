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
import jakarta.enterprise.context.Dependent;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.fail;

/**
 * Pins what the build still refuses below a generic supertype and for an inherited locator
 * ({@link BearerAuthEnforcement}): an override that asks for less than the generic declaration, and a method
 * the bean inherits that creates an annotated class with {@code new}. It also refuses a secured default
 * method beside a private method of that name in a superclass, because ArC does not intercept it there.
 * <p>
 * Before the build rule read the class files of the supertypes, the three locators of this application
 * built, and their sub-resource answered a caller without a token.
 * {@link BearerAuthGenericSupertypeBootTest} holds the shapes that build.
 */
@Tag("quarkus-boot")
@DisplayName("An application with a weaker generic override or an inherited locator that uses new fails augmentation")
class BearerAuthGenericSupertypeRefusalBootTest {

    private static final String CREATES = " creates with new:";

    private static final String INSTANCE = "class " + name(SubResource.class) + " is not enforced for the instance of "
            + name(SubResource.class) + " that method ";

    private static final String FROM_CONTAINER = "take the instance from the container";

    private static final List<BearerAuthRefusals.Expected> EXPECTED = List.of(
            new BearerAuthRefusals.Expected("method " + name(ScopedFinder.class)
                    + "#find declares requiredScopes that bean class " + name(WeakerFinderResource.class)
                    + " does not require at its method find: read.", "Repeat every requirement there."),
            new BearerAuthRefusals.Expected("method " + name(AdminFinder.class)
                    + "#find declares requiredRoles that bean class " + name(WeakerDefaultFinderResource.class)
                    + " does not require at its method find: admin.", "Repeat every requirement there."),
            new BearerAuthRefusals.Expected(INSTANCE + name(LocatorBase.class) + "#sub, which bean class "
                    + name(ClassLocatorResource.class) + " inherits," + CREATES, FROM_CONTAINER),
            new BearerAuthRefusals.Expected(INSTANCE + name(LocatorContract.class) + "#sub, which bean class "
                    + name(DefaultLocatorResource.class) + " inherits," + CREATES, FROM_CONTAINER),
            new BearerAuthRefusals.Expected(INSTANCE + name(LocatorBase.class) + "#sub, which bean class "
                    + name(SuperCallingResource.class) + " inherits," + CREATES, FROM_CONTAINER),
            new BearerAuthRefusals.Expected("method " + name(AdminDefault.class) + "#get is not enforced in bean class "
                    + name(HiddenDefaultResource.class) + ":", "the private method get of "
                    + name(PrivateGetBase.class) + " has the same name and parameters"));

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ScopedFinder.class, WeakerFinderResource.class, AdminFinder.class, StringFinder.class,
                    WeakerDefaultFinderResource.class, LocatorBase.class, ClassLocatorResource.class,
                    LocatorContract.class, DefaultLocatorResource.class, OverridingLocatorResource.class,
                    SuperCallingResource.class, SubResource.class, PrivateGetBase.class, AdminDefault.class,
                    HiddenDefaultResource.class))
            .withConfigurationResource("application-integration.properties")
            .assertException(thrown -> BearerAuthRefusals.assertRefusals(thrown, EXPECTED));

    private static String name(Class<?> type) {
        return type.getName();
    }

    @Test
    @DisplayName("Should not build the application")
    void shouldFailAugmentation() {
        // Never invoked: QuarkusExtensionTest skips test methods once assertException is set, and the
        // augmentation failure itself is asserted in BearerAuthRefusals.
        fail("Augmentation should have failed for the annotations that are not enforced");
    }

    public interface ScopedFinder<T> {

        @BearerAuth(requiredScopes = "read")
        String find(T id);
    }

    /** Repeats the annotation of the generic declaration without the scope it asks for. */
    @Path("/weaker-generic")
    public static class WeakerFinderResource implements ScopedFinder<String> {

        @Override
        @GET
        @Path("{id}")
        @BearerAuth
        public String find(@PathParam("id") String id) {
            return "open to every token " + id;
        }
    }

    public interface AdminFinder<T> {

        @BearerAuth(requiredRoles = "admin")
        default String find(T id) {
            return "admin default " + id;
        }
    }

    /** Overrides the generic default method, through a bridge method, and drops the role it asks for. */
    public interface StringFinder extends AdminFinder<String> {

        @Override
        @GET
        @Path("{id}")
        @BearerAuth
        default String find(@PathParam("id") String id) {
            return "open to every token " + id;
        }
    }

    @Path("/weaker-generic-default")
    public static class WeakerDefaultFinderResource implements StringFinder {
    }

    public abstract static class LocatorBase {

        @Path("/sub")
        public SubResource sub() {
            return new SubResource();
        }
    }

    /** Inherits the locator of its abstract superclass. */
    @Path("/inherited-class")
    public static class ClassLocatorResource extends LocatorBase {
    }

    public interface LocatorContract {

        @Path("/sub")
        default SubResource sub() {
            return new SubResource();
        }
    }

    /** Inherits the locator its interface declares as a default method. */
    @Path("/inherited-default")
    public static class DefaultLocatorResource implements LocatorContract {
    }

    /** Overrides the locator and creates nothing: the method of the superclass is not one this bean runs. */
    @Path("/overriding-locator")
    public static class OverridingLocatorResource extends LocatorBase {

        @Override
        @Path("/sub")
        public SubResource sub() {
            return null;
        }
    }

    /** Overrides the locator and calls the one of the superclass, so that one runs after all. */
    @Path("/super-calling")
    public static class SuperCallingResource extends LocatorBase {

        @Override
        @Path("/sub")
        public SubResource sub() {
            return super.sub();
        }
    }

    public abstract static class PrivateGetBase {

        @SuppressWarnings("unused") // only its name and its parameters matter: it hides nothing a caller reaches
        private String get() {
            return "private";
        }
    }

    public interface AdminDefault {

        @GET
        @BearerAuth(requiredRoles = "admin")
        default String get() {
            return "admin default";
        }
    }

    /**
     * Runs the default method of its interface: the private method of its superclass has the same name and
     * overrides nothing. ArC does not intercept the default method beside it, so the build refuses.
     */
    @Path("/hidden-default")
    public static class HiddenDefaultResource extends PrivateGetBase implements AdminDefault {
    }

    /** A bean with the annotation: the container would intercept an instance it created itself. */
    @Dependent
    @BearerAuth
    public static class SubResource {

        @GET
        public String get() {
            return "open";
        }
    }
}
