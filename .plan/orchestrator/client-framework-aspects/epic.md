# Epic: Client framework aspects — session and BFF layers above the engine

slug: client-framework-aspects

> Hand-written narrative for one epic under `.plan/orchestrator/client-framework-aspects/`. The layout and
> authority contract live in the central standard — see
> `persona-plan-orchestrator/standards/orchestration-model.md`. The ledger JSON files
> (`status.json`, the `queue/{PLAN-ID}.json` rows) and `resume_anchor.md` are the machine
> authority; any statement here that conflicts with them is stale prose.
>
> START HERE and the Ordered Queue are not in this file. They live in the generated,
> git-tracked `queue-view.md` next to it (see the Persist / Stop-Resume Contract in that
> standard). `queue-view.md` is never hand-edited. A merge conflict in it is never merged by
> hand: merge the source files, run
> `python3 .plan/execute-script.py plan-marshall:plan-orchestrator:orchestrator regenerate-view --slug client-framework-aspects`
> on the merged tree, and `git add` the result.

> **Condensed 2026-12-27** (twice; before: 2026-12-07, 2026-12-24). The full narrative up to that date is kept verbatim in `history.md`
> (generation 4). Each digest below cites the range it stands for as `history.md:START-END`.

## Vision

Two consumers of the confidential-client engine have each built the browser-facing layer of a
backend-for-frontend (BFF) themselves:

- **API Sheriff:** the `bff` package, 66 files, 16,413 lines; it pins Token Sheriff 0.9.10.
- **Audit Notary:** about 2,300 lines across its `security` and `web` packages; it pins 0.9.10.

Both built a session store, a store of pending logins, logout with revocation, CSRF and a return-address
check, and they differ in ways no decision accounts for. Audit Notary also lacks back-channel logout,
refresh, session bounds and per-source fairness, all of which API Sheriff hardened.

This epic gives Token Sheriff those framework aspects, so that no consumer re-implements a protocol or
session rule:

- **Part A:** five engine seams in `token-sheriff-client`, all shipped: CLIENT-34, -35, -37 (the pending-authorization
  store), -38 (the refresh disposition table) and -39 (the logout step). The next free id is CLIENT-40.
