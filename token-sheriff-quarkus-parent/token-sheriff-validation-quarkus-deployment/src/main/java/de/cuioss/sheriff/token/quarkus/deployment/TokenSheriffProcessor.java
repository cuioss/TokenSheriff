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

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.commons.http.BearerChallenge;
import de.cuioss.sheriff.token.quarkus.annotation.BearerAuth;
import de.cuioss.sheriff.token.quarkus.annotation.BearerToken;
import de.cuioss.sheriff.token.quarkus.config.AccessLogFilterConfigResolver;
import de.cuioss.sheriff.token.quarkus.config.JwtPropertyKeys;
import de.cuioss.sheriff.token.quarkus.error.ProblemDetailExceptionMapper;
import de.cuioss.sheriff.token.quarkus.health.JwksEndpointHealthCheck;
import de.cuioss.sheriff.token.quarkus.health.TokenValidatorHealthCheck;
import de.cuioss.sheriff.token.quarkus.interceptor.BearerTokenInterceptor;
import de.cuioss.sheriff.token.quarkus.logging.CustomAccessLogFilter;
import de.cuioss.sheriff.token.quarkus.mapper.ClaimMapperRegistry;
import de.cuioss.sheriff.token.quarkus.mapper.DiscoverableClaimMapper;
import de.cuioss.sheriff.token.quarkus.mapper.keycloak.KeycloakGroupsMapperBean;
import de.cuioss.sheriff.token.quarkus.mapper.keycloak.KeycloakRolesMapperBean;
import de.cuioss.sheriff.token.quarkus.metrics.JwtMetricsCollector;
import de.cuioss.sheriff.token.quarkus.observability.ObservedValidatorResolver;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenProducer;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenRequestState;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResponseFactory;
import de.cuioss.sheriff.token.quarkus.producer.BearerTokenResult;
import de.cuioss.sheriff.token.quarkus.producer.JsonWebTokenAdapter;
import de.cuioss.sheriff.token.quarkus.producer.TokenValidatorProducer;
import de.cuioss.sheriff.token.quarkus.producer.TokenValidatorStartupInitializer;
import de.cuioss.sheriff.token.quarkus.runtime.TokenSheriffDevUIRuntimeService;
import de.cuioss.sheriff.token.quarkus.servlet.VertxServletObjectsResolver;
import de.cuioss.sheriff.token.quarkus.validation.DiscoverableTokenValidationRule;
import de.cuioss.sheriff.token.quarkus.validation.TokenValidationRuleRegistry;
import de.cuioss.sheriff.token.validation.TokenValidator;
import de.cuioss.tools.logging.CuiLogger;
import de.cuioss.tools.logging.LogRecord;
import de.cuioss.tools.logging.LogRecordModel;
import io.micrometer.core.instrument.MeterRegistry;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.arc.deployment.BeanArchiveIndexBuildItem;
import io.quarkus.arc.deployment.BeanDiscoveryFinishedBuildItem;
import io.quarkus.arc.deployment.UnremovableBeanBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem;
import io.quarkus.arc.deployment.ValidationPhaseBuildItem.ValidationErrorBuildItem;
import io.quarkus.arc.processor.BeanInfo;
import io.quarkus.arc.processor.BeanResolver;
import io.quarkus.arc.processor.BuiltinScope;
import io.quarkus.arc.processor.InjectionPointInfo;
import io.quarkus.deployment.IsDevelopment;
import io.quarkus.deployment.annotations.BuildProducer;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.CombinedIndexBuildItem;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ServiceProviderBuildItem;
import io.quarkus.devjsonrpc.spi.JsonRPCProvidersBuildItem;
import io.quarkus.devui.spi.page.CardPageBuildItem;
import io.quarkus.devui.spi.page.Page;
import io.quarkus.resteasy.common.spi.ResteasyJaxrsProviderBuildItem;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.event.ObservesAsync;
import jakarta.enterprise.inject.AmbiguousResolutionException;
import jakarta.enterprise.inject.Disposes;
import jakarta.enterprise.inject.Produces;
import jakarta.enterprise.inject.Vetoed;
import jakarta.enterprise.inject.spi.DeploymentException;
import jakarta.inject.Inject;
import jakarta.interceptor.Interceptor;
import org.eclipse.microprofile.jwt.JsonWebToken;
import org.jboss.jandex.AnnotationInstance;
import org.jboss.jandex.AnnotationTarget;
import org.jboss.jandex.AnnotationValue;
import org.jboss.jandex.ClassInfo;
import org.jboss.jandex.CompositeIndex;
import org.jboss.jandex.DotName;
import org.jboss.jandex.IndexView;
import org.jboss.jandex.MethodInfo;
import org.jboss.jandex.MethodParameterInfo;
import org.jboss.jandex.Type;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.security.Principal;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Processor for the Token-Sheriff Quarkus extension.
 * <p>
 * This class handles the build-time processing for the extension: registering the feature, the CDI
 * and JAX-RS wiring, the Quarkus-specific reflection registrations and the DevUI integration.
 * </p>
 * <p>
 * It does <em>not</em> declare the core library's reflection contract. {@code token-sheriff-validation}
 * ships its own GraalVM metadata under
 * {@code META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-validation/}, which GraalVM
 * auto-detects from the jar — for Quarkus and non-Quarkus native builds alike. Core types therefore
 * belong in that metadata, never in this processor.
 * </p>
 *
 * @since 1.0
 */
public class TokenSheriffProcessor {

    /**
     * The feature name for the Token-Sheriff extension.
     */
    private static final String FEATURE = "token-sheriff";

    /**
     * Logger for build-time processing.
     */
    private static final CuiLogger LOGGER = new CuiLogger(TokenSheriffProcessor.class);

    /**
     * LogRecord for feature registration.
     */
    private static final LogRecord TOKEN_SHERIFF_FEATURE_REGISTERED = LogRecordModel.builder()
            .template("Token-Sheriff feature registered")
            .prefix("TokenSheriff_Q_D")
            .identifier(1)
            .build();

    private static final DotName BEARER_AUTH = DotName.createSimple(BearerAuth.class.getName());

    private static final DotName BEARER_TOKEN = DotName.createSimple(BearerToken.class.getName());

    private static final DotName BEARER_TOKEN_RESULT = DotName.createSimple(BearerTokenResult.class.getName());

    private static final DotName VETOED = DotName.createSimple(Vetoed.class.getName());

    private static final DotName INTERCEPTOR = DotName.createSimple(Interceptor.class.getName());

    private static final DotName PRODUCES = DotName.createSimple(Produces.class.getName());

    private static final DotName OBJECT = DotName.createSimple(Object.class.getName());

    private static final DotName JSON_WEB_TOKEN = DotName.createSimple(JsonWebToken.class.getName());

    private static final DotName PRINCIPAL = DotName.createSimple(Principal.class.getName());

    private static final DotName BEARER_TOKEN_PRODUCER = DotName.createSimple(BearerTokenProducer.class.getName());

    private static final DotName INJECT = DotName.createSimple(Inject.class.getName());

    /** The annotations of a parameter the container fills in beside an observed event or a disposed bean. */
    private static final List<DotName> CONTAINER_CALLED = List.of(DotName.createSimple(Produces.class.getName()),
            DotName.createSimple(Observes.class.getName()), DotName.createSimple(ObservesAsync.class.getName()),
            DotName.createSimple(Disposes.class.getName()));

