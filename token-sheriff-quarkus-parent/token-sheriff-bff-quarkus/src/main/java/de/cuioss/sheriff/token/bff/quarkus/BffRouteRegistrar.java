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

import de.cuioss.sheriff.token.bff.quarkus.config.BffConfigMapper;
import de.cuioss.sheriff.token.bff.quarkus.config.BffSettings;
import de.cuioss.sheriff.token.session.ServerSessionBinding;
import io.quarkus.runtime.ShutdownEvent;
import io.vertx.core.Vertx;
import io.vertx.ext.web.Router;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import jakarta.enterprise.inject.Instance;
import org.eclipse.microprofile.config.Config;

import java.util.concurrent.atomic.AtomicLong;

/**
 * Registers the extension's routes on the application's router when {@code sheriff.bff.enabled} is
 * {@code true} ({@code BFF-1}), and does nothing otherwise: an application that has the extension on its
 * class path but does not switch it on gets no route and creates no bean of it.
 * <p>
 * Quarkus fires the router as a CDI event while the HTTP server is set up, before the application serves.
 * The beans are looked up only then, so the settings are mapped — and a configuration that cannot be mapped
 * fails the start — exactly when the extension is switched on.
 * <p>
 * The registrar also schedules the sweep of expired sessions and cancels it when the application stops.
 *
 * @since 1.0
 */
@ApplicationScoped
public class BffRouteRegistrar {

    /** The key that makes the server take a request's address from a trusted proxy's forwarding header. */
    static final String PROXY_ADDRESS_FORWARDING = "quarkus.http.proxy.proxy-address-forwarding";

    private static final long NO_TIMER = -1;

    private final AtomicLong sweepTimer = new AtomicLong(NO_TIMER);
    private final Config config;
    private final Vertx vertx;
    private final Instance<BffSettings> settings;
    private final Instance<BffEndpoints> endpoints;
    private final Instance<ServerSessionBinding> sessionBinding;

    /**
     * @param config         the application's configuration
     * @param vertx          the Vert.x instance of the application
     * @param settings       the extension's settings; resolved only when the extension is switched on
     * @param endpoints      the endpoints; resolved only when the extension is switched on
     * @param sessionBinding the session binding whose expired sessions are swept
     */
    public BffRouteRegistrar(Config config, Vertx vertx, Instance<BffSettings> settings,
            Instance<BffEndpoints> endpoints, Instance<ServerSessionBinding> sessionBinding) {
        this.config = config;
        this.vertx = vertx;
        this.settings = settings;
        this.endpoints = endpoints;
        this.sessionBinding = sessionBinding;
    }

    /**
     * @param router the router of the application
     * @throws IllegalStateException if the extension is switched on and its configuration is invalid
     */
    void registerRoutes(@Observes Router router) {
        if (!BffConfigMapper.isEnabled(config)) {
            return;
        }
        boolean honoursForwarding = config.getOptionalValue(PROXY_ADDRESS_FORWARDING, Boolean.class).orElse(false);
        new BffRoutes(settings.get(), endpoints.get(), honoursForwarding).register(router);
        ServerSessionBinding binding = sessionBinding.get();
        sweepTimer.set(BffRoutes.scheduleSweep(vertx, binding::sweep, BffRoutes.SWEEP_INTERVAL));
    }

    /**
     * Cancels the sweep when the application stops, so that no sweep starts on a binding whose stores are
     * being closed. A sweep that is running completes.
     *
     * @param event the stop of the application
     */
    void cancelSweep(@Observes ShutdownEvent event) {
        long timer = sweepTimer.getAndSet(NO_TIMER);
        if (timer != NO_TIMER) {
            vertx.cancelTimer(timer);
        }
    }

    /** @return the id of the sweep's timer, or {@link #NO_TIMER} */
    long sweepTimer() {
        return sweepTimer.get();
    }

    /** @return whether the sweep is scheduled */
    boolean isSweepScheduled() {
        return sweepTimer.get() != NO_TIMER;
    }
}
