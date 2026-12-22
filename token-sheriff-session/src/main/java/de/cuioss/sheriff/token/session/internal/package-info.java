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
 * Session-module-internal implementation types.
 * <p>
 * These types are implementation details of the session layer and are <strong>not API</strong>: they may
 * change in any release without notice, and consumers must use the published seam in
 * {@code de.cuioss.sheriff.token.session} instead. The package holds the per-process session store that
 * backs SESSION-1 to SESSION-3 of {@code doc/session/requirements.adoc} and reports every
 * session it ends, with its cause, through
 * {@link de.cuioss.sheriff.token.session.internal.SessionEndListener} — the one seam the public
 * session-ended event of SESSION-7 is fed from — together with
 * {@link de.cuioss.sheriff.token.session.internal.StepUpTransactionStore}, the bounded, single-use store of
 * the step-up transactions of SESSION-8, and
 * {@link de.cuioss.sheriff.token.session.internal.SessionLogMessages}, the module's structured
 * {@code LogRecord} definitions. See {@code doc/session/architecture.adoc} for the module map.
 *
 * @since 1.0
 */
@NullMarked
package de.cuioss.sheriff.token.session.internal;

import org.jspecify.annotations.NullMarked;
