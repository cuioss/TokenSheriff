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
package de.cuioss.sheriff.token.integration.bff;

import de.cuioss.sheriff.token.session.SessionEndCause;
import de.cuioss.sheriff.token.session.SessionEndedEvent;
import de.cuioss.sheriff.token.session.SessionEndedListener;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The application's {@link SessionEndedListener} ({@code SESSION-7}): the place where an application
 * closes what it holds for a session that ended, such as a long-lived connection. This one counts the
 * ended sessions by their cause, for the integration tests to read.
 * <p>
 * The listener is called on the thread that ended the session and returns at once.
 *
 * @since 1.0
 */
// tag::session-ended-listener[]
@ApplicationScoped
public class BffSessionEndRecorder implements SessionEndedListener {

    private final Map<SessionEndCause, AtomicInteger> ended = new ConcurrentHashMap<>();

    @Override
    public void sessionEnded(SessionEndedEvent event) {
        ended.computeIfAbsent(event.cause(), _ -> new AtomicInteger()).incrementAndGet();
    }

    // end::session-ended-listener[]

    /** @return how many sessions ended so far, by the name of their cause */
    public Map<String, Integer> counts() {
        Map<String, Integer> counts = new TreeMap<>();
        ended.forEach((cause, count) -> counts.put(cause.name(), count.get()));
        return counts;
    }
}
