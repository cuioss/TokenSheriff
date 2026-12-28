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
package de.cuioss.sheriff.token.quarkus.logging;

import de.cuioss.sheriff.token.commons.error.ErrorTextSanitizer;
import de.cuioss.sheriff.token.quarkus.config.AccessLogFilterConfig;
import de.cuioss.sheriff.token.quarkus.config.AccessLogFilterConfigResolver;
import de.cuioss.tools.logging.CuiLogger;
import io.quarkus.runtime.annotations.RegisterForReflection;
import io.vertx.core.http.HttpServerRequest;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.CreationException;
import jakarta.enterprise.inject.Instance;
import jakarta.inject.Inject;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.ext.Provider;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static de.cuioss.sheriff.token.quarkus.TokenSheriffQuarkusLogMessages.INFO;
import static de.cuioss.sheriff.token.quarkus.TokenSheriffQuarkusLogMessages.WARN;

/**
 * Custom HTTP access log filter with configurable status code and path filtering.
 * This filter provides more granular control than Quarkus built-in access logging,
 * allowing filtering by HTTP status codes and URL patterns.
 * <p>
 * Control via enabled flag: {@code cui.http.access-log.filter.enabled=true}
 * <p>
 * Features:
 * <ul>
 *   <li>Uses INFO level logging</li>
 *   <li>Filter by HTTP status code ranges, and include specific status codes</li>
 *   <li>Include and exclude URL path patterns ({@link PathGlob})</li>
 *   <li>Configurable log format</li>
 * </ul>
 * <p>
 * <strong>Values of the caller.</strong> The method, the path, the {@code User-Agent} and the client address
 * are written through {@link ErrorTextSanitizer#sanitize(String)}: a line break or another control character
 * is escaped and an over-long value is cut, so a caller cannot start a second log line or flood the log. The
 * placeholders of the pattern are filled in one pass, so a value that holds the text of a placeholder is
 * written as it is and never expanded.
 * <p>
 * <strong>Client address.</strong> The address is the remote address of the connection as Quarkus reports
 * it. No request header is read for it. Behind a reverse proxy the {@code quarkus.http.proxy.*} settings
 * decide whether Quarkus takes the address from a forwarding header, and from which proxies; the entry then
 * shows that address.
 * <p>
 * <strong>Failures.</strong> The filter never fails a request. Whatever goes wrong while an entry is
 * written is caught here; the first failure is logged at WARN, later ones at DEBUG, and the response keeps
 * its status and its body.
 *
 * @since 1.0
 */
@Provider
@ApplicationScoped
@RegisterForReflection
public class CustomAccessLogFilter implements ContainerRequestFilter, ContainerResponseFilter {

    private static final String REQUEST_START_TIME = "cui.access-log.start-time";
    /** Separator of URI path segments, used to normalize request paths before pattern matching. */
    private static final String PATH_SEPARATOR = "/";
    /** Written for a value the request does not carry. */
    private static final String NO_VALUE = "-";
    private static final CuiLogger LOGGER = new CuiLogger(CustomAccessLogFilter.class);


    private final AccessLogFilterConfig config;
    private final Instance<HttpServerRequest> vertxRequest;
    private final List<PathGlob> includePathPatterns;
    private final List<PathGlob> excludePathPatterns;
    private final boolean disabled;
    private final AtomicBoolean failureReported = new AtomicBoolean();

    @Inject
    public CustomAccessLogFilter(AccessLogFilterConfigResolver configResolver,
            Instance<HttpServerRequest> vertxRequest) {
        this.vertxRequest = vertxRequest;
        this.config = configResolver.resolveConfig();

        // Cache disabled state for performance optimization
        this.disabled = !config.isEnabled();

        // Read the path patterns once at construction time
        this.includePathPatterns = config.getIncludePaths().stream().map(PathGlob::compile).toList();
        this.excludePathPatterns = config.getExcludePaths().stream().map(PathGlob::compile).toList();

        LOGGER.info(INFO.CUSTOM_ACCESS_LOG_FILTER_INITIALIZED, config);
    }

    @Override
    public void filter(ContainerRequestContext requestContext) {
        // Early exit if disabled - performance optimized with cached state
        if (disabled) {
            return;
        }

        // Store request start time for duration calculation
        requestContext.setProperty(REQUEST_START_TIME, Instant.now());
    }

    @Override
    public void filter(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        // Early exit if disabled - performance optimized with cached state
        if (disabled) {
            return;
        }
        try {
            writeEntry(requestContext, responseContext);
            // cui-rewrite:disable InvalidExceptionUsageRecipe
        } catch (RuntimeException e) {
            // The boundary of the filter: an access log must never turn an answer into an error, and the
            // request and response objects of the JAX-RS implementation declare no failure to narrow to.
            if (failureReported.compareAndSet(false, true)) {
                // The exception is not attached: its message may quote the request (CWE-117)
                LOGGER.warn(WARN.ACCESS_LOG_ENTRY_FAILED, e.getClass().getSimpleName());
            }
            LOGGER.debug("Access log entry could not be written: %s", ErrorTextSanitizer.renderCauseChain(e));
        }
    }

