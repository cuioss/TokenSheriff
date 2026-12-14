# PLAN-03: bounded, browser-bound pending-authorization store (new `CLIENT-*` requirement)

epic: client-framework-aspects
workstream: WS-02

> Staged plan spec. SELF-SUFFICIENT: the emitted command is a one-line pointer to this file.
> See `persona-plan-orchestrator/standards/orchestration-model.md` for the hand-off contract.

## Objective

Publish in `token-sheriff-client` a bounded store for unfinished logins, as a new requirement: the next
free `CLIENT-*` id (37 at `2b1f0996`; `CLIENT-1..36` are taken). The store is an engine seam and lives in
the client, not in `token-sheriff-session`.

- It holds an authorization request's `FlowContext` under a random opaque reference and hands it out
  exactly once.
- Every record is bound to the browser that started the login (ADR-0033 finding L3-1). `put` takes an
  opaque binding value the application derives, and `take` succeeds only when the same value is presented
  again. A wrong value is refused and does not consume the record.
- It has a total bound and a bound per source key. A source at its bound loses its own oldest entry.
- At the total bound a new start is refused, and the logins already started are kept.
- A start whose authorization request fails (for example a refused PAR) frees its place.

Both BFF consumers built this themselves: API Sheriff `bff/pending/`, 851 lines; Audit Notary
`LoginTransactions`, 155 lines, without a per-source share. The store itself handles no cookie and no
session: the source key and the binding value are inputs the application derives.

## Deliverables

1. **Store API and in-memory implementation**, in a new package of `token-sheriff-client`.
   - A `put` returns the opaque reference (at least 128 bits from `SecureRandom`, URL-safe). A `take` is
     atomic and single-use.
   - `put` requires a non-blank binding value and `take` compares it in constant time. There is no
     unbound `put` or `take`.
   - Behaviour on a full store follows API Sheriff's `InMemoryPendingAuthorizationStore`: expired
     entries are purged first; at the per-source bound the source's own oldest entry is evicted; at the
     total bound the start is refused with a typed result or exception, never a silent drop.
   - A `release(reference)` frees the place of a start whose request failed.
   - Thread-safe without a global lock on the take path. Lifetime is enforced by an injectable clock.
   - Skills: pm-dev-java:java-core, pm-dev-java:java-null-safety, pm-dev-java:java-lombok, pm-dev-java-cui:cui-logging, pm-dev-java:javadoc
   - Persona: implementer
2. **Limits and defaults.** Defaults per ADR-0033 Q3: 5 min, 256 per source, 10,000 total. All three are
   configurable only within floors and ceilings the new requirement states: an out-of-range value fails
   at construction, it is never clamped. Log records through `ClientLogMessages`. A refused start
   logs once per saturation episode, with no per-request WARN flood.
   - Skills: pm-dev-java:java-core, pm-dev-java-cui:cui-logging
   - Persona: implementer
3. **Tests.** A `take` with a wrong or missing binding value is refused and the record survives; single
   use under concurrency; per-source eviction order; refusal at the total bound with
   the existing entries kept; release after a failed start; expiry with the injected clock; limit
   validation. Also a native-image guard if the new types need reflection or runtime initialization. The
   `ClientNativeReflectionMetadataTest` / `ClientNativeRuntimeInitializationTest` pattern applies; a
   class holding `SecureRandom` must not be build-time initialized.
   - Skills: pm-dev-java:junit-core, pm-dev-java-cui:cui-testing
   - Persona: module-tester
