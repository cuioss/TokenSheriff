# Landing Analysis: PLAN-09 — `token-sheriff-bff-quarkus`: CSRF, SecurityIdentity, hooks, limits, token refresh, PLAN-08 minors

epic: client-framework-aspects
workstream: WS-04
pr: #1040 (https://github.com/cuioss/TokenSheriff/pull/1040), merged through the merge queue as `ea419013`

> Landing record for one shipped plan. Written 2026-12-23 by the `analyze` verb (inbox scan, messages
> `rb-09-bff-csrf-identity-and-hooks-001.md` and its correction `-002.md`) after checking the run's claims against git,
> the CI abstraction and the merged code. The run's own report is a lead, not a fact. Run with `/land-spec`.

Paths: `R/` is `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/src/main/java/de/cuioss/sheriff/token/bff/quarkus/`.

## Deliverable Fidelity vs Spec

Spec: `plans/archive/PLAN-09-bff-csrf-identity-and-hooks.md`. Evidence: the diff `ea419013^..ea419013` (75 files, +7260 −159;
the correction message is right).

| Deliverable (spec) | Verdict | Evidence |
|--------------------|---------|----------|
| 1. BFF-4 CSRF check | shipped-as-specified | `R/BffRoutes.java:146-171`, `R/CsrfDefence.java`, `R/BffEndpoints.java:256-266` |
| 2. BFF-5 SecurityIdentity | partial | `R/BffAuthenticationMechanism.java`, `R/SessionGate.java`; the `401` lacks its body on JAX-RS endpoints (L3-1) |
| 3. BFF-6 hooks, BFF-7 answers | shipped-as-specified | four SPIs with replaceable defaults |
| 4. Tests | shipped-as-specified | gaps: L2-1 to L2-3 |
| 5. `doc/bff/` | shipped-as-specified | three documents; statements the code contradicts: L3-1, L3-5, L3-6, L3-8 |
| 6. BFF-10 token refresh | shipped-as-specified | `R/SessionGate.java:104-137`, `R/SessionRefresher.java`, `R/SessionSideTable.java` |
| 7. PLAN-08 minors (a) to (f) | shipped-as-specified, one clause not met | the clause in (b) on a foreign page: L3-6 |

## Three-Layer Analysis

The reading is **by reading, no build, no test run, no write**.

- **Dispatch:** one read-only leaf (`execution-context-level-3`, `orchestrator.analyze`) — reason: 7,260 lines of request-side
  security code are the depth the dispatch rule exists for.
- **Re-read by the orchestrator** at `ea419013`: L3-1 to L3-11, L2-1 and answers a, b, c, d, e below. L3-1 and L3-2 also in the
  Quarkus 4.0.2.1 class files. L1-1, L1-2, L2-2, L2-3, L3-12 to L3-15 and answers f and g stand as the leaf's reading.
- **Verdict:** layer 1 findings (1 minor, 1 info); layer 2 findings (2 minor, 1 info); layer 3 findings (1 major, 7 minor,
  7 info; no blocker).

### Layer 1 — Specified

| Finding | Claim | Verdict | Polarity | Evidence |
|---------|-------|---------|----------|----------|
| L1-1 (minor) | The spec's BFF-6 refuses `//` anywhere, its re-grounding note names `ReturnAddresses`, which refuses only a leading `//`. Code and documents follow the latter; no open redirect | checked | refutes | `R/ReturnAddresses.java:61` |
| L1-2 (info) | "No `recordAccess` on a refused request": a `403` by a role policy comes after admission and counts as access; stated by the run and in the requirements | checked | refutes | `R/SessionGate.java:150` |

**Layer 1 verdict:** findings — 2

### Layer 2 — Implemented

| Finding | Claim | Verdict | Evidence |
|---------|-------|---------|----------|
| L2-1 (minor) | The boot test for the long logout token expects the same `400` an unread body gives, so it does not show that the token was read | checked | `BffBackChannelLogoutBootTest.java:74-83` |
| L2-2 (minor) | Refresh with `private_key_jwt` is wired and has no test | checked by the leaf | `R/TokenSheriffBffProducer.java:333-334` |
| L2-3 (info) | No booted test replaces `ReturnAddressPolicy` or `StepUpRequirement` by an application bean | not shown by reading | — |

**Layer 2 verdict:** findings — 3

### Layer 3 — Correct

