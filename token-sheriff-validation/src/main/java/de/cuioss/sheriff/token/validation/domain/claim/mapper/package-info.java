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
 * Provides mappers for converting between JSON and typed claim values.
 * <p>
 * These mappers implement the strategy pattern for claim extraction and conversion, 
 * allowing the library to handle different claim formats and types consistently.
 * They are used by the {@link de.cuioss.sheriff.token.validation.domain.claim.ClaimName} enum
 * to convert JSON claim values to strongly-typed {@link de.cuioss.sheriff.token.validation.domain.claim.ClaimValue} objects.
 * <p>
 * Key components:
 * <ul>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.ClaimMapper} - Base interface for claim mappers</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.IdentityMapper} - Maps a string as it is
 *       and every other value by its {@code toString()}</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.StrictStringMapper} - Accepts a JSON string
 *       only and throws a {@code TokenValidationException} for every other type; the mapper of {@code sub}</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.JsonCollectionMapper} - Maps an array to the
 *       list of its elements as text, without its {@code null} elements, and every other value to a list of
 *       that one value as text</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.StrictStringListMapper} - Accepts a string or an
 *       array of strings only and throws a {@code TokenValidationException} for everything else; the mapper of
 *       {@code aud}</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.OffsetDateTimeMapper} - Maps a NumericDate
 *       (seconds since the epoch) to an OffsetDateTime and throws an {@code IllegalArgumentException} for a
 *       value that is not a number or does not fit a {@code long}</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.ScopeMapper} - Maps a space-delimited
 *       string or an array to the sorted list of the distinct scopes and throws an
 *       {@code IllegalArgumentException} for every other type</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.StringSplitterMapper} - Splits a string by
 *       the configured character and throws an {@code IllegalArgumentException} for a value that is not a
 *       string</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultRolesMapper} - Reads the
 *       string elements of the array {@code realm_access.roles}, whatever claim it is registered for; returns
 *       {@code null} when {@code realm_access} is no object or {@code roles} is no array</li>
 *   <li>{@link de.cuioss.sheriff.token.validation.domain.claim.mapper.KeycloakDefaultGroupsMapper} - Reads the
 *       string elements of the array {@code groups}, whatever claim it is registered for; returns {@code null}
 *       when {@code groups} is no array</li>
 * </ul>
 * <p>
 * The mappers handle various claim formats including:
 * <ul>
 *   <li>Simple string claims (subject, issuer)</li>
 *   <li>Time-based claims in numeric format (expiration, issued-at)</li>
 *   <li>Array-based claims (audiences)</li>
 *   <li>Space-delimited string claims (scopes)</li>
 * </ul>
 * <p>
 * Every mapper of this package returns {@code null} for a claim it finds no value for, and the claim is
 * then treated as absent; none returns an empty or a default value in that case. A value of a type the
 * mapper does not accept is not treated alike by all of them: the two strict mappers throw a
 * {@code TokenValidationException}, {@code OffsetDateTimeMapper}, {@code ScopeMapper} and
 * {@code StringSplitterMapper} throw an {@code IllegalArgumentException}, the two Keycloak mappers return
 * {@code null}, and {@code IdentityMapper} and {@code JsonCollectionMapper} accept every type and turn it
 * into text.
 * <p>
 * This package implements parts of the following requirements:
 * <ul>
 *   <li><a href="../../../../../../../../../../../../doc/validation/requirements.adoc#VALIDATION-2.1">VALIDATION-2.1: Base Token Functionality</a> (claim extraction and validation)</li>
 * </ul>
 * <p>
 * For more details on claim handling, see the
 * <a href="https://github.com/cuioss/TokenSheriff/tree/main/doc/validation/architecture.adoc#token-structure">Token Structure</a>
 * specification.
 * 
 * @author Oliver Wolff
 * @see de.cuioss.sheriff.token.validation.domain.claim.ClaimName
 * @see de.cuioss.sheriff.token.validation.domain.claim.ClaimValue
 */
package de.cuioss.sheriff.token.validation.domain.claim.mapper;