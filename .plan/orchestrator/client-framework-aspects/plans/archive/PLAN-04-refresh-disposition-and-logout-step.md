# PLAN-04: published refresh disposition and logout step (two new `CLIENT-*` requirements)

epic: client-framework-aspects
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the hand-off contract.

## Objective

Publish two rules that each consumer re-derived, so that a session layer applies them instead of
re-inventing them.

Both are new requirements and take the next two free `CLIENT-*` ids at implementation time
(`CLIENT-1..37` are taken at `cc2274c9`; PLAN-03 shipped `CLIENT-37`). Below they are called the
**disposition table** and the **logout step**.

**The disposition table publishes the refresh disposition.** It is a table mapping each
`RefreshFailureClassification.Kind`, plus the two cases that arise when the session is written (persist
failed, session already terminated), to three outcomes:

- the fate of the session: kept or ended;
- the token to revoke: none, the presented one, or the successor;
- the log record.

Two versions of this table exist today. `TokenLifecycleManager` applies one internally (ADR-0005 and
ADR-0010). API Sheriff applies a richer one in `TokenRefreshCoordinator.disposeRefusal` (ADR-0046).
This plan publishes one reconciled table, and `TokenLifecycleManager` uses it.

**The logout step.** It takes the token record the caller has ALREADY removed from its
session, so the signature itself enforces "destroy locally first". It revokes best effort and never
throws. The first failure is logged at WARN and later ones at DEBUG (latched; API Sheriff's
`RpInitiatedLogout` now latches once per failure reason, so decide one latch or one per reason). It
returns the end-session redirect, or none. It revokes the refresh token, then the access token, both
best effort and after local destruction (ADR-0033 Q2).

## Deliverables

1. **Disposition table** in `lifecycle`: an immutable, documented type answering `dispose` for a
   `RefreshFailureClassification` (kind plus redemption) or a `WriteOutcome`. The kind alone is not
   enough: `REDEEMED` splits on `presentedTokenBurned()`. Burned: end the session and revoke a known
   successor. Not burned: keep the session and revoke nothing (ADR-0010). Its rows must reproduce
   `TokenLifecycleManager`'s current switch exactly, unless the reconciliation deliberately changes a
   row. API Sheriff instead ends the session and revokes the presented token on a not-burned
   `REDEEMED`; name that as a deliberate difference. A deliberate change is named in the PR and in
   ADR-0033's follow-up note.

   **Plus the surviving refresh token** (folded 2026-12-07 from `consumer-seams-0-9-11-003`, item 2): the
   table, or `RefreshRedemption` (for example `liveToken(presented)`), also answers WHICH refresh token is
   still live after the failure: the rotated successor when one is known; the presented token for
   `PRE_REDEMPTION`, `SCOPE_REFUSED` and a `REDEEMED` without rotation; none for `CREDENTIAL_REJECTED`
   (dead, though not burned by a redemption) or when rotation is unknown. That way the disposition and the token to revoke come from one place.
   API Sheriff derives it itself today (`TokenRefreshCoordinator` § `liveRefreshToken`).
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer
2. **`TokenLifecycleManager` reads the published table** instead of its private switch. Its behaviour is
   preserved row for row, so these consumer-visible edges must hold, each with a test:
   - `REDEEMED` with a burned token quarantines the session and revokes a known successor best effort
     (rotation unknown: clear, revoke nothing); without rotation the session is kept and nothing is
     revoked;
   - `CREDENTIAL_REJECTED` clears and revokes nothing;
   - `PRE_REDEMPTION` keeps the session;
   - `SCOPE_REFUSED` keeps the session;
   - an unknown kind takes the failing default arm.
   - Skills: pm-dev-java:java-core
   - Persona: implementer
3. **Logout step** in `logout`. It composes `RevocationClient.revokeIfSupported` and
   `EndSessionFlow.buildLogoutRedirect`, applies the latched WARN/DEBUG rule through `ClientLogMessages`,
   and revokes the refresh token, then the access token (ADR-0033 Q2).
   - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-logging, pm-dev-java:javadoc
   - Persona: implementer
