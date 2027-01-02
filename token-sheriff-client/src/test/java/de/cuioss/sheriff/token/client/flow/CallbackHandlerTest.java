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
package de.cuioss.sheriff.token.client.flow;

import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.test.generator.Generators;
import de.cuioss.test.generator.junit.EnableGeneratorController;
import de.cuioss.test.juli.junit5.EnableTestLogger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests for {@link CallbackHandler}, which carries the {@code state} half of the
 * authorization-code-injection defence ({@code CLIENT-2}): a code is returned for redemption only
 * when the callback echoes the exact {@code state} of the originating {@link FlowContext}. A forged,
 * guessed or absent {@code state} is refused fail-closed. That each flow mints a fresh {@code state}
 * and PKCE verifier, and that another flow's {@code state} is refused, is asserted by
 * {@link CodeInjectionTest}.
 */
@EnableTestLogger
@EnableGeneratorController
@DisplayName("CallbackHandler authorization_code redirect validation (RFC 6749 §4.1.2)")
class CallbackHandlerTest {

    /** The message {@link CallbackHandler} throws on a missing or non-matching {@code state}. */
    private static final String STATE_MISMATCH_MESSAGE =
            "authorization callback 'state' does not match the flow context";

    /** The prefix every message produced by the commons {@code InboundErrorNormalizer} carries. */
    private static final String AS_ERROR_PREFIX = "authorization server returned";

    private final CallbackHandler handler = new CallbackHandler();

    private static FlowContext context() {
        return FlowContext.create("https://rp.example.com/callback");
    }

    private static CallbackParameters success(String code, String state) {
        return new CallbackParameters(code, state, null, null, null);
    }

    @Nested
    @DisplayName("Happy path")
    class HappyPath {

        @Test
        @DisplayName("Should return the authorization code when the state echoes the flow context")
        void shouldReturnCodeOnMatchingState() {
            var context = context();
            String code = Generators.nonBlankStrings().next();
            var parameters = success(code, context.state());

            String result = handler.handle(context, parameters);

            assertEquals(code, result, "the validated authorization code is returned for redemption");
        }
    }

    @Nested
    @DisplayName("Fail-closed")
    class FailClosed {

