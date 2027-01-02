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
package de.cuioss.sheriff.token.quarkus.annotation;

import io.quarkus.runtime.annotations.RegisterForReflection;
import jakarta.enterprise.util.Nonbinding;
import jakarta.interceptor.InterceptorBinding;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Interceptor binding for declarative Bearer token validation at method or class level.
 * <p>
 * This annotation enables automatic Bearer token validation and error handling when applied
 * to methods or classes. It provides a declarative security approach where validation
 * happens automatically before method execution.
 * <p>
 * The annotation allows specifying required scopes, roles, and groups that the bearer token
 * must contain for successful validation. All members are marked as {@link Nonbinding} to
 * ensure they don't affect interceptor binding resolution in CDI.
 *
 * <h2>Usage Pattern: Declarative Security (Interceptor)</h2>
 * Apply annotation to methods for automatic validation and error response handling:
 * <pre>{@code
 * @Path("/api")
 * public class SecureResource {
 *
 *     @GET
 *     @BearerAuth(requiredScopes = {"read"}, requiredRoles = {"user"})
 *     public Response getData() {
 *         // Only business logic - security handled by interceptor
 *         // If validation fails, error response is returned automatically
 *         return Response.ok(data).build();
 *     }
 * }
 * }</pre>
 *
 * <h2>Class-Level Application and Merging:</h2>
 * When both class-level and method-level {@code @BearerAuth} annotations are present,
 * their requirements are <strong>merged</strong> (union). The resulting required scopes,
 * roles, and groups are the union of both annotation levels. This allows defining
 * baseline security requirements at the class level and adding method-specific
 * requirements on individual endpoints.
 * <pre>{@code
 * @Path("/api")
 * @BearerAuth(requiredRoles = {"admin"})
 * public class AdminResource {
 *
 *     @GET
 *     @Path("/users")
 *     public Response getUsers() {
 *         // All methods in this class require admin role
 *         return Response.ok(users).build();
 *     }
 *
 *     @GET
 *     @Path("/settings")
 *     @BearerAuth(requiredScopes = {"admin:settings"})
 *     public Response getSettings() {
 *         // Merged: requires admin role (from class) AND admin:settings scope (from method)
 *         return Response.ok(settings).build();
 *     }
 * }
 * }</pre>
 *
 * <h2>Where the Annotation Is Enforced:</h2>
 * The interceptor runs only where the container finds this annotation in the bean: at the method that runs, or
 * at the bean class. The annotation is not inherited. An annotation the interceptor would never run for
 * <strong>fails the build</strong>, with an error that names the element, the bean and the fix.
 * <p>
 * Enforced:
 * <ul>
 *   <li>a method of the bean class, also a static one;</li>
 *   <li>a method the bean inherits from a superclass and does not override;</li>
 *   <li>the default method of an interface the bean implements;</li>
 *   <li>the bean class: every method of the bean that is neither private nor static, inherited ones and
 *       default methods included. A callback of the life cycle ({@code @PostConstruct}, {@code @PreDestroy})
 *       is not covered, and neither is a private method, which only the bean itself calls.</li>
 * </ul>
 * Not enforced, and refused by the build:
 * <ul>
 *   <li>the abstract method of an interface, as in a REST contract declared as an interface, unless the bean
 *       repeats the annotation at the method that implements it or at its class;</li>
 *   <li>a superclass of the bean, at class level, unless the bean class repeats it or every method of the bean
 *       carries it;</li>
 *   <li>a method of a superclass that the bean overrides, unless the override or the bean class repeats it;
 *       this holds for a generic method as well, such as {@code create(T)} of {@code Crud<T>} that a bean
 *       extending {@code Crud<User>} overrides with {@code create(User)};</li>
 *   <li>a private method, static or not, and a callback of the life cycle;</li>
 *   <li>the default method of an interface, when a superclass of the bean declares a private method of the
 *       same name and parameters: ArC does not intercept the default method there;</li>
 *   <li>a class that is no bean, unless it is {@code @Vetoed}, also when it only implements an interface that
 *       carries the annotation, and an instance a method of the bean creates with {@code new} and can return,
 *       also a method the bean inherits from a superclass or as the default method of an interface;</li>
 *   <li>the bean class itself, when the container cannot intercept one of its methods.</li>
 * </ul>
 * A repeated annotation has to name every scope, role and group of the one it repeats: the interceptor requires
 * what the method that runs and the bean class declare, nothing else, so a repetition that asks for less is
 * refused as well.
 * <p>
 * The override of a generic method is the one method that runs: a bean that extends {@code Crud<User>} and
 * declares {@code create(User)} runs no second method {@code create(T)}, and the build does not ask for one.
 * Two overloads that only a type argument gives the same parameter types stay two methods.
 * A method of {@code Object}, such as {@code toString()}, counts as a method of the bean when it or a
 * declaration of it in a superclass or an interface carries an annotation, as a resource method does.
 * <p>
 * A JAX-RS sub-resource has to be a bean that its locator takes from the container, by injection or by a lookup.
 * An instance the locator creates with {@code new} is never intercepted, also when its class is a bean. The
 * build sees a method that creates an annotated class and can return it, in the bean class and in every
 * superclass and interface of it whose class file it can read; a method the bean overrides is read only when
 * a method of the bean or of a supertype calls it as {@code super}. It does not see an instance that
 * is created elsewhere and handed on, as in a constructor, in a field initializer or by a class that is no bean,
 * nor one that is returned inside another object or created through a constructor reference
 * ({@code SubResource::new}). It does not see the methods of a class whose class file it cannot read, as that
 * of a generated class, and it does not see what a {@code @Vetoed} class is used for.
 *
 * <h2>Accessing Validated Token:</h2>
 * The method reads the token of the caller from an injected {@code JsonWebToken} or {@code Principal}, or from a
 * {@code Provider<BearerTokenResult>} with {@link BearerToken}. A request is validated once: the interceptor and
 * these injections share the outcome, also for a DPoP-bound token, whose proof is checked once per request. A
 * bean method with this annotation may call another one.
 * <p>
 * An annotation on the class covers every method of the bean that is neither private nor static (see <em>Where
 * the Annotation Is Enforced</em>). A {@link BearerToken} injection adds its own requirements to those of the
 * annotation; it does not replace them.
 *
 * <h2>Error Handling:</h2>
 * A failed validation throws a {@link jakarta.ws.rs.WebApplicationException} that carries the error response of
 * {@link de.cuioss.sheriff.token.quarkus.producer.BearerTokenResponseFactory}, whatever the method returns.
 * That response is built by the JAX-RS implementation of the application. Without a REST stack there is none: a
 * failed validation then ends in another exception, and the method does not run either.
 *
 * <h2>HTTP Response Codes:</h2>
 * <ul>
 *   <li>401 Unauthorized: Missing token, invalid token, or missing required scopes</li>
 *   <li>403 Forbidden: Missing required roles or groups</li>
 *   <li>400 Bad Request: Malformed bearer token (empty token, invalid format)</li>
 * </ul>
 *
 * <h2>Comparison with Producer Pattern:</h2>
 * For explicit validation control and access to the token, use {@link BearerToken} with CDI injection instead:
 * <pre>{@code
 * @Inject
 * @BearerToken(requiredScopes = {"read"})
 * Provider<BearerTokenResult> bearerToken;
 *
 * @GET
 * public Response getData() {
 *     BearerTokenResult result = bearerToken.get();
 *     if (result.isNotSuccessfullyAuthorized()) {
 *         return result.createErrorResponse();
 *     }
 *     // Business logic
 * }
 * }</pre>
 * The {@link BearerToken} documentation explains why the {@code Provider} is needed.
 *
 * <h2>Token Validation Process:</h2>
 * <ul>
 *   <li>Extracts the token from the HTTP Authorization header ({@code Bearer} prefix, the default) or,
 *       when {@link de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.TOKEN#HEADER}
 *       ({@code sheriff.token.token.header}) is {@code Cookie} and no Authorization token is present
 *       (the Authorization header is always tried first), from the cookie named by
 *       {@link de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.TOKEN#COOKIE_NAME}
 *       ({@code sheriff.token.token.cookie-name}, default {@code __Host-Bearer})</li>
 *   <li>Validates JWT signature and claims using configured TokenValidator</li>
 *   <li>Checks all required scopes, roles, and groups are present</li>
 *   <li>Returns automatic error response if validation fails</li>
 * </ul>
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see BearerToken
 * @see de.cuioss.sheriff.token.quarkus.interceptor.BearerTokenInterceptor
 * @see de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult
 */
@InterceptorBinding
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
@RegisterForReflection(methods = true, fields = false)
public @interface BearerAuth {

    /**
     * Specifies the required scopes that the bearer token must contain.
     * <p>
     * All listed scopes must be present in the token's scope claim for successful validation.
     * If this array is empty, no scope validation is performed.
     * <p>
     * Missing scopes result in HTTP 401 Unauthorized with error code "insufficient_scope".
     * <p>
     * Every name must be an RFC 6749 §3.3 {@code scope-token}: at least one character, each in
     * {@code %x21 / %x23-5B / %x5D-7E} (printable ASCII except space, {@code "} and {@code \}). The set
     * enforced for a method - its own scopes merged with the class-level annotation of the bean class that
     * runs it, which for an inherited method is the subclass, since this annotation is not inherited - may
     * hold at most {@value de.cuioss.sheriff.token.commons.http.BearerChallenge#MAX_SCOPE_TOKENS} distinct
     * scopes, and the {@code insufficient_scope} challenge sent for it, realm and {@code error_description}
     * included, may be at most {@value de.cuioss.sheriff.token.commons.http.BearerChallenge#MAX_LENGTH}
     * characters long; these are the bounds of the challenge. A violation of any of the three rules fails the deployment.
     * <p>
     * The deployment check has two known limits, accepted as such: it checks a method-level annotation on an
     * interface default method on its own, although the interceptor merges it with the class-level annotation
     * of the implementing bean class, so a merged set over the bounds passes the deployment; and it does not
     * recognise a concrete-typed override of a generic method as an override, so it may merge the base
     * method's scopes into a subclass whose override carries no {@code @BearerAuth} and refuse a deployment that
     * is valid at run time. A set the check misses never surfaces as an unhandled exception: the request is
     * answered with 500 (Internal Server Error) without a {@code WWW-Authenticate} header, and the
     * misconfiguration is logged at ERROR ({@code TokenSheriff_Q-201}).
     *
     * @return array of required scope names
     */
    @Nonbinding
    String[] requiredScopes() default {};

    /**
     * Specifies the required roles that the bearer token must contain.
     * <p>
     * All listed roles must be present in the token's roles claim for successful validation.
     * If this array is empty, no role validation is performed.
     * <p>
     * Missing roles result in HTTP 403 Forbidden with error code "insufficient_privileges".
     *
     * @return array of required role names
     */
    @Nonbinding
    String[] requiredRoles() default {};

    /**
     * Specifies the required groups that the bearer token must contain.
     * <p>
     * All listed groups must be present in the token's groups claim for successful validation.
     * If this array is empty, no group validation is performed.
     * <p>
     * Missing groups result in HTTP 403 Forbidden with error code "insufficient_privileges".
     *
     * @return array of required group names
     */
    @Nonbinding
    String[] requiredGroups() default {};
}
