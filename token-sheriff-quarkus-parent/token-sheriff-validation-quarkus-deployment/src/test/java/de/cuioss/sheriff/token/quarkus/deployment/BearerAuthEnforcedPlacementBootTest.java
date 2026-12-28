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
 * The placements of {@code @BearerAuth} the build accepts ({@link BearerAuthEnforcement}): an application
 * with all of them builds, and each refuses a caller without a token.
 * <p>
 * {@link BearerAuthUnenforcedPlacementRefusalBootTest} holds the placements that do not build. Without the
 * build rule that application starts and answers the same caller with 200 at each of them, as a run of both
 * fixtures in one application showed.
 */
@Tag("quarkus-boot")
@DisplayName("An application with the enforced placements of @BearerAuth builds and refuses a request without a token")
class BearerAuthEnforcedPlacementBootTest {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(MethodBase.class, InheritingResource.class,
                    RepeatingResource.class, WithDefault.class, DefaultResource.class, StaticResource.class,
                    Contract.class, RepeatingContractResource.class, ClassLevelContractResource.class,
                    SecuredBase.class, RepeatingBaseClassResource.class, LocatorResource.class, SubResource.class,
                    ObjectMethodsResource.class, AdminDefault.class, KeepingDefault.class,
                    KeepingDefaultResource.class, DroppingResource.class))
            .withConfigurationResource("application-integration.properties")
            .overrideConfigKey("quarkus.http.test-port", "0");

    @TestHTTPResource("/")
    URL base;

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"inheriting", "repeating", "default", "static", "contract-method", "contract-class",
            "base-class", "locator/sub", "object-methods", "keeping-default", "dropping"})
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

    public abstract static class MethodBase {

        @GET
        @BearerAuth
        public String get() {
            return "base";
        }
    }

    /** Inherits the annotated method and does not override it. */
    @Path("/inheriting")
    public static class InheritingResource extends MethodBase {
    }

    /** Overrides the annotated method and repeats the annotation. */
    @Path("/repeating")
    public static class RepeatingResource extends MethodBase {

        @Override
        @GET
        @BearerAuth
        public String get() {
            return "repeated";
        }
    }

    public interface WithDefault {

        @GET
        @BearerAuth
        default String get() {
            return "default";
        }
    }

    @Path("/default")
    public static class DefaultResource implements WithDefault {
    }

    public interface AdminDefault {

        @GET
        @BearerAuth(requiredRoles = "admin")
        default String get() {
            return "admin default";
        }
    }

    /** Overrides the default method and keeps the role it asks for. */
    public interface KeepingDefault extends AdminDefault {

        @Override
        @GET
        @BearerAuth(requiredRoles = "admin")
        default String get() {
            return "keeping default";
        }
    }

    @Path("/keeping-default")
    public static class KeepingDefaultResource implements KeepingDefault {
    }

    /** Creates an annotated class and drops the instance at once: nothing reaches a caller. */
    @Path("/dropping")
    public static class DroppingResource {

        @GET
        @BearerAuth
        public Object get() {
            new SubResource();
            return "dropping";
        }
    }

    @Path("/static")
    public static class StaticResource {

        @GET
        public String get() {
            return guarded();
        }

        @BearerAuth
        static String guarded() {
            return "static";
        }
    }

    public interface Contract {

        @GET
        @BearerAuth(requiredScopes = "read")
        String get();
    }

    /** Repeats the annotation of the abstract interface method at the method that implements it. */
    @Path("/contract-method")
    public static class RepeatingContractResource implements Contract {

        @Override
        @BearerAuth(requiredScopes = "read")
        public String get() {
            return "contract";
        }
    }

    /** Requires at its class what the abstract interface method asks for. */
    @Path("/contract-class")
    @BearerAuth(requiredScopes = {"read", "write"})
    public static class ClassLevelContractResource implements Contract {

        @Override
        public String get() {
            return "contract";
        }
    }

    /** Carries the annotation at its class and overrides methods of {@code Object}. */
    @Path("/object-methods")
    @BearerAuth
    public static class ObjectMethodsResource {

        @GET
        public String get() {
            return "object methods";
        }

        @Override
        public String toString() {
            return "ObjectMethodsResource";
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ObjectMethodsResource;
        }

        @Override
        public int hashCode() {
            return 1;
        }
    }

    @BearerAuth(requiredRoles = "user")
    public abstract static class SecuredBase {
    }

    /** Repeats the class-level annotation of its base class. */
    @Path("/base-class")
    @BearerAuth(requiredRoles = "user")
    public static class RepeatingBaseClassResource extends SecuredBase {

        @GET
        public String get() {
            return "base class";
        }
    }

    @Path("/locator")
    public static class LocatorResource {

        @Inject
        SubResource subResource;

        @Path("/sub")
        public SubResource sub() {
            return subResource;
        }
    }

    /** A sub-resource that is a bean, and that the locator takes from the container. */
    @Dependent
    @BearerAuth
    public static class SubResource {

        @GET
        public String get() {
            return "sub-resource";
        }
    }
}
