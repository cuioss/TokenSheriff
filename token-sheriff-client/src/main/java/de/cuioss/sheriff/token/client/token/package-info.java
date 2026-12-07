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
 * Token models and validation bridging for the client engine.
 * <p>
 * {@link de.cuioss.sheriff.token.client.token.TokenResponse} is the normalized token-endpoint
 * response (RFC 6749 §5.1). {@link de.cuioss.sheriff.token.client.token.TokenValidationBridge}
 * passes every retrieved access token through the {@code token-sheriff-validation} pipeline
 * ({@code CLIENT-20}), so the client never trusts a token on the strength of a successful HTTP
 * exchange alone.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.client.token;

import org.jspecify.annotations.NullMarked;