    private void writeEntry(ContainerRequestContext requestContext, ContainerResponseContext responseContext) {
        int statusCode = responseContext.getStatus();
        String path = requestContext.getUriInfo().getPath();

        // Check if this request should be logged
        if (!shouldLog(statusCode, path)) {
            return;
        }

        // Calculate request duration
        Instant startTime = (Instant) requestContext.getProperty(REQUEST_START_TIME);
        long duration = startTime != null ?
                Duration.between(startTime, Instant.now()).toMillis() : -1;

        // Format and log the access entry
        String logEntry = formatLogEntry(requestContext, path, statusCode, duration);
        LOGGER.info(INFO.ACCESS_LOG_ENTRY, logEntry);
    }

    /**
     * Determines if a request should be logged based on status code and path.
     */
    private boolean shouldLog(int statusCode, String path) {
        // Check path inclusion/exclusion first (cheaper than status code checks)
        if (!isPathIncluded(path)) {
            return false;
        }

        // Check if status code is in the configured range
        if (statusCode >= config.getMinStatusCode() && statusCode <= config.getMaxStatusCode()) {
            return true;
        }

        // Check if status code is in the explicit include list
        return config.getIncludeStatusCodes().contains(statusCode);
    }

    /**
     * Checks if a path should be included in logging based on include/exclude patterns.
     * Matches against the raw request path string — no filesystem semantics are involved.
     */
    private boolean isPathIncluded(String path) {
        // JAX-RS implementations differ on whether UriInfo.getPath() carries a leading
        // slash; configured patterns conventionally do — normalize before matching
        String normalizedPath = path.startsWith(PATH_SEPARATOR) ? path : PATH_SEPARATOR + path;

        // A path beyond the length a pattern is matched over is always logged: matched by its first
        // characters alone, a caller could give it the ending of an excluded pattern there
        if (normalizedPath.length() > PathGlob.MAX_PATH_LENGTH) {
            return true;
        }

        // Check exclude patterns first (take precedence)
        if (excludePathPatterns.stream().anyMatch(pattern -> pattern.matches(normalizedPath))) {
            return false;
        }

        // If no include patterns specified, all paths are included
        return includePathPatterns.isEmpty()
                || includePathPatterns.stream().anyMatch(pattern -> pattern.matches(normalizedPath));
    }

    /**
     * Formats the log entry according to the configured pattern. The values that come from the caller are
     * sanitised, and the pattern is read once from left to right: what a value holds is never read as a
     * placeholder.
     */
    private String formatLogEntry(ContainerRequestContext requestContext, String path, int statusCode,
            long duration) {
        Map<String, String> values = Map.of(
                "method", safe(requestContext.getMethod()),
                "path", safe(path),
                "status", String.valueOf(statusCode),
                "duration", String.valueOf(duration),
                "remoteAddr", safe(resolveVertxRemoteAddress()),
                "userAgent", safe(requestContext.getHeaderString("User-Agent")));
        String pattern = config.getPattern();
        StringBuilder entry = new StringBuilder(pattern.length() + 64);
        int position = 0;
        while (position < pattern.length()) {
            int open = pattern.indexOf('{', position);
            int close = open < 0 ? -1 : pattern.indexOf('}', open);
            String value = close < 0 ? null : values.get(pattern.substring(open + 1, close));
            if (value == null) {
                // No placeholder from here on, or braces that name none: the text is written as it is
                int end = open < 0 || close < 0 ? pattern.length() : open + 1;
                entry.append(pattern, position, end);
                position = end;
            } else {
                entry.append(pattern, position, open).append(value);
                position = close + 1;
            }
        }
        return entry.toString();
    }

    /** A value of the caller as one bounded piece of text without control characters. */
    private static String safe(String value) {
        String sanitized = ErrorTextSanitizer.sanitize(value);
        return sanitized == null || sanitized.isEmpty() ? NO_VALUE : sanitized;
    }

    /**
     * Resolves the remote address of the connection from the Vert.x request. Quarkus has already applied
     * the forwarding headers of a trusted proxy to it ({@code quarkus.http.proxy.*}).
     *
     * @return the remote address host, or {@code null} if unavailable
     */
    private String resolveVertxRemoteAddress() {
        try {
            if (vertxRequest != null && !vertxRequest.isUnsatisfied()) {
                var request = vertxRequest.get();
                if (request != null && request.remoteAddress() != null) {
                    return request.remoteAddress().host();
                }
            }
        } catch (IllegalStateException | CreationException e) {
            LOGGER.debug(e, "Could not resolve Vert.x remote address");
        }
        return null;
    }
}
