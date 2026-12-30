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

import de.cuioss.sheriff.token.client.flow.StepUpChallengeParser.StepUpChallenge;
import de.cuioss.sheriff.token.commons.error.ClientProtocolException;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimName;
import de.cuioss.sheriff.token.validation.domain.claim.ClaimValue;
import de.cuioss.sheriff.token.validation.domain.token.IdTokenContent;
import org.jspecify.annotations.Nullable;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.InstantSource;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Verifies that an RFC 9470 step-up was actually satisfied ({@code CLIENT-12}, {@code H1} / {@code H2})
 * and, for a session layer, that it was satisfied by the session's own subject ({@code CLIENT-34}).
 * <p>
 * A resource server drives a step-up by challenging for stronger {@code acr_values} and/or a fresher
 * {@code max_age}. Nothing forces the authorization server to honour that challenge, so the client
 * MUST inspect the result itself: the {@code acr} must be one the challenge required, and — when
 * {@code max_age} was requested — the {@code auth_time} must be within it. A step-up the IdP silently
 * ignored is rejected fail-closed rather than treated as a successful elevation, so an unsatisfied
 * challenge can never be mistaken for a satisfied one.
 * <p>
 * <strong>A challenge without a constraint is refused.</strong> A {@link StepUpChallenge} that names neither
 * {@code acr_values} nor {@code max_age} asks for nothing, so every authentication would satisfy it, and a
 * caller that reads a normal return as proof of the elevation would grant a privileged operation without
 * one. Every entry point below therefore refuses it with a {@link ClientProtocolException}. The one
 * exception is internal: for a challenge that names {@code max_age=0} alone, the entry points that take the
 * start of the step-up pass on a challenge without a constraint of their own making, so that an override of
 * the forms without a start is still called; that instance, and no other, passes the two forms without a
 * start, and it passes nothing else. The forms that take the start and
 * {@link #verifyStoredSession(StepUpChallenge, String, Instant)} refuse every challenge without a
 * constraint, that instance included: an override receives the instance and can keep it, and on a form
 * that takes the start it would select the path that checks no {@code auth_time}. The verifier hands the
 * instance to overrides of the forms without a start and to nothing else, and an override passes it on
 * unchanged, to {@code super} only: an override that rebuilds the challenge before it calls {@code super}
 * hands on another instance, which is refused, so a step-up for {@code max_age=0} alone then fails closed.
 * <p>
 * The verifier has these entry points:
 * <ul>
 *   <li>{@link #verify(StepUpChallenge, IdTokenContent)} checks the {@code acr} / {@code auth_time} of
 *       the ID token returned by the elevated {@code authorization_code} exchange.</li>
 *   <li>{@link #verify(StepUpChallenge, IdTokenContent, String, String)} first binds that ID token to
 *       the session it elevates — its {@code iss} must equal the expected issuer and its {@code sub} the
 *       expected subject, otherwise a {@link StepUpSubjectMismatchException} is raised — and then applies
 *       the two-argument checks, so a step-up completed by a different user can never elevate the
 *       session ({@code CLIENT-34}).</li>
 *   <li>{@link #verify(StepUpChallenge, IdTokenContent, Instant)} and
 *       {@link #verify(StepUpChallenge, IdTokenContent, String, String, Instant)} are the same two checks
 *       for a caller that knows when the step-up started, which a {@code max_age} of {@code 0} is
 *       measured from.</li>
 *   <li>{@link #verifyStoredSession(StepUpChallenge, String, Instant)} checks an {@code acr} and
 *       {@code auth_time} a session layer has already stored against a new challenge, with the same
 *       fail-closed rules as the ID-token path, so a session that already satisfies the challenge need
 *       not be stepped up again ({@code CLIENT-34}).</li>
 * </ul>
 * <p>
 * The {@code auth_time} freshness check reads the current time from an injectable
 * {@link InstantSource} and may tolerate a clock-skew allowance between the client and the
 * authorization server. The skew only ever <em>widens</em> the {@code max_age} boundary, and only
 * when a caller opts in: the default ({@link #StepUpResultVerifier()}) uses the system clock and a
 * zero skew, so nothing it rejects is accepted by default.
 * <p>
 * <strong>What {@code max_age} is measured against.</strong> The age of the authentication is the time
 * of the check minus {@code auth_time}: the completion of a step-up, or the moment a stored session is
 * checked. A {@code max_age} of {@code 0} asks for a new authentication, and no completion is reached in
 * the second of its {@code auth_time}: measured as an age, a new authentication is stale as soon as it
 * is a second old. The entry points that take the start of the step-up therefore measure a
 * {@code max_age} of {@code 0} against that start: the authentication is fresh when its
 * {@code auth_time} is not older than the start, less the clock-skew allowance. The verifier's clock is
 * not read for it. A {@code max_age} above {@code 0} is an age on every entry point.
 *
 * @since 1.0
 * @author Oliver Wolff
 * @see <a href="https://datatracker.ietf.org/doc/html/rfc9470">RFC 9470 - OAuth 2.0 Step Up Authentication Challenge</a>
 * @see <a href="https://openid.net/specs/openid-connect-core-1_0.html#IDToken">OIDC Core - acr / auth_time</a>
 */
public class StepUpResultVerifier {

    private static final String CLAIM_ACR = "acr";
    private static final String CLAIM_AUTH_TIME = "auth_time";

    /** The decimal digits of {@link Long#MAX_VALUE}: a NumericDate with more integer digits is out of range. */
    private static final int MAX_EPOCH_SECOND_DIGITS = 19;

    private static final String CHALLENGE_NOT_NULL_MESSAGE = "challenge must not be null";
    private static final String NO_CONSTRAINT_MESSAGE =
            "step-up challenge names neither 'acr_values' nor 'max_age'; there is nothing to verify";

    /**
     * What is left of a challenge that named {@code max_age=0} alone once the {@code max_age} is measured
     * against the start of the step-up. The two forms without a start accept this instance, compared by
     * identity, and refuse every other challenge without a constraint. The forms that take the start
     * and the stored-session check refuse this instance as well: an override can keep it, and no
     * {@code auth_time} would be checked for it there. The instance is handed only to overrides of the
     * forms without a start, which pass it on unchanged; an override that rebuilds the challenge before
     * it calls {@code super} hands on an equal copy, and that copy is refused (fail closed).
     */
    private static final StepUpChallenge NEW_AUTHENTICATION_ONLY = new StepUpChallenge(null, null);

    private static final String ID_TOKEN_NOT_NULL_MESSAGE = "idToken must not be null";
    private static final String EXPECTED_ISSUER_NOT_NULL_MESSAGE = "expectedIssuer must not be null";
    private static final String EXPECTED_SUBJECT_NOT_NULL_MESSAGE = "expectedSubject must not be null";
    private static final String STEP_UP_STARTED_AT_NOT_NULL_MESSAGE = "stepUpStartedAt must not be null";

    private static final String ID_TOKEN_MISSING_ACR_MESSAGE =
            "step-up ID token carries no 'acr' claim; the required step-up was not satisfied";
    private static final String ID_TOKEN_MISSING_AUTH_TIME_MESSAGE =
            "step-up ID token carries no 'auth_time' claim; freshness cannot be verified";
    private static final String STORED_SESSION_MISSING_ACR_MESSAGE =
            "stored session carries no 'acr'; the required step-up is not satisfied";
    private static final String STORED_SESSION_MISSING_AUTH_TIME_MESSAGE =
            "stored session carries no 'auth_time'; freshness cannot be verified";
    private static final String ISSUER_MISMATCH_MESSAGE =
            "step-up ID token was not issued by the expected issuer";
    private static final String SUBJECT_MISMATCH_MESSAGE =
            "step-up ID token does not name the subject the session is bound to";

    private final InstantSource clock;
    private final Duration allowedClockSkew;

    /**
     * Creates a verifier that reads the system clock and allows no clock skew: an {@code auth_time}
     * older than {@code max_age} is rejected.
     */
    public StepUpResultVerifier() {
        this(InstantSource.system(), Duration.ZERO);
    }

    /**
     * Creates a verifier over the given clock and clock-skew allowance.
     *
     * @param clock            the source of the current time for the {@code auth_time} freshness check;
     *                         must not be {@code null}
     * @param allowedClockSkew the tolerance added to the required {@code max_age} — an
     *                         {@code auth_time} is rejected when it is older than
     *                         {@code max_age + allowedClockSkew} (whole seconds); must not be
     *                         {@code null} or negative. {@link Duration#ZERO} keeps the exact
     *                         {@code max_age} boundary
     * @throws IllegalArgumentException if {@code allowedClockSkew} is negative
     */
    public StepUpResultVerifier(InstantSource clock, Duration allowedClockSkew) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        this.allowedClockSkew = Objects.requireNonNull(allowedClockSkew, "allowedClockSkew must not be null");
        if (allowedClockSkew.isNegative()) {
            throw new IllegalArgumentException("allowedClockSkew must not be negative");
        }
    }

    /**
     * Verifies the completed step-up against the challenge that drove it.
     *
     * @param challenge the step-up challenge; must not be {@code null}
     * @param idToken   the validated ID token returned by the elevated exchange; must not be
     *                  {@code null}
     * @throws ClientProtocolException if the challenge names neither {@code acr_values} nor
     *                               {@code max_age} and is not the instance this verifier passes on for a
     *                               {@code max_age} of {@code 0} alone (see
     *                               {@link #verify(StepUpChallenge, IdTokenContent, Instant)}), or the
     *                               {@code acr} is absent or not among the required
     *                               values, or the challenge's {@code max_age} is negative, or the
     *                               {@code auth_time} is absent, unparseable, or older than the
     *                               required {@code max_age} plus the configured clock-skew allowance
     */
    public void verify(StepUpChallenge challenge, IdTokenContent idToken) {
        Objects.requireNonNull(challenge, CHALLENGE_NOT_NULL_MESSAGE);
        Objects.requireNonNull(idToken, ID_TOKEN_NOT_NULL_MESSAGE);
        requireConstraintOrOwnInstance(challenge);
        challenge.getAcrValues().ifPresent(required -> verifyAcr(required, idTokenAcr(idToken),
                ID_TOKEN_MISSING_ACR_MESSAGE));
        challenge.getMaxAge().ifPresent(maxAge -> verifyAuthTime(maxAge, () -> idTokenAuthTime(idToken),
                ID_TOKEN_MISSING_AUTH_TIME_MESSAGE));
    }

    /**
     * Verifies that the completed step-up belongs to the expected session and then that it satisfies
     * the challenge ({@code CLIENT-34}).
     * <p>
     * The ID token's {@code iss} is compared with {@code expectedIssuer} and its {@code sub} with
     * {@code expectedSubject}, each in constant time over the UTF-8 octets; an absent {@code iss} or
     * {@code sub} never matches. Only when both match is {@link #verify(StepUpChallenge, IdTokenContent)}
     * applied, so its {@code acr} / {@code auth_time} rules — and any override of it — still hold. A
     * challenge without a constraint is refused before the ID token is looked at, with the one exception
     * of the two-argument form: the instance this verifier passes on for a {@code max_age} of {@code 0}
     * alone.
     *
     * @param challenge       the step-up challenge; must not be {@code null}
     * @param idToken         the validated ID token returned by the elevated exchange; must not be
     *                        {@code null}
     * @param expectedIssuer  the issuer the session was established with; must not be {@code null}
     * @param expectedSubject the subject the session is bound to; must not be {@code null}
     * @throws StepUpSubjectMismatchException if the ID token's {@code iss} differs from
     *                                        {@code expectedIssuer}, or its {@code sub} is absent or
     *                                        differs from {@code expectedSubject}
     * @throws ClientProtocolException        if the challenge names no constraint, or the step-up does not
     *                                        satisfy the challenge, as documented on
     *                                        {@link #verify(StepUpChallenge, IdTokenContent)}
     */
    public void verify(StepUpChallenge challenge, IdTokenContent idToken, String expectedIssuer,
            String expectedSubject) {
        Objects.requireNonNull(challenge, CHALLENGE_NOT_NULL_MESSAGE);
        Objects.requireNonNull(idToken, ID_TOKEN_NOT_NULL_MESSAGE);
        Objects.requireNonNull(expectedIssuer, EXPECTED_ISSUER_NOT_NULL_MESSAGE);
        Objects.requireNonNull(expectedSubject, EXPECTED_SUBJECT_NOT_NULL_MESSAGE);
        requireConstraintOrOwnInstance(challenge);
        requireBoundTo(idToken, expectedIssuer, expectedSubject);
        verify(challenge, idToken);
    }

    /**
     * Verifies the completed step-up against the challenge that drove it, for a caller that knows when
     * the step-up started ({@code CLIENT-12}).
     * <p>
     * A challenge whose {@code max_age} is {@code 0} asks for a new authentication. Its {@code auth_time}
     * is measured against {@code stepUpStartedAt} and not as an age at this call: the authentication is
     * fresh when {@code auth_time} is not older than {@code stepUpStartedAt} less the clock-skew
     * allowance, however long the end-user took to authenticate. Both are compared in whole seconds, the
     * precision of {@code auth_time}, with the fraction of {@code stepUpStartedAt} dropped: an
     * authentication made in the second the step-up started in counts as fresh. As for an age, an
     * {@code auth_time} ahead of the clock is not refused. The {@code acr_values} of such a challenge go
     * through {@link #verify(StepUpChallenge, IdTokenContent)} as a challenge of their own, without the
     * {@code max_age}, so that method's {@code acr} rule, and any override of it, still applies. Such an
     * override does not see the {@code max_age} of {@code 0}: a subclass that adds a rule of its own for a
     * new authentication overrides this method. For a challenge that names {@code max_age=0} alone, what is
     * passed on names no constraint; the two-argument form accepts that one instance, which an override of
     * it receives and passes on unchanged, and no other challenge without a constraint. This method
     * accepts no challenge without a constraint, that instance included: handed in here, it would be
     * passed on with no {@code auth_time} checked.
     * <p>
     * Every other challenge — a {@code max_age} above {@code 0}, a negative one, none — is passed to
     * {@link #verify(StepUpChallenge, IdTokenContent)} unchanged, and {@code stepUpStartedAt} is not read.
     *
     * @param challenge       the step-up challenge; must not be {@code null}
     * @param idToken         the validated ID token returned by the elevated exchange; must not be
     *                        {@code null}
     * @param stepUpStartedAt the instant the step-up was started at, read by the caller before it built
     *                        the authorization request; must not be {@code null}
     * @throws ClientProtocolException if the challenge names no constraint, whichever instance it is, or
     *                                 the step-up does not satisfy the challenge, as documented on
     *                                 {@link #verify(StepUpChallenge, IdTokenContent)}; for a
     *                                 {@code max_age} of {@code 0}, if the {@code auth_time} is absent,
     *                                 unparseable, or older than {@code stepUpStartedAt} less the
     *                                 clock-skew allowance
     */
    public void verify(StepUpChallenge challenge, IdTokenContent idToken, Instant stepUpStartedAt) {
        Objects.requireNonNull(challenge, CHALLENGE_NOT_NULL_MESSAGE);
        Objects.requireNonNull(idToken, ID_TOKEN_NOT_NULL_MESSAGE);
        Objects.requireNonNull(stepUpStartedAt, STEP_UP_STARTED_AT_NOT_NULL_MESSAGE);
        requireConstraint(challenge);
        if (!asksForNewAuthentication(challenge)) {
            verify(challenge, idToken);
            return;
        }
        verify(withoutMaxAge(challenge), idToken);
        verifyAuthTimeNotBefore(stepUpStartedAt, idToken);
    }

    /**
     * Verifies that the completed step-up belongs to the expected session and then that it satisfies
     * the challenge, for a caller that knows when the step-up started ({@code CLIENT-34}).
     * <p>
     * The call goes through {@link #verify(StepUpChallenge, IdTokenContent, String, String)}, so its
     * binding of {@code iss} and {@code sub}, its {@code acr} rule and any override of it or of
     * {@link #verify(StepUpChallenge, IdTokenContent)} apply. A challenge whose {@code max_age} is not
     * {@code 0} is passed to it unchanged, and {@code stepUpStartedAt} is not read. A challenge whose
     * {@code max_age} is {@code 0} is passed to it without the {@code max_age}, and the {@code auth_time} is
     * then measured against {@code stepUpStartedAt} as
     * {@link #verify(StepUpChallenge, IdTokenContent, Instant)} measures it. An override of the forms
     * without a start therefore does not see a {@code max_age} of {@code 0}: a subclass that adds a rule
     * of its own for a new authentication overrides this method, which a session's step-up calls. As
     * {@link #verify(StepUpChallenge, IdTokenContent, Instant)}, this method accepts no challenge without a
     * constraint, the instance the verifier passes on itself included.
     *
     * @param challenge       the step-up challenge; must not be {@code null}
     * @param idToken         the validated ID token returned by the elevated exchange; must not be
     *                        {@code null}
     * @param expectedIssuer  the issuer the session was established with; must not be {@code null}
     * @param expectedSubject the subject the session is bound to; must not be {@code null}
     * @param stepUpStartedAt the instant the step-up was started at; must not be {@code null}
     * @throws StepUpSubjectMismatchException if the ID token's {@code iss} differs from
     *                                        {@code expectedIssuer}, or its {@code sub} is absent or
     *                                        differs from {@code expectedSubject}
     * @throws ClientProtocolException        if the challenge names no constraint, whichever instance it
     *                                        is, or the step-up does not satisfy the challenge, as
     *                                        documented on
     *                                        {@link #verify(StepUpChallenge, IdTokenContent, Instant)}
     */
    public void verify(StepUpChallenge challenge, IdTokenContent idToken, String expectedIssuer,
            String expectedSubject, Instant stepUpStartedAt) {
        Objects.requireNonNull(challenge, CHALLENGE_NOT_NULL_MESSAGE);
        Objects.requireNonNull(idToken, ID_TOKEN_NOT_NULL_MESSAGE);
        Objects.requireNonNull(expectedIssuer, EXPECTED_ISSUER_NOT_NULL_MESSAGE);
        Objects.requireNonNull(expectedSubject, EXPECTED_SUBJECT_NOT_NULL_MESSAGE);
        Objects.requireNonNull(stepUpStartedAt, STEP_UP_STARTED_AT_NOT_NULL_MESSAGE);
        requireConstraint(challenge);
        if (!asksForNewAuthentication(challenge)) {
            verify(challenge, idToken, expectedIssuer, expectedSubject);
            return;
        }
        verify(withoutMaxAge(challenge), idToken, expectedIssuer, expectedSubject);
        verifyAuthTimeNotBefore(stepUpStartedAt, idToken);
    }

    /**
     * Verifies an {@code acr} and {@code auth_time} a session layer has stored against a new challenge
     * ({@code CLIENT-34}), with the same fail-closed rules as the ID-token path: blank or unparseable
     * {@code acr_values} cannot be met, a negative {@code max_age} is refused, an absent or blank
     * {@code acr} against an {@code acr_values} constraint is refused, an absent {@code authTime} against
     * a {@code max_age} constraint is refused, and the same {@code max_age} plus clock-skew limit applies.
     * A challenge that names neither {@code acr_values} nor {@code max_age} is refused whatever is stored:
     * every session would satisfy it; the instance the verifier passes on itself is no exception.
     *
     * @param challenge the step-up challenge; must not be {@code null}
     * @param acr       the stored authentication context class reference, or {@code null} when none is
     *                  stored
     * @param authTime  the stored authentication time, or {@code null} when none is stored
     * @throws ClientProtocolException if the challenge names no constraint, or the stored values do not
     *                                 satisfy the challenge
     */
    public void verifyStoredSession(StepUpChallenge challenge, @Nullable String acr, @Nullable Instant authTime) {
        Objects.requireNonNull(challenge, CHALLENGE_NOT_NULL_MESSAGE);
        requireConstraint(challenge);
        challenge.getAcrValues().ifPresent(required -> verifyAcr(required, acr,
                STORED_SESSION_MISSING_ACR_MESSAGE));
        challenge.getMaxAge().ifPresent(maxAge -> verifyAuthTime(maxAge,
                () -> authTime == null ? OptionalLong.empty() : OptionalLong.of(authTime.getEpochSecond()),
                STORED_SESSION_MISSING_AUTH_TIME_MESSAGE));
    }

    /**
     * Refuses every challenge without a constraint, {@link #NEW_AUTHENTICATION_ONLY} included. Returning
     * normally for it would report "verified" although nothing was checked. It is the check of the forms
     * that take the start of the step-up and of the stored-session check, to which the verifier never
     * hands its own instance: there the instance can only come from an override that kept it.
     */
    private static void requireConstraint(StepUpChallenge challenge) {
        if (namesNoConstraint(challenge)) {
            throw new ClientProtocolException(NO_CONSTRAINT_MESSAGE);
        }
    }

    /**
     * The check of the two forms without a start, and of them alone: refuses a challenge without a
     * constraint that a caller handed in, and lets the one the verifier builds itself,
     * {@link #NEW_AUTHENTICATION_ONLY}, pass. It is told apart by identity; an equal copy that an override
     * built does not pass.
     */
    private static void requireConstraintOrOwnInstance(StepUpChallenge challenge) {
        // Identity is the point: only the instance this class made is accepted, and equals() would also
        // accept every challenge without a constraint that a caller or an override built.
        @SuppressWarnings("java:S1698")
        boolean ownInstance = challenge == NEW_AUTHENTICATION_ONLY;
        if (!ownInstance) {
            requireConstraint(challenge);
        }
    }

    private static boolean namesNoConstraint(StepUpChallenge challenge) {
        return challenge.acrValues() == null && challenge.maxAge() == null;
    }

    private static void verifyAcr(String requiredAcrValues, @Nullable String actualAcr, String missingAcrMessage) {
        Set<String> required = Arrays.stream(requiredAcrValues.strip().split("\\s+"))
                .filter(value -> !value.isBlank())
                .collect(Collectors.toSet());
        if (required.isEmpty()) {
            // Fail closed (H1): the challenge asked for an acr constraint, but it parses to no actual
            // value — so there is nothing to check. Returning normally here would report "verified" to a
            // caller that reads a normal return as proof of elevation, granting a privileged operation on
            // an unelevated authentication. A constraint we cannot evaluate is a rejection, not a pass.
            throw new ClientProtocolException(
                    "step-up challenge carries an 'acr_values' constraint that names no value; "
                            + "the required step-up cannot be verified");
        }
        if (actualAcr == null || actualAcr.isBlank()) {
            throw new ClientProtocolException(missingAcrMessage);
        }
        if (!required.contains(actualAcr)) {
            throw new ClientProtocolException(
                    "step-up 'acr' does not satisfy the challenge; the required step-up was not satisfied");
        }
    }

    /**
     * Shared {@code max_age} check. The {@code auth_time} is supplied lazily so a negative
     * {@code max_age} is refused before the source is read — the ID-token path parses its claim only
     * once the constraint is known to be evaluable.
     *
     * @param authTimeEpochSeconds supplies the {@code auth_time} in epoch seconds, or an empty
     *                             {@link OptionalLong} when absent
     */
    private void verifyAuthTime(int maxAgeSeconds, Supplier<OptionalLong> authTimeEpochSeconds,
            String missingAuthTimeMessage) {
        if (maxAgeSeconds < 0) {
            // Fail closed: a negative max_age is not a meaningful maximum authentication age. Evaluating
            // it would let the skew allowance widen a nonsensical bound into an accepting one (max_age=-10
            // with a 60 s skew accepts an auth_time 30 s old), so a constraint we cannot meaningfully
            // evaluate is a rejection.
            throw new ClientProtocolException(
                    "step-up challenge carries a negative 'max_age'; the required step-up cannot be verified");
        }
        OptionalLong authTime = authTimeEpochSeconds.get();
        if (authTime.isEmpty()) {
            throw new ClientProtocolException(missingAuthTimeMessage);
        }
        long ageSeconds = ageSeconds(clock.instant().getEpochSecond(), authTime.getAsLong());
        if (ageSeconds > maxAgeLimitSeconds(maxAgeSeconds)) {
            throw new ClientProtocolException(
                    "step-up authentication is stale: auth_time is older than the required max_age");
        }
    }

    /**
     * @param challenge the step-up challenge
     * @return {@code true} if the challenge's {@code max_age} is {@code 0}, the one value that asks for an
     *         authentication made for this step-up
     */
    private static boolean asksForNewAuthentication(StepUpChallenge challenge) {
        Integer maxAge = challenge.maxAge();
        return maxAge != null && maxAge == 0;
    }

    /**
     * @param challenge the step-up challenge
     * @return the challenge's {@code acr_values} as a challenge of their own, or
     *         {@link #NEW_AUTHENTICATION_ONLY} when the challenge names none
     */
    private static StepUpChallenge withoutMaxAge(StepUpChallenge challenge) {
        String acrValues = challenge.acrValues();
        return acrValues == null ? NEW_AUTHENTICATION_ONLY : new StepUpChallenge(acrValues, null);
    }

    /**
     * The {@code max_age=0} check of a step-up whose start is known: the {@code auth_time} must not be
     * older than the start less the clock-skew allowance, in whole seconds.
     */
    private void verifyAuthTimeNotBefore(Instant stepUpStartedAt, IdTokenContent idToken) {
        OptionalLong authTime = idTokenAuthTime(idToken);
        if (authTime.isEmpty()) {
            throw new ClientProtocolException(ID_TOKEN_MISSING_AUTH_TIME_MESSAGE);
        }
        if (authTime.getAsLong() < earliestFreshAuthTimeSeconds(stepUpStartedAt)) {
            throw new ClientProtocolException(
                    "step-up authentication is stale: auth_time is older than the start of the step-up");
        }
    }

    /**
     * @return the second of {@code stepUpStartedAt} less the clock-skew allowance, saturated at
     *         {@link Long#MIN_VALUE}
     */
    private long earliestFreshAuthTimeSeconds(Instant stepUpStartedAt) {
        try {
            return Math.subtractExact(stepUpStartedAt.getEpochSecond(), allowedClockSkew.toSeconds());
        } catch (ArithmeticException _) {
            // Only a negative overflow is reachable: the skew is non-negative by construction.
            return Long.MIN_VALUE;
        }
    }

    /**
     * Refuses an ID token that does not name the expected issuer and subject, each compared in constant
     * time; the issuer is compared first.
     */
    private static void requireBoundTo(IdTokenContent idToken, String expectedIssuer, String expectedSubject) {
        String actualIssuer = idToken.getClaimOption(ClaimName.ISSUER)
                .map(ClaimValue::getOriginalString)
                .orElse(null);
        if (!constantTimeMatches(expectedIssuer, actualIssuer)) {
            throw new StepUpSubjectMismatchException(ISSUER_MISMATCH_MESSAGE);
        }
        if (!constantTimeMatches(expectedSubject, idToken.getSubject().orElse(null))) {
            throw new StepUpSubjectMismatchException(SUBJECT_MISMATCH_MESSAGE);
        }
    }

    @Nullable
    private static String idTokenAcr(IdTokenContent idToken) {
        ClaimValue acrClaim = idToken.getClaims().get(CLAIM_ACR);
        return acrClaim == null ? null : acrClaim.getOriginalString();
    }

    private static OptionalLong idTokenAuthTime(IdTokenContent idToken) {
        ClaimValue authTimeClaim = idToken.getClaims().get(CLAIM_AUTH_TIME);
        return authTimeClaim == null ? OptionalLong.empty()
                : OptionalLong.of(resolveAuthTimeEpochSeconds(authTimeClaim));
    }

    /**
     * Constant-time comparison of an expected value with the token's; an absent token value never
     * matches (fail closed).
     */
    private static boolean constantTimeMatches(String expected, @Nullable String actual) {
        if (actual == null) {
            return false;
        }
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                actual.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Computes the age of the authentication. An AS-supplied {@code auth_time} far enough in the past
     * for the subtraction to overflow saturates to {@link Long#MAX_VALUE} and is therefore stale. A
     * future-dated {@code auth_time} — at any distance — yields a negative age, which never exceeds the
     * {@code max_age} limit, so it is accepted as fresh: this check bounds staleness only and does not
     * reject an {@code auth_time} ahead of the clock. With a clock at or after the epoch the subtraction
     * cannot overflow in the negative direction; the {@link Long#MIN_VALUE} saturation is reachable
     * only from a clock source that reports an instant before the epoch.
     *
     * @return {@code now - authTime}, saturated instead of overflowing
     */
    private static long ageSeconds(long nowEpochSeconds, long authTimeEpochSeconds) {
        try {
            return Math.subtractExact(nowEpochSeconds, authTimeEpochSeconds);
        } catch (ArithmeticException _) {
            return authTimeEpochSeconds < 0 ? Long.MAX_VALUE : Long.MIN_VALUE;
        }
    }

    /**
     * @return {@code max_age} widened by the clock-skew allowance, saturated at {@link Long#MAX_VALUE}
     */
    private long maxAgeLimitSeconds(int maxAgeSeconds) {
        try {
            return Math.addExact(maxAgeSeconds, allowedClockSkew.toSeconds());
        } catch (ArithmeticException _) {
            // Only a positive overflow is reachable: the skew is non-negative by construction.
            return Long.MAX_VALUE;
        }
    }

    private static long resolveAuthTimeEpochSeconds(ClaimValue authTimeClaim) {
        OffsetDateTime dateTime = authTimeClaim.getDateTime();
        if (dateTime != null) {
            return dateTime.toEpochSecond();
        }
        String raw = authTimeClaim.getOriginalString();
        if (raw == null || raw.isBlank()) {
            throw new ClientProtocolException(
                    "step-up ID token 'auth_time' is empty; freshness cannot be verified");
        }
        BigDecimal seconds;
        try {
            seconds = new BigDecimal(raw.strip());
        } catch (NumberFormatException e) {
            throw new ClientProtocolException("step-up ID token 'auth_time' is not a numeric date", e);
        }
        // A NumericDate (RFC 7519, section 2) is a JSON number: an integer, a fraction or an exponent form.
        // The number of integer digits is checked before the scale is changed, so no exponent is ever
        // expanded; it is computed as a long, because precision minus scale overflows an int for an exponent
        // such as 1E2147483647. Zero is 0 whatever its exponent. A value with no integer digit lies strictly
        // between -1 and 1: towards the earlier second that is 0 for a positive and -1 for a negative one.
        long integerDigits = (long) seconds.precision() - seconds.scale();
        if (seconds.signum() == 0) {
            return 0L;
        }
        if (integerDigits <= 0) {
            return seconds.signum() < 0 ? -1L : 0L;
        }
        if (integerDigits > MAX_EPOCH_SECOND_DIGITS) {
            throw new ClientProtocolException("step-up ID token 'auth_time' is out of range");
        }
        try {
            // The fraction is dropped towards the earlier second, so a fraction never makes an
            // authentication look fresher than it is.
            return seconds.setScale(0, RoundingMode.FLOOR).longValueExact();
        } catch (ArithmeticException e) {
            throw new ClientProtocolException("step-up ID token 'auth_time' is out of range", e);
        }
    }
}