- **Part B:** a framework-neutral `token-sheriff-session` module (SESSION-1 to SESSION-3 shipped with PLAN-05, #998).
- **Part C:** a Quarkus extension, `token-sheriff-bff-quarkus`, shipped with PLAN-08 to PLAN-10 (#1033, #1040, #1042).

A decision record (ADR-0033) gates Parts B and C. It must weigh the Quarkus OIDC extension in web-app
mode, which no project document has compared so far.

**Done** means three things:

- Parts A, B and C are released, or the ADR has declared a part out of scope.
- Each consumer has a hand-off note naming what it can delete against which release.
- The client docs no longer say "we do not build a BFF here" without the ADR's qualification.

**The consumer side is not in this epic** (operator decision, 2026-11-23). API Sheriff and Audit
Notary delete their copies in their own repositories, after pinning the release that contains the
replacement. The source proposal is `sources/client_addendum.md`. Its corrections against the
code are in `sources/corpus-analysis-2026-11-23.md`; read that first, since several addendum
claims did not hold.

## Queue annotations

- **All 26 plans have shipped** (`landings/`). The queue is empty, nothing is staged and no Open Defect is left. PLAN-26, the last one, landed on
  2026-12-27 as #1087 (`2a1c4868`); see `landings/PLAN-26.md`. The former notes: `history.md:2247-2256`.
- **The epic is ready to close; the close waits for the operator's word.** Then, in this order:
  1. close and archive the epic, send `handoff/quality-report-2026-12.md` to that epic's inbox, land the ledger;
  2. the operator cuts 0.9.11, after the watch on `cui-http` 3.4 is settled;
  3. send `handoff/api-sheriff.md`, `handoff/audit-notary.md` and `handoff/nifi-extensions.md` with the release number.
- **Operator's rule (2026-12-26): plans of the epic `quality-report-2026-12` start only after this epic is closed.**

## Decisions

- 2026-11-23 — Epic created from the operator's request. The source proposal `doc/client_addendum.md`
  (untracked, never committed) was moved into `sources/client_addendum.md`.
- 2026-11-23 — The corpus read ran as four read-only leaves, one per repository: API Sheriff, Audit
  Notary, pm-mcp-clients and the Token Sheriff baseline. One envelope would have exceeded a leaf's
  context. Every load-bearing claim was spot-checked in the orchestrator before it was recorded.
- 2026-11-23 — `parallelization_scope = 2` (operator).
- 2026-12-22 — Plans are launched with `.claude/skills/land-spec/SKILL.md`, not `/plan-marshall` (operator). The emitted
  form is `/land-spec <spec> effort=<level>`, with `<spec>` the ledger-worktree path (the copy on `main` is older until
  `land` runs). The queue rows carry `lane=runbook`; emit them in the `land-spec` form, not the
  `/plan-marshall-runbook-lane` form. PLAN-07's forced-in security audit is carried as a gate in its spec header, run by a
  fresh security-expert agent, since `land-spec` has no `finalize-step-security-audit` step.
- 2026-12-22 — **Inbox drain: 8 findings from the ad-hoc `prompt-audit` session.** `-001` and `-002` are recorded as
  Open Defects (not folded, operator's word needed). `-003`, `-004`, `-006`, `-007`, `-008` concern plan-marshall and
  were filed in its `lessons-routing` inbox as `client-framework-aspects-091` to `-095` under the 2026-11-24 standing rule
  (uncommitted there until that repository's own `land`). `-005` (word caps in the third-party `mattpocock-skills`
  `code-review` skill) is discarded: no cuioss repository owns it.
- 2026-12-22 — **PLAN-10 widened (operator).** Folded in: the missing module documentation of `token-sheriff-session`,
  the two integration-container defects (the third, the overwritten `LOG_TARGET_DIR`, on 2026-12-23), and an integrator's guide that shows clearly how to integrate the layer, with
  diagrams for orientation. The guide is the extended deliverable 4; the other two are deliverables 5 and 6. PLAN-10
  stays unsplit at 6 deliverables: the operator folded them into this plan, two of the additions are documentation of
  the same subject, and the standing rule's cap is 10. The guide is read as covering the Quarkus extension and, in one
  section, the session module without it.
- 2026-12-23 — **PLAN-20 staged (operator): the cleanup plan.** It takes PLAN-10's former deliverables 5 (session
  module docs) and 6 (start script), plus PLAN-07 L3-1 (`max_age=0`), L3-2 (`GONE` after a step-up) and the Javadoc
  L3-3, so the free slot beside PLAN-08 is used. PLAN-10 is back to 4 deliverables and depends on PLAN-20. The
  operator passed a note to the running PLAN-08 session: a cross-site check on the step-up start, the `max_age=0`
  workaround, and `job_status` on build waits.
- 2026-12-23 — **PLAN-09 takes the PLAN-08 minors as deliverable 7 (operator):** L3-1, L3-4 to L3-8, L2-1 and L2-2. It
  stays unsplit at 7 deliverables: the fixes are small and in the module the plan already changes, a separate plan would
  have to wait for it, and the standing rule's cap is 10. The findings against the session and client modules stay unplanned.
- 2026-12-23 — **Three operator decisions after the PLAN-20 landing.** (1) PLAN-09 takes token refresh as deliverable 6
  (BFF-10). The operator also approved the expired-session sweep; it is not added, because PLAN-08's branch already
  runs it once a minute (`BffRoutes.java:60,115`, read at `5c7108d5`); check it at the landing. The deliverable also
  bounds refreshes for a provider without `expires_in` (PLAN-06 L3-4), which the wiring would otherwise turn into one
  token request per browser request. (2) PLAN-10 takes PLAN-20 L3-1 to L3-4 as deliverable 6. (3) ADR-0033's CI mitigation
  is amended, not the suite narrowed: PLAN-10 deliverable 5. Both plans stay unsplit at 6 deliverables: the additions
  are small, touch what the plan already changes, and a split would cost another review and lane run each.
- 2026-12-24 — **Java 27 leaves the build matrix (operator)**, #1046 (merged, `e85035ec`), written by the orchestrator on the operator's order; the return is a
  dated task under Watches (2026-12-26).
- 2026-12-24 — **The operator answered the four open questions.** (1) 0.9.11 is released after this epic is archived. (2) A default squash
  message: set on 2026-12-24 for TokenSheriff with the operator's yes, pull request title with an empty body (before: title and PR body). (3) The PLAN-03 ADR candidate becomes
  ADR-0034, TokenSheriff #1044 (merged, `ea244474`), written by the orchestrator on the operator's order. (4) The stale ADR-0032 citations are corrected in
  Audit Notary #237 (`f1d2ea78`) and API Sheriff #734 (`1547a67d`), both merged; the open defect is retired. #237 also corrects three requirement ids that Audit Notary held in their
  planned numbers (CLIENT-31, -32, -33 are CLIENT-37, -38, -39). #1044 adds one line to `doc/README.adoc`, which PLAN-21 may also touch.
- 2026-12-24 — **PLAN-10 landed (#1042, `d4856a4e`); its findings go into PLAN-21.** They fit deliverables 8 and 9 by content, so the count stays at
  ten; the cap of the standing rule is reached and nothing further fits. The leaf of the landing analysis rated the step-up example a blocker;
  recorded as major, because it is example code in a guide and a test application and nothing of it is released.
- 2026-12-24 — **handle-open, threshold 90 (knob).** Decided by the orchestrator, each on a fact read in this run:
  - **Retired:** the native build on a real consumer. Audit Notary dropped its own registration in #22 (`40444c6`), and the native
    integration tests, which log in against Keycloak, passed on that pull request.
  - **Stay armed, trigger not met:** Java baseline (NiFi's `main` still builds with release 21 and its image uses JDK 21); OAuth of the web
    adapter (L-2 is still deferred); the native public client (the gateway spike has not run); the repository split-out (the longest CI
    job of #1040 took about 8 minutes against the limit of 20, and no release carries the new modules yet); the ADR-0031 limit (accepted by the operator).
  - **Carried by PLAN-21:** the shared integration-test stack and the missing security audit. The backlog check and the audit question in the
    anchor are answered by the operator's order for PLAN-21.
  - **Put to the operator, one per turn:** when to cut the next release, the squash message, the ADR candidate of PLAN-03, and the stale
    ADR-0032 citations in Audit Notary and API Sheriff.
- 2026-12-24 — **cleanup and condense (operator).** Cleanup re-grounded PLAN-21 (7 claims: 6 corroborated, 1 unverifiable) and left PLAN-10 alone
  because it runs. Condense wrote generation 2 of `history.md`; the snapshot marker of 2026-12-07 was lifted on the operator's order to condense.
- 2026-12-24 — **PLAN-21 staged (operator): one follow-up plan that collects the open findings.** PLAN-10 was started without
  the PLAN-09 defects, so they go there too. It takes every open finding this repository owns: the PLAN-09 defects, the residues of
  PLAN-01 to PLAN-08, PLAN-11 and PLAN-16 to PLAN-20 that still hold, and the security audit of the session and BFF code, which runs
  first. New workstream WS-08. Ten deliverables, the cap of the standing rule; unsplit because the operator asked for one plan.
  Left out: findings other repositories own, limits the operator accepted, and parked features. Info-level findings that need no
  change stay in the landing records. It depends on PLAN-10.
- 2026-12-25 — **PLAN-21 landed (#1045, #1053, #1055; `landings/PLAN-21.md`); inbox drained (1 landing message).** Corroborated against
  git, the CI abstraction and a `review-gate` re-read (0 open threads on each; the lane's 25 body findings against the parser's 0 are
  `undecidable`, and the lane states the difference itself). The Sonar re-read is `undecidable` (head branches deleted); `0` stays the lane's
  claim. Read on three layers by one leaf, the non-info points re-read by the orchestrator:
  - **No blocker.** The audit found one new major (no refresh with `private_key_jwt`), fixed with a booted test.
  - **One major is open and predates the plan (SA-1 of the quality report):** see Open Defects. Reported to the operator; not staged.
  - **5 (h) was declined by the lane without asking:** `CLIENT-38` stays as documented (a session stored again under a new id keeps no
    token), because the `TokenStore` SPI has no lookup by token. The spec said to ask if both answers were defensible; it is not a major.
  - **One hand-off statement of the lane is wrong and is corrected below:** the BFF revokes a replaced grant after a step-up only, not
    after a login.
  - **Split into three pull requests** by the lane, to stay below 100 files each. Ten files outside the declared surface
    (`token-sheriff-client-quarkus`, its deployment module, `token-sheriff-validation-quarkus`); no collision, nothing else was in flight.
  - Claim 6 of the spec is persisted `contradicted`, rescoped: `TokenStore.store` changed its return type (an SPI break, named below).
  - The landing is incomplete at `total_tokens` only (the lane measures none), like PLAN-04 to PLAN-10 and PLAN-20.
  - Retired: the watches on the shared integration-test stack and on the missing security audit.
- 2026-11-23 — Stage everything now: A, the ADR, B and C (operator). Alternatives considered:
  "A plus the ADR now, B and C after" (recommended at the ask), and "A only". Accepted risk: B and C
  may need re-scoping once the ADR lands; the PLAN-01 annotation records that obligation.
- 2026-11-23 — The consumer side is out of scope and recorded as hand-off notes (operator), as in
  `api-sheriff-seams`.
- 2026-11-23 — pm-mcp-clients is not a consumer: it is not an OAuth/OIDC client, and its enforcer
  bans Quarkus, Token Sheriff and OIDC. It is recorded as a Watch.
- 2026-11-23 — Part A was regrouped from five seams into three plans by the code each touches.
  - CLIENT-34 and CLIENT-35 go together, with the ID-token groups accessor, as PLAN-02.
  - CLIENT-31 is alone, as PLAN-03.
  - CLIENT-32 and CLIENT-33 go together, as PLAN-04, both in `lifecycle`/`logout`.
  - Addendum §8.1 is dropped: it shipped in 0.9.10 as CLIENT-30.
  - CLIENT-35 is narrowed to the session selector, because the validator and the `jti` guard exist
    (VALIDATION-13.4 and 13.5).
- 2026-11-23 — Part B was split into three plans and Part C into three, each well under the
  six-deliverable split guard.
- 2026-11-23 — Operator observation: API Sheriff has a client-specific, configurable endpoint that
  tells the browser client about the user and acts as a sentinel for whether the user is logged in.
  - **Verified:** it is `bff/reserved/UserInfoEndpoint` at `oidc.user_info.path`, with
    `ClaimAllowlistFilter` and `IdTokenClaimProjection`, 650 lines plus tests.
    - It returns an allowlist-capped claim view in native JSON types, plus `expires_at`, `auth_time`
      and `acr`.
    - Without a session it answers `401` problem JSON, never a redirect, and every answer is `no-store`.
    - Polling it does not renew the idle deadline (`API-Sheriff/doc/user/bff-session.adoc:647`).
  - Audit Notary's `/api/v1/session` is its domain-laden counterpart (rights, CSRF token, first-login
    flag). It renews the session on every call.
  - **Disposition: fold, no new plan.**
    - PLAN-01 gains ADR question 11, the generic-versus-domain split of the session view.
    - PLAN-08 gains BFF-9, the session-info endpoint, inside its endpoints deliverable.
    - PLAN-09 gains the `SessionViewContributor` hook inside its hooks deliverable.
    - PLAN-10 gains the sentinel IT flow.
  - No deliverable count changed, and the expected surfaces are unchanged: every addition falls inside
    paths already declared.
- 2026-11-23 — The operator confirmed that `UserInfoEndpoint` is the aspect meant, and directed "reuse
  the same aspect". The view moves down a layer:
  - SESSION-10 in `token-sheriff-session` (PLAN-07, deliverable 3, now 5 deliverables) is the one
    framework-neutral implementation, extracted from API Sheriff's already framework-agnostic endpoint.
  - BFF-9 (PLAN-08) becomes a thin Quarkus edge over it.
  - `SessionViewContributor` (PLAN-09) becomes the CDI adapter of SESSION-10's contributor SPI.
  - ADR question 11 is recorded as decided.
  - Both API Sheriff and Audit Notary reuse the same code.
- 2026-11-23 — Repository placement, decided by the operator after an adversarial review
  (`sources/repo-placement-review-2026-11-23.md`; same-repo side 78/100, separate side 55/100): **the
  same repository, with split-out triggers.**
  - **Deciding grounds:** ADR-0001's precedent (no promotion trigger has bitten); the seams and the
    session layer co-evolve during design; snapshot deploys are unreliable, which makes a
    cross-repository build phase fragile.
  - **Accepted cost:** shared versioning means a session or BFF fix forces a validation release.
  - **Rejected alternatives:** a new repository now (`cuioss/session-sheriff`); deferring to the ADR.
  - **Recorded as** ADR-0033 question 12 (PLAN-01).
- 2026-11-23 — Native public-client login (Audit Notary's local MCP gateway, §4.3). The gap analysis
  found the engine has PKCE, `iss`, the endpoint scheme policy, DPoP and rotation, but lacks `none`,
  loopback, RFC 8707, the device grant and the Client ID Metadata Document.
  - **Operator chose option A:** stage only RFC 8707 resource indicators now, as PLAN-11 in WS-02.
    Every client shape benefits from them, the MCP 2026-07-28 revision requires them, and they let one
    refresh token yield audience-restricted access tokens for several services.
  - **Rejected:** a native public-client workstream now (B); deferring everything to a separate gateway
    epic (C).
  - PLAN-11 has 5 deliverables, under the split guard.
- 2026-11-23 — Documentation baseline, the new FIRST work (operator). It covers a full review of every
  document and diagram with the documentation skills (the operator's review prompt), a requirement
  renumbering to monotonic ids (pre-1.0; the module split had broken the order), an ADR review (decision
  versus implementation definition, and reduce), and a drastic compression of the document count.
  - **Measured at `9c242518`:** about 22,800 documentation lines (`doc/` 14,285; module docs 6,098;
    READMEs about 2,400) against about 53,000 lines of main Java. 31 ADRs total 4,982 lines.
  - **Requirement ids are out of order everywhere.** CLIENT runs 1–14, 23–25, 27, 29, 15–20, 28, 30, 21,
    22, 26. VALIDATION lacks 11 and has 12–14 before 9. COMMONS has 17 after 4 and 16 before 13.
  - **The renumbering touches about 171 files**, beyond the 100-file PR ceiling. The operator first said
    "2 PRs", then chose 3 PRs cut by prefix when asked. Rejected: 2 PRs with more than 100 files, and
    dropping requirement ids from the code.
  - **Staged as WS-05:**
    - PLAN-12: review, consolidation and ADR reduction, 5 deliverables. The operator approves the
      target structure before anything moves, and ids are frozen.
    - PLAN-13: COMMONS and VALIDATION, plus an id-integrity guard.
    - PLAN-14: CLIENT, and the guard completed.
  - All 11 earlier specs now depend on PLAN-14. The mitigations are binding in PLAN-05 (ArchUnit,
    opt-in artifact) and PLAN-08 (CI scoping, a CI-time measurement).
- 2026-11-24 — **Standing rule for residuals (operator): fold, and open a container only when nothing fits.**
  A finding, declined review comment or follow-up a landing leaves behind (layer-2 and layer-3 findings of
  `analyze`, and the follow-ups of a plan's finding message) goes into the staged plan that fits it BY CONTENT,
  as a further deliverable, and the Expected Surface is updated in the same edit. Only when the fitting plan
  would exceed 10 deliverables, or no staged plan fits, is a follow-up plan staged as the CONTAINER for the
  module(s) concerned; later residuals of those modules are appended to that container until it reaches 10
  deliverables. Details:
  - A plan that only renumbers ids (PLAN-13, PLAN-14) is never a host; "only ids change" is its constraint.
  - A residual that reverses a decision the operator accepted is a Watch, never a deliverable.
  - A layer-3 defect is still reported to the operator at once and is never fixed inline. This rule decides WHERE a
    residual goes, not WHETHER it is staged: that stays the operator's word, and the rule was given for PLAN-15's
    residuals first.
  - First application, PLAN-15's landing (`landings/PLAN-15.md`): refresh-classification documentation (the
    `RefreshFlow.classify` domain, the refusal-kind table, ADR-0010's nonce-retry conditions) folded into PLAN-04
    as deliverable 6, with ADR-0010 added to its surface; the missing no-shim decision points folded into PLAN-03
    as deliverable 5 (`retrieval-flow.adoc` was already in its surface); everything else — validation cache and
    architecture text, ADR-0017, benchmarking documentation and runner, the `DiscoveryResolver` endpoint set — no
    staged plan fits, so PLAN-16 is the container for the validation, benchmarking and client-discovery modules,
    5 deliverables, after PLAN-14. Largest staged plan now: PLAN-04, 6 deliverables.
- 2026-11-24 — **plan-marshall candidate lessons are routed to the plan-marshall repository (operator).** This
  repository's lessons store refuses bundle-prefixed `plan-marshall:*` lessons (`wrong_store`), so the 12 held
  messages were filed into `/home/oliver/git/plan-marshall`'s `lessons-routing` inbox through that repository's own
  `inbox write` (sender type `orchestrator`, sender `client-framework-aspects`, kind `candidate-lesson`), as
  `client-framework-aspects-001` to `-012`, all valid and queued. Mapping: PLAN-12 `-001`..`-005` -> `-001`..`-005`;
  PLAN-12 `-007` -> `-006`; PLAN-12 `-008` -> `-007`; PLAN-15 `-002`..`-006` -> `-008`..`-012`. The originals are
  archived here. PLAN-12 `-006` stays folded into lesson `2026-11-21-13-003` (this store). Two notes were added in
  transit: the orchestrator's verification of the `--changed-paths-file` drift (PLAN-12 `-007`) and the
  cross-reference to it from PLAN-15 `-005`. The files sit uncommitted in that repository's ledger worktree and
  reach its `main` through that repository's own `land`; the `--allow-foreign-store` override was never used. Standing
  rule: a candidate lesson naming a bundle this repository does not own is routed this way, not held.

- 2026-11-25 — **PLAN-13 landing reconciled** (`landings/PLAN-13.md`; row stamped `shipped`, PR 956). Residuals folded
  under the standing rule: the guard follow-ups (xref targets, file kinds, fall-through test, class size) -> PLAN-16
  deliverable 6, the COMMONS intro sentence -> PLAN-16 deliverable 7; PLAN-14 is a renumbering plan and hosts nothing.
  Recorded only, not staged: the widened `COMMONS-1..9` ranges (accurate: new `COMMONS-5`, the bounded body handler, lives in
  the range's `transport.adoc`) and the squash body's "Clarified when logout revocation occurs" line (the diff there is
  ids only; history is not rewritten). Three layer-3 findings, all minor, reported to the operator in the same turn; the
  orchestrator's own stale-id sweep found no citation of a moved id outside the 33 touched files.
- 2026-11-25 — **Candidate lessons `plan-13-renumber-commons-validation-001` to `-006` disposed.** `-002` (absent versus explicit
  zero) and `-003` (range endpoints, repository root, xref target) promoted to this store as `2026-11-25-06-001` and
  `-002`; `-001` (per-task verification module list), `-004` (installed-script flag drift, folds into this store's
  `2026-11-18-12-002` and `2026-11-21-13-003` as a recurrence on the plan-marshall side), `-005` (pre-push freshness verdict) and
  `-006` (OOM under a disabled build server) routed to `/home/oliver/git/plan-marshall`'s `lessons-routing` inbox as
  `client-framework-aspects-013` to `-016`, under the 2026-11-24 standing rule. They reach that repository's `main` with its own
  `land`.
- 2026-12-07 — **Inbox drain: three API Sheriff reuse findings from the `consumer-seams-0-9-11` epic, folded into PLAN-02
  and PLAN-04 by the operator's choice of placement.** Every claim was corroborated at Token Sheriff `cedbcc06` and API
  Sheriff `1dcfb3ed`. Disposition per message:
  - `-001` -> PLAN-02 deliverable 1: step-up verification against a stored `acr`/`auth_time`, with the same fail-closed
    rules and skew as the ID-token path. The CLIENT-35 note (API Sheriff adopts `LogoutTokenValidator` unchanged, no
    leniency wanted) goes onto deliverable 2's guard-configurability question.
  - `-002` -> PLAN-02 deliverable 6 (new): `StepUpHandler.initiatePushed`. The sender addressed it to PLAN-07, but the
    primitive is engine code in `flow/`; PLAN-07's dependency note now tells SESSION-8 to use it.
  - `-003` -> PLAN-04: the surviving refresh token goes on deliverable 1 (CLIENT-32 table / `RefreshRedemption`), and a new
    deliverable 7 adds the `RotationResult` granted-scope set and the `EndSessionFlow` state generator.

  The operator rejected two alternatives: a new PLAN-17 for the three helpers, and putting PAR step-up into PLAN-07.
  Split guard: PLAN-02 (6) and PLAN-04 (7) ship unsplit, recorded in each spec's Claim Labels. Each addition is a
  few lines in a package the plan already changes, so splitting would only add lane runs. Surfaces were updated in the
  same act (`corpus surfaces`: PLAN-02 11 entries, PLAN-04 17). Largest staged plan is now PLAN-04, with 7 deliverables.
  Consequence: PLAN-04's two helpers wait behind PLAN-01 (ADR-0033), like the rest of PLAN-04.
- 2026-12-07 — **Dependency declarations made machine-readable; plan-marshall tool defects routed out (operator).**
  - The `Depends on:` bullet of every live spec (PLAN-01 to PLAN-11, PLAN-14, PLAN-16) now lists plan ids only. The
    prose moved to a `Sequencing note:` bullet beside it. `corpus dependencies` reports `parsed` for all 13.
  - The two plan-marshall defects seen during the drain went to `/home/oliver/git/plan-marshall`'s `lessons-routing`
    inbox as `client-framework-aspects-017` and `-018`:
    - `-017`: `corpus append-deliverable` writes its Done-when onto the `**Done when:**` label line.
    - `-018`: `corpus spec-skills` fails with `No module named 'extension_base'`.
  - They were landed there by plan-marshall PR #2115 (merge `5ee28955`); this epic no longer tracks them.
  - A third, carried over from `consumer-seams-0-9-11`, followed on 2026-12-07 as `client-framework-aspects-019`:
    `inbox write --target-plan` validates through the lowercase-only `PLAN_ID_RE`, so a ledger row id (`PLAN-NN`)
    is always refused with `invalid_target_plan`. Landed by plan-marshall PR #2116 (merge `562488f2`).
  - After the executor was regenerated (plan-marshall 0.1.2253, 2026-12-07), `corpus spec-skills` runs again and reports
    `emit_allowed: true` for PLAN-14 and PLAN-17 to PLAN-19, so their hand-filled `Skills:` lines are confirmed.
- 2026-12-07 — **`consumer-seams-0-9-11` merged into this epic (operator): one orchestrator for release 0.9.11.**
  Its three staged plans moved here unchanged in substance as PLAN-17 (from its PLAN-01), PLAN-18 (PLAN-02) and
  PLAN-19 (PLAN-03), in the new workstream WS-06. None had launched. Reasons: PLAN-14 and its PLAN-02/03 edit the
  same client sources, and a `Depends on:` line cannot name a plan in another epic; two epics with
  `parallelization_scope` 2 each could put four plans in flight on one repository; and it had already routed its
  step-up and logout findings here. Its rows were `transferred` and the epic closed. On 2026-12-08 the operator had its
  tree removed outright (no work happened in it; PLAN-17 to PLAN-19 here carry everything it held). API Sheriff's ledger (`api-sheriff-tokensheriff-dedup`) was repointed to
  PLAN-17 to PLAN-19 of this epic in the same change.

- 2026-12-08 — **PLAN-16 and PLAN-17 shipped; inbox drained (26 messages).**
  - Landings: `landings/PLAN-16.md` (#977, 7/7) and `landings/PLAN-17.md` (#978, 5/5). Both complete; review numbers
    re-read (differences `undecidable`, records predate the merges). Layer 3: no production defect; minors only, incl.
    requirement-id guard false negatives (PLAN-16 L3-1..L3-4) and a threat-model over-claim (PLAN-17 L3-2), kept in the
    landing records under profile `default` pending the operator's word.
  - **ADR number collision:** PLAN-17 allocated ADR-0032, the number every session/BFF spec had reserved for PLAN-01.
    60 references in PLAN-01, PLAN-03 to PLAN-11, WS-01, WS-04 and this file now say ADR-0033; PLAN-01 claim 0 is
    `contradicted`, rescoped. External citations are an Open Defect.
  - 24 candidate lessons: TokenSheriff lessons `2026-12-08-08-001` (pre-commit reverts test `throws`), `-002`
    (trace behavioural doc sentences to code; folds PLAN-16 -004/-012 and PLAN-17 -010), `-003` (sweep tests through
    the collection entry point), `-004` (ADR Status line stays bare); recurrences recorded on `2026-11-18-13-004`,
    `2026-11-20-15-001`, `2026-11-21-13-003`. Thirteen plan-marshall defects routed to plan-marshall `lessons-routing`
    as `client-framework-aspects-022` to `-032` plus revision 2 of `-021` (plan-marshall PR #2122, `4a0589fc`).
  - Retired: the "Requirement-id guard reach" Open Defect (PLAN-16 deliverable 6 shipped).

- 2026-12-09 — **PLAN-18 shipped; inbox drained (9 messages: 1 landing, 8 candidate lessons).**
  - Landing: `landings/PLAN-18.md` (#980, 5/5, merge `24bd26b6`). **Incomplete** at three keys (see Open Defects), settled
    by a `review-gate` re-read (0 / 0 / 0). Layer 2: one **major**, the spec and Done-when (ii) name the byte overload
    `load(byte[], KeyPairPolicy)` and it landed as `loadContent`. Layer 3: minors only (L3-1..L3-4, L3-6) and one point not
    shown by reading (L3-5); kept in the landing record under profile `default` pending the operator's word. Layer-1
    verdicts for claims 0..7 persisted on the spec before it was archived.
  - Candidate lessons: `-006` → lesson `2026-12-09-09-001`, `-008` → `2026-12-09-09-002` (both token-sheriff-client).
    Discarded: `-003` (the three `architecture search --content` forms succeed against the live CLI, so the rejection does
    not reproduce), `-004` (`read` declares no `--field`; the persona already carries the rule), `-005` (duplicate of
    `2026-11-05-23-007` and `2026-12-08-08-002`), `-007` (duplicate of `2026-11-15-11-001`). **Held, not consumed:**
    `-001` and `-002`, both for `plan-marshall:phase-3-outline`; the lessons store refused them as a wrong-store filing
    and the override was denied. The route used for plan-marshall defects on 2026-12-08 (the plan-marshall `lessons-routing`
    epic) is the open option; see Open Defects.
- 2026-12-09 — **PLAN-19 shipped (#982, `8acd9d22`); inbox drained (8 messages from `sanitiser-hardening-and-json-escaping`).**
  The landing was corroborated against git, the CI abstraction (25 of 25 checks pass) and a `review-gate` re-read, and
  read on three layers (`landings/PLAN-19.md`): no blocker; the one major is a spec flaw (the Done-when "existing tests
  unchanged" contradicts widening to every `Cf` character, because U+206A..206F were a pinned kept neighbour, so three
  existing test files were edited), the one layer-3 defect is a minor (`renderCauseChain` lets a throwing
  `getMessage()` / `getCause()` escape). Four documents stayed stale (ADR-0022 Decision, `token-decryption.adoc:214`,
  `doc/commons/README.adoc:73`, `doc/commons/architecture.adoc` helper table) and are kept in the landing record.
  Candidate lessons: `-005` → lesson `2026-12-09-13-001` (token-sheriff-validation); discarded `-002` (recurrence of
  `2026-11-17-06-001`, a `weakened_test` on a test-class rename), `-006` (the `--path` flag is not declared on
  `architecture search`; recurrence of never-invent-flags) and `-007` (unverified: its own text says the call was not
  re-derived and the plan workspace is gone); held `-001`, `-003`, `-004` (plan-marshall-owned, see Open Defects).
  Two claims of the spec persisted `corroborated`. PLAN-02 and PLAN-11 each share files with the plan that just
  shipped, so the weight-2 overlap that was expected against running PLAN-19 is gone.
- 2026-12-09 — **PLAN-01 shipped (#983, `b30fb088`, ADR-0033); inbox drained (6 messages from `plan-01-adr-session-and-bff-modules`).**
  Corroborated against git, the CI abstraction (23 of 23 checks pass) and a `review-gate` re-read (0 / 0 / 0; the landing's 3 / 3
  for the body findings is `undecidable`, every record predating the merge), and read on three layers (`landings/PLAN-01.md`).
  The twelve decisions, as the ADR states them: both modules ship (`token-sheriff-session`, `token-sheriff-bff-quarkus`);
  logout revokes the refresh token then the access token, best effort, the local session destroyed first; pending login
  5 minutes, 256 per source, 10,000 total, configurable; session absolute 1 hour, idle 30 minutes, 10,000 total, 10 per subject,
  `SameSite=Lax`, callback `302` (`Strict` an opt-in with a same-origin page); a session holds tokens through
  `TokenLifecycleManager` and `TokenStore`; API Sheriff's sealed-cookie mode stays in API Sheriff behind the binding seam;
  per-process store with a boot notice, no shared-store SPI; `Origin` / `Sec-Fetch-Site` mandatory with the `form_post` callback
  as the one exception, optional anti-CSRF token delivered in the session view, logout `POST` only, back-channel logout on a
  separate receiver; DPoP and `private_key_jwt` opt-in; prefixes `SESSION-*`, `BFF-*`, `CLIENT-*` for engine seams,
  `doc/session/` and `doc/bff/`; one identity and session view in the session module with a contributor hook; same repository,
  shared version, five split-out triggers. Findings: one major spec flaw (the spec's requirement ids collided with PLAN-18's),
  one major layer-3 defect (the callback exemption has no browser binding to rest on) and eight minors; see Open Defects.
  Candidate lessons: `-001` → lesson `2026-12-09-13-002`, `-003` and `-004` merged into `2026-12-09-13-003`; held `-002`, `-005`
  (generic, plan-marshall-owned). PLAN-02 to PLAN-04 and PLAN-05 to PLAN-10 are NOT emitted by this drain: their specs carry the
  stale ids and want the re-grounding `cleanup` performs.

- 2026-12-10 — **PLAN-02 shipped (#986, `15ba1337`, CLIENT-34 and CLIENT-35) and PLAN-11 shipped (#987, `45c1fd0c`, CLIENT-36);
  inbox drained.** Neither has a blocker. Layer-3 defects went to the operator (see Open Defects). Candidate lessons:
  `2026-12-10-05-001` (anchor requirement ids before citing them), `-002` (IT fixture cleanup ownership), `-003` (close every
  `TokenValidator` a test builds); five discarded as recurrences; six held (plan-marshall-owned). Nothing emitted: PLAN-03,
  PLAN-04 and PLAN-05 to PLAN-10 wait for `cleanup`.

- 2026-12-10 — **All plan-marshall findings moved to the plan-marshall repository (operator).** Its `lessons-routing`
  inbox holds them on `main` (cuioss/plan-marshall#2127) as `client-framework-aspects-033` to `-072`: the 13 held messages
  (archived here), the 19 `plan-marshall:*` lessons of this repository's store (removed here, tombstones kept) and 8
  tooling findings from this epic's landings that had no message. The 2026-11-24 standing rule applies unchanged: a
  finding about a bundle this repository does not own is routed there, not held.

- 2026-12-14 — **PLAN-03 candidate lessons disposed (14 messages from `pending-authorization-store`).**
  - Routed to `/home/oliver/git/plan-marshall`'s `lessons-routing` inbox under the 2026-11-24 standing rule
    (uncommitted there until that repository's own `land`): `-001` → `client-framework-aspects-073`, `-002` → `-074`,
    `-003` → `-075`, `-007` → `-076`, `-010` → `-077`, `-011` → `-078`, `-012` → `-079`, `-013` → `-080`,
    `-014` → `-081`.
  - Promoted to this repository's lessons store (component `token-sheriff-client`): `-004` → `2026-12-14-14-001`,
    `-005` → `2026-12-14-14-002`, `-006` → `2026-12-14-14-003`, `-008` → `2026-12-14-14-004`.
  - Discarded: `-009` (the `put` contract omitted a case; recurrence of `2026-12-08-08-002`).

- 2026-12-15 — **PLAN-04 (#997) and PLAN-05 (#998) landings reconciled** (`landings/PLAN-04.md`, `landings/PLAN-05.md`; rows
  stamped `shipped`, PR 997 and 998; each analysed by one read-only leaf, every `checked` point re-read where the landing
  records it). Neither has a blocker or a major.
  - **PLAN-04:** `CLIENT-38` and `CLIENT-39` are taken, the next free id is `CLIENT-40`. The leaf rated the unguarded
    refusal-kind table major; the orchestrator rated it minor, because deliverable 6 itself allows "a same-change update" and the
    Done-when's "guarded against" is the spec's own inconsistency (L1-2). Five layer-3 minors reported to the operator.
  - **PLAN-05:** six layer-3 minors reported to the operator; L3-1 and L3-3 bear on PLAN-06 and PLAN-07.
  - **Candidate lessons disposed (24 messages).** Routed to `/home/oliver/git/plan-marshall`'s `lessons-routing` inbox under the
    2026-11-24 standing rule (uncommitted there until that repository's own `land`): `refresh-disposition-logout-step-003`
    to `-006` merged → `client-framework-aspects-082`, the JMH post-merge wait recurring in the PLAN-04 landing narrative →
    `-083`, `session-module-core-001` to `-004` → `-084` to `-087`. Promoted to this repository's store:
    `refresh-disposition-logout-step-002` → `2026-12-15-17-001`, `-008` (with `-009`) → `-002`, `-010` → `-003`, `-011` → `-004`,
    `-016` → `-005`, `-017` → `-006` (component `token-sheriff-quarkus-integration-tests`), `-018` → `-007`;
    `session-module-core-005` → `-008` (component `token-sheriff-session`). Discarded: `-001` (no rule), `-007`, `-014`,
    `-015`, `-019` (recurrences of `2026-12-08-08-002`, `2026-11-15-11-001`, `2026-11-19-21-001`), `-012` (caught by the review
    that cites ADR-0014), `-013` (settled in the plan).
  - **Cleanup (2026-12-15).** PLAN-06 and PLAN-07 were re-grounded at `16c6d8c7` (header notes: the shipped handle-level
    `SessionBinding`, the internal end seam without a cause, `end` can throw, the three open PLAN-05 findings; PLAN-06 claim 4
    persisted `corroborated`; PLAN-07's cookie-level seam must not reuse the name `SessionBinding`; both Expected Surface
    entries for the module are now `OBSERVED`). The other claims rest on other repositories or unchanged code and stay stamped
    at `2b1f0996` (stale by surface touch, none blocking). Two entries relocated to `history.md`: the PLAN-03 incomplete
    landing record and the compare-and-set persist Watch (positive account: `InMemorySessionStore.replaceIfCurrent`, #998).
    Cross-check: no duplicate and no overlap with live plans. Restart-check: `not_ready` for the uncommitted ledger (committed
    in this turn) and the plan-marshall registry pin (that repository's own).
  - **handle-open (2026-12-15), threshold 90 (knob).** One item decided: the incomplete landing records of PLAN-04 and PLAN-05
    (retire on the positive account of the `review-gate` re-reads). Every other open item stays open and goes to the operator,
    one per turn. Checked on the way: the external ADR-0032 citations are still present in Audit Notary
    (`01-access.adoc:30,491,507`, `authentication-and-identity.adoc:228,341`) and in API Sheriff's ledger.
  - **For the operator, not decided here:** the merge queue builds the squash message from the PR body, so a squash commit
    carries the bot summary and a stale co-author trailer (`-084`). The finalize standard's remedy is a repository default
    message through `ci repo`, a repository-wide setting that needs the operator's word.

- 2026-12-20 — **PLAN-06 (#1009) landing reconciled** (`landings/PLAN-06.md`; row stamped `shipped`, PR 1009; one read-only leaf, the
  orchestrator re-read the points the report marks "re-read"). No blocker and no major: the leaf rated the broken "client unchanged"
  premise major, the orchestrator rated it minor because the operator chose the change and approved the criterion reword.
  - **Corrections to the lane's account:** the pom gates **nine** classes, not eight; **five** test classes are over 500 lines, not
    three (`SessionRefreshInterleavingTest` is new at 603 and `InMemorySessionStoreTest` grew to 939, neither named); the post-merge
    JMH job the lane says it never saw **passed** (run 50685007256). All 25 PR checks pass; `review-gate` gives 0 / 0 / 0, as
    the landing says. The Sonar figure was not re-read (no project key found) and stays the lane's claim.
  - **Not done and not staged:** no security-audit step ran, ADR-0033's dated follow-up still says the session module "does not exist
    yet", and the guard against a coverage include that matches no class is still unbuilt. Watches below; all three are the operator's call.
  - **Candidate lessons (`session-lifecycle-and-termination-001` to `-007`).** Promoted to this store, component
    `token-sheriff-session` (retagged from `plan-marshall:phase-5-execute`, because they are module-code lessons): `-002` →
    `2026-12-20-22-002`, `-003` → `-003`, `-004` → `-004`, `-005` → `-005`. Routed to `/home/oliver/git/plan-marshall`'s
    `lessons-routing` inbox under the 2026-11-24 standing rule (uncommitted there until that repository's own `land`): `-001` →
    `client-framework-aspects-088`, `-006` → `-089`, `-007` → `-090`. **A slip, corrected in the same turn:** the three workflow lessons
    were first filed here with `--allow-foreign-store`, which the standing rule forbids; the three local copies
    (`2026-12-20-22-001`, `-006`, `-007`) were removed and the decision log carries the correction.
  - **For the operator, still open:** the squash commit again carries GitHub's default queue message (the open repository
    default-message decision above), and 0.9.11 is still untagged.
- 2026-12-25 — **SA-1 staged in part, on the operator's word ("stage it as proposed").** PLAN-22 in the new WS-09 carries what the
  `typ` header can settle: the default refusal of a foreign `typ`, the scope of `expected-token-type`, the tests for all pairs and the
  documents. Accepted limit: no refusal by claims and no audience setting for the bearer path, because both need a survey of
  providers; they stay in Open Defects. Four deliverables, lane `runbook`, effort high. Emitted the same day, not confirmed as
  launched. The ledger was landed before as #1066 (`04ecda64`).
- 2026-12-26 — **PLAN-22 landed (#1069, `8e004760`; `landings/PLAN-22.md`); inbox drained (1 landing, 1 notice).** No blocker and no
  major. The lane answered CodeRabbit's request for an explicit acceptance (with `expected-token-type` set, `createIdToken` no longer
  compares the type) with the spec; that is deliverable 2 as the operator approved it, and the acceptance is recorded in the landing.
  The notice of the epic `quality-report-2026-12` (the report left `main` with #1068, `185da3d8`) is settled: the lane left the report
  alone. Not verified by the orchestrator: the Sonar count (undecidable, head branch deleted), the runs of `8e004760` on `main`, the
  two security reviews of the lane. Sourcery did not review.
- 2026-12-26 — **Second part of SA-1 staged, on the operator's word ("stage it accordingly").** The design follows the references the
  operator asked for and not the quality report: RFC 8725 3.11 and 3.12, RFC 9068, OpenID Connect Core, RFC 9700, OWASP ASVS 5.0
  V9.2.2 to V9.2.4 ask for explicit typing, an audience per recipient and rules per kind that exclude each other; none names
  `nonce`, `at_hash` or `c_hash` as a discriminator, so that refusal is dropped. The operator's three conditions are in both specs:
  secure by default and configurable where sensible; documents thorough, brief and precise, with links to the references; the
  configuration surface named for the hand-over to API Sheriff. **Split in two (scope guard):** PLAN-23, five deliverables, the
  validation module; PLAN-24, four, the BFF default. One plan would have had nine, and PLAN-24 touches BFF main code, which needs
  the operator's release. **One default is not strict:** the list of claims an access token must carry is empty by default, because
  no claim is common to the access tokens of all providers; the spec makes the document say so. Not emitted: the operator asked to
  stage.
- 2026-12-26 — **PLAN-23 emitted on the operator's "yes"; PLAN-24 held.** Then the operator's rule: "we will only start quality
  epic plans if this epic is closed". The staged plans of `quality-report-2026-12` therefore do not run beside this epic's plans;
  the note in both specs about merging `main` stays as a safeguard. Filed to that epic's inbox (sender `client-framework-aspects`).
- 2026-12-26 — **PLAN-23 landed as #1073 (`dec3cdcd`), analyzed in `landings/PLAN-23.md`.** No blocker, no major. The lane counts
  4 of 5 deliverables for one sentence in `doc/bff/` that the spec itself put out of reach; PLAN-24 carries it. The hand-over
  entry for API Sheriff, Audit Notary and NiFi is rewritten from the landing's "Configuration surface". PLAN-24 is not emitted:
  the operator has not released main code of the BFF extension.
- 2026-12-26 — **PLAN-24 emitted and started on the operator's word ("24 is running"), landed as #1074 (`cadeaa9f`), analyzed in
  `landings/PLAN-24.md`.** No blocker, no major, one medium left (an unchecked audience beside bearer endpoints). Hand-over rewritten.
  From now on hand-off commands carry no `effort` (operator).
- 2026-12-26 — **Java 27 dropped (operator: "ignore adoptium. drop it").** The watch is retired without a test; `java-versions` stays
  `'["25"]'`, so no CI job covers the Java 27 behaviour. It no longer holds the close of the epic. The comment in
  `.github/project.yml:10-11` still asks to put it back.
- 2026-12-26 — **handle-open, threshold 90 (knob).** Decided by the orchestrator: **SA-1 retired** (confidence 95), on a read of the
  refusal and the default at `cadeaa9f` (`LoginIssuerAudience`, `LoginIssuerAudienceDefault`) and of the guide, which no longer advises
  the client id as an audience; its rest is one entry in Open Defects. The five other watches keep their decision of 2026-12-24.
  Put to the operator, one per turn: the publication of the ledger, then the rest of SA-1.
- 2026-12-26 — **PLAN-25 staged on the operator's word ("stage a final plan for the leftovers"), new workstream WS-11.** Five
  deliverables. Design decision of the orchestrator, for the operator to overrule: the medium is a refusal at start, not a warning,
  because the operator asked for security by default; it is lifted by a required scope, by a setting that tells the kinds apart, or by
  the existing `shared-token-audience-allowed`. Older minors with an owner in the epic `quality-report-2026-12` stay there.
- 2026-12-26 — **Ledger landed on the operator's word**, the unpushed commits of both epics put together into one.
- 2026-12-27 — **PLAN-25 landed as #1078 (`a6d4fa90`), analyzed in `landings/PLAN-25.md`.** No blocker, no major in the plan. One medium
  stays: the start check of the BFF does not see an injected `JsonWebToken` or `Principal`. The spec defined the check that way, and the
  lane documented the limit.
- 2026-12-27 — **Correction: the Java baseline of this repository is 25, not 21.** The watch said 21 and the `handle-open` run of
  2026-12-24 kept it armed after a look at NiFi only. The operator's #1012 (`4175c255`, 2026-12-21) had already moved the build. The watch
  is replaced by an Open Defect, because NiFi cannot load the next release.
- 2026-12-27 — **handle-open, threshold 90 (knob).** Decided by the orchestrator: the rest of SA-1 is retired (confidence 95), on a read of
  the refusal at start, the settings check, the logout check, the Dev UI and the key check at `a6d4fa90`. The minors L3-2 to L3-4 of
  PLAN-25 stay in its landing record (confidence 92): each refuses too much or fails with a poor message, none lets a token through. The
  four other watches keep their decision of 2026-12-24. Put to the operator, one per turn: Java 25 and NiFi, then the injected
  `JsonWebToken`.
- 2026-12-27 — **condense (operator)**, generation 3 of `history.md`; the snapshot marker of 2026-12-24 was lifted for it.
- 2026-12-27 — **NiFi stays on 0.9.10 (operator: "accept it"). Replaced on the same day** by #1083 (below).
- 2026-12-27 — **PLAN-26 staged and emitted on the operator's word ("make a final followup plan for the medium and other remaining issues, so
  we can close this orchestrator"), new workstream WS-12.** Five deliverables. Design decision of the orchestrator, for the operator to
  overrule: an injected `JsonWebToken` or `Principal` is refused at start like the annotations, not only warned of, because the operator
  asked for security by default; it is lifted where every method of the injecting class requires a scope. Found on the way: an injected
  `Principal` in a BFF application is the bearer token's and not the logged-in user's (read, not tested; the plan settles it).
- 2026-12-27 — **Three small findings settled without work (orchestrator):** the owner check of the integration stack sees running containers
  only (a stopped one holds nothing another worktree needs); an `ECDSA` key whose provider withholds the value (none known); no metrics
  ticker for the logout check. A fourth does not hold: PLAN-25's lane wrote that the start check runs after the HTTP server has started,
  but Quarkus opens the socket only after the start event (read with `javap`, `VertxHttpProcessor.openSocket`).
- 2026-12-27 — **`token-sheriff-validation` is Java 21 again (operator, through another session): #1083 (`a5506901`), with cui-http #352
  (`063a0235`).** NiFi can take 0.9.11. Every other module stays on Java 25. Checked by the orchestrator:
  - Release and snapshot builds do not pass `-Dmaven.compiler.release`, so they compile the module at its own level, 21. The snapshot of
    12:45 UTC has class version 69: built before the merge.
  - The runtime dependencies are Java 21 or older, except `cui-http` 3.3, which `cui-java-bom` 2.3.0 manages. 3.4 is merged and not released.
    nifi-extensions pins 3.2 itself, and the module uses nothing that is new in 3.3 (read, not run).
  - The merge queue compiles the module at 25, because it passes the flag. Of the pull request checks only the Sonar job compiles at 21.
    No CI job runs the tests on Java 21; the session did once, locally (its statement).
- 2026-12-27 — **PLAN-26 landed as #1087 (`2a1c4868`), analyzed in `landings/PLAN-26.md`.** No blocker, no major, no medium. The operator withdrew
  its deliverable 5 (Java level in the documents), had the compiler setting of the validation module added, and chose `@Typed` for the ambiguous
  `Principal`. The merge queue now compiles that module at release 21 in spite of its flag (read in the log of run 52166123843).
- 2026-12-27 — **cleanup, condense, handle-open (operator; threshold 90, knob).** Generation 4 of `history.md`; the marker of generation 3 was lifted
  for it. Decided by the orchestrator:
  - **Retired:** the injected `JsonWebToken` and `Principal` (confidence 96), on a read of `findInjectedTokensWithoutScope`, the refusal and the
    boot tests named in #1087.
  - **Passed on to the epic `quality-report-2026-12`** (confidence 93): the three minors of PLAN-26 and the `claimMappers` message.
  - **The four old watches stay armed and go into the freeze as leads** (confidence 92). Each has a home that outlives this epic: ADR-0031, ADR-0033
    (question 12), plan-marshall's `later-improvements.adoc`, and for the native client Audit Notary's ADR-0002 and the note in `handoff/`.
  - **Left for the operator:** the close itself. No other question is open.
- 2026-12-27 — **The hand-off is written per consumer in `handoff/`** (drafts, not sent), checked against `origin/main` of the consumers. Audit
  Notary's `doc/tokensheriff.md` is gone (its ADR-0004 took the place); API Sheriff has deleted two of the classes named below.

## Consumer hand-off notes

Carried over unchanged from `history.md:974-1076`. Nothing here is staged. **The text for each consumer is in `handoff/`,
with superseded advice left out;** this section keeps the details and the sources.

- **Audit Notary, settled:** the copy of these notes in its repository and what it could delete against 0.9.10 (#22): `history.md:2707-2727`.
- **Audit Notary, not a deletion:** a refused request renews the session (`RequestGate.api` → `use()`
  before CSRF and 401), which contradicts SESSION-2. Its fix comes with the adoption of Part C, or
  earlier in its own repository.
- **API Sheriff, deletable against 0.9.10 (its own PLAN-34 in `kidicap-gateway-requirements`):**
  - `bff/login/QueryResponseModeAuthorizationRequestBuilder` (178 lines).
  - `bff/logout/LogoutTokenValidator` and `LogoutTokenReplayGuard` (459 lines), replaced by the
    validation module's (VALIDATION-13.4 and 13.5).
- **API Sheriff, after Part B (PLAN-07):** `bff/reserved/UserInfoEndpoint`, `ClaimAllowlistFilter` and
  `IdTokenClaimProjection` (650 lines) and their tests are replaced by SESSION-10. The gateway keeps only
  its reserved-path registration and renders SESSION-10's framework-neutral outcome in its own pipeline.
  The `oidc.user_info.*` keys map onto SESSION-10's configuration.
- **API Sheriff and Audit Notary, pending logins (PLAN-03, #995), once a release carries `CLIENT-37`:**
  `bff/pending/` and `LoginTransactions` → `PendingAuthorizationStore`. ⚠ The application supplies the source key
  (IPv6 as its /64) and a secret binding value in a cookie (`SameSite=None; Secure` for `form_post`).
- **Audit Notary, after Part C:** `web/SessionResource` shrinks to a `SessionViewContributor` (rights,
  pseudonym, first-login flag). The polled session view then stops renewing the session.
- **API Sheriff and Audit Notary, the session core (PLAN-05, #998, `landings/PLAN-05.md`), once a release carries it:** the module
  is opt-in (BOM comment only). ⚠ `end(handle)` surfaces a failed token clear as an `IllegalStateException` after the session is
  gone, also for an already-expired session; `persist` reports written, gone or superseded, and since PLAN-06 (#1009) `reissue`
  is a compare-and-set too, and a replacement record with another `iss` or `sub` throws `IllegalArgumentException` (PLAN-05
  L3-1 to L3-3 are fixed; the module also gained login replace, refresh, logout and end events); the default clock is the
  wall clock.
- **API Sheriff, later:** move onto `token-sheriff-session` once Part B is released. ADRs 0018, 0043,
  0046, 0058 and 0080 are amended, never deleted. Threats BFF-20 and BFF-21 move to the new threat
  model as the ADR decides.
- **API Sheriff, sealed-cookie mode over the binding seam (PLAN-07):** ⚠ such a binding cannot see that a session ended, so a logout does not
  win over a request in flight. API Sheriff has to say so when it adopts the seam.
- **API Sheriff, security lead to verify there (HYPOTHESIS):** the step-up re-drive replaces the
  session without a subject check, and the widening path compares the subject with `String.equals`.
  Confirm or refute at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/reserved/CallbackEndpoint.java`
  § subject comparison (:415) and destroy-then-bind (:516). CLIENT-34 (PLAN-02) gives it the
  constant-time primitive.
- **API Sheriff and Audit Notary, resource indicators (PLAN-11, #987, `landings/PLAN-11.md`):** `resource` is configured per
  client and overridden per call on authorization and refresh only; the client-credentials grant takes the configured list
  and has no per-call override. ⚠ A session authorized with a per-call list is refreshed by `TokenLifecycleManager` with the
  configured list (PLAN-11 L3-1). Keycloak does not implement RFC 8707. A refused PAR stays a plain `TransportException`.
- **API Sheriff, step-up (PLAN-02, #986):** ⚠ `StepUpChallengeParser` drops a non-numeric or overflowing `max_age` silently, and
  treats a blank `acr_values` as no constraint (PLAN-02 L1-1, L3-1). Read this before deleting `sessionSatisfiesChallenge`.
- **API Sheriff, deletable once PLAN-02 and PLAN-04 are released** (findings from `consumer-seams-0-9-11`, 2026-12-07):
  - `BffRuntimeProducer.sessionSatisfiesChallenge` → PLAN-02 deliverable 1. This also closes the gateway's looser
    rules: a blank `acr_values` and no skew.
  - The step-up PAR sequence in `ScopedEngineFlows.stepUp` and `pushedRedirect` → PLAN-02 deliverable 6. This
    unblocks the change its PR #663 held back.
  - `TokenRefreshCoordinator.refreshedActiveScopes` and `liveRefreshToken`, and `RpInitiatedLogout.newState` →
    PLAN-04 deliverables 1 and 7 (shipped, #997, `CLIENT-38` and `CLIENT-39`; deletable once a release carries them).
    ⚠ Read first: the table keeps the session and revokes nothing when a redemption did not burn the presented token, where
    API Sheriff's ADR-0046 ends it and revokes (a named, deliberate difference). The logout step's WARN latch is one flag per
    step instance, not one per failure reason as `RpInitiatedLogout` latches (PLAN-04 L3-1). `RotationResult.toString()` prints
    `grantedScope` unsanitized (predates the plan).
- **API Sheriff, deletable once 0.9.11 is released** (PLAN-18, #980, `landings/PLAN-18.md`):
  - The private challenge lexer and re-render in `bff/challenge/UpstreamChallenge` → `WwwAuthenticateParser` plus the
    `parseChallenge` entry points of `StepUpChallengeParser` and `InsufficientScopeChallengeParser`. ⚠ The library's
    list path refuses the whole field value when any one challenge in it is malformed (PLAN-18 L3-2): a Bearer challenge
    that follows a malformed other-scheme challenge in the same value is lost. Decide whether the gateway accepts that
    before deleting its own lexer.
  - The PEM parse and the copied P-256 check in `bff/client/ClientSigningKey` → `PemKeyPairLoader.loadContent(byte[],
    KeyPairPolicy)` (⚠ named `loadContent`, not `load`, as the PLAN-18 spec first said) with the typed
    `PemKeyPairRefusedException.Reason`, and `JwkPublicMembers.requireP256Curve` (now public).
  - A hand-built publishable JWK → `PublishableJwk` (CLIENT-33). It checks `alg` against the key family but not `use`/`alg`
    consistency or RSA key strength (PLAN-18 L3-4).
- **API Sheriff, deletable once 0.9.11 is released** (PLAN-19, #982, `landings/PLAN-19.md`):
  - `RuleSupport.renderForMessage` and its escaped cause chain → `ErrorTextSanitizer.escapePreservingUnicode(String, int,
    String)` and `renderCauseChain(Throwable)`. ⚠ Three differences to accept first: the library escapes every `Cf`
    character, so ZWJ/ZWNJ (U+200C/200D), the soft hyphen and U+0600..0605 render as `\u200C` etc. in Persian, Indic and
    Arabic text and in emoji ZWJ sequences (PLAN-19 L1-5); it escapes the backslash as `\u005C`, so a Windows path in a
    message reads `C:\u005CUsers`; and the cause chain is one line of `SimpleName: message` joined by ` <- `, with the
    class name escaped too. A `getMessage()` that throws propagates out of `renderCauseChain` (PLAN-19 L3-1).
  - Every `Character.FORMAT` character and every unpaired surrogate is now escaped by the existing `sanitize` entry points
    (U+206A..206F moved from kept to escaped); invisible characters outside `Cf` (Hangul fillers, U+2800, variation
    selectors) are still not.
  - `JsonStringEscaper` (public, `validation.util`) replaces the client's package-private `JsonEscaper`; output is
    byte-identical.
- **API Sheriff and Audit Notary, ADR-0033 (PLAN-01, #983, `landings/PLAN-01.md`):**
  - ADR-0033 decides Q2 as refresh then access token at logout. API Sheriff's ADR-0080 revokes the refresh token only, so its
    RP-initiated logout differs from the module's rule; Audit Notary already revokes both.
  - Q9 corrects a premise: API Sheriff's ADR-0058 makes DPoP and `private_key_jwt` defaults, while the extension makes both opt-in.
  - Q6 keeps API Sheriff's sealed-cookie mode (ADR-0018 parts iii-v, ADR-0043) in API Sheriff behind the binding seam.
  - The number is fixed: the session / BFF ADR is Token Sheriff ADR-0033, not ADR-0032 (corrected 2026-12-24, see Decisions, for the citations
    to re-point).

- **API Sheriff and Audit Notary, what PLAN-21 changed (#1045, #1053, #1055; `landings/PLAN-21.md`; once a release carries it):**
  the full list is in the archived inbox message `rb-21-open-findings-001.md`, "Changes a consumer can notice". Read these first:
  - ⚠ **SPI break:** `TokenStore.store` returns the bundle it replaced (`Optional<StoredToken>`), so a consumer's own `TokenStore` no
    longer compiles unchanged. `TokenLifecycleManager.store` returns the replaced grant. `AuthenticationResult` (4th component) and
    `StoredToken` (7th) carry `resources`; a refresh names the resources the session was authorized for.
  - ⚠ **An application with an unfit signing key no longer starts:** `PrivateKeyJwtAuth` refuses at construction a key that does not fit
    the algorithm, RSA below 2048 bits and an RSASSA-PSS key restricted to other parameters. `PublishableJwk` refuses `use=enc` with a
    signature `alg` and RSA below 2048 bits.
  - Bearer tokens beside logins: replaced by the PLAN-24 entry (`history.md:2816-2818`). `expected-client-id` refuses a token without `azp`.
  - An ID token whose `iss`, `aud` or `azp` does not match the client is refused by the extension;
    `TokenSheriffClientProducer.idTokenValidationBridge` takes a second argument. A library user without the extension gets this only
    with the two-argument constructor of `IdTokenValidationBridge`.
  - A challenge with an unreadable `max_age` or a blank `acr_values` is refused (this closes the PLAN-02 warning above). A refused PAR has
    types of its own. One exchange with the provider ends after twice the read timeout.
  - `StepUpHandler.initiatePushed` and `SessionStepUp.Initiation.pushed` take a `ParClient`.
  - Session module: `SessionBinding.reissue` takes three arguments and answers `Optional<Reissued>`; `BoundSession`, `StepUpCompletion`
    and `BySession` (third component `subject`) changed. The last five handles a step-up replaced are answered `HANDLE_RETIRED`.
  - BFF: the `401` of an annotation-protected endpoint carries the problem document with `login`. After a back-channel logout, a login,
    step-up or refresh into the same provider session leaves no session for ten minutes (`400`, type `login-refused`). The pending-login
    cookie has a fifth field.
  - **Corrected against the lane's text:** the BFF revokes the replaced access token after a **step-up** only (`BFF-11`,
    WARN `TokenSheriffBff-111`), and the replaced refresh token only when the provider session differs. A login that replaces a session
    revokes nothing (`ServerSessionBinding.bindReplacing`).

- **API Sheriff, Audit Notary and the NiFi extensions, what PLAN-22 changed (#1069; `landings/PLAN-22.md`; once a release carries it):**
  - **Newly refused, with or without a setting** (event `TOKEN_TYPE_MISMATCH`, record `TokenSheriff-143`): `createAccessToken` refuses
    a token whose header `typ` is `logout+jwt` or `dpop+jwt`; `createIdToken` refuses these two and `at+jwt`. Any case, with or without
    `application/`, with a media type parameter or blanks. Of a JWE the inner header is judged.
  - **`expected-token-type` applies to access tokens only** and accepts `application/at+jwt`. A consumer that relied on the setting to
    narrow `createIdToken` loses that. A configured value of `logout+jwt` or `dpop+jwt` fails the
    start since PLAN-25.
  - **Unchanged:** a token typed `JWT`, without `typ` or with another value; `validateWithoutTokenType`; no new setting, API or record.
    Keycloak 26 tokens are not affected. Refresh tokens are not affected: their pipeline does not run the header check (the lane's
    message lists them; `landings/PLAN-22.md` L2-1).
  - SA-1 in its main case: closed by PLAN-23 to PLAN-26 (`history.md:2844-2847`).

- **API Sheriff (and Audit Notary, NiFi), what PLAN-23 changed (#1073, `dec3cdcd`; `landings/PLAN-23.md`):**
  - **Four new settings per issuer**, `sheriff.token.issuers.<name>.*` and the `IssuerConfig` builder. An issuer that sets none of
    them validates as before.

    | Property | Builder method | Type, default | What is refused | Log record |
    |---|---|---|---|---|
    | `expected-access-token-audience` | `expectedAccessTokenAudience(String)` / `(Set<String>)` | list (csv); empty: access tokens are checked against `expected-audience` | an access token with none of the values in `aud` (`AUDIENCE_MISMATCH`) or without `aud` (`ACCESS_TOKEN_AUDIENCE_MISSING`, unless `access-token-audience-optional` or the `azp` fallback). At build: a blank value; ID tokens left without any expected audience | existing audience records; `TokenSheriff-176` (WARN) |
    | `expected-id-token-audience` | `expectedIdTokenAudience(String)` / `(Set<String>)` | list (csv); empty: ID tokens are checked against `expected-audience` | an ID token with none of the values (`AUDIENCE_MISMATCH`) or without `aud` (`MISSING_CLAIM`). At build: a blank value; access tokens left without any expected audience | existing audience records; `TokenSheriff-176` (WARN) |
    | `shared-token-audience-allowed` | `sharedTokenAudienceAllowed(boolean)` | boolean, `false` | at build (Quarkus: at start), once a list per kind is set: a value expected of access tokens and of ID tokens alike (`IllegalArgumentException` naming the value and both settings) | `TokenSheriff-174` (WARN) at each build with `true` |
    | `access-token-required-claims` | `accessTokenRequiredClaim(String)` / `accessTokenRequiredClaims(Set<String>)` | list (csv), empty | an access token that lacks one of the claims (`ACCESS_TOKEN_REQUIRED_CLAIM_MISSING`). At build: a blank name | `TokenSheriff-175` (WARN) |

    Read access: `getExpectedAccessTokenAudience()`, `getExpectedIdTokenAudience()`, `isSharedTokenAudienceAllowed()`,
    `getAccessTokenRequiredClaims()`, `getEffectiveAudience(TokenType)`. New event type `ACCESS_TOKEN_REQUIRED_CLAIM_MISSING`
    (category `SEMANTIC_ISSUES`): a consumer that maps event types to metrics or responses has one more.
  - **What a consumer's configuration surface has to offer.** API Sheriff, Audit Notary and NiFi map their own configuration to
    `IssuerConfig`. A gateway route or processor that validates access tokens only needs no new setting: `expected-audience` with the
    identifier of the API alone already refuses an ID token, whose `aud` is the client id. The two lists are needed where one issuer
    serves logins and bearer tokens; offer them, the switch and the required claims there. API Sheriff's own BFF needs the same
    decision as PLAN-24: the client id is not an audience of bearer tokens.
  - **A start can fail where it did not**, only with a new setting: a shared value without the switch; a list of one kind without
    `expected-audience` or the list of the other kind (unless `audience-validation-disabled=true`, then WARN 176 and that kind is not
    checked); a blank value; in Quarkus a list property that is set and names no value, such as `, ,` (`IllegalStateException`).
  - **One change without a new setting:** the `Set` methods of the builder copy their argument, `expectedAudience` and
    `expectedClientId` included. A consumer that changes its set after handing it over no longer changes the configuration.
  - **Limits to tell integrators.** A token passes with one matching `aud` value, and the build compares the lists, not the tokens:
    keep the API audience out of ID tokens and the client id out of the access-token list. The required claims judge presence, not
    value, apply to `createAccessToken` only, and run first: a missing `sub` that the list names is reported as the required claim.
    ⚠ `expected-audience=client-id,api` alone is still accepted without a message; with it an ID token passes as a bearer token.
  - **Keycloak 26.8** (read from tokens): both kinds typed `JWT`; the access token carries `scope` and no `client_id`, the ID token
    no `scope`. So `access-token-required-claims=scope` fits Keycloak; an audience per kind needs a mapper that puts the API audience
    into the access token only.
  - **References** are in ADR-0035 (`doc/adr/0035-…`) and VALIDATION-8.8 and 8.9 (`doc/validation/requirements.adoc`).
- **API Sheriff (and Audit Notary), what PLAN-24 changed (#1074, `cadeaa9f`; `landings/PLAN-24.md`).** It concerns an application
  with the Quarkus BFF extension (`sheriff.bff.enabled=true`) and the enabled issuer entries whose `issuer-identifier` is
  `sheriff.client.issuer`. No consumer uses that extension today (POMs read on 2026-12-26: API Sheriff `7698c2c2`, Audit Notary
  `078e53d`; both at 0.9.10; NiFi not read).

  | Property | Default | What changes |
  |---|---|---|
  | `expected-id-token-audience` | now `sheriff.client.client-id`, when the entry names an audience for access tokens | a value of the integrator wins, and so does an `expected-audience` that names the client id beside an `expected-access-token-audience` |
  | `expected-access-token-audience`, else `expected-audience` | unchanged | **the start fails** when the list holds the client id (`IllegalStateException` naming the key and the ways out) |
  | `shared-token-audience-allowed` | `false`, unchanged | `true` accepts the client id; every start with such a list logs `TokenSheriffBff-112` (WARN) |

  - **What an integrator does:** take the client id out of the list; have the identity provider put the audience of the API into the
    access tokens of the login's client (the login checks its access token too, so without it every login is refused); with
    `expected-access-token-audience` set, take the audience of the API out of an `expected-audience` that also names the client id;
    name all client ids in `expected-id-token-audience` when the application validates ID tokens of other clients of that issuer.
    An application that only logs users in, with `audience-validation-disabled=true` and no list, changes nothing.
  - **API Sheriff's own BFF does not use the extension, so it gets none of this by itself.** Where a route accepts bearer tokens of the
    issuer that also logs users in, its configuration has to do the same: ID tokens against the client id, bearer tokens against the API,
    the client id refused in the list of bearer tokens unless the shared switch is set. `LoginIssuerAudience` and
    `LoginIssuerAudienceDefault` show the rule; `IssuerConfigResolver.enabledIssuerNames(Config)` is new and public.
  - ⚠ **Not covered:** a `TokenValidator` bean of the application's own. An entry with `audience-validation-disabled=true` beside bearer
    endpoints is covered since PLAN-25, with the limit named there.
  - The advice of the PLAN-21 and PLAN-22 notes to list the client id beside the API and to require a scope because of it is
    **replaced** by this entry.
- **API Sheriff, Audit Notary and the NiFi extensions, what PLAN-25 changed (#1078, `a6d4fa90`; `landings/PLAN-25.md`).** No new property and
  no new event type.
  - **Java level:** `token-sheriff-validation` is Java 21 bytecode (#1083), every other module Java 25. NiFi can take this release with a
    `cui-http` built for Java 21: 3.4, which it sets since its #759; never 3.3. API Sheriff
    and Audit Notary build with Java 25 (read on 2026-12-27: `b5c3e08c`, `f780bfa`).
  - **What fails when an issuer is built** (enabled issuers; in Quarkus at start; `IllegalArgumentException` naming the issuer and the
    setting):

    | Setting | Refused value |
    |---|---|
    | `expected-token-type` / `expectedTokenType` | `logout+jwt`, `dpop+jwt`, `secevent+jwt`, `token-introspection+jwt`, in any case, with or without `application/`; any value with a media type parameter (`;`) |
    | the three audience lists, `expectedClientId`, `accessTokenRequiredClaims` | a `null` element (builder only; before, a bare `NullPointerException`) |

    `at+jwt`, `application/at+jwt`, `JWT` and an unset value build as before. A consumer that maps its own configuration to
    `IssuerConfig` passes the message on or checks the value first.
  - **What tokens are newly refused** by `createAccessToken` and `createIdToken` (`TOKEN_TYPE_MISMATCH`, `TokenSheriff-143`): a token whose
    `events` claim holds `http://schemas.openid.net/event/backchannel-logout`, whatever its `typ`; a token typed `secevent+jwt` or
    `token-introspection+jwt`. `LogoutTokenValidator` accepts logout tokens as before. ⚠ A consumer that reads logout tokens through
    `createIdToken` has to move to `LogoutTokenValidator`.
  - **BFF extension only (no consumer uses it today): the start fails** (`IllegalStateException`) when the issuer entry of the login names no
    audience for access tokens, no claim or type that separates the kinds, and a `@BearerAuth` or `@BearerToken` requires no scope.
    `shared-token-audience-allowed=true` accepts it, and every start then logs `TokenSheriffBff-113` (WARN). `iss`, `sub`, `aud`, `exp` and
    `iat` as required claims and `JWT` as type do not count. An injected `JsonWebToken` or `Principal` counts too since
    PLAN-26. ⚠ A lookup, a `@Context` parameter and a direct call of `BearerTokenProducer` or a `TokenValidator` are not seen.
  - **API Sheriff's own BFF** gets none of the BFF rule by itself. The same rule for its routes: a route that takes bearer tokens of the issuer
    that also logs users in needs an API audience, a required scope, or a claim or type only access tokens carry.
  - `PrivateKeyJwtAuth` accepts an EC key its provider names `ECDSA` (Bouncy Castle). The Dev UI shows per issuer the shared switch, the
    required claims and whether an audience is required.
- **API Sheriff, Audit Notary and the NiFi extensions, what PLAN-26 changed (#1087, `2a1c4868`; `landings/PLAN-26.md`).** No new property, event type or
  log record.
  - **Fails when an issuer is built:** an `expected-token-type` with whitespace or an unprinted character within the value; a `null` element in a list of
    a disabled issuer (before, a bare `NullPointerException`).
  - **BFF extension only: fails at start** where the login's issuer entry separates the kinds by nothing: an injected `JsonWebToken` or `Principal` of the bearer
    token, unless every method of the bean class requires a scope. Ways out: `@BearerToken(requiredScopes = …)`, or Quarkus' `SecurityIdentity` for the
    logged-in user.
  - **No longer fails:** an interface default method whose bean classes all require a scope at class level; a `@BearerToken` on a parameter the container does not
    fill; a lifecycle callback under a class-level `@BearerAuth`.
  - **Builds now:** an application that injects `java.security.Principal` beside the validation extension (ambiguous before). ⚠ It is the bearer token's.


## Open Defects

None.

> ↪ Archived to history.md § "Java 25 bytecode and NiFi (Open Defect, accepted 2026-12-27 by the operator)" — solved on the same day by #1083

Closed, with their accounts: the injected `JsonWebToken` and `Principal`, by PLAN-26 (`history.md:2935-2945`); the rest of SA-1, by PLAN-25
(`history.md:2069-2075`); SA-1 itself, by PLAN-22 to PLAN-24, and every finding PLAN-21 carried (`history.md:2076-2096`).

## Watches

- **cui-http 3.4, for the release of 0.9.11:** 3.4 is on Maven Central and is Java 21 bytecode, and the parent 2.3.1 manages it (read on 2026-12-27). #1088 brings
  that parent here. Cut 0.9.11 after #1088 is merged, and check the class version of the released validation artifact (65). The snapshots since #1083 have it.
  [keep: open_item — an armed watch with its own trigger]
- **ADR-0031 deployment scope check on interface default methods** (2026-11-24, from PLAN-15's finding `-001`): the
  check evaluates a default method's scopes on their own, so a merged set (class-level `@BearerAuth` plus the
  inherited default method) over the 64-scope limit fails at request time with a 500 instead of at deployment.
  `doc/adr/0031-...adoc:48` records this limit as ACCEPTED BY THE OPERATOR, so extending the check reverses an
  accepted decision and is not a residual: it is not staged. Re-open only if the operator reverses the limit;
  then it belongs to a plan for `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`.
  [keep: open_item — an armed watch on an operator-accepted limit; it re-opens only if the operator reverses ADR-0031]
  [decided: handle-open 2026-12-24, confidence 95: stays armed; see Decisions 2026-12-24 (handle-open)]
- **pm-mcp-clients / plan-marshall-mcp L-2** (`plan-marshall-documentation/doc/later-improvements.adoc`):
  OAuth for the web adapter, with BFF versus a token-mediating backend still undecided. Two things to
  re-check: the BFF branch would make it a third consumer of Part C, and the daemon side needs
  token-sheriff-validation only. Trigger: L-2 moves out of "later".
  [decided: handle-open 2026-12-24, confidence 96: stays armed; see Decisions 2026-12-24 (handle-open)]
- **Native public-client login: Audit Notary's local MCP gateway** (`Audit-Notary/doc/concepts/local-mcp-gateway.adoc`
  §4.3; operator question of 2026-11-23). It is NOT covered by this epic, which is confidential-client and
  server-side. The engine was checked at `9c242518`:
  - **Present:**
    - PKCE `S256`;
    - RFC 9207 `iss` validation (`flow/IssValidator`);
    - an https-only policy for the authorization endpoint, with the untrusted URL never echoed
      (`internal/EndpointSchemePolicy`);
    - DPoP with a refresh binding that cannot be downgraded (`dpop/ConstraintBinding`);
    - refresh-token rotation (`token/RefreshTokenFamily`);
    - the `TokenStore` SPI for a vault;
    - per-issuer configuration.
  - **Absent:**
    - a public client: `ClientAuthMethod` has no `none`;
    - a loopback redirect with any port: `ClientConfiguration.redirectUri` is one exact string;
    - RFC 8707 `resource` on the authorize and token requests (no match in `token-sheriff-client`);
    - the RFC 8628 device grant;
    - the Client ID Metadata Document, which is still a draft.

  **Operator decision (2026-11-23): option A.**
  - RFC 8707 `resource` is staged now as PLAN-11.
  - Parked until the gateway spike: the public client (`none`), the loopback redirect, the device grant
    and the Client ID Metadata Document.

  Trigger to revisit the parked items: the gateway spike (stage 1) lands, or a second native consumer
  appears.
  [keep: open_item — parked items with their own revisit trigger]
  [decided: handle-open 2026-12-24, confidence 95: stays parked; see Decisions 2026-12-24 (handle-open)]
- **Repository split-out triggers** (ADR-0033 question 12). Re-check at every release after the
  session and BFF modules first ship, and at 1.0.
  - Fires when: 3 or more releases changed only session/BFF code; under 20 % of session/BFF PRs touch
    engine paths; a dependency must stay out of validation's supply chain; main PR CI exceeds about
    20 minutes; or a distinct maintainer or security-advisory process is wanted.
  - When one fires, stage a promotion plan (move the module directories, add a new BOM).
  [decided: handle-open 2026-12-24, confidence 92: stays armed; see Decisions 2026-12-24 (handle-open)]

Closed, with their accounts: Java 27 in the build matrix, the shared integration-test stack, the missing security audit
(`history.md:2099-2101`); the native build on a real consumer and the watches of the earlier plans (`history.md:2167-2172`).

<!-- condensed: history.md -->
