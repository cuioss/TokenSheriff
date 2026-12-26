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
 * MicroProfile Config surface of the Token-Sheriff BFF extension ({@code BFF-8}).
 * <p>
 * {@link de.cuioss.sheriff.token.bff.quarkus.config.BffRuntimeConfig} declares the keys,
 * {@link de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper} checks them at the start of the
 * application and maps them to the immutable
 * {@link de.cuioss.sheriff.token.bff.quarkus.config.BffSettings}. The values are read directly through
 * MicroProfile {@code Config}, not through a {@code @ConfigMapping} interface, so the surface stays
 * native-image-safe and an application that has the extension on its class path and sets none of its keys
 * starts as it did without it, as does one that sets only {@code sheriff.bff.enabled=false}. Any other key
 * that is set while the extension is switched off fails the start, like every other key whose feature is
 * absent.
 * <p>
 * All keys are prefixed with {@code sheriff.bff}. Two classes concern the issuer entry of the login, which the
 * validation extension reads ({@code BFF-12}):
 * {@link de.cuioss.sheriff.token.bff.quarkus.config.LoginIssuerAudienceDefault} gives it its ID-token
 * audience, and {@code LoginIssuerAudience} refuses the client id as an audience of access tokens.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.bff.quarkus.config;

import org.jspecify.annotations.NullMarked;