    /** The callbacks of the life cycle, which ArC runs no {@code @AroundInvoke} interceptor for. */
    private static final List<DotName> LIFECYCLE_CALLBACKS = List.of(
            DotName.createSimple(PostConstruct.class.getName()), DotName.createSimple(PreDestroy.class.getName()));

    /** Takes the interceptors of the class from a method: {@code io.quarkus.arc.NoClassInterceptors}. */
    private static final DotName NO_CLASS_INTERCEPTORS = DotName.createSimple("io.quarkus.arc.NoClassInterceptors");

    /** What makes an annotation one that ArC takes a method with a result for a producer by. */
    private static final List<DotName> BEAN_DECLARING = List.of(DotName.createSimple("jakarta.inject.Qualifier"),
            DotName.createSimple("jakarta.inject.Scope"), DotName.createSimple("jakarta.enterprise.context.NormalScope"),
            DotName.createSimple("jakarta.enterprise.inject.Stereotype"));

    /**
     * Packages and types whose annotations declare no bean, for an annotation type that is in no index. Each
     * entry holds no qualifier, no scope and no stereotype: a wider one, as the whole of {@code io.quarkus.},
     * would take a qualifier such as {@code io.smallrye.common.annotation.Identifier} for none.
     */
    private static final List<String> PLAIN_ANNOTATION_PACKAGES = List.of("java.", "jakarta.ws.rs.",
            "jakarta.annotation.", "jakarta.validation.", "jakarta.interceptor.", "jakarta.transaction.Transactional",
            "org.eclipse.microprofile.openapi.", "org.eclipse.microprofile.faulttolerance.", "io.quarkus.security.",
            "io.quarkus.scheduler.Scheduled", "io.smallrye.common.annotation.Blocking",
            "io.smallrye.common.annotation.NonBlocking", "org.jspecify.");

    private static final String BEARER_AUTH_ON = "@BearerAuth on ";

    private static final String PACKAGE_INFO = ".package-info";

    private static final String REQUIRED_SCOPES = "requiredScopes";

    /**
     * Register the Token-Sheriff feature.
     *
     * @return A {@link FeatureBuildItem} for the Token-Sheriff feature
     */
    @BuildStep
    public FeatureBuildItem feature() {
        LOGGER.info(TOKEN_SHERIFF_FEATURE_REGISTERED);
        return new FeatureBuildItem(FEATURE);
    }


    /**
     * Register the Quarkus-specific classes that need reflection.
     * <p>
     * Only types this extension owns or bridges are registered here. The core library's own
     * reflection contract ships with {@code token-sheriff-validation} under
     * {@code META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-validation/} and is
     * auto-detected by GraalVM, so it must not be duplicated in this processor.
     * <p>
     * {@link JwtPropertyKeys.ISSUERS} is registered with its fields because its key definitions are read
     * reflectively: {@link JwtPropertyKeys.ISSUERS#DPOP_SUB_PROPERTIES} is derived from them, and the
     * orphaned-DPoP guard checks exactly that list. This registration is what makes the list derivable in
     * a native build. The runtime jar is not indexed, so the {@code @RegisterForReflection} on
     * {@code ISSUERS} alone is not enough: without its fields the derivation would come up short and fail
     * the initialization of {@code ISSUERS}, and so the startup.
     *
     * @param reflectiveClasses producer for reflective class build items
     */
    @BuildStep
    public void registerQuarkusSpecificClassesForReflection(BuildProducer<ReflectiveClassBuildItem> reflectiveClasses) {
        // Micrometer registry for metrics
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(MeterRegistry.class)
                .methods(true)
                .fields(false)
                .constructors(true)
                .build());