4. **Requirement, specification and ADR amendment.**
   - The requirement in `doc/client/requirements.adoc`, appended in document order with its
     traceability row, its place in `doc/client/specification/retrieval-flow.adoc`, the traceability
     row in `doc/client/specification/test-strategy.adoc`, and the store in the concern table of
     `doc/client/architecture.adoc`.
   - The requirement states the browser binding: the application binds the record to a value held in a
     cookie that the browser sends on the callback request. For `response_mode=query` (a top-level
     `GET`) a `SameSite=Lax` cookie suffices; for `form_post`, the engine default, the callback is a
     cross-site `POST`, so the cookie must be `SameSite=None; Secure`.
   - Amend ADR-0033 (operator decision 2026-12-14). Q8: the callback exemption from the `Origin` /
     `Sec-Fetch-Site` check holds only because the pending login is bound to the browser as above; the
     `state` check alone does not give that. State too that the pending-login store is an engine seam in
     `token-sheriff-client` (correct "the session module's pending-login store").
   - New rows in `doc/LogMessages.adoc` and `doc/developer/test-impl-mapping.adoc`, and threat-model
     entries in `doc/client/threat-model.adoc` for exhaustion of this store and for login CSRF. API
     Sheriff's BFF-20 itself moves to `doc/bff/` with the BFF plans (ADR-0033 Q10).
   - Skills: pm-documents:ref-asciidoc, pm-documents:ref-documentation
   - Persona: documenter
