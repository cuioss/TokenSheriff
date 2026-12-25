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
package de.cuioss.sheriff.token.client.pending;

import de.cuioss.sheriff.token.client.flow.FlowContext;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * A bounded store for unfinished logins, bound to the browser that started them ({@code CLIENT-37}).
 * <p>
 * When an application starts an interactive login it stores the request's {@link FlowContext} with
 * {@link #put(String, String, FlowContext)} and receives an opaque reference, which it carries through
 * the redirect (for example in a cookie). When the authorization callback returns, it hands the
 * reference back with {@link #take(String, String)} and receives the context exactly once.
 * <p>
 * <strong>Browser binding.</strong> Every record is bound to the browser that started the login: the
 * application passes a binding value to {@code put} and must present the same value to {@code take}.
 * The application derives that value from a cookie the browser sends on the callback request. For
 * {@code response_mode=query}, a top-level {@code GET}, a {@code SameSite=Lax} cookie suffices; for
 * {@code form_post}, the engine default, the callback is a cross-site {@code POST}, so the cookie must
 * be {@code SameSite=None; Secure}; a cookie that carries the reference needs the same setting, or
 * {@code take} receives no reference. A wrong value is refused and does not consume the record, so a
 * party that learned a reference can neither complete nor, through {@code take}, burn another browser's
 * login. The {@code state} check alone does not give that binding.
 * <p>
 * <strong>A callback consumes the login before its {@code state} is checked.</strong> The store knows no
 * {@code state}: the engine compares it with the context {@code take} has handed out, and the login is gone by
 * then. The browser sends its cookies with a cross-site request to the callback too, under the {@code SameSite}
 * settings above. A page of another site that sends the browser there with an invented {@code state} while a login
 * is in progress therefore ends that login: it completes nothing, and the user starts again.
 * <p>
 * <strong>The binding value is a secret.</strong> The store cannot judge the value it is given, so the
 * binding is only as strong as that value: generate it from a {@link java.security.SecureRandom} for
 * the starting browser, never derive it from something another party knows or can guess (a client
 * address, a user agent, the reference itself), and keep it in a cookie marked {@code HttpOnly} and
 * {@code Secure}, preferably with the {@code __Host-} name prefix so that a sibling host cannot plant
 * it.
 * <p>
 * <strong>Bounds.</strong> The store is bounded per source key and in total. A source at its bound
 * loses its own oldest entry, also when the store is full; at the total bound a new start of a source
 * below its own bound is refused with {@link PendingAuthorizationStoreSaturatedException} and the logins
 * already started are kept. Expired entries are purged before a bound applies.
 * <p>
 * <strong>The source key must not be the client's to choose.</strong> The per-source bound holds only
 * against a key a client cannot change at will, for example its address as a trusted proxy reports it.
 * An IPv6 client is commonly assigned a whole {@code /64} and can send from any address in it, so for
 * IPv6 the key is that prefix, not the full address. A key taken from something the client can drop or
 * replace, such as a pre-session cookie, gives every request a new source, so one client can fill the
 * store up to the total bound.
 * <p>
 * The store handles no cookie, HTTP or session type: the source key and the binding value are opaque
 * strings the application derives.
 * Implementations are thread-safe.
 *
 * @since 1.0
 */
public interface PendingAuthorizationStore {

    /**
     * Stores the context of a started login.
     *
     * @param sourceKey the opaque key of the source the login came from; must not be {@code null} or
     *                  blank
     * @param binding   the opaque value binding the record to the starting browser; must not be
     *                  {@code null} or blank
     * @param context   the flow context of the authorization request; must not be {@code null}
     * @return the opaque, URL-safe reference of the stored record
     * @throws NullPointerException                        if an argument is {@code null}
     * @throws IllegalArgumentException                    if {@code sourceKey} or {@code binding} is
     *                                                     blank
     * @throws PendingAuthorizationStoreSaturatedException if the store is at its total bound and the
     *                                                     source is below its own bound; every stored
     *                                                     record is kept. A source at its own bound is
     *                                                     not refused: its oldest record is replaced
     */
    String put(String sourceKey, String binding, FlowContext context);

    /**
     * Takes the context of a pending login, at most once.
     * <p>
     * The take is atomic: when several callers present the same reference and the matching binding,
     * exactly one receives the context. A wrong, blank or missing binding yields nothing and leaves the
     * record in place. The record is consumed whatever the caller finds afterwards, a {@code state} that does not
     * match the context included.
     *
     * @param reference the reference {@link #put(String, String, FlowContext)} returned
     * @param binding   the binding value presented by the browser on the callback
     * @return the stored context; empty for an unknown, expired or already taken reference, and for a
     *         binding that does not match
     */
    Optional<FlowContext> take(@Nullable String reference, @Nullable String binding);

    /**
     * Frees the place of a start whose authorization request failed, for example a refused pushed
     * authorization request.
     * <p>
     * No binding is checked: whoever can call this with a reference removes that record. Pass only a
     * reference the application itself obtained from {@code put} while starting the login, never one
     * read from a request.
     *
     * @param reference the reference {@link #put(String, String, FlowContext)} returned
     * @return {@code true} if a record was removed; {@code false} if the reference was unknown or
     *         already taken or released
     */
    boolean release(@Nullable String reference);
}
