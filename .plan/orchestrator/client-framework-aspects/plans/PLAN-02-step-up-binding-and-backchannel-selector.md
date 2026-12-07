# PLAN-02: CLIENT-34 and CLIENT-35 — step-up subject binding, back-channel session selector, ID-token groups

epic: client-framework-aspects
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the hand-off contract.

## Objective

Close three small engine gaps that session layers above the engine need.

1. **CLIENT-34.** `StepUpResultVerifier` can bind a step-up result to the session's issuer and `sub`,
   compared in constant time, mirroring CLIENT-26's subject binding in `RefreshResultVerifier`.
2. **CLIENT-35.** A back-channel logout handler composes the EXISTING `LogoutTokenValidator` and its
   replay guard (VALIDATION-13.4 and 13.5) and returns a session selector: `sid` alone, or `sub` for
   every session of the user. The HTTP endpoint and the session lookup stay with the caller. The
   addendum's "add a `jti` memory" is NOT in scope: that memory exists.
3. **ID-token groups.** `IdTokenContent` gains a groups accessor that keeps each JSON array element
   whole, the way `AccessTokenContent.getGroups()` already does. Today Audit Notary parses the raw JWS
   payload to get this.

## Deliverables

1. **CLIENT-34.** A subject-bound verification path on `StepUpResultVerifier`: an overload or an
   options record taking the expected issuer and `sub`. A mismatch is refused with a typed refusal. The
   comparison uses `MessageDigest.isEqual` over UTF-8 bytes. The existing unbound call keeps its exact
   behaviour.

   **Plus verification against a stored session** (folded 2026-12-07 from `consumer-seams-0-9-11-001`): an
   overload or options record that verifies a `StepUpChallenge` against a stored `acr` (nullable) and
   `auth_time` (nullable `Instant`) instead of a fresh ID token, so a session layer can decide whether a
   live session already satisfies an RFC 9470 challenge. It applies the SAME fail-closed rules and the
   same clock-skew allowance as the ID-token path: a blank or unparseable `acr_values` is a constraint
   that cannot be met, never "no constraint"; an absent `acr` or `auth_time` against a constraint is
   refused. Share one implementation of the rules between the two paths, so they cannot drift.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
2. **CLIENT-35.** A back-channel logout handling type in `token-sheriff-client`'s `logout` package. It
   validates through the validation module's `LogoutTokenValidator` and maps a valid result to a
   selector:
   - `sid` present → that session;
   - `sid` absent → every session of `iss` and `sub`.

   Refusals pass through unchanged. Decide at outline whether the replay guard's capacity and window must
   become caller-configurable. The guard is package-private and owned by the validator today. Make it
   configurable only if a consumer needs a value other than the validator's. Never share one guard across
   validators silently. Consumer input for that decision (2026-12-07, `consumer-seams-0-9-11-001`): API
   Sheriff adopts the library `LogoutTokenValidator` unchanged and accepts its stricter checks, so no
   consumer asks for leniency; build on the validator's behaviour as-is.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
3. **ID-token groups accessor.** In `token-sheriff-validation`'s `IdTokenContent`. First confirm whether an
   ID token's `groups` claim already reaches `getClaims()` as `STRING_LIST`. If it does, the deliverable
   is the typed accessor plus a test. If not, also add the mapping.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc
   - Persona: implementer