        // MicroProfile JWT interface and adapter for CDI injection
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(
                JsonWebToken.class,
                JsonWebTokenAdapter.class)
                .methods(true)
                .fields(true)
                .constructors(true)
                .build());

        // CDI-discoverable claim mapper interface
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(DiscoverableClaimMapper.class)
                .methods(false)
                .fields(false)
                .constructors(true)
                .build());

        // Issuer key definitions whose static String constants are read reflectively to derive the
        // DPoP orphan guard's key list. The runtime jar is not indexed, so @RegisterForReflection on
        // ISSUERS alone does not reach a native build; without this the list would be empty.
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(JwtPropertyKeys.ISSUERS.class)
                .methods(false)
                .fields(true)
                .constructors(false)
                .build());

        // JSON error body of the bearer token error responses. It is the entity of a JAX-RS
        // Response, so Quarkus cannot infer its type for Jackson at build time, and the runtime jar
        // is not indexed, so @RegisterForReflection on the record does not reach a native build.
        // GraalVM needs the record's component accessors registered to serialize it.
        reflectiveClasses.produce(ReflectiveClassBuildItem.builder(BearerTokenResponseFactory.ErrorEntity.class)
                .methods(true)
                .fields(true)
                .constructors(true)
                .build());
    }

    /**
     * Register DSL-JSON service providers for native image.
     * This ensures DSL-JSON converters can be found via service loader at runtime.
     */
    @BuildStep
    public void registerDslJsonServiceProviders(BuildProducer<ServiceProviderBuildItem> serviceProvider) {
        // Register all DSL-JSON configurations from classpath
        serviceProvider.produce(ServiceProviderBuildItem.allProvidersFromClassPath("com.dslplatform.json.Configuration"));
    }


    /**
     * Register additional CDI beans for JWT validation.
     *
     * @return A {@link AdditionalBeanBuildItem} for CDI beans that need explicit registration
     */
    @BuildStep
    public AdditionalBeanBuildItem additionalBeans() {
        return AdditionalBeanBuildItem.builder()
                // Explicitly register the CDI producer classes to ensure they're discovered
                .addBeanClasses(
                        TokenValidatorProducer.class,
                        // Eagerly builds the property-configured validator on StartupEvent. Nothing
                        // injects it, so it relies on the unremovable flag below to survive bean removal.
                        TokenValidatorStartupInitializer.class,
                        BearerTokenProducer.class,
                        // Keeps the outcome of the one token validation of a request
                        BearerTokenRequestState.class,
                        VertxServletObjectsResolver.class,
                        // Observation target resolution for the metrics, health and DevUI beans
                        ObservedValidatorResolver.class,
                        JwtMetricsCollector.class,
                        // MicroProfile Health checks. The runtime jar carries no bean archive
                        // marker, so without this registration SmallRye Health never sees them and
                        // the application answers its health endpoints with an empty check list.
                        JwksEndpointHealthCheck.class,
                        TokenValidatorHealthCheck.class,
                        // CDI-based claim mapper infrastructure
                        ClaimMapperRegistry.class,
                        KeycloakRolesMapperBean.class,
                        KeycloakGroupsMapperBean.class,
                        // CDI-based token validation rule infrastructure
                        TokenValidationRuleRegistry.class
                )
                // Register additional configuration producers using class references
                .addBeanClass(AccessLogFilterConfigResolver.class)
                .addBeanClass(CustomAccessLogFilter.class)
                // Register interceptor infrastructure
                .addBeanClass(BearerTokenInterceptor.class)
                .setUnremovable()
                .build();
    }

    /**
     * Register the CustomAccessLogFilter as a JAX-RS provider.
     * This is required for Quarkus extensions to properly register JAX-RS providers.
     *
     * @return A {@link ResteasyJaxrsProviderBuildItem} for the CustomAccessLogFilter
     */
    @BuildStep
    public ResteasyJaxrsProviderBuildItem registerCustomAccessLogFilter() {
        return new ResteasyJaxrsProviderBuildItem(CustomAccessLogFilter.class.getName());
    }

    /**
     * Register the {@link ProblemDetailExceptionMapper} as a JAX-RS provider.
     * <p>
     * The mapper lives in the extension's runtime jar, which is not part of the application's index, so
     * its {@code @Provider} annotation alone does not register it. Without this registration a
     * {@code TokenSheriffException} escaping a resource is not rendered as an RFC 9457 problem
     * document.
     * </p>
     * <p>
     * <strong>RESTEasy Classic only:</strong> {@link ResteasyJaxrsProviderBuildItem} is consumed by
     * RESTEasy Classic. Applications running on Quarkus REST (RESTEasy Reactive) do not pick up this
     * registration.
     * </p>
     *
     * @return A {@link ResteasyJaxrsProviderBuildItem} for the ProblemDetailExceptionMapper
     */
    @BuildStep
    public ResteasyJaxrsProviderBuildItem registerProblemDetailExceptionMapper() {
        return new ResteasyJaxrsProviderBuildItem(ProblemDetailExceptionMapper.class.getName());
    }

    /**
     * Register core JWT validation beans as unremovable to ensure they're available for injection.
     * This is critical for native image compilation where CDI discovery can be limited.
     *
     * @param unremovableBeans producer for unremovable bean build items
     */
    @BuildStep
    public void registerUnremovableBeans(BuildProducer<UnremovableBeanBuildItem> unremovableBeans) {
        // Ensure core library beans are never removed from the CDI container
        unremovableBeans.produce(UnremovableBeanBuildItem.beanTypes(
                DotName.createSimple(TokenValidator.class.getName()),
                DotName.createSimple(JwtMetricsCollector.class.getName()),
                DotName.createSimple(MeterRegistry.class.getName()),
                // Ensure user-provided DiscoverableClaimMapper implementations are discovered
                DotName.createSimple(DiscoverableClaimMapper.class.getName()),
                // Ensure user-provided DiscoverableTokenValidationRule implementations are discovered
                DotName.createSimple(DiscoverableTokenValidationRule.class.getName())
        ));
    }


    /**
     * Refuses the deployment when an annotation declares required scopes that cannot be sent in an RFC 6750
     * {@code insufficient_scope} challenge.
     * <p>
     * {@link BearerTokenResponseFactory#insufficientScopeChallenge} builds that challenge through
     * {@link BearerChallenge}, which refuses a scope name outside the RFC 6749 §3.3 {@code scope-token}
     * grammar, more than {@value BearerChallenge#MAX_SCOPE_TOKENS} distinct scopes and a challenge longer than
     * {@value BearerChallenge#MAX_LENGTH} characters once the realm and the {@code error_description} are
     * added. Without this step such an annotation would surface as an unhandled
     * {@link IllegalArgumentException} on the first request that misses a scope; with it, the
     * misconfiguration fails the deployment, with one error per refused scope set naming its declaring class
     * and member. Class-level and method-level {@code @BearerAuth} (merged per bean class as the interceptor
     * merges them) and every {@code @BearerToken} injection point are checked.
     * <p>
     * The step scans the bean-archive index and the combined index together. The bean-archive index holds the
     * bean archives and the beans ArC generates during the build (for example from a
     * {@code GeneratedBeanBuildItem}), which the combined index does not, so an invalid scope on a generated
     * bean fails the deployment. The combined index holds every indexed application archive, including a
     * dependency that is no bean archive because it carries neither a {@code beans.xml} nor a bean-defining
     * annotation, so a {@code @BearerAuth} method that an application bean class inherits from a base class in
     * such a dependency is merged with that bean class's own scopes and checked as well. The bean-archive index
     * resolves such a base class on demand when it is asked for it by name, but does not enumerate its
     * annotations. A class in both indexes yields the same message twice, which is reported once.
     * <p>
     * The package veto that keeps a class from being merged as a bean class is read from the same composite: a
     * {@code {package}.package-info} declaring {@code @Vetoed} in either index vetoes the classes of that package
     * and not those of its subpackages. ArC was shown to register no bean for such a class when the
     * {@code package-info} sits in the application root or in a dependency archive next to the class; a
     * {@code package-info} indexed only in the combined index while its classes sit in a bean archive was not
     * shown.
     * <p>
     * A class in neither index is not checked, for example a base class in a dependency that is not indexed at
     * all.
     *
     * @param validationPhase  orders this step into the ArC validation phase; not otherwise read
     * @param beanArchiveIndex the bean-archive Jandex index, generated beans included
     * @param combinedIndex    the combined Jandex index of the indexed application archives
     * @param validationErrors producer for the deployment errors, one per refused scope set
     */
    @BuildStep
    public void validateAnnotationScopes(ValidationPhaseBuildItem validationPhase,
            BeanArchiveIndexBuildItem beanArchiveIndex, CombinedIndexBuildItem combinedIndex,
            BuildProducer<ValidationErrorBuildItem> validationErrors) {
        refuseDeployment(findScopeViolations(scannedIndex(beanArchiveIndex.getIndex(), combinedIndex.getIndex())),
                validationErrors);
    }

    /**
     * Refuses the deployment when a {@code @BearerAuth} annotation would not be enforced: the interceptor runs
     * only where ArC finds the binding in the bean, and an annotation elsewhere leaves the method open to every
     * caller without a message. {@link BearerAuthEnforcement} names the placements; each error names the
     * annotated element, the bean and the fix.
     * <p>
     * The intercepted methods are read in the validation phase, in which ArC has resolved the interceptors of
     * every bean. A bean ArC removed as unused counts as a bean and runs no method. The class files of the bean
     * classes are read for the methods that create an annotated class with {@code new}.
     *
     * @param validationPhase  gives access to the beans and their intercepted methods
     * @param beanArchiveIndex the bean-archive Jandex index, generated beans included
     * @param combinedIndex    the combined Jandex index of the indexed application archives
     * @param validationErrors producer for the deployment errors, one per annotation and bean
     */
    @BuildStep
    public void validateBearerAuthEnforcement(ValidationPhaseBuildItem validationPhase,
            BeanArchiveIndexBuildItem beanArchiveIndex, CombinedIndexBuildItem combinedIndex,
            BuildProducer<ValidationErrorBuildItem> validationErrors) {
        refuseDeployment(BearerAuthEnforcement.findUnenforced(
                scannedIndex(beanArchiveIndex.getIndex(), combinedIndex.getIndex()),
                validationPhase.getContext().beans().classBeans().collect(),
                validationPhase.getContext().removedBeans().classBeans().collect(),
                TokenSheriffProcessor::classBytes), validationErrors);
    }

    /** The class file of an application class, as the class loader of the build sees it; empty for a generated class. */
    private static byte[] classBytes(DotName className) {
        String resource = className.toString().replace('.', '/') + ".class";
        try (InputStream stream = Thread.currentThread().getContextClassLoader().getResourceAsStream(resource)) {
            return stream == null ? new byte[0] : stream.readAllBytes();
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read the class file of " + className, e);
        }
    }

    /**
     * Refuses a {@link BearerTokenResult} that is injected directly into a bean which is not
     * {@code @RequestScoped}.
     * <p>
     * The result belongs to one request, but its producer is {@code @Dependent}, so a directly injected result
     * is computed once and lives as long as the bean that holds it. A JAX-RS resource class without a scope
     * annotation is a singleton by default: it would validate the token of its first caller and answer every
     * later caller, also one without a token, with that result. Nothing at runtime would report it, so the
     * build fails instead.
     * <p>
     * The rule is deliberately simple: a direct injection is accepted in a {@code @RequestScoped} bean only.
     * A {@code @Dependent} bean is refused as well, because it lives as long as the bean it is injected into.
     * {@code Provider} and {@code Instance} are accepted everywhere, because each {@code get()} validates the
     * current request. The parameter of an observer method is accepted too, because it is resolved for each
     * event and not kept.
     *
     * @param validationPhase  gives access to the resolved injection points and the scopes of their beans
     * @param validationErrors producer for the deployment errors, one per refused injection point
     */
    @BuildStep
    public void validateBearerTokenResultInjection(ValidationPhaseBuildItem validationPhase,
            BuildProducer<ValidationErrorBuildItem> validationErrors) {
        Set<String> violations = new TreeSet<>();
        for (InjectionPointInfo injectionPoint : validationPhase.getContext().getInjectionPoints()) {
            BeanInfo resolved = injectionPoint.getResolvedBean();
            if (resolved != null && resolved.hasType(BEARER_TOKEN_RESULT)) {
                injectionPoint.getTargetBean()
                        .filter(holder -> keepsBeyondRequest(holder, injectionPoint))
                        .ifPresent(holder -> violations.add(keptResultMessage(holder, injectionPoint)));
            }
        }
        refuseDeployment(violations, validationErrors);
    }

    /**
     * A bean keeps what its fields, its constructor, its initializer methods or its producer method receive.
     * ArC names the declaring bean as the target of an observer parameter as well, but does not list that
     * parameter among the injection points of the bean.
     */
    private static boolean keepsBeyondRequest(BeanInfo holder, InjectionPointInfo injectionPoint) {
        return !BuiltinScope.REQUEST.is(holder.getScope()) && holder.getAllInjectionPoints().contains(injectionPoint);
    }

    private static String keptResultMessage(BeanInfo holder, InjectionPointInfo injectionPoint) {
        return "BearerTokenResult is injected directly into " + injectionPoint.getTargetInfo() + ", which belongs to a @"
                + holder.getScope().getDotName().withoutPackagePrefix() + " bean. That bean would keep the result of its"
                + " first caller for every later caller, also for one without a token. Inject"
                + " Provider<BearerTokenResult> and call get() in each request, or declare the bean @RequestScoped.";
    }

    private static void refuseDeployment(Collection<String> violations,
            BuildProducer<ValidationErrorBuildItem> validationErrors) {
        if (!violations.isEmpty()) {
            validationErrors.produce(new ValidationErrorBuildItem(violations.stream()
                    .map(DeploymentException::new)
                    .toArray(Throwable[]::new)));
        }
    }

    /**
     * Builds the index {@link #validateAnnotationScopes} scans: the composite of the bean-archive index and the
     * combined index, so a class, an annotation or a {@code package-info} from either of the two is seen.
     *
     * @param beanArchiveIndex the bean-archive Jandex index, generated beans included
     * @param combinedIndex    the combined Jandex index of the indexed application archives
     * @return the composite of the two indexes
     */
    static IndexView scannedIndex(IndexView beanArchiveIndex, IndexView combinedIndex) {
        return CompositeIndex.create(beanArchiveIndex, combinedIndex);
    }

    /**
     * Checks the required scopes of every {@link BearerAuth} and {@link BearerToken} annotation in the index.
     * <p>
     * A class-level {@code @BearerAuth} is checked on its own. A method-level {@code @BearerAuth} is checked
     * once per bean class that runs the method, together with the class-level {@code @BearerAuth} of that bean
     * class, as the union {@code BearerTokenInterceptor} enforces (ADR-0024): the interceptor reads the
     * class-level annotation from the bean class, not from the class declaring the method, and
     * {@code @BearerAuth} is not {@code @Inherited}, so an inherited method is merged with the subclass's own
     * annotation only. An interface, an abstract class, a class declaring {@code @Vetoed} and a class in a
     * package whose {@code package-info} declares {@code @Vetoed} are no bean classes — ArC registers no bean
     * for them — so their class-level scopes are never merged. A {@code @BearerToken} on a field, a method, a method parameter or a producer parameter
     * is checked on its own. Each scope set is checked by building the challenge through
     * {@link BearerTokenResponseFactory#insufficientScopeChallenge}, so the rule and the length bound are
     * exactly the ones applied to the challenge that is sent.
     * <p>
     * Each message names the declaring class and member, for a merged method also the bean class whose
     * class-level annotation was merged, and the reason. A scope name outside the grammar is rendered through
     * {@link ErrorTextSanitizer#sanitize(String)}, never raw.
     *
     * @param index the index to scan
     * @return one message per refused scope set, sorted and each message once, also when the index lists an
     *         annotation or a bean class more than once; empty when every annotation is valid
     */
    static List<String> findScopeViolations(IndexView index) {
        Set<String> violations = new TreeSet<>();
        for (AnnotationInstance bearerAuth : index.getAnnotations(BEARER_AUTH)) {
            AnnotationTarget target = bearerAuth.target();
            if (target.kind() == AnnotationTarget.Kind.METHOD) {
                checkMethodLevel(index, target.asMethod(), requiredScopes(bearerAuth), violations);
            } else {
                refusal(requiredScopes(bearerAuth)).ifPresent(reason -> violations.add(
                        declaresMessage("@BearerAuth", target, reason)));
            }
        }
        for (AnnotationInstance bearerToken : index.getAnnotations(BEARER_TOKEN)) {
            refusal(requiredScopes(bearerToken)).ifPresent(reason -> violations.add(
                    declaresMessage("@BearerToken", bearerToken.target(), reason)));
        }
        return new ArrayList<>(violations);
    }

    /**
     * Hands the places that take a bearer token without requiring a scope of it to the extensions that ask
     * for them ({@link BearerEndpointsWithoutScopeBuildItem}). The step scans the index
     * {@link #validateAnnotationScopes} scans and the injection points of the class-based beans, and runs only
     * in a build in which a step consumes the item.
     * <p>
     * The injection points are read when the bean discovery is finished and not in the validation phase: a
     * consumer registers a synthetic bean from the item, which the validation phase comes after.
     *
     * @param beanArchiveIndex the bean-archive Jandex index, generated beans included
     * @param combinedIndex    the combined Jandex index of the indexed application archives
     * @param discovered       the class-based beans and their injection points
     * @return the places without a required scope
     */
    @BuildStep
    public BearerEndpointsWithoutScopeBuildItem bearerEndpointsWithoutScope(BeanArchiveIndexBuildItem beanArchiveIndex,
            CombinedIndexBuildItem combinedIndex, BeanDiscoveryFinishedBuildItem discovered) {
        return new BearerEndpointsWithoutScopeBuildItem(placesWithoutScope(
                scannedIndex(beanArchiveIndex.getIndex(), combinedIndex.getIndex()), discovered.getInjectionPoints(),
                discovered.getBeanResolver()));
    }

    /**
     * Joins the places the annotations declare ({@link #findBearerEndpointsWithoutScope}) with those an
     * injected {@code JsonWebToken} or {@code Principal} is ({@link #findInjectedTokensWithoutScope}).
     *
     * @param index           the index to scan
     * @param injectionPoints the injection points of the class-based beans
     * @param resolver        resolves the bean an injection point receives
     * @return one description per place, sorted and each once
     */
    static List<String> placesWithoutScope(IndexView index, Collection<InjectionPointInfo> injectionPoints,
            BeanResolver resolver) {
        Set<String> places = new TreeSet<>(findBearerEndpointsWithoutScope(index));
        places.addAll(findInjectedTokensWithoutScope(index, injectionPoints, resolver));
        return new ArrayList<>(places);
    }

    /**
     * Lists the injection points that receive the {@code JsonWebToken} or the {@code Principal} of this
     * extension. {@link BearerTokenProducer} produces both from the bearer token of the request and requires no
     * scope of it, so each is a place that takes a bearer token without a scope, directly or through
     * {@code Provider} or {@code Instance}.
     * <p>
     * Not listed are
     * <ul>
     *   <li>an injection point that receives the bean of another producer, as one of the application;</li>
     *   <li>the injection point of {@link BearerTokenProducer} itself;</li>
     *   <li>a field, a constructor parameter or an initializer parameter of a bean class whose every method is
     *       intercepted with a required scope, by a class-level {@code @BearerAuth} with scopes or by one at
     *       each method: the interceptor refuses a token without the scope before a method reads the injected
     *       one. A class that declares or inherits a life-cycle callback, a producer, an observer or a disposer
     *       method, a method with {@code @NoClassInterceptors} or one ArC may take for a producer without
     *       {@code @Produces} is listed all the same: no interceptor guards a callback
     *       ({@code BearerAuthInterceptionReachBootTest}), and the other three can run outside a call the
     *       interceptor guards, a private one always. So is an interceptor or a decorator, which runs for
     *       methods without a scope too.</li>
     * </ul>
     * A place is listed rather too often than too seldom: where several beans match and ArC cannot yet say
     * which one wins, the injection point is listed when the producer of this extension is among them. A
     * synthetic bean is not registered yet when this is read, so one that replaces the producer is not seen.
     * Not seen either is what the body of a constructor or of an initializer method does with the token it
     * receives, and a token that is looked up and not injected.
     *
     * @param index           the index the bean classes are read from
     * @param injectionPoints the injection points of the class-based beans
     * @param resolver        resolves the bean an injection point receives
     * @return one description per place, naming the type, the class and the member, sorted and each once
     */
    static List<String> findInjectedTokensWithoutScope(IndexView index, Collection<InjectionPointInfo> injectionPoints,
            BeanResolver resolver) {
        Set<String> places = new TreeSet<>();
        for (InjectionPointInfo injectionPoint : injectionPoints) {
            DotName type = injectionPoint.getRequiredType().name();
            if ((JSON_WEB_TOKEN.equals(type) || PRINCIPAL.equals(type)) && !isOwnInjectionPoint(injectionPoint)
                    && receivesTokenOfExtension(injectionPoint, resolver)
                    && !guardedByScope(index, injectionPoint)) {
                places.add("an injected " + type.withoutPackagePrefix() + " at "
                        + describeInjectionPoint(injectionPoint));
            }
        }
        return new ArrayList<>(places);
    }

    private static boolean isOwnInjectionPoint(InjectionPointInfo injectionPoint) {
        return BEARER_TOKEN_PRODUCER.equals(declaringClass(injectionPoint.getAnnotationTarget()));
    }

    private static boolean receivesTokenOfExtension(InjectionPointInfo injectionPoint, BeanResolver resolver) {
        Set<BeanInfo> candidates = resolver.resolveBeans(injectionPoint.getRequiredType(),
                injectionPoint.getRequiredQualifiers());
        return winner(candidates, resolver).map(TokenSheriffProcessor::isProducedByExtension)
                .orElseGet(() -> candidates.stream().anyMatch(TokenSheriffProcessor::isProducedByExtension));
    }

    /** The one bean of the candidates the injection point receives; empty where ArC cannot say yet which. */
    private static Optional<BeanInfo> winner(Set<BeanInfo> candidates, BeanResolver resolver) {
        if (candidates.size() == 1) {
            return Optional.of(candidates.iterator().next());
        }
        try {
            return Optional.ofNullable(resolver.resolveAmbiguity(candidates));
        } catch (AmbiguousResolutionException e) {
            LOGGER.debug(e, "Several beans match, the injection point is judged by all of them");
            return Optional.empty();
        }
    }

    private static boolean isProducedByExtension(BeanInfo bean) {
        BeanInfo declaring = bean.getDeclaringBean();
        return bean.isProducerMethod() && declaring != null && BEARER_TOKEN_PRODUCER.equals(declaring.getBeanClass());
    }

    /**
     * Whether the interceptor refuses a token without a scope before any method of the bean reads the
     * injected one: the injection point belongs to the bean class itself and not to a producer, an observer
     * or a disposer method, and the bean is no interceptor and no decorator, which run for the methods of
     * other beans.
     */
    private static boolean guardedByScope(IndexView index, InjectionPointInfo injectionPoint) {
        return injectionPoint.getTargetBean()
                .filter(holder -> holder.isClassBean() && !holder.isInterceptor() && !holder.isDecorator()
                        && holder.getAllInjectionPoints().contains(injectionPoint))
                .map(BeanInfo::getImplClazz)
                .filter(beanClass -> requiresScopeAtEveryMethod(index, beanClass))
                .isPresent();
    }

    private static boolean requiresScopeAtEveryMethod(IndexView index, ClassInfo beanClass) {
        if (inheritsUnguardedMethod(index, beanClass)) {
            return false;
        }
        if (!classLevelScopes(beanClass).isEmpty()) {
            return true;
        }
        return inheritsInterceptedMethod(index, beanClass) && placeWithoutScope(index, beanClass).isEmpty();
    }

    /** A class without a method the interceptor runs for has none that requires a scope either. */
    private static boolean inheritsInterceptedMethod(IndexView index, ClassInfo beanClass) {
        ClassInfo current = beanClass;
        while (current != null && !OBJECT.equals(current.name())) {
            if (current.methods().stream().anyMatch(TokenSheriffProcessor::isIntercepted)) {
                return true;
            }
            current = current.superName() == null ? null : index.getClassByName(current.superName());
        }
        return false;
    }

    /**
     * Whether the class declares or inherits a method that can read an injected token outside a call the
     * interceptor guards: a callback of the life cycle, a producer, an observer or a disposer method, a
     * method ArC may take for a producer without {@code @Produces}, and one that declares
     * {@code @NoClassInterceptors}. A superclass that is in no index counts as declaring one, because its
     * methods cannot be read.
     */
    private static boolean inheritsUnguardedMethod(IndexView index, ClassInfo beanClass) {
        DotName className = beanClass.name();
        while (className != null && !OBJECT.equals(className)) {
            ClassInfo current = index.getClassByName(className);
            if (current == null || current.methods().stream().anyMatch(method -> isUnguarded(index, method))) {
                return true;
            }
            className = current.superName();
        }
        return false;
    }

    private static boolean isUnguarded(IndexView index, MethodInfo method) {
        return isLifecycleCallback(method) || CONTAINER_CALLED.stream().anyMatch(method::hasAnnotation)
                || method.hasDeclaredAnnotation(NO_CLASS_INTERCEPTORS) || mayBeImplicitProducer(index, method);
    }

    /**
     * ArC makes a producer of a method with a result that carries a scope, a qualifier or a stereotype and no
     * {@code @Produces}. An annotation type that is in no index counts as one of them, unless its package is
     * known to declare none. The annotations are read as the index has them: one that an annotation
     * transformer of the application adds is not seen.
     */
    private static boolean mayBeImplicitProducer(IndexView index, MethodInfo method) {
        return method.returnType().kind() != Type.Kind.VOID && method.declaredAnnotations().stream()
                .map(AnnotationInstance::name).anyMatch(annotation -> declaresBean(index, annotation));
    }

    private static boolean declaresBean(IndexView index, DotName annotation) {
        if (BEARER_AUTH.equals(annotation)) {
            return false;
        }
        if (BuiltinScope.from(annotation) != null) {
            return true;
        }
        ClassInfo annotationType = index.getClassByName(annotation);
        if (annotationType == null) {
            return PLAIN_ANNOTATION_PACKAGES.stream().noneMatch(annotation.toString()::startsWith);
        }
        return BEAN_DECLARING.stream().anyMatch(annotationType::hasDeclaredAnnotation);
    }

    private static boolean isLifecycleCallback(MethodInfo method) {
        return LIFECYCLE_CALLBACKS.stream().anyMatch(method::hasDeclaredAnnotation);
    }

    private static DotName declaringClass(AnnotationTarget target) {
        return switch (target.kind()) {
            case FIELD -> target.asField().declaringClass().name();
            case METHOD -> target.asMethod().declaringClass().name();
            case METHOD_PARAMETER -> target.asMethodParameter().method().declaringClass().name();
            default -> OBJECT;
        };
    }

    private static String describeInjectionPoint(InjectionPointInfo injectionPoint) {
        AnnotationTarget target = injectionPoint.getAnnotationTarget();
        if (target.kind() == AnnotationTarget.Kind.METHOD) {
            return "parameter " + injectionPoint.getPosition() + " of method " + methodName(target.asMethod());
        }
        return describe(target);
    }

    /**
     * Lists the places in the index that take a bearer token and require no scope of it.
     * <ul>
     *   <li>A method-level {@code @BearerAuth} without scopes, once per bean class that runs the method and has
     *       no class-level {@code @BearerAuth} with scopes: the interceptor enforces the union of the two. For a
     *       method of a class these are the bean classes {@link #findScopeViolations} reads; for the default
     *       method of an interface they are the bean classes that implement the interface and do not override
     *       the method. A method no bean class in the index runs is listed on its own.</li>
     *   <li>A class-level {@code @BearerAuth} without scopes on a bean class, when the class has a method the
     *       interceptor is bound to that adds none: a method that is not static and not private, declared by
     *       the class, inherited from a class in the index or the default method of an interface, one in the
     *       index or one in a {@code java.} package, such as {@code Iterable.forEach}. A callback of the life
     *       cycle ({@code @PostConstruct}, {@code @PreDestroy}) is no such method: ArC runs no
     *       {@code @AroundInvoke} interceptor for it, whoever calls it
     *       ({@code BearerAuthInterceptionReachBootTest} shows it for {@code @PostConstruct}). A class with a superclass or another
     *       interface that is not in the index is listed with the name of that type, because the methods it
     *       inherits cannot be read.</li>
     *   <li>A {@code @BearerToken} without scopes on a field or on a parameter the container fills in: one of a
     *       constructor, of an initializer, a producer, an observer or a disposer method, and of a method with a
     *       result and another annotation, which ArC may take for a producer. One on a parameter of
     *       any other method asks the container for nothing. One on a method or on a field that declares
     *       {@code @Produces} is the qualifier of a producer, as on the producer of this extension, and no
     *       place a token is taken at.</li>
     * </ul>
     * An interceptor declares {@code @BearerAuth} as its binding and is no such place. A place is listed rather
     * too often than too seldom: the scan does not know which beans ArC removes. An injected
     * {@code JsonWebToken} or {@code Principal} is read from the injection points
     * ({@link #findInjectedTokensWithoutScope}). A bearer token that is taken in another way is not seen:
     * through a lookup ({@code CDI.current()}, {@code Arc.container()}, an {@code Instance} that is selected
     * from, with or without a {@code BearerToken} literal), as a {@code @Context} parameter of a resource method,
     * or through {@code BearerTokenProducer} or a {@code TokenValidator} called directly.
     *
     * @param index the index to scan
     * @return one description per place, sorted and each once; empty when every place requires a scope
     */
    static List<String> findBearerEndpointsWithoutScope(IndexView index) {
        Set<String> endpoints = new TreeSet<>();
        for (AnnotationInstance bearerAuth : index.getAnnotations(BEARER_AUTH)) {
            if (!requiredScopes(bearerAuth).isEmpty()) {
                continue;
            }
            AnnotationTarget target = bearerAuth.target();
            if (target.kind() == AnnotationTarget.Kind.METHOD) {
                collectMethodWithoutScope(index, target.asMethod(), endpoints);
            } else if (target.kind() == AnnotationTarget.Kind.CLASS) {
                collectClassWithoutScope(index, target.asClass(), endpoints);
            }
        }
        for (AnnotationInstance bearerToken : index.getAnnotations(BEARER_TOKEN)) {
            if (requiredScopes(bearerToken).isEmpty() && isInjectionPoint(bearerToken.target())) {
                endpoints.add("@BearerToken on " + describe(bearerToken.target()));
            }
        }
        return new ArrayList<>(endpoints);
    }

    /** A method-level annotation without scopes: listed for every bean class that adds none of its own. */
    private static void collectMethodWithoutScope(IndexView index, MethodInfo method, Set<String> endpoints) {
        List<ClassInfo> beanClasses = method.declaringClass().isInterface()
                ? beanClassesRunningDefault(index, method)
                : beanClassesRunning(index, method);
        if (beanClasses.isEmpty()) {
            endpoints.add(BEARER_AUTH_ON + describe(method));
        }
        for (ClassInfo beanClass : beanClasses) {
            if (!classLevelScopes(beanClass).isEmpty()) {
                continue;
            }
            String inBeanClass = beanClass.name().equals(method.declaringClass().name())
                    ? ""
                    : " in bean class " + beanClass.name();
            endpoints.add(BEARER_AUTH_ON + describe(method) + inBeanClass);
        }
    }

    /**
     * Lists the bean classes in the index that run the default method of an interface: those that implement
     * the interface, directly or through a superclass or another interface, and take the method from it. A
     * class that declares the method itself, or inherits it from a class, runs that one, which does not carry
     * the annotation of the interface. A class with a superclass that is not in the index counts as running
     * the default method, because the methods it inherits cannot be read.
     */
    private static List<ClassInfo> beanClassesRunningDefault(IndexView index, MethodInfo method) {
        List<ClassInfo> beanClasses = new ArrayList<>();
        for (ClassInfo implementor : index.getAllKnownImplementors(method.declaringClass().name())) {
            if (isBeanClassCandidate(index, implementor) && !declaredByClass(index, implementor, method)) {
                beanClasses.add(implementor);
            }
        }
        return beanClasses;
    }

    private static boolean declaredByClass(IndexView index, ClassInfo beanClass, MethodInfo method) {
        ClassInfo current = beanClass;
        while (current != null) {
            if (current.method(method.name(), method.parameterTypes()) != null) {
                return true;
            }
            DotName superName = current.superName();
            current = superName == null || OBJECT.equals(superName) ? null : index.getClassByName(superName);
        }
        return false;
    }

    /**
     * A class-level annotation without scopes: listed with the first method, by name, the interceptor is bound
     * to that adds no scope of its own.
     */
    private static void collectClassWithoutScope(IndexView index, ClassInfo annotated, Set<String> endpoints) {
        if (annotated.declaredAnnotation(INTERCEPTOR) != null || !isBeanClassCandidate(index, annotated)) {
            return;
        }
        placeWithoutScope(index, annotated)
                .ifPresent(place -> endpoints.add(BEARER_AUTH_ON + describe(annotated) + place));
    }

    /**
     * Reads the methods a class-level binding of the bean class applies to: those of the class and of its
     * superclasses, then the default methods of every interface they implement. A method of a class hides the
     * default method it overrides. Among interfaces nothing hides: a default method without a scope is taken
     * as the one that runs, also when another interface declares it with one.
     *
     * @return what to add to the description of the class: the first method, by name, that adds no scope of its
     *         own, or the supertype that is in no index, so that its methods cannot be read; empty when every
     *         method adds a scope
     */
    private static Optional<String> placeWithoutScope(IndexView index, ClassInfo beanClass) {
        Set<String> methodsWithoutScope = new TreeSet<>();
        Set<String> classMethods = new HashSet<>();
        Deque<DotName> interfaces = new ArrayDeque<>();
        DotName className = beanClass.name();
        while (className != null && !OBJECT.equals(className)) {
            ClassInfo current = index.getClassByName(className);
            if (current == null) {
                return Optional.of(notInIndex(className));
            }
            for (MethodInfo method : current.methods()) {
                if (isIntercepted(method) && classMethods.add(method.name() + method.descriptor())
                        && methodLevelScopes(method).isEmpty()) {
                    methodsWithoutScope.add(method.name());
                }
            }
            interfaces.addAll(current.interfaceNames());
            className = current.superName();
        }
        Set<DotName> visited = new HashSet<>();
        while (!interfaces.isEmpty()) {
            DotName interfaceName = interfaces.poll();
            if (visited.add(interfaceName)
                    && !readInterface(index, interfaceName, interfaces, classMethods, methodsWithoutScope)) {
                return Optional.of(notInIndex(interfaceName));
            }
        }
        return methodsWithoutScope.stream().findFirst().map(method -> ", as at method " + method);
    }

    private static String notInIndex(DotName supertype) {
        return ", whose supertype " + supertype + " is not in the index";
    }

    /**
     * Adds the default methods of one interface that no class overrides and that add no scope, and queues the
     * interfaces it extends.
     *
     * @return {@code false} when the interface cannot be read
     */
    private static boolean readInterface(IndexView index, DotName interfaceName, Deque<DotName> interfaces,
            Set<String> classMethods, Set<String> methodsWithoutScope) {
        ClassInfo indexed = index.getClassByName(interfaceName);
        if (indexed == null) {
            return readPlatformInterface(interfaceName, classMethods, methodsWithoutScope);
        }
        for (MethodInfo method : indexed.methods()) {
            if (isIntercepted(method) && !Modifier.isAbstract(method.flags())
                    && !classMethods.contains(method.name() + method.descriptor())
                    && methodLevelScopes(method).isEmpty()) {
                methodsWithoutScope.add(method.name());
            }
        }
        interfaces.addAll(indexed.interfaceNames());
        return true;
    }

    /**
     * Reads an interface of the Java platform, such as {@code Serializable} or {@code Iterable}, which is in no
     * index of the application. It declares no annotation of this extension, so each of its default methods,
     * those of the interfaces it extends included, adds no scope.
     *
     * @return {@code false} when the interface is none of the platform
     */
    private static boolean readPlatformInterface(DotName interfaceName, Set<String> classMethods,
            Set<String> methodsWithoutScope) {
        if (!interfaceName.toString().startsWith("java.")) {
            return false;
        }
        try {
            Class<?> platformType = Class.forName(interfaceName.toString(), false,
                    ClassLoader.getPlatformClassLoader());
            for (Method method : platformType.getMethods()) {
                String signature = method.getName() + MethodType
                        .methodType(method.getReturnType(), method.getParameterTypes()).toMethodDescriptorString();
                if (method.isDefault() && !classMethods.contains(signature)) {
                    methodsWithoutScope.add(method.getName());
                }
            }
            return true;
        } catch (ClassNotFoundException _) {
            return false;
        }
    }

    /**
     * The methods a class-level interceptor binding applies to: neither static nor private, no constructor and
     * no callback of the life cycle.
     */
    private static boolean isIntercepted(MethodInfo method) {
        return !method.isConstructor() && !method.isStaticInitializer() && !method.isSynthetic()
                && !Modifier.isStatic(method.flags()) && !Modifier.isPrivate(method.flags())
                && !isLifecycleCallback(method);
    }

    private static Set<String> methodLevelScopes(MethodInfo method) {
        AnnotationInstance methodLevel = method.declaredAnnotation(BEARER_AUTH);
        return methodLevel == null ? Set.of() : requiredScopes(methodLevel);
    }

    private static Set<String> classLevelScopes(ClassInfo beanClass) {
        AnnotationInstance classLevel = beanClass.declaredAnnotation(BEARER_AUTH);
        return classLevel == null ? Set.of() : requiredScopes(classLevel);
    }

    /**
     * A qualifier on a field or on a parameter the container fills in asks for a bean; one on a producer
     * declares it, and one on a parameter of a method the application calls asks for nothing.
     */
    private static boolean isInjectionPoint(AnnotationTarget target) {
        return switch (target.kind()) {
            case FIELD -> target.asField().declaredAnnotation(PRODUCES) == null;
            case METHOD_PARAMETER -> isCalledByContainer(target.asMethodParameter().method());
            default -> false;
        };
    }

    /**
     * A constructor, an initializer method, a producer method, and a method with an observed or a disposed
     * parameter. A constructor counts without {@code @Inject}, as ArC injects the only one of a bean class. A
     * method with a result and an annotation of its own other than {@code @BearerAuth} counts as well: ArC
     * makes a producer of one that carries a scope, a qualifier or a stereotype and no {@code @Produces},
     * which the index does not show, and what such an annotation is cannot be read for every one.
     */
    private static boolean isCalledByContainer(MethodInfo method) {
        return method.isConstructor() || method.hasDeclaredAnnotation(INJECT)
                || CONTAINER_CALLED.stream().anyMatch(method::hasAnnotation) || mayBeProducerWithoutAnnotation(method);
    }

    private static boolean mayBeProducerWithoutAnnotation(MethodInfo method) {
        return method.returnType().kind() != Type.Kind.VOID
                && method.declaredAnnotations().stream().anyMatch(annotation -> !BEARER_AUTH.equals(annotation.name()));
    }

    /**
     * Checks a method-level {@code @BearerAuth} once per bean class that runs the method, merged with that bean
     * class's own class-level {@code @BearerAuth} as {@code BearerTokenInterceptor} merges them.
     * <p>
     * A bean class runs the method when it is the declaring class or a subclass of it that neither it nor a
     * class between it and the declaring class overrides; interfaces, abstract classes, classes declaring
     * {@code @Vetoed} and classes in a {@code @Vetoed} package are no bean classes. When no such bean class is in the index, the method's own scopes are
     * checked alone. A bean class whose class-level annotation is refused on its own is already reported at
     * that class, so for it only the method's own scopes are checked: a bad class-level scope is never reported
     * as the method's.
     */
    private static void checkMethodLevel(IndexView index, MethodInfo method, Set<String> methodScopes,
            Set<String> violations) {
        List<ClassInfo> beanClasses = beanClassesRunning(index, method);
        boolean checkedAlone = beanClasses.isEmpty();
        for (ClassInfo beanClass : beanClasses) {
            AnnotationInstance classLevel = beanClass.declaredAnnotation(BEARER_AUTH);
            Set<String> classScopes = classLevel == null ? Set.of() : requiredScopes(classLevel);
            if (classScopes.isEmpty() || refusal(classScopes).isPresent()) {
                checkedAlone = true;
                continue;
            }
            Set<String> union = new TreeSet<>(methodScopes);
            union.addAll(classScopes);
            refusal(union).ifPresent(reason -> violations.add(BEARER_AUTH_ON + describe(method)
                    + " together with the class-level @BearerAuth of bean class " + beanClass.name()
                    + " requires scopes that an insufficient_scope challenge cannot carry: " + reason));
        }
        if (checkedAlone) {
            refusal(methodScopes).ifPresent(reason -> violations.add(declaresMessage("@BearerAuth", method,
                    reason)));
        }
    }

    /**
     * Lists the bean classes in the index that run the method: the declaring class and every subclass that
     * inherits the method unchanged, each only when it is a bean class candidate. An interface, an abstract
     * class, a class declaring {@code @Vetoed} and a class in a package whose {@code package-info} declares
     * {@code @Vetoed} are no bean classes, whether it declares the method or inherits it.
     *
     * @return the bean classes running the method, empty when there is none in the index
     */
    private static List<ClassInfo> beanClassesRunning(IndexView index, MethodInfo method) {
        ClassInfo declaringClass = method.declaringClass();
        List<ClassInfo> beanClasses = new ArrayList<>();
        if (isBeanClassCandidate(index, declaringClass)) {
            beanClasses.add(declaringClass);
        }
        if (declaringClass.isInterface()) {
            return beanClasses;
        }
        for (ClassInfo subclass : index.getAllKnownSubclasses(declaringClass.name())) {
            if (isBeanClassCandidate(index, subclass) && inheritsUnchanged(index, subclass, method)) {
                beanClasses.add(subclass);
            }
        }
        return beanClasses;
    }

    /**
     * A bean class candidate is a concrete class that is not vetoed: interfaces, abstract classes, classes
     * declaring {@code @Vetoed} and classes in a {@code @Vetoed} package are no bean classes.
     * <p>
     * The package veto is read from the {@code @Vetoed} annotation of the class {@code {package}.package-info} in
     * the scanned index, which in the build step is the composite {@link #scannedIndex} builds from the
     * bean-archive and the combined index, so a {@code package-info} from either of the two vetoes the class. A
     * package without a {@code package-info} in the index is not vetoed, and neither is a subpackage of a vetoed
     * package: CDI applies a package-level {@code @Vetoed} to that package alone.
     * <p>
     * ArC was shown to agree in three cases. For a {@code package-info} in the application root it registers no
     * bean for the class of that package ({@code BearerScopeValidationVetoedPackageBootTest}). For a
     * {@code package-info} in a dependency archive that also holds the class it registers no bean for the class
     * ({@code BearerScopeValidationDependencyVetoedPackageBootTest}). For a class in a subpackage of a vetoed
     * package it registers the class ({@code BearerScopeValidationDependencyVetoedPackageBootTest}). A
     * {@code package-info} indexed only in the combined index while its classes sit in a bean archive was not
     * shown.
     * <p>
     * Public for {@link BearerAuthEnforcement}, which another class loader may hold in development mode.
     *
     * @param index     the index the package annotation is read from
     * @param classInfo the class to judge
     * @return whether ArC may register a bean for the class
     */
    public static boolean isBeanClassCandidate(IndexView index, ClassInfo classInfo) {
        return !classInfo.isInterface() && !Modifier.isAbstract(classInfo.flags())
                && classInfo.declaredAnnotation(VETOED) == null && !inVetoedPackage(index, classInfo);
    }

    private static boolean inVetoedPackage(IndexView index, ClassInfo classInfo) {
        String packageName = classInfo.name().packagePrefix();
        if (packageName == null) {
            return false;
        }
        ClassInfo packageInfo = index.getClassByName(DotName.createSimple(packageName + PACKAGE_INFO));
        return packageInfo != null && packageInfo.declaredAnnotation(VETOED) != null;
    }

    private static boolean inheritsUnchanged(IndexView index, ClassInfo subclass, MethodInfo method) {
        DotName declaringClass = method.declaringClass().name();
        ClassInfo current = subclass;
        while (current != null && !current.name().equals(declaringClass)) {
            if (current.method(method.name(), method.parameterTypes()) != null) {
                return false;
            }
            DotName superName = current.superName();
            current = superName == null ? null : index.getClassByName(superName);
        }
        return current != null;
    }

    private static Set<String> requiredScopes(AnnotationInstance annotation) {
        AnnotationValue value = annotation.value(REQUIRED_SCOPES);
        return value == null ? Set.of() : new TreeSet<>(Arrays.asList(value.asStringArray()));
    }

    private static String declaresMessage(String annotation, AnnotationTarget target, String reason) {
        return annotation + " on " + describe(target)
                + " declares requiredScopes that an insufficient_scope challenge cannot carry: " + reason;
    }

    /**
     * Builds the challenge the producer sends for the given scopes, through
     * {@link BearerTokenResponseFactory#insufficientScopeChallenge}, so the length bound is checked on the
     * value that carries the realm and the {@code error_description} as well.
     *
     * @return the reason the challenge is refused, or empty when it builds
     */
    private static Optional<String> refusal(Set<String> scopes) {
        try {
            BearerTokenResponseFactory.insufficientScopeChallenge(scopes);
            return Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.of(reason(scopes, e));
        }
    }

    private static String reason(Set<String> scopes, IllegalArgumentException refusal) {
        for (String scope : scopes) {
            try {
                BearerChallenge.insufficientScope().scope(scope);
            } catch (IllegalArgumentException e) {
                return "the scope name '" + ErrorTextSanitizer.sanitize(scope)
                        + "' is not an RFC 6749 section 3.3 scope-token";
            }
        }
        return refusal.getMessage();
    }

    private static String describe(AnnotationTarget target) {
        return switch (target.kind()) {
            case CLASS -> "class " + target.asClass().name();
            case METHOD -> "method " + methodName(target.asMethod());
            case FIELD -> "field " + target.asField().declaringClass().name() + "#" + target.asField().name();
            case METHOD_PARAMETER -> {
                MethodParameterInfo parameter = target.asMethodParameter();
                yield "parameter " + parameter.position() + " of method " + methodName(parameter.method());
            }
            default -> target.toString();
        };
    }

    private static String methodName(MethodInfo method) {
        return method.declaringClass().name() + "#" + method.name();
    }

    /**
     * Create DevUI card page for JWT validation monitoring and debugging.
     *
     * @return A {@link CardPageBuildItem} for the JWT DevUI card
     */
    @BuildStep(onlyIf = IsDevelopment.class)
    public CardPageBuildItem createJwtDevUICard() {
        CardPageBuildItem cardPageBuildItem = new CardPageBuildItem();

        // Status & Config page (merged view of validation status, JWKS endpoints, and configuration)
        cardPageBuildItem.addPage(Page.webComponentPageBuilder()
                .icon("font-awesome-solid:shield-halved")
                .title("Status & Config")
                .componentLink("qwc-jwt-status-config.js"));

        // Token Debugging Tools page
        cardPageBuildItem.addPage(Page.webComponentPageBuilder()
                .icon("font-awesome-solid:bug")
                .title("Token Debugger")
                .componentLink("qwc-jwt-debugger.js"));

        return cardPageBuildItem;
    }

    /**
     * Register JSON-RPC providers for DevUI runtime data access.
     *
     * @return A {@link JsonRPCProvidersBuildItem} for JWT DevUI JSON-RPC methods
     */
    @BuildStep(onlyIf = IsDevelopment.class)
    public JsonRPCProvidersBuildItem createJwtDevUIJsonRPCService() {
        return new JsonRPCProvidersBuildItem("TokenSheriffDevUI", TokenSheriffDevUIRuntimeService.class);
    }

}
