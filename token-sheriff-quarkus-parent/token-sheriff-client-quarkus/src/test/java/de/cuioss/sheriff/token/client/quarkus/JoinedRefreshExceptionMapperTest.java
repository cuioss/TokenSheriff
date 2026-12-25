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
package de.cuioss.sheriff.token.client.quarkus;

import de.cuioss.sheriff.token.client.flow.JoinedRefreshException;
import de.cuioss.sheriff.token.commons.error.TransportException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * Pins by which failure a joined refresh is answered.
 */
@DisplayName("JoinedRefreshExceptionMapper answers as for the failure that was joined")
class JoinedRefreshExceptionMapperTest {

    @Test
    @DisplayName("Should answer by the cause when the engine raised it")
    void shouldAnswerByTheCause() {
        var unreachable = new TransportException("token endpoint unreachable");

        assertSame(unreachable, JoinedRefreshExceptionMapper.rendered(new JoinedRefreshException(unreachable)));
    }

    @Test
    @DisplayName("Should answer by the exception itself for a foreign cause")
    void shouldAnswerByItselfForAForeignCause() {
        var joined = new JoinedRefreshException(new IllegalStateException("store closed"));

        assertSame(joined, JoinedRefreshExceptionMapper.rendered(joined));
    }
}