        @Test
        @DisplayName("Should reject an error callback before any code is trusted")
        void shouldRejectErrorCallback() {
            var context = context();
            var parameters = new CallbackParameters(null, context.state(), "access_denied", "user said no", null);

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @Test
        @DisplayName("Should reject an error callback even when a code is smuggled alongside it")
        void shouldRejectErrorCallbackWithCode() {
            var context = context();
            var parameters = new CallbackParameters(Generators.nonBlankStrings().next(),
                    context.state(), "invalid_request", null, null);

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @Test
        @DisplayName("Should refuse an error callback with a wrong state as a state mismatch, not as an AS error (C-6)")
        void shouldRejectErrorCallbackWithWrongStateAsMismatch() {
            var context = context();
            var parameters = new CallbackParameters(null, Generators.nonBlankStrings().next(),
                    "access_denied", "forged by an attacker", null);

            var thrown = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

            assertAll("forged error callback refused as a state mismatch",
                    () -> assertEquals(STATE_MISMATCH_MESSAGE, thrown.getMessage(),
                            "a wrong state is refused before the error is looked at"),
                    () -> assertFalse(thrown.getMessage().contains(AS_ERROR_PREFIX),
                            "attacker-chosen error text must not be surfaced as an authorization-server error"));
        }

        @Test
        @DisplayName("Should refuse an error callback with a missing state as a state mismatch (C-6)")
        void shouldRejectErrorCallbackWithMissingStateAsMismatch() {
            var context = context();
            var parameters = new CallbackParameters(null, null, "access_denied", "forged by an attacker", null);

            var thrown = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

            assertAll("state-less error callback refused as a state mismatch",
                    () -> assertEquals(STATE_MISMATCH_MESSAGE, thrown.getMessage(),
                            "an absent state counts as a mismatch, also on an error callback"),
                    () -> assertFalse(thrown.getMessage().contains(AS_ERROR_PREFIX),
                            "attacker-chosen error text must not be surfaced as an authorization-server error"));
        }

        @Test
        @DisplayName("Should surface the normalized error for an error callback whose state matches (C-6)")
        void shouldSurfaceNormalizedErrorOnMatchingState() {
            var context = context();
            var parameters = new CallbackParameters(null, context.state(), "access_denied", "user said no", null);

            var thrown = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

            assertAll("bound error callback surfaces the normalized error",
                    () -> assertTrue(thrown.getMessage().contains(AS_ERROR_PREFIX),
                            "a state-bound error callback reaches the commons normalizer"),
                    () -> assertTrue(thrown.getMessage().contains("access_denied"), "the error code is surfaced"),
                    () -> assertTrue(thrown.getMessage().contains("user said no"),
                            "the sanitized error_description is surfaced"));
        }

        @Test
        @DisplayName("Should reject a callback whose state does not match the flow context (CSRF defence)")
        void shouldRejectStateMismatch() {
            var context = context();
            var parameters = success(Generators.nonBlankStrings().next(), Generators.nonBlankStrings().next());

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @Test
        @DisplayName("Should reject a callback with an absent state")
        void shouldRejectAbsentState() {
            var context = context();
            var parameters = success(Generators.nonBlankStrings().next(), null);

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @Test
        @DisplayName("Should reject a state that differs only in length from the expected value")
        void shouldRejectLengthMismatch() {
            var context = context();
            var parameters = success(Generators.nonBlankStrings().next(), context.state() + "x");

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @ParameterizedTest
        @EnumSource(NearMiss.class)
        @DisplayName("Should reject a state that differs in the case of one letter or by a trailing space")
        void shouldRejectNearMissOfState(NearMiss nearMiss) {
            var context = context();
            var parameters = success(Generators.nonBlankStrings().next(), nearMiss.of(context.state()));

            var thrown = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

            assertEquals(STATE_MISMATCH_MESSAGE, thrown.getMessage(), "the state is compared exactly");
        }

        @Test
        @DisplayName("Should reject a matching-state callback that carries no code")
        void shouldRejectMissingCode() {
            var context = context();
            var parameters = success(null, context.state());

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @Test
        @DisplayName("Should reject a matching-state callback whose code is blank")
        void shouldRejectBlankCode() {
            var context = context();
            var parameters = success("   ", context.state());

            assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));
        }

        @Test
        @DisplayName("Should reject null arguments")
        void shouldRejectNullArguments() {
            var context = context();
            var parameters = success(Generators.nonBlankStrings().next(), context.state());

            assertAll("null-guards",
                    () -> assertThrows(NullPointerException.class, () -> handler.handle(null, parameters)),
                    () -> assertThrows(NullPointerException.class, () -> handler.handle(context, null)));
        }
    }

    /**
     * C-7 / TC-5: a {@link FlowContext} is single-use. The first {@code handle} call uses it up,
     * whatever its outcome, so a replayed callback can never be redeemed against the same context.
     */
    @Nested
    @DisplayName("Single use of the flow context (C-7, TC-5)")
    class SingleUse {

        private static final String REUSE_MESSAGE =
                "authorization callback rejected: the flow context has already been used";

        @Test
        @DisplayName("Should refuse a second handle() with the same context after a successful first call")
        void shouldRefuseReuseAfterSuccess() {
            var context = context();
            String code = Generators.nonBlankStrings().next();
            var parameters = success(code, context.state());

            assertEquals(code, handler.handle(context, parameters), "the first call returns the code");
            var thrown = assertThrows(ClientProtocolException.class, () -> handler.handle(context, parameters));

            assertEquals(REUSE_MESSAGE, thrown.getMessage(), "the replayed callback is refused as a reuse");
        }

        @Test
        @DisplayName("Should refuse a correct second callback after a first call rejected for a state mismatch")
        void shouldRefuseReuseAfterRejectedFirstCall() {
            var context = context();
            String code = Generators.nonBlankStrings().next();

            var mismatchedState = success(code, Generators.nonBlankStrings().next());
            var correctState = success(code, context.state());

            var first = assertThrows(ClientProtocolException.class, () -> handler.handle(context, mismatchedState));
            var second = assertThrows(ClientProtocolException.class, () -> handler.handle(context, correctState));

            assertAll("a rejected first call still uses the context up",
                    () -> assertEquals(STATE_MISMATCH_MESSAGE, first.getMessage(), "the first call is a mismatch"),
                    () -> assertEquals(REUSE_MESSAGE, second.getMessage(),
                            "the second call is refused even with the correct state"));
        }

        @Test
        @DisplayName("Should accept each call that brings its own fresh context")
        void shouldAcceptFreshContextPerCall() {
            for (int i = 0; i < 3; i++) {
                var context = context();
                String code = Generators.nonBlankStrings().next();

                assertEquals(code, handler.handle(context, success(code, context.state())),
                        "a fresh context is accepted");
            }
        }

        @Test
        @DisplayName("Should let exactly one of many concurrent handle() calls on one context return the code")
        void shouldAllowExactlyOneConcurrentWinner() throws Exception {
            int threads = 16;
            var context = context();
            String code = Generators.nonBlankStrings().next();
            var parameters = success(code, context.state());
            var start = new CountDownLatch(1);
            var winners = new AtomicInteger();
            var reuseRefusals = new AtomicInteger();
            ExecutorService executor = Executors.newFixedThreadPool(threads);
            try {
                List<Future<?>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(executor.submit(() -> {
                        start.await();
                        try {
                            if (code.equals(handler.handle(context, parameters))) {
                                winners.incrementAndGet();
                            }
                        } catch (ClientProtocolException e) {
                            if (REUSE_MESSAGE.equals(e.getMessage())) {
                                reuseRefusals.incrementAndGet();
                            }
                        }
                        return null;
                    }));
                }
                start.countDown();
                for (Future<?> future : futures) {
                    future.get(10, TimeUnit.SECONDS);
                }
            } finally {
                executor.shutdownNow();
            }

            assertAll("single concurrent winner",
                    () -> assertEquals(1, winners.get(), "exactly one call returns the code"),
                    () -> assertEquals(threads - 1, reuseRefusals.get(), "every other call is refused as a reuse"));
        }
    }

    /**
     * H8: the callback parameters carry the authorization {@code code} and the anti-CSRF {@code state};
     * a stray {@code toString()} must never leak either. The secret-bearing fields are asserted absent
     * and the non-secret diagnostics fields asserted present.
     */
    @Nested
    @DisplayName("Secret redaction in toString() (H8)")
    class SecretRedaction {

        @Test
        @DisplayName("Should redact the authorization code and CSRF state in CallbackParameters.toString()")
        void shouldRedactCodeAndState() {
            String code = Generators.letterStrings(20, 40).next();
            String state = Generators.letterStrings(20, 40).next();
            var parameters = new CallbackParameters(code, state, "access_denied", "user said no",
                    "https://issuer.example.com");

            String rendered = parameters.toString();

            assertAll("redacted CallbackParameters rendering",
                    () -> assertFalse(rendered.contains(code),
                            "the authorization code must not appear in toString()"),
                    () -> assertFalse(rendered.contains(state), "the CSRF state must not appear in toString()"),
                    () -> assertTrue(rendered.contains("<redacted>"), "the secret-carrying fields are redacted"),
                    () -> assertTrue(rendered.contains("access_denied"),
                            "the non-secret error is shown for diagnostics"),
                    () -> assertTrue(rendered.contains("https://issuer.example.com"),
                            "the non-secret issuer is shown for diagnostics"));
        }

        @Test
        @DisplayName("Should render absent code and state as null rather than a redacted marker")
        void shouldRenderAbsentSecretsAsNull() {
            var parameters = new CallbackParameters(null, null, "server_error", null, null);

            String rendered = parameters.toString();

            assertAll("absent optional secrets",
                    () -> assertTrue(rendered.contains("code=null"), "an absent code reads as null"),
                    () -> assertTrue(rendered.contains("state=null"), "an absent state reads as null"));
        }
    }

    /**
     * M8 / L18: browser-controlled callback input reaches an exception message on the fail-closed path.
     * That message must be neutralized against CRLF log-forging (M8) and bounded in length so an
     * attacker cannot flood the log with an arbitrarily long value (L18).
     */
    @Nested
    @DisplayName("External-input sanitization in exception messages (M8, L18)")
    class ExternalInputSanitization {

        @Test
        @DisplayName("Should escape CR/LF in the error-callback exception message to prevent log forging")
        void shouldEscapeCrlfInErrorMessage() {
            var context = context();
            var parameters = new CallbackParameters(null, context.state(),
                    "access_denied\r\nWARN forged log line", "desc", null);

            var thrown = assertThrows(ClientProtocolException.class,
                    () -> handler.handle(context, parameters));

            assertAll("sanitized exception message",
                    () -> assertFalse(thrown.getMessage().contains("\n"),
                            "no raw newline survives to forge a log line"),
                    () -> assertFalse(thrown.getMessage().contains("\r"),
                            "no raw carriage return survives to forge a log line"),
                    () -> assertTrue(thrown.getMessage().contains("\\r\\n"),
                            "CR/LF are escaped, preserving the investigative content"));
        }

        @Test
        @DisplayName("Should route both error and error_description through the commons normalizer (COMMONS-12)")
        void shouldSurfaceSanitizedErrorDescription() {
            var context = context();
            // The previous inline rejection dropped error_description entirely; the normalizer now
            // surfaces it — sanitized — so both directions share one contract.
            var parameters = new CallbackParameters(null, context.state(),
                    "access_denied", "the resource owner denied\r\nWARN forged the request", null);

            var thrown = assertThrows(ClientProtocolException.class,
                    () -> handler.handle(context, parameters));

            assertAll("normalized error callback",
                    () -> assertTrue(thrown.getMessage().contains("access_denied"),
                            "the error code is surfaced"),
                    () -> assertTrue(thrown.getMessage().contains("the resource owner denied"),
                            "the (sanitized) error_description is now surfaced, not dropped"),
                    () -> assertFalse(thrown.getMessage().contains("\n"),
                            "no raw newline from the error_description survives"),
                    () -> assertFalse(thrown.getMessage().contains("\r"),
                            "no raw carriage return from the error_description survives"));
        }

        @Test
        @DisplayName("Should truncate an over-long error value in the exception message to bound log flooding")
        void shouldTruncateOverlongError() {
            var context = context();
            String overlong = "a".repeat(300);
            var parameters = new CallbackParameters(null, context.state(), overlong, null, null);

            var thrown = assertThrows(ClientProtocolException.class,
                    () -> handler.handle(context, parameters));

            assertAll("bounded exception message",
                    () -> assertTrue(thrown.getMessage().contains("...[truncated]"),
                            "an over-long value is marked truncated"),
                    () -> assertFalse(thrown.getMessage().contains(overlong),
                            "the full over-long value is not carried into the message"));
        }
    }
}