| Defect | File:line | Triggering input | Effect | Severity |
|--------|-----------|------------------|--------|----------|
| L3-1 | `R/BffAuthenticationMechanism.java:119-126` | a request without a session to a REST endpoint protected by `@Authenticated` or `@RolesAllowed` | RESTEasy's exception mappers ask `getChallenge`, not `sendChallenge`; it returns a bare status, so the `401` has no body and no `login` address (BFF-5, `doc/bff/requirements.adoc:170`). A navigation's `302` lacks `Referrer-Policy` and `no-store`. The tests protect by HTTP permission only. Read for RESTEasy Classic; Quarkus REST, which Audit Notary uses, was not available to read | major |
| L3-2 | same class | the extension on the class path, on or off, in an application on Quarkus's implicit Basic authentication | Quarkus registers Basic as a default bean, which any other mechanism displaces: Basic credentials are ignored, requests get `401`. Fails closed | minor |
| L3-3 | `R/BffAuthenticationMechanism.java:98,124` | an `authenticated` permission on `/*` | the extension's own paths are never authenticated and get no `permit`: the login start redirects to itself and logout answers `401`. Not documented | minor |
| L3-4 | `R/BffRoutes.java:222-229` | an application-wide `BodyHandler` ahead of the back-channel route | the body is consumed, `context.body()` is not asked, every provider logout answers `400`. PLAN-08's code read it | minor |
| L3-5 | `R/BffAuthenticationMechanism.java:108-109` | a refresh that finds the session gone, on a path that needs no login | the clearing cookie goes out without `Cache-Control: no-store` | minor |
| L3-6 | `R/BffEndpoints.java:174-201,447` | a foreign page navigates to the login start while the provider has a single-sign-on session | the login completes silently and replaces the session, normally for the same user; a step-up is lost. Contradicts deliverable 7 (b) and `requirements.adoc:93-94`; the test checks the start request only | minor |
| L3-7 | `R/SessionGate.java:113-119` | a slow token endpoint | the lock is held across the token request, so every session on the same one of 64 locks waits with a worker thread each | minor |
| L3-8 | `ParClient.java:148` through `R/BffEndpoints.java:178` | a wrong client secret with PAR, the default when offered | `502` and "provider unusable" at the login start; the new ERROR 202 is never reached | minor |
| L3-9 | `R/BffEndpoints.java:483` | a custom return-address policy that throws at the end of a step-up | the session is re-issued and the answer carries no new cookie | info |
| L3-10 | `R/SessionSideTable.java:106` | an augmentor that returns a null value | `500` after the session was bound | info |
| L3-11 | `R/BffRoutes.java:207-212` | forwarding on, but the proxy is not a trusted one | no warning | info |
| L3-12 | `R/config/BffSettings.java:116-130` | an application's own route at a switched-off extension path | no CSRF check or no identity there; reported by the run | info |
| L3-13 | `R/BffRoutes.java:222-248` | a provider that sends `Expect: 100-continue` | may stall; not shown by reading | info |
| L3-14 | `R/BffAuthenticationMechanism.java:97` | `quarkus.http.auth.proactive=false` | access and refresh happen only when the identity is used; not shown by reading | info |
| L3-15 | `R/BffAuthenticationMechanism.java:129` | bearer authentication beside the extension | which challenge a bearer client gets depends on the mechanisms' order; not shown by reading | info |

**What held:** no CSRF bypass, open redirect, hook that fails open, or secret in a log or problem body was found.

**Layer 3 verdict:** findings — 15

### Points the epic asked this landing to settle

| Point | Answer |
|-------|--------|
| a. A refused logout sends no clearing cookie | holds: `R/BffEndpoints.java:260-265` returns before one is built |
| b. `HANDLE_RETIRED` clears no cookie | holds: `R/SessionGate.java:130-132` |
| c. One shared coordinator | holds; rebuilt when the metadata changes, the 30-second bound survives that |
| d. No `expires_in` | one token request per session in 30 seconds, in a row or at the same time |
| e. Client authentication of the refresh | the extension's own (`R/TokenSheriffBffProducer.java:333`) |
| f. Refused requests and session-info polls | neither renew nor refresh; exception L1-2 |
| g. The run's two session-module races | real in the code. A step-up between the two reads: very unlikely, harmless unless the provider then refuses. `GONE` for a living session after two step-ups: practically unreachable; after a newer login in another tab: low |

### Conformance to the Project's Own Rules

| Rule source | Rule | Verdict | Evidence |
|-------------|------|---------|----------|
| spec Standing Constraints | CSRF cannot be switched off; hooks, not implementations | conforms | leaf; `R/CsrfDefence.java` re-read |
| `AGENTS.md` | documented log records, sanctioned broad catch, classes at or under 500 lines, `@NullMarked` | conforms | leaf (largest class 500 lines) |
| code and governing document agree | — | deviates | L3-1, L3-5, L3-6, L3-8 |

## Metrics and Anomalies

- Tokens: `unknown`, so the landing is incomplete on that key. Model `claude-fable-5-2`, effort high, plugin 0.1.2315.
- (c) and (e) have no red run at `b58a0ba8`; by reading, both tests would fail there.

## Routing and Merge Behavior

- Review: CodeRabbit. `unresolved_review_threads` 0, reproduced. `review_body_findings_total`: the run counts 17, `review-gate`
  reports 0 — `undecidable`, as before. Handled 17: not re-verified. Sourcery refused the size.
- Commits without a formal review, by the run's report: `33ea6649`, `948f75c3`, `eeef2eeb` (checked in replies only).
- CI/merge: the merge-group run 51440775603 concluded `success`. Halt-answer provenance: none.
- Sonar: the run's 0 is **not re-verified** (`undecidable`, `head_revision_unavailable`; analysis revision `eeef2eeb`).
- No security audit ran on this code.

## Reconciliation Actions

- [x] row `status` → `shipped`; `pr`, `landing`, `plan_marshall_plan_id` stamped
- [x] `epic.md` narrative reconciled; the PLAN-08 minors and two watches retired to `history.md`
- [x] PLAN-10 re-grounded, its surface corrected
- [x] resume anchor updated; `queue-view.md` regenerated

## Follow-Ups

Profile `default`: nothing becomes a spec without the operator's word.

- L3-1 to L3-8, L2-1 and L2-2: Open Defect in `epic.md`, reported to the operator, proposed for PLAN-10.
- L1-1, L1-2, L2-3 and the infos stay here.