4. **Tests** for deliverables 1-3 (deliverable 6 carries its own):
   - a match, a mismatched `sub` and a mismatched `iss`, timing-independent by construction;
   - stored-session verification: satisfying `acr` and fresh `auth_time`; `acr` not demanded; absent `acr`;
     blank `acr_values` (refused, unlike API Sheriff's copy); stale `auth_time` inside and outside the skew;
     absent `auth_time` against `max_age`; the same inputs agreeing with the ID-token path;
   - selector by `sid` and by `sub`, a replayed token, an invalid token;
   - groups with a comma inside one element, an empty array, a missing claim.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
5. **Requirements and specification:** CLIENT-34 and CLIENT-35 in `doc/client/requirements.adoc` (check
   the ids are free; the stored-session check and the pushed step-up initiation are documented under
   CLIENT-34's step-up section, not as new ids); the step-up and back-channel sections of
   `doc/client/specification/step-up-and-logout.adoc`; a cross-reference from VALIDATION-13.4 in
   `doc/validation/requirements.adoc`; and the test-mapping rows.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
6. Step-up through PAR: `StepUpHandler.initiatePushed(...)` (folded 2026-12-07 from consumer-seams-0-9-11-002) pushes the step-up authorization request through `ParClient` and returns the browser redirect (`client_id` + `request_uri`, encoded with the library's encoder), mirroring `AuthorizationCodeFlow.authorizePushed`; refused with `PushedAuthorizationEndpointMissingException` when no PAR endpoint is advertised; the existing `initiate(...)` overloads keep their exact behaviour

   Tests: the pushed redirect carries only `client_id` and `request_uri`; the pushed parameters carry the
   challenge's `acr_values` and `max_age`; a missing PAR endpoint; an authorization endpoint that already
   has a query. Today API Sheriff repeats this sequence and encodes with `URLEncoder`
   (`ScopedEngineFlows.stepUp`); its PR #663 held the change back for want of this seam.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer

**Done when:**

- A pushed step-up initiation is covered by tests that fail at `cedbcc06`, and the front-channel
  `StepUpHandler.initiate(...)` overloads hold at `cedbcc06` and after, their existing tests unchanged.
- Stored-session step-up verification is covered by tests that fail at `cedbcc06`.

- Subject-bound step-up refusal, the back-channel selector and the ID-token groups accessor are covered
  by tests that fail at `9c242518`.
- The unbound `StepUpResultVerifier.verify(StepUpChallenge, IdTokenContent)` holds at `9c242518` and
  after, proven by its existing tests staying green unchanged.
- `./mvnw -pl token-sheriff-client -am verify` is green.
- CLIENT-34 and CLIENT-35 are documented with test mappings.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Additive. No published signature changes meaning; the fail-closed posture is never loosened.
- Reuse the validation module's logout validator and guard. A second `jti` memory is a defect.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: `StepUpResultVerifier.verify(StepUpChallenge, IdTokenContent)` checks only `acr` and `auth_time`/`max_age` and binds no subject — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java` § `verify` (line ~100, leaf report).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `StepUpResultVerifier.verify` line 100 checks only acr (~112-130) and auth_time/max_age (~140-150); no subject check
- OBSERVED: `RefreshResultVerifier` binds a nullable subject with `MessageDigest.isEqual` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshResultVerifier.java` § `verify` (lines 114-169, leaf report).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `RefreshResultVerifier.verify` line 114; `subjectMatches` uses MessageDigest.isEqual (line 169); a null bound subject skips the check
- OBSERVED: the logout-token validator and a bounded, fail-closed, digest-only `jti` replay guard already exist in token-sheriff-validation; the guard is a package-private `final class` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/logout/LogoutTokenReplayGuard.java` § line 56 (orchestrator ls/grep 2026-11-23).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `LogoutTokenReplayGuard.java` line 56 package-private final class; Javadoc 28-34 bounded, fail-closed, SHA-256 digest only
- OBSERVED: the validation result exposes issuer, subject, session id and `jti` — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/logout/LogoutTokenValidationResult.java` § getters (leaf report).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `LogoutTokenValidationResult` getIssuer, getSubject, getSessionId, getJwtId at lines 97-118
- OBSERVED: `ClaimValue` carries an `asList` field, and `AccessTokenContent.getGroups()` exists — read at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/claim/ClaimValue.java` § line 82.
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `ClaimValue.java` line 82 `List<String> asList`; `AccessTokenContent.getGroups` line 129
- HYPOTHESIS: `IdTokenContent` has no groups accessor, and an ID token's `groups` claim may not be mapped to `STRING_LIST` — confirm/refute at `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/IdTokenContent.java` § class body and the ID-token claim-mapper configuration (verify-at-outline).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `IdTokenContent` has no groups accessor; `ClaimName.GROUPS` maps STRING_LIST by default (`ClaimName.java:162`), so the mapping depends on the issuer claim-mapper config
- HYPOTHESIS: no logout-token handling exists in `token-sheriff-client` — confirm/refute at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/` § package listing (leaf grep found only `EndSessionFlow`, `PostLogoutRedirectValidator`) (verify-at-outline).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: client/logout holds only EndSessionFlow, PostLogoutRedirectValidator, package-info; no logout-token handling in token-sheriff-client
- OBSERVED: `StepUpResultVerifier`'s only public verification is `verify(StepUpChallenge, IdTokenContent)` (line 100); it fails closed on an `acr_values` that parses to no value and applies an injectable clock-skew allowance — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java` § `verify` (orchestrator, `cedbcc06`, 2026-12-07).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `verify(StepUpChallenge, IdTokenContent)` line 100; fails closed on empty acr_values (113-118); injectable InstantSource and skew (constructor line 81)
- OBSERVED (consumer side): API Sheriff re-implements the step-up check against a stored session, treating a blank `acr_values` as no constraint and applying no skew — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/quarkus/BffRuntimeProducer.java` § `sessionSatisfiesChallenge` (lines 982-1001, API Sheriff `1dcfb3ed`, 2026-12-07).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `BffRuntimeProducer.sessionSatisfiesChallenge` 982-1001: blank acr_values filtered as no constraint; `isAuthenticatedWithin` applies no skew
- OBSERVED: `StepUpHandler`'s public surface is two `initiate(...)` overloads and `verifyResult`, with no pushed variant; `AuthorizationCodeFlow.authorizePushed` exists at line 239 — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java` § public methods (lines 92, 119, 156) (orchestrator, `cedbcc06`, 2026-12-07).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `StepUpHandler` initiate at 92 and 119, verifyResult at 156; `AuthorizationCodeFlow.authorizePushed` at 239
- OBSERVED (consumer side): API Sheriff repeats the PAR sequence for step-up and builds the redirect with `URLEncoder` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/login/ScopedEngineFlows.java` § `stepUp` (lines 236-256) and `pushedRedirect` (lines 335-345) (API Sheriff `1dcfb3ed`, 2026-12-07).
  - verdict: corroborated | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: `ScopedEngineFlows.stepUp` line 234 pushes via stepUpParClient (252); `pushedRedirect` 337-341 uses URLEncoder (344)
- Split guard (2026-12-07): six deliverables, shipped unsplit by the operator's choice of placement. Deliverable 6 is a small addition in the same `flow` package and test directory as deliverable 1, so splitting it off would cost a full lane run for one method; see `epic.md` Decisions.
  - verdict: unverifiable | checked_at: cedbcc06 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: split-guard note; not a code claim

## Expected Surface

- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpResultVerifier.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/BackChannelLogoutHandler.java` — new type (name is the implementer's) (verify-at-outline)
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/logout/LogoutTokenReplayGuard.java`
- OBSERVED: `token-sheriff-validation/src/main/java/de/cuioss/sheriff/token/validation/domain/token/IdTokenContent.java`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc`
- OBSERVED: `doc/validation/requirements.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/StepUpHandler.java`

## Dependencies and Sequencing

- Depends on: PLAN-14
- Sequencing note: PLAN-14 is the documentation baseline (review, consolidation, renumbering) and runs first. Nothing else is required, and no ADR question touches these items.
- Overlaps with: PLAN-03 and PLAN-04 on `doc/client/requirements.adoc` and
  `doc/developer/test-impl-mapping.adoc`. PLAN-04 also touches the `logout` package and the
  step-up-and-logout specification. Run in sequence with both.
- Overlaps with PLAN-11 on the flow tests directory (and PLAN-11 rewrites `ParClient`, which deliverable 6
  uses unchanged); if PLAN-11 lands first, the pushed step-up request carries its `resource` parameters
  through the shared builder.
- Adjacent to: API Sheriff's step-up re-drive subject check (hand-off note in `epic.md`). This plan
  provides the primitive; the gateway fix is API Sheriff's. API Sheriff's `sessionSatisfiesChallenge` and
  its step-up PAR sequence (`ScopedEngineFlows`) are replaced by deliverables 1 and 6 once released.

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-02-step-up-binding-and-backchannel-selector.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