5. **Complete the no-shim rule in `retrieval-flow.adoc`** (folded 2026-11-24 from PLAN-15's landing; the epic's
   standing rule puts a residual into the staged plan that fits by content). PLAN-15 restored the general rule at
   `doc/client/specification/retrieval-flow.adoc:229-234` but left out two decision points of the deleted ADR-0013
   (read it at `66cecbf4^1`): "source compatibility is not the acceptance test" (a shim that recompiles every caller
   leaves every caller's behaviour unexamined) and "a deprecation window would not narrow the exposure, only date
   it". Add both, in the same section, in the document's own words. Do not revive ADR-0013 and do not reuse its
   number (ADR-0033 is taken by PLAN-01; the next free number is the one after it).
   - Skills: pm-documents:ref-documentation, pm-documents:ref-asciidoc
   - Persona: documenter

**Done when:**

- The store exists, and its browser binding, single-use, eviction and refusal behaviour, new at `9c242518`,
  is covered by tests that fail at `9c242518` (the type does not exist there).
- `./mvnw -pl token-sheriff-client -am verify` is green, including the JaCoCo gate.
- The new requirement is in `doc/client/requirements.adoc` with a test mapping, and ADR-0033 states the
  browser binding and the store's home.
- `retrieval-flow.adoc` states that source compatibility is not the acceptance test for a shim, and that a
  deprecation window only dates the exposure (neither is stated at `0545cffd`).
- The pull request's open Sonar read at the head lists zero new-code issues and zero hotspots left to
  review, with the rules left open named. A failed read is recorded as `unknown`, never as `0`.

## Standing Constraints

- Additive and opt-in. No existing public signature changes, and the fail-closed posture is never
  loosened.
- No cookie, HTTP or session type in this module. The source key is an opaque `String` input.
- Build and test with Maven through the project's build skill. Never run `javac` directly.
- Where the project analyses its pull requests with Sonar, an open Sonar finding is fixed in a pushed
  commit, or DISMISSED ONLY ON THE OPERATOR'S SELECTION. The question tool names each finding key. The
  progress record records the selection as `operator-selected: {issue-key}: {reason}`. The chosen key is
  transmitted through `plan-marshall:workflow-integration-sonar:sonar_rest transition --issue-key {key}
  --transition {falsepositive|wontfix}`. A dismissal the run cannot transmit is a blocker.

## Claim Labels

- OBSERVED: no pending-authorization store exists in the engine; a case-insensitive search for `PendingAuth|pendingLogin|FlowContextStore|FlowContextRegistry` over the repository returned no file — read at `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/flow/FlowContext.java` § `FlowContext` (a single-use record, ADR-0022), leaf search 2026-11-23.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: no pending-authorization type in token-sheriff-client
- OBSERVED: API Sheriff's bounds are `MAX_PENDING_PER_SOURCE = 256` and `FIXED_TTL = Duration.ofMinutes(5)` — read at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/pending/InMemoryPendingAuthorizationStore.java` § line 85 and `PendingAuthorizationRecord.java` § line 97 (orchestrator grep).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: InMemoryPendingAuthorizationStore MAX_PENDING_PER_SOURCE=256; PendingAuthorizationRecord FIXED_TTL=5 min (API-Sheriff 3c57f70e)
- OBSERVED: Audit Notary bounds 10,000 total, 10 min, no per-source share, and frees the slot on PAR failure — read at `Audit-Notary/audit-notary/src/main/java/de/cuioss/notary/audit/security/LoginTransactions.java` § `MAX_PENDING` and `LoginService.java` § lines 134-150 (leaf report).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: Audit-Notary LoginTransactions 10 min, 10000, no per-source share; LoginService.start frees the slot (0aa2799)
- HYPOTHESIS: API Sheriff needs no release because it pushes PAR before storing — confirm/refute at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/login/LoginFlow.java` § lines 157-167 (verify-at-outline); the `release` operation stays either way, because Audit Notary stores first.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: LoginFlow.initiate authorizes before it stores
- HYPOTHESIS: `FlowContext` is runtime-initialized in native image and the new store type needs the same treatment — confirm/refute at `token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties` § `--initialize-at-run-time` (verify-at-outline).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: native-image.properties lists FlowContext; store needs it only if it holds a static Random
- OBSERVED: `retrieval-flow.adoc:154-159` carries the refusal, the `@Deprecated` refusal and the scope limit, and neither "source compatibility is not the acceptance test" nor the deprecation-window rationale — read at `doc/client/specification/retrieval-flow.adoc:154-159` at `0545cffd`; ADR-0013 stated both as decision points 1 and 2, read at `doc/adr/0013-Reject_a_compatibility_shim_that_would_resurrect_a_removed_silent-drop_defect_class.adoc:39-40` at `66cecbf4^1` (orchestrator, 2026-11-24).
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: retrieval-flow.adoc:229-234 lacks both ADR-0013 decision points
- Verify-first clause: the defaults are ADR-0033's (PLAN-01). If PLAN-01 has not landed, stop and do not invent them.
  - verdict: corroborated | checked_at: 2b1f0996 | by: client-framework-aspects/cleanup | rescoped: n/a | evidence: ADR-0033 Q3 decides 5 min, 256, 10000

## Expected Surface

- HYPOTHESIS: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/pending/` — new package (verify-at-outline; the name is the implementer's to choose)
- HYPOTHESIS: `token-sheriff-client/src/test/java/de/cuioss/sheriff/token/client/pending/` — new tests (verify-at-outline)
- OBSERVED: `token-sheriff-client/src/main/java/de/cuioss/sheriff/token/client/internal/ClientLogMessages.java`
- OBSERVED: `token-sheriff-client/src/main/resources/META-INF/native-image/de.cuioss.sheriff.token/token-sheriff-client/native-image.properties`
- OBSERVED: `doc/client/requirements.adoc`
- OBSERVED: `doc/client/specification/retrieval-flow.adoc`
- OBSERVED: `doc/client/specification/test-strategy.adoc`
- OBSERVED: `doc/client/architecture.adoc`
- OBSERVED: `doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc`
- OBSERVED: `doc/client/threat-model.adoc`
- OBSERVED: `doc/LogMessages.adoc`
- OBSERVED: `doc/developer/test-impl-mapping.adoc`

## Dependencies and Sequencing

- Depends on: PLAN-14, PLAN-01
- Sequencing note: PLAN-14 is the documentation baseline and runs first; PLAN-01 (ADR-0033) fixes the defaults.
- Overlaps with: PLAN-04 on `doc/client/requirements.adoc`, `ClientLogMessages.java`,
  `doc/LogMessages.adoc`, `doc/developer/test-impl-mapping.adoc` and other documents. Run the two in sequence.
- Adjacent to: `flow/AuthorizationCodeFlow.java` and `flow/ParClient.java` (the store holds their
  `FlowContext` but changes neither); PLAN-08 consumes the store at the BFF edge.

## Hand-Off Command

```text
/plan-marshall task="implement .plan/orchestrator/client-framework-aspects/plans/PLAN-03-pending-authorization-store.md"
```

## Write-Boundary

The plan implementing this spec touches only its own repository source and tests. It creates and edits
NO file under `.plan/orchestrator/` other than its own `inbox/{sender}-{seq}` message. The orchestrator
owns every other ledger write. The plan reports its outcome through its PR and its inbox message. See
`persona-plan-orchestrator/standards/orchestration-model.md` § Ledger Write-Boundary.
