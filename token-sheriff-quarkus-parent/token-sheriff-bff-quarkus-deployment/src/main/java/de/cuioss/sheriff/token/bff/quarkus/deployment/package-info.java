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
 * Build-time (deployment) module of the opt-in Quarkus extension for the backend-for-frontend layer
 * (ADR-0033).
 * <p>
 * {@link de.cuioss.sheriff.token.bff.quarkus.deployment.TokenSheriffBffProcessor} registers the
 * {@code token-sheriff-bff} feature, contributes the extension's beans to the CDI bean archive and registers
 * the extension's own classes for the native image.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.bff.quarkus.deployment;

import org.jspecify.annotations.NullMarked;