4. **Tests:**
   - every table row, including the surviving token for rotated, not-rotated and rotation-unknown
     redemptions;
   - the manager's preserved edges;
   - the granted-scope set (several scopes, repeated whitespace, an empty string, an absent `scope`) and
     the generated logout state (non-blank, URL-safe, distinct across calls);
   - the logout step on revocation success, failure, an unsupported endpoint, no end-session endpoint,
     and a second failure (logged at DEBUG).
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
5. **Requirements and specification:**
   - the two new requirements in `doc/client/requirements.adoc`, with their traceability rows there
     and in `doc/client/specification/test-strategy.adoc`, and their threat mapping in
     `doc/client/threat-model.adoc`;
   - a same-change update note on `RefreshFailureClassification.Kind`, so the tables cannot drift;
   - the refresh section of `doc/client/specification/token-handling.adoc` and the logout section of
     `doc/client/specification/step-up-and-logout.adoc`;
   - log rows in `doc/LogMessages.adoc` and test-mapping rows;
   - deliverable 7's two helpers, under the existing scope-reconciliation passage of `token-handling.adoc`
     and the logout section of `step-up-and-logout.adoc` (no new requirement ids).
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
6. **Residual refresh-classification documentation defects** (folded 2026-11-24 from PLAN-15's landing; the
   epic's standing rule puts a residual into the staged plan that fits by content). Correct them in the same
   pass as deliverable 5, because the disposition table is what these passages describe:
   - `doc/client/specification/token-handling.adoc` § `RefreshFlow.classify` (lines 140-141): "its documented domain
     is exactly two sources" omits the verifier refusals (`RefreshResultVerifier`). State the full domain.
   - `doc/client/specification/token-handling.adoc` § refusal-kind table (lines 144-170): the table hardcodes four
     kinds with no control against `RefreshFailureClassification.Kind`. Derive it, or require a same-change update
     as the `ScopeDelta` table does; and make sure the new disposition table cannot drift from it either.
   - ADR-0010 (lines 64-66): the sentence on the single DPoP nonce retry states no conditions. State them:
     the sender constraint is DPoP, the `DPoP-Nonce` header is non-blank and free of CR, LF and NUL, and no retry
     follows an `invalid_scope` or `invalid_target` answer (`TokenEndpointClient.java:298-312`,
     `:696-704`). A bearer-only or mTLS
     client gets no retry and a `5xx` stays pre-redemption.
   - Skills: pm-documents:ref-documentation, pm-documents:ref-asciidoc
   - Persona: documenter
7. Two consumer helpers (folded 2026-12-07 from consumer-seams-0-9-11-003): a parsed granted-scope `Set<String>` accessor on `RotationResult` (whitespace-split per RFC 6749 §3.3; an absent `scope` stays distinguishable from an empty set, matching `ScopeDelta.UNDECLARED`), and a `state` generator on `EndSessionFlow` (same `SecureRandom` strength as `FlowContext`) so a caller no longer mints logout state itself; the caller-supplied `buildLogoutRedirect(..., state)` keeps its exact behaviour.
   The logout step (deliverable 3) uses the generator when its caller supplies no state. A new static
   `SecureRandom` holder must be listed in `native-image.properties` and in `CLIENT-30`'s holder list,
   or `ClientNativeRuntimeInitializationTest` fails; generating without one is equally fine.
   Consumers today: API Sheriff's `TokenRefreshCoordinator` § `refreshedActiveScopes` and
   `RpInitiatedLogout` § `newState`. Its tests are listed under deliverable 4.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:javadoc
   - Persona: implementer

**Done when:**

- The granted-scope set accessor and the logout state generator are covered by tests that fail at
  `cedbcc06`; `RotationResult.grantedScope()` and `EndSessionFlow.buildLogoutRedirect` hold at `cedbcc06`
  and after, their existing tests unchanged.
- The surviving-token answer is covered by tests that fail at `cedbcc06`.

- The published table and the logout step are covered by tests that fail at `9c242518`.
- `TokenLifecycleManager`'s refresh-refusal behaviour holds at `9c242518` and after: its existing
  lifecycle tests stay green unchanged, beside the new edge tests.
- `./mvnw -pl token-sheriff-client -am verify` is green.
- The two new requirements are documented.
- `token-handling.adoc` no longer says "exactly two sources" for `RefreshFlow.classify`, and its refusal-kind
  table is derived from, or guarded against, `RefreshFailureClassification.Kind`; ADR-0010 states the conditions
  of the DPoP nonce retry (the "exactly two sources" text and the unconditioned ADR sentence are read at
  `0545cffd`; the table's missing control is a hypothesis, see Claim Labels).
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Preserve `TokenLifecycleManager`'s observable refresh behaviour unless a row change is deliberate and
  named.
- The logout step never throws on a revocation failure and never logs a token value.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: `TokenLifecycleManager` switches on the refusal kind internally, with `case REDEEMED` at line 1006 and `case CREDENTIAL_REJECTED` at line 1020 — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java` § refresh-refusal switch (orchestrator grep 2026-11-23).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: TokenLifecycleManager.handleRefusedExchange REDEEMED and CREDENTIAL_REJECTED arms
- OBSERVED: `RefreshFailureClassification.Kind` has `PRE_REDEMPTION`, `SCOPE_REFUSED`, `CREDENTIAL_REJECTED`, `REDEEMED`; `RefreshFlow.classify(Throwable)` is public — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFlow.java` § line 366.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: RefreshFailureClassification.Kind four values; RefreshFlow.classify public static
- OBSERVED: `revokeAndClear` only removes and returns the tokens and does not call the server — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java` § `revokeAndClear` (line ~1295, leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: revokeAndClear removes and returns, no server call
- OBSERVED: `EndSessionFlow` builds the redirect and revokes nothing — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java` § `buildLogoutRedirect` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: EndSessionFlow.buildLogoutRedirect builds the URL only
- OBSERVED: API Sheriff's table adds persist-failure and session-terminated rows and revokes the successor or the presented token — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/refresh/TokenRefreshCoordinator.java` § lines 565-585 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: TokenRefreshCoordinator Javadoc and disposeRefusal rows
- OBSERVED: API Sheriff latches the first revocation failure at WARN (`ApiSheriff-147`), later ones DEBUG, and revokes only the refresh token — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/logout/RpInitiatedLogout.java` § lines 60-61, 256-266 (leaf report).
  - verdict: contradicted | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: yes | evidence: RpInitiatedLogout latches WARN per failure reason, not once; spec re-scoped
- HYPOTHESIS: the two tables agree on the four kinds and differ only in the write-outcome rows and in which token is revoked on `REDEEMED` — confirm/refute at `TokenLifecycleManager.java` § `revokeAndClearFailClosed` (~1066-1174) against `TokenRefreshCoordinator.java` § `disposeRefusal` (verify-at-outline).
  - verdict: contradicted | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: yes | evidence: REDEEMED not rotated: TokenLifecycleManager keeps the session, API Sheriff ends it and revokes; spec re-scoped
- OBSERVED: `RefreshFlow.classify`'s documented domain reads "exactly two sources: refusals raised inside the refresh exchange, and the refresh-token family refusal" — read at `doc/client/specification/token-handling.adoc:114-115` at `0545cffd` (orchestrator, 2026-11-24).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: token-handling.adoc:140-141 still says exactly two sources
- OBSERVED: the DPoP nonce retry happens only for a DPoP sender constraint, with a non-blank header free of CR/LF/NUL, and never after an `invalid_scope` answer — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/TokenEndpointClient.java:253-265` and `:592-599` at `0545cffd`; ADR-0010 states it without those conditions at `doc/adr/0010-A_refresh_token_the_authorization_server_declares_invalid_is_a_third_classification_state.adoc:63-66`.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: TokenEndpointClient retry conditions; ADR-0010:64-66 omits them
- HYPOTHESIS: the refusal-kind table at `token-handling.adoc:118-120` still hardcodes four kinds with no control (the PLAN-15 lane's report, `landings/PLAN-15.md`) — confirm/refute by reading the table against `RefreshFailureClassification.Kind` (verify-at-outline).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: token-handling.adoc:144-170 hardcodes the four kinds
- OBSERVED: `RotationResult` exposes the granted scope only as the raw `String grantedScope` beside `ScopeDelta` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RotationResult.java` § record header (lines 74-78) (orchestrator, `cedbcc06`, 2026-12-07).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: RotationResult String grantedScope beside ScopeDelta
- OBSERVED: `RefreshRedemption(rotatedRefreshToken, rotationKnown)` offers `presentedTokenBurned()` but no surviving-token answer — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshRedemption.java` § lines 69, 138 (orchestrator, `cedbcc06`, 2026-12-07).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: RefreshRedemption has no surviving-token accessor
- OBSERVED: `EndSessionFlow.buildLogoutRedirect` requires a caller-supplied non-blank `state`, while `FlowContext` mints login state from its own `SecureRandom` — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java` § lines 112-116 and `FlowContext.java` § line 55 (orchestrator, `cedbcc06`, 2026-12-07).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: EndSessionFlow requires state; FlowContext holds SecureRandom
- OBSERVED (consumer side): API Sheriff consumes `disposition.liveRefreshToken()` and mints its logout state itself — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/refresh/TokenRefreshCoordinator.java` § lines 516, 758 and `bff/logout/RpInitiatedLogout.java` § `newState` (lines 366-370) (API Sheriff `1dcfb3ed`, 2026-12-07).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: API Sheriff uses liveRefreshToken and newState
- Split guard (2026-12-07): seven deliverables, shipped unsplit by the operator's choice of placement (`epic.md` Decisions). Deliverable 7 is two accessors of a few lines each; deliverable 6 is documentation.
  - verdict: unverifiable | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: split-guard note, not a code claim
- Verify-first clause: the revoked token set at logout is ADR-0033's decision. If PLAN-01 has not landed, stop.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: ADR-0033 Q2 decides refresh then access token

## Expected Surface

- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/TokenLifecycleManager.java`
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/RefreshDisposition.java` — new type (verify-at-outline)
- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/LogoutStep.java` — new type (verify-at-outline)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshRedemption.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/flow/RefreshRedemptionTest.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/lifecycle/`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/logout/`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/specification/token-handling.adoc`
- OBSERVED: `doc/client/specification/step-up-and-logout.adoc`
- OBSERVED: `doc/client/specification/test-strategy.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/RefreshFailureClassification.java`
- HYPOTHESIS: `token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties` — only if the state generator adds a static random holder (verify-at-outline)
- OBSERVED: `doc/adr/0010-A_refresh_token_the_authorization_server_declares_invalid_is_a_third_classification_state.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/token/RotationResult.java`
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/logout/EndSessionFlow.java`
- OBSERVED: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/token/`

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-01
- Sequencing note: PLAN-14 is the documentation baseline and runs first; PLAN-01 (ADR-0033) fixes the logout revocation rule.
- Overlaps with: PLAN-03 (requirements, log messages, test mapping). Run in sequence.
- Adjacent to: `lifecycle/RevocationClient.java`, which is used unchanged. (`logout/EndSessionFlow.java`
  is now on the surface, as of the 2026-12-07 fold: deliverable 7 adds its state generator.) PLAN-06 (SESSION-5 and SESSION-6) consumes both rules.

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-04-refresh-disposition-and-logout-step.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
