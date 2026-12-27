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
import io.quarkus.arc.Arc;
import io.quarkus.arc.Unremovable;
import io.quarkus.test.QuarkusExtensionTest;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.Priority;
import jakarta.enterprise.context.ContextNotActiveException;
import jakarta.inject.Singleton;
import jakarta.interceptor.AroundInvoke;
import jakarta.interceptor.Interceptor;
import jakarta.interceptor.InvocationContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.function.Executable;

import java.util.Iterator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Which methods of a bean class ArC runs the interceptor of a class-level {@code @BearerAuth} for. The list of
 * places that take a bearer token without a required scope
 * ({@link TokenSheriffProcessor#findBearerEndpointsWithoutScope}) follows what is shown here.
 * <p>
 * A second interceptor of the same binding runs first and records the method; the interceptor of the
 * extension then fails, since the test sends no request.
 */
@Tag("quarkus-boot")
@DisplayName("The methods a class-level @BearerAuth is intercepted at")
class BearerAuthInterceptionReachBootTest {

    static final List<String> INTERCEPTED = new CopyOnWriteArrayList<>();

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(RecordingInterceptor.class, CallbackBean.class,
                    IterableBean.class, WithDefault.class, DefaultMethodBean.class, BoundDefaultMethodBean.class))
            .withConfigurationResource("application-integration.properties");

    @BeforeEach
    void forget() {
        INTERCEPTED.clear();
    }

    /** What the recording interceptor ran for, as a value of its own: the gate takes a constant for the expected one. */
    private static List<String> intercepted() {
        return List.copyOf(INTERCEPTED);
    }

    /** The interceptor of the extension finds no request to read a token from, after the recording one ran. */
    private static void callRefused(Executable call) {
        assertThrows(ContextNotActiveException.class, call);
    }

    @Test
    @DisplayName("not at a callback of the life cycle, neither when the container calls it nor when a caller does")
    void shouldNotInterceptLifecycleCallback() {
        CallbackBean bean = Arc.container().instance(CallbackBean.class).get();
        List<String> onCreation = List.copyOf(INTERCEPTED);

        bean.init();
        callRefused(bean::business);

        assertAll(
                () -> assertEquals(List.of(), onCreation, "the container called the callback"),
                () -> assertEquals(2, bean.created, "the callback ran twice, once for each caller"),
                () -> assertEquals(List.of("business"), intercepted()));
    }

    @Test
    @DisplayName("at the default method a bean class inherits from an interface of the platform")
    void shouldInterceptPlatformDefaultMethod() {
        IterableBean bean = Arc.container().instance(IterableBean.class).get();

        callRefused(() -> bean.forEach(element -> {
        }));

        assertEquals(List.of("forEach"), intercepted());
    }

    @Test
    @DisplayName("at the default method of an interface that declares the annotation, and not at its neighbour")
    void shouldInterceptAnnotatedDefaultMethod() {
        DefaultMethodBean bean = Arc.container().instance(DefaultMethodBean.class).get();

        String inherited = bean.inherited();
        callRefused(bean::annotated);

        assertAll(
                () -> assertEquals("default", inherited),
                () -> assertEquals(List.of("annotated"), intercepted()));
    }

    @Test
    @DisplayName("at the default method a bean class with the annotation inherits")
    void shouldInterceptInheritedDefaultMethod() {
        BoundDefaultMethodBean bean = Arc.container().instance(BoundDefaultMethodBean.class).get();

        callRefused(bean::inherited);

        assertEquals(List.of("inherited"), intercepted());
    }

    /** Records the method and proceeds to the interceptor of the extension. */
    @BearerAuth
    @Interceptor
    @Priority(1)
    public static class RecordingInterceptor {

        @AroundInvoke
        Object recordCall(InvocationContext context) throws Exception {
            INTERCEPTED.add(context.getMethod().getName());
            return context.proceed();
        }
    }

    // A singleton has no client proxy: the test calls the instance the interceptor is bound to
    @Singleton
    @Unremovable
    @BearerAuth
    public static class CallbackBean {

        int created;

        @PostConstruct
        public void init() {
            created++;
        }

        void business() {
            created++;
        }
    }

    // A singleton has no client proxy: the test calls the instance the interceptor is bound to
    @Singleton
    @Unremovable
    @BearerAuth
    public static class IterableBean implements Iterable<String> {

        @Override
        public Iterator<String> iterator() {
            return List.of("element").iterator();
        }
    }

    public interface WithDefault {

        default String inherited() {
            return "default";
        }

        @BearerAuth
        default String annotated() {
            return "annotated default";
        }
    }

    // A singleton has no client proxy: the test calls the instance the interceptor is bound to
    @Singleton
    @Unremovable
    public static class DefaultMethodBean implements WithDefault {
    }

    // A singleton has no client proxy: the test calls the instance the interceptor is bound to
    @Singleton
    @Unremovable
    @BearerAuth
    public static class BoundDefaultMethodBean implements WithDefault {
    }
}
