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
/**
 * Client-engine-internal transport and encoding utilities.
 * <p>
 * These types are implementation details of the client engine, not part of its public API:
 * {@link de.cuioss.sheriff.token.client.internal.BackChannelHttp} centralises the shared back-channel
 * egress/SSRF and TLS controls and bounds every response read through the commons
 * {@link de.cuioss.sheriff.token.commons.transport.BoundedBodyHandler};
 * {@link de.cuioss.sheriff.token.client.internal.FormEncoder} handles request encoding, while JSON
 * string escaping lives in {@link de.cuioss.sheriff.token.validation.util.JsonStringEscaper}; and
 * {@link de.cuioss.sheriff.token.client.internal.LogSanitizer} neutralizes externally-sourced values
 * before they are logged (CWE-117). {@link de.cuioss.sheriff.token.client.internal.ChallengeLexer} is the
 * one lexer of {@code WWW-Authenticate} challenges, of the {@code Bearer} and the {@code DPoP} scheme; it
 * lies here so that every package of the engine can read a challenge without depending on the flows.
 * {@link de.cuioss.sheriff.token.client.internal.ClientLogMessages}
 * holds the package's structured {@code LogRecord} definitions.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.client.internal;

import org.jspecify.annotations.NullMarked;
