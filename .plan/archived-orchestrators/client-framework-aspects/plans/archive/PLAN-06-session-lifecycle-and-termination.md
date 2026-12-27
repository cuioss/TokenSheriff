# PLAN-06: `token-sheriff-session` — login, refresh, termination, ended event (SESSION-4 to SESSION-7)

epic: client-framework-aspects
workstream: WS-03

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> Re-grounded on ADR-0033 and `2b1f0996` (2026-12-14). Wherever the ADR decides differently from this
> spec, the ADR wins. The "disposition table" and "logout step" below are PLAN-04's two engine
> requirements, shipped in #997 as `CLIENT-38` (`lifecycle/RefreshDisposition`) and `CLIENT-39`
> (`logout/LogoutStep`).
>
> **Re-grounded 2026-12-15 at `16c6d8c7`, after PLAN-04 and PLAN-05 shipped** (`landings/PLAN-04.md`,
> `landings/PLAN-05.md`). What is already on `main` and is consumed, not rebuilt:
> - `token-sheriff-session` exists: `SessionBinding` (a handle-level seam: `resolve`, `recordAccess`, `persist`,
>   `reissue`, `end(handle)`, `endAll(LogoutSessionSelector)`, `sweep`), `ServerSessionBinding`, `SessionRecord`,
>   `SessionHandle`, `PersistOutcome` and the in-memory store. Deliverable 1's back-channel path is
>   `endAll(selector)` over CLIENT-35; it needs no second lookup-and-end path.
> - The store already reports every ended session once, on an INTERNAL seam, `internal/SessionEndListener`
>   (`sessionEnded(String internalSessionId)`, no cause), which the token custody uses to clear tokens. SESSION-7's
>   public listener SPI with a cause enum is therefore an extension of that seam, not a second one: the cause has to
>   reach it from every end path (logout, back-channel, expiry, bound, replaced by a login, refresh).
> - `end(handle)` surfaces a failed token clear as an `IllegalStateException` after the session is already gone, also for
>   an already-expired session (PLAN-05, lesson `2026-12-15-17-008`). The logout path in deliverable 1 and the tests in
>   deliverable 4 must expect it.
> - Open findings of PLAN-05 that bear on this plan, waiting for the operator's word (see `epic.md` Open Defects):
>   `reissue` replaces on presence alone (L3-1), a snapshot of a retired handle can still re-issue (L3-2), and a
>   subject-changing write ends the new subject's oldest sessions (L3-3). The refresh path of deliverable 2 writes
>   through `persist`/`reissue`, so it meets all three.

## Objective

Add to `token-sheriff-session` the operations that end or renew a session.

- **SESSION-4.** A completed login ends the session whose handle the browser presented, before it
  creates the new one.
- **SESSION-5.** Refresh near expiry, with back-off, through `TokenLifecycleManager` (ADR-0033 Q5),
  which already does single-flight and applies the disposition table. Groups and identity values are
  taken from a refreshed ID token when there is one.
- **SESSION-6.** RP-initiated logout destroys the session first and then runs the logout step
  (PLAN-04), which revokes the refresh token, then the access token. A back-channel logout ends the sessions the CLIENT-35 selector names (PLAN-02) and revokes
  nothing. The store is per process; a boot notice states this, as ADR-0033 decides.
- **SESSION-7.** Every end of a session publishes one framework-neutral event carrying the session
  identity and the cause: logout, back-channel, expiry, bound, replaced by a login, or refresh.

The generic half of API Sheriff's `bff/refresh/TokenRefreshCoordinator` (single-flight, back-off,
disposition; about 600 of 1,141 lines) and its `bff/logout/RpInitiatedLogout`,
`BackchannelLogoutReceiver` and `bff/session/SessionRelayRegistry` are the extraction sources. The
cause enum of SESSION-7 is new design: API Sheriff's listener has no cause.

## Deliverables

1. **SESSION-4 and SESSION-6 termination paths.** Login-replaces-session, RP-initiated logout over the
   logout step, back-channel termination over the shipped CLIENT-35 selector
   (`BackChannelLogoutHandler`; extract only the session lookup and ending from API Sheriff's
   `BackchannelLogoutReceiver`, never token validation), and the per-process boot notice.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java-cui:cui-logging
   - Persona: implementer
