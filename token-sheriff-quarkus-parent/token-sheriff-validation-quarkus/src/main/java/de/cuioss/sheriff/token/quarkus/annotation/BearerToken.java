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

import jakarta.enterprise.util.Nonbinding;
import jakarta.inject.Qualifier;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * CDI qualifier for injecting BearerTokenResult with validated token information from the HTTP
 * Authorization header or, when configured, from an HTTP cookie.
 * <p>
 * The token source is set by
 * {@link de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.TOKEN#HEADER} ({@code sheriff.token.token.header}):
 * {@code Authorization} (default) reads the {@code Bearer} token from the Authorization header, {@code Cookie}
 * additionally allows the cookie named by
 * {@link de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.TOKEN#COOKIE_NAME}
 * ({@code sheriff.token.token.cookie-name}, default {@code Bearer}) as a fallback: the Authorization
 * header is the primary source and is tried first, and the cookie is used only when the Authorization
 * header carries no {@code "Bearer "}-prefixed value. An Authorization value that starts with
 * {@code "Bearer "} but carries an empty or blank token counts as present: it does not fall back to the
 * cookie and yields an {@code INVALID_REQUEST} result. A server or proxy may strip the trailing space of a
 * bare {@code "Bearer "}; the remaining {@code "Bearer"} counts as no token.
 * <p>
 * This annotation allows specifying required scopes, roles, and groups that the bearer token
 * must contain for successful validation. The producer always returns a {@link de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult}
 * object containing the validation status, the validated token (if successful), and detailed
 * error information (if validation failed).
 * <p>
 * <strong>Note:</strong> For declarative security with automatic validation, use {@link BearerAuth} instead.
 *
 * <h2>Usage Pattern: CDI Producer Pattern (Explicit Validation)</h2>
 * Inject a {@link jakarta.inject.Provider} of
 * {@link de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult} and check the authorization of each request:
 * <pre>{@code
 * @Path("/api")
 * public class DataResource {
 *
 *     @Inject
 *     @BearerToken(requiredScopes = {"read", "write"}, requiredRoles = {"admin"})
 *     Provider<BearerTokenResult> bearerToken;
 *
 *     @GET
 *     public Response getData() {
 *         BearerTokenResult result = bearerToken.get();
 *         if (result.isNotSuccessfullyAuthorized()) {
 *             return result.createErrorResponse();
 *         }
 *         AccessTokenContent token = result.getAccessTokenContent()
 *                 .orElseThrow(() -> new IllegalStateException("Token content missing after successful authorization"));
 *         // Use validated token
 *         return Response.ok(token.getSubject().orElse("unknown")).build();
 *     }
 * }
 * }</pre>
 * Call {@code get()} once per request and keep the result in a local variable. Each call validates the current
 * request again, and with DPoP a second validation of the same proof is refused as a replay. For the same reason
 * do not combine this pattern with {@link BearerAuth}, neither on the method nor on its class. The
 * {@link BearerAuth} documentation describes how to change a method from one to the other.
 *
 * <h2>Constructor Injection:</h2>
 * <pre>{@code
 * @ApplicationScoped
 * public class SecureService {
 *     private final Provider<BearerTokenResult> bearerToken;
 *
 *     @Inject
 *     public SecureService(@BearerToken(requiredRoles = {"admin"}) Provider<BearerTokenResult> bearerToken) {
 *         this.bearerToken = bearerToken;
 *     }
 * }
 * }</pre>
 *
 * <h2>Why a Provider and Not the Result Itself:</h2>
 * The result belongs to one request, but its producer is {@code @Dependent}: a result that is injected directly is
 * computed once and lives as long as the bean that holds it. A JAX-RS resource class without a scope annotation is
 * a singleton by default, so it would validate the token of its first caller and answer every later caller, also
 * one without a token, with that result. The {@code Provider} is correct in a bean of any scope.
 * <p>
 * The build enforces this: a direct injection of {@code BearerTokenResult} fails the deployment unless the bean is
 * {@code @RequestScoped}. This includes a {@code @Dependent} bean, because it lives as long as the bean it is
 * injected into.
 * <p>
 * This qualifier has no effect on a parameter of a JAX-RS resource method: CDI does not inject such a parameter.
 *
 * <h2>Token Validation Process:</h2>
 * <ul>
 *   <li>Extracts the token from the HTTP Authorization header or, when
 *       {@link de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.TOKEN#HEADER} is {@code Cookie} and the
 *       Authorization header carries no {@code Bearer}-prefixed token, from the
 *       cookie named by {@link de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys.TOKEN#COOKIE_NAME};
 *       an Authorization value starting with {@code "Bearer "} with an empty or blank token is treated
 *       as present and yields {@code INVALID_REQUEST} instead of falling back to the cookie (a bare
 *       {@code "Bearer"} whose trailing space was stripped counts as no token)</li>
 *   <li>Validates the JWT signature and claims using the configured TokenValidator</li>
 *   <li>Checks that all required scopes, roles, and groups are present</li>
 *   <li>Returns a BearerTokenResult with detailed status information</li>
 * </ul>
 * <p>
 * <strong>Declarative Alternative:</strong> For automatic validation without manual checks, use {@link BearerAuth} annotation.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see BearerAuth
 */
@Qualifier
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.TYPE})
public @interface BearerToken {

    /**
     * Specifies the required scopes that the bearer token must contain.
     * <p>
     * All listed scopes must be present in the token's scope claim for successful validation.
     * If this array is empty, no scope validation is performed.
     * <p>
     * Every name must be an RFC 6749 §3.3 {@code scope-token}: at least one character, each in
     * {@code %x21 / %x23-5B / %x5D-7E} (printable ASCII except space, {@code "} and {@code \}). The set may
     * hold at most {@value de.cuioss.sheriff.token.commons.http.BearerChallenge#MAX_SCOPE_TOKENS} distinct
     * scopes, and the {@code insufficient_scope} challenge sent for it, realm and {@code error_description}
     * included, may be at most {@value de.cuioss.sheriff.token.commons.http.BearerChallenge#MAX_LENGTH}
     * characters long; these are the bounds of the challenge. A violation of any of the three rules fails the deployment.
     * <p>
     * Each {@code @BearerToken} is checked on its own. The deployment check has two known limits, accepted as
     * such, both on the merging of {@link BearerAuth}: an interface default method is checked without the
     * class-level scopes of the implementing bean class, and a concrete-typed override of a generic method is
     * not recognised as an override (see {@link BearerAuth#requiredScopes()}). Should a scope set the challenge
     * cannot carry reach the request path all the same, {@code createErrorResponse()} answers it with 500
     * (Internal Server Error) without a {@code WWW-Authenticate} header and logs the misconfiguration at ERROR
     * ({@code TokenSheriff_Q-201}) instead of throwing.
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
     *
     * @return array of required group names
     */
    @Nonbinding
    String[] requiredGroups() default {};
}
