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
package de.cuioss.sheriff.token.bff.quarkus;

import io.quarkus.vertx.http.runtime.CurrentVertxRequest;
import io.vertx.ext.web.RoutingContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Which answers of a REST stack {@link BffChallengeFilter} leaves alone. That it completes a challenge is shown
 * on both stacks by the boot tests of the deployment module.
 */
@DisplayName("Challenge filter")
class BffChallengeFilterTest {

    private final List<Object> entities = new ArrayList<>();

    private ContainerResponseContext response(int status, boolean hasEntity) {
        return proxy(ContainerResponseContext.class, (method, arguments) -> switch (method) {
            case "getStatus" -> status;
            case "hasEntity" -> hasEntity;
            case "setEntity" -> {
                entities.add(arguments[0]);
                yield null;
            }
            default -> throw new UnsupportedOperationException(method);
        });
    }

    private static RoutingContext contextWith(BffResponse challenge) {
        return proxy(RoutingContext.class, (method, _) -> {
            assertEquals("get", method);
            return challenge;
        });
    }

    private static CurrentVertxRequest current(RoutingContext context) {
        CurrentVertxRequest current = new CurrentVertxRequest();
        current.setCurrent(context);
        return current;
    }

    private interface Call {
        Object answer(String method, Object[] arguments);
    }

    private static <T> T proxy(Class<T> type, Call call) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type},
                (_, method, arguments) -> call.answer(method.getName(), arguments)));
    }

    @Test
    @DisplayName("adds the document to an empty answer of the challenge's status")
    void shouldCompleteChallenge() {
        BffResponse challenge = BffProblem.noSession("/auth/login").build();

        new BffChallengeFilter(current(contextWith(challenge))).filter(null, response(401, false));

        assertEquals(List.of(challenge.body()), entities);
    }

    @Test
    @DisplayName("leaves an answer with a body, of another status, without a challenge or outside a request alone")
    void shouldLeaveOtherAnswersAlone() {
        BffResponse challenge = BffProblem.noSession("/auth/login").build();
        BffResponse redirect = BffResponse.status(302).build();

        new BffChallengeFilter(current(contextWith(challenge))).filter(null, response(401, true));
        new BffChallengeFilter(current(contextWith(challenge))).filter(null, response(403, false));
        new BffChallengeFilter(current(contextWith(redirect))).filter(null, response(302, false));
        new BffChallengeFilter(current(contextWith(null))).filter(null, response(401, false));
        new BffChallengeFilter(new CurrentVertxRequest() {
            @Override
            public RoutingContext getCurrent() {
                return null;
            }
        }).filter(null, response(401, false));

        assertEquals(List.of(), entities);
    }
}