2. **SESSION-5 refresh coordination.**
   - Refresh through `TokenLifecycleManager.refresh`, with `StoredToken.subject` set to the session's
     `sub`, which is what binds the refreshed ID token. No second single-flight, disposition or
     revocation path in the module.
   - The module adds a bounded back-off map (API Sheriff caps it at 10,000 entries). When a refresh
     clears the `TokenStore` entry, it ends the session and publishes the SESSION-7 event.
   - `refresh()` is plain-bearer only, so a DPoP session (ADR-0033 Q9) fails closed: at outline, state
     the DPoP route (`applyRefresh` with the binding) or exclude DPoP sessions explicitly.
   - The scope-driven refresh leg is API Sheriff's gateway concern; leave it out.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java-cui:cui-logging
   - Persona: implementer
3. **SESSION-7 session-ended event.** A listener SPI with one callback carrying the identity and a cause
   enum. Exactly one event is published per ended session, whichever path ended it. A listener that
   throws never blocks the end of the session.
   - Skills: pm-dev-java:java-core, pm-dev-java:javadoc
   - Persona: implementer
4. **Tests.** Cover:
   - logout beating an in-flight refresh;
   - every disposition row as seen through the session;
   - back-channel termination by `sid` and by `sub`;
   - exactly one event per end and per cause, and a throwing listener;
   - single-flight under concurrency.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing, pm-dev-java-cui:cui-http-testing
   - Persona: module-tester
5. **Requirements, specification and threat-model entries** for SESSION-4 to SESSION-7 in the module's
   documentation set, plus test-mapping rows.
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter

**Done when:**

- `./mvnw -pl token-sheriff-session -am verify` is green.
- SESSION-4 to SESSION-7 are covered by tests that fail at the PLAN-05 merge commit, where these
  operations do not exist.
- The module consumes the disposition table, the logout step and CLIENT-35 rather than re-implementing
  them: no `switch` over `RefreshFailureClassification.Kind` in the module.
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Framework-neutral: no Quarkus, Vert.x or CDI. Scheduling is the caller's; the module exposes
  `sweep()` and refresh triggers.
- Never revoke on back-channel termination: the provider has already ended the session.
- Build and test with Maven through the project's build skill.
- Sonar: an open finding is fixed in a pushed commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION,
  recorded as `operator-selected: {issue-key}: {reason}` and transmitted through
  `plan-marshall:workflow-integration-sonar:sonar_rest transition`. A dismissal the run cannot transmit
  is a blocker.

## Claim Labels

- OBSERVED: API Sheriff's refresh coordinator implements single-flight (`inFlight` map), a 5 s back-off (`PRE_REDEMPTION_RETRY_BACKOFF`), `MAX_BACKOFF_ENTRIES = 10_000`, and `MAX_CONCURRENT_REVOCATIONS = 64` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/refresh/TokenRefreshCoordinator.java` § lines 206-232 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: TokenRefreshCoordinator inFlight, 5 s, 10000, 64
- OBSERVED: API Sheriff's `SessionEndListener` has only `sessionEnded(String sessionId)` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/session/SessionEndListener.java` § line 40 (orchestrator grep 2026-11-23).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: SessionEndListener.sessionEnded(String) only
- OBSERVED: API Sheriff's callback destroys the presented session before binding the new one — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/reserved/CallbackEndpoint.java` § lines 516-518 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: CallbackEndpoint destroys previous then binds
- OBSERVED: Audit Notary never refreshes and does not end the browser's previous session on login — read at `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/security/LoginService.java` § `complete` (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: LoginService.complete takes no presented session; no refresh
- HYPOTHESIS: CLIENT-35, CLIENT-38 and CLIENT-39 have landed in the shapes PLAN-02 and PLAN-04 specify — confirm/refute at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/lifecycle/` and `.../logout/` § the published types (verify-at-outline).
  - verdict: corroborated | checked_at: 16c6d8c7885e613e02fb802ce58c2276f2e3023e | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: CLIENT-38 lifecycle/RefreshDisposition and CLIENT-39 logout/LogoutStep (#997), CLIENT-35 BackChannelLogoutHandler and LogoutSessionSelector are on main at 16c6d8c7
- Verify-first clause: re-ground against the merged ADR-0033 and the landed PLAN-02 and PLAN-04 before scoping.
  - verdict: unverifiable | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: instruction, not a code claim

## Expected Surface

- OBSERVED: `token-sheriff-session/` — module source and tests (exists since #998)
- OBSERVED: `doc/session/` — documentation set (exists since #998)
- OBSERVED: `doc/developer/test-impl-mapping.adoc`
- OBSERVED: `doc/LogMessages.adoc`

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-05, PLAN-04, PLAN-02
- Sequencing note: PLAN-14 is the documentation baseline and runs first.
- Overlaps with: PLAN-05 and PLAN-07, inside the new module; strictly sequential.
- Adjacent to: `token-sheriff-client/.../lifecycle/` and `.../logout/` (consumed, unchanged).

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-06-session-lifecycle-and-termination.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
