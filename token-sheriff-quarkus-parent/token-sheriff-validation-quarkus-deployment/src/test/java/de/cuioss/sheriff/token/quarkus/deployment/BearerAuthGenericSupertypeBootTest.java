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
import io.quarkus.test.common.http.TestHTTPResource;
import jakarta.enterprise.context.Dependent;
import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The placements of {@code @BearerAuth} with a generic supertype, an inherited locator and an annotated
 * method of {@code Object} that the build accepts ({@link BearerAuthEnforcement}): an application with all of them builds, and each
 * refuses a caller without a token.
 * <p>
 * A bean that overrides {@code find(T)} with {@code find(String)} runs one method, the override: the compiler
 * gives the bean a bridge method {@code find(Object)} that calls it, and ArC intercepts the override. Before
 * the build rule compared the methods with the type arguments of the bean, it took the generic declaration
 * for a second method that runs without the check and refused each of the first four resources.
 * {@link BearerAuthGenericSupertypeRefusalBootTest} holds the shapes that still do not build.
 */
@Tag("quarkus-boot")
@DisplayName("An application with @BearerAuth below a generic supertype builds and refuses a request without a token")
class BearerAuthGenericSupertypeBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(AbstractFinder.class, AbstractFinderResource.class,
                    ConcreteFinder.class, ConcreteFinderResource.class, DefaultFinder.class,
                    DefaultFinderResource.class, ScopedFinder.class, ScopedFinderResource.class,
                    SecuredFinder.class, InheritingFinderResource.class, OpenFinder.class,
                    ClassLevelInheritingResource.class, ContainerLocatorBase.class, InheritedLocatorResource.class,
                    SubResource.class, Described.class, DescribedResource.class))
            .withConfigurationResource("application-integration.properties")
            .overrideConfigKey("quarkus.http.test-port", "0");

    @TestHTTPResource("/")
    URL base;

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"generic-abstract/1", "generic-concrete/1", "generic-default/1", "generic-declaration/1",
            "generic-inherited/1", "generic-inherited-class/1", "inherited-locator/sub", "described/text"})
    @DisplayName("Should answer 401")
    void shouldRefuseRequestWithoutToken(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base.toString()).resolve(path)).timeout(TIMEOUT)
                .build();

        HttpResponse<String> response;
        try (HttpClient client = HttpClient.newHttpClient()) {
            response = client.send(request, HttpResponse.BodyHandlers.ofString());
        }

        assertEquals(401, response.statusCode(), response.body());
    }

    public abstract static class AbstractFinder<T> {

        public abstract String find(T id);
    }

    /** Implements the abstract generic method of its superclass. */
    @Path("/generic-abstract")
    @BearerAuth
    public static class AbstractFinderResource extends AbstractFinder<String> {

        @Override
        @GET
        @Path("{id}")
        public String find(@PathParam("id") String id) {
            return "abstract " + id;
        }
    }

    public abstract static class ConcreteFinder<T> {

        public String find(T id) {
            return "base " + id;
        }
    }

    /** Overrides the concrete generic method of its superclass. */
    @Path("/generic-concrete")
    @BearerAuth
    public static class ConcreteFinderResource extends ConcreteFinder<String> {

        @Override
        @GET
        @Path("{id}")
        public String find(@PathParam("id") String id) {
            return "concrete " + id;
        }
    }

    public interface DefaultFinder<T> {

        default String find(T id) {
            return "default " + id;
        }
    }

    /** Overrides the generic default method of its interface. */
    @Path("/generic-default")
    @BearerAuth
    public static class DefaultFinderResource implements DefaultFinder<String> {

        @Override
        @GET
        @Path("{id}")
        public String find(@PathParam("id") String id) {
            return "overriding default " + id;
        }
    }

    public interface ScopedFinder<T> {

        @BearerAuth(requiredScopes = "read")
        String find(T id);
    }

    /** Repeats the annotation of the generic declaration at the method that implements it. */
    @Path("/generic-declaration")
    public static class ScopedFinderResource implements ScopedFinder<String> {

        @Override
        @GET
        @Path("{id}")
        @BearerAuth(requiredScopes = "read")
        public String find(@PathParam("id") String id) {
            return "scoped " + id;
        }
    }

    public abstract static class SecuredFinder<T> {

        @GET
        @Path("{id}")
        @BearerAuth
        public String find(@PathParam("id") T id) {
            return "secured " + id;
        }
    }

    /** Inherits the annotated generic method and does not override it. */
    @Path("/generic-inherited")
    public static class InheritingFinderResource extends SecuredFinder<String> {
    }

    public abstract static class OpenFinder<T> {

        @GET
        @Path("{id}")
        public String find(@PathParam("id") T id) {
            return "open " + id;
        }
    }

    /** Carries the annotation at its class and inherits a generic method it does not override. */
    @Path("/generic-inherited-class")
    @BearerAuth
    public static class ClassLevelInheritingResource extends OpenFinder<String> {
    }

    public abstract static class ContainerLocatorBase {

        @Inject
        SubResource subResource;

        @Path("/sub")
        public SubResource sub() {
            return subResource;
        }
    }

    /** Inherits a locator that takes the sub-resource from the container. */
    @Path("/inherited-locator")
    public static class InheritedLocatorResource extends ContainerLocatorBase {
    }

    @Dependent
    @BearerAuth
    public static class SubResource {

        @GET
        public String get() {
            return "sub-resource";
        }
    }

    public interface Described {

        @GET
        @Path("/text")
        String toString();
    }

    /** Its {@code toString()} is a resource method through the annotations of the interface. */
    @Path("/described")
    @BearerAuth
    public static class DescribedResource implements Described {

        @Override
        public String toString() {
            return "described";
        }
    }
}
