<!-- condense-generation: 1 --> # History: client-framework-aspects — the verbatim record of epic.md's narrative (snapshot 2026-12-07), append-only, cited as history.md:START-END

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

## Vision

Two consumers of the confidential-client engine have each built the browser-facing layer of a
backend-for-frontend (BFF) themselves:

- **API Sheriff:** the `bff` package, 66 files, 16,413 lines; it pins Token Sheriff 0.9.9.
- **Audit Notary:** about 2,300 lines across its `security` and `web` packages; it pins 0.9.10.

Both built a session store, a store of pending logins, logout with revocation, CSRF and a return-address
check, and they differ in ways no decision accounts for. Audit Notary also lacks back-channel logout,
refresh, session bounds and per-source fairness, all of which API Sheriff hardened.

This epic gives Token Sheriff those framework aspects, so that no consumer re-implements a protocol or
session rule:

- **Part A:** five engine seams in `token-sheriff-client` (CLIENT-31 to CLIENT-35).
- **Part B:** a framework-neutral `token-sheriff-session` module.
- **Part C:** a Quarkus extension, `token-sheriff-bff-quarkus`.

A decision record (ADR-0032) gates Parts B and C. It must weigh the Quarkus OIDC extension in web-app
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

- **PLAN-12 → PLAN-13 → PLAN-14 RUN FIRST** (WS-05, documentation baseline; operator decision of
  2026-11-23). They are staged last only because queue order follows staging order. Every other spec's
  `Depends on:` line names PLAN-14, so `next` cannot emit any of them earlier.
  - After PLAN-12 lands, run `cleanup` to re-ground every other spec's `## Expected Surface`, because
    documentation paths move.
  - After PLAN-14 lands, run `cleanup` again: the requirement ids the specs cite change. The new ids are
    appended after the renumbered sets, so "CLIENT-31..36" in these specs becomes "the next free ids".
  - Scope 2 buys nothing during WS-05: each of the three plans claims `doc/` and they run strictly in
    sequence.
  - **PLAN-15 shipped as #954 (2026-11-24, `0545cffd`)**, before PLAN-13: it closed PLAN-12's layer-3 findings and
    dispositioned the 23 CodeRabbit comments (16 files, no id change; the ADR set is unchanged at 17, next free
    number 0032). It shares 15 files with PLAN-13 and 10 with PLAN-14, so PLAN-13's spec names it in `Depends on:`,
    now satisfied. Order: PLAN-13 -> PLAN-14. Residual documentation defects are in Open Defects; they do not gate
    PLAN-13, which changes ids only.
  - **PLAN-13 shipped as #956 (2026-11-24, `1022071f`; `landings/PLAN-13.md`).** COMMONS and VALIDATION are monotonic
    (COMMONS 1..17, VALIDATION 1..13 with 11 now defined), each document ends in a "Former identifiers" table, and
    `RequirementIdIntegrityTest` guards both prefixes with CLIENT `PENDING`. 33 files. **PLAN-14 is next and runs alone**
    (`doc/`, the client module, the client Quarkus modules). It removes the CLIENT `PENDING` entry and keeps the guard's
    absent-versus-zero and range-endpoint tests. Its spec never hosts a residual.
  - **PLAN-12 shipped as #952 (2026-11-24, `66cecbf4`).** The ADR set is now 17 files (0001, 0003, 0006-0010,
    0012, 0014, 0015, 0017, 0022, 0024, 0026, 0029-0031; the next free number stays 0032) and four Quarkus guides are
    gone. Run `cleanup` before emitting PLAN-13 so the staged specs are re-grounded against the new layout.
- **Residuals follow the standing rule in Decisions (2026-11-24).** PLAN-03 gained deliverable 5 (the no-shim
  decision points in `retrieval-flow.adoc`) and PLAN-04 gained deliverable 6 (refresh-classification documentation;
  ADR-0010 added to its surface). **PLAN-16** is the container for the validation, benchmarking and client-discovery
  modules, 5 deliverables, `Depends on: PLAN-14`; it shares 8 files with PLAN-13 and 4 with PLAN-14, so it runs
  after them, and shares only ADR-0017 with PLAN-01 (one file, not a block). Nothing else depends on it.
  **PLAN-16 now has 7 deliverables** (2026-11-25): PLAN-13's landing added deliverable 6 (guard follow-ups in
  `RequirementIdIntegrityTest`: xref targets, file kinds swept, the `resolveRepositoryRoot` fall-through, the 713-line size)
  and deliverable 7 (the `doc/commons/requirements.adoc:334` sub-id sentence). It overlaps PLAN-14 on the guard file, so
  it starts from PLAN-14's version. Room left: 3 deliverables.
- **PLAN-01:** docs-only; it settles the ADR. **Every Part B and Part C spec (PLAN-05 to PLAN-10)
  depends on it.** After it lands, re-ground those specs against the accepted ADR with `cleanup` before
  emitting them. The operator chose to stage everything now, knowing the ADR may reshape B and C.
- **PLAN-02:** independent of the ADR, because no open question touches step-up binding or the
  back-channel selector. It can run beside PLAN-01 under scope 2.
- **PLAN-03, PLAN-04:** each waits for PLAN-01. PLAN-03 needs the pending-login defaults (5 or 10
  minutes; question 9.5); PLAN-04 needs the access-token-at-logout rule (question 9.2).
- **PLAN-11:** independent of the ADR, like PLAN-02, so it may run before PLAN-01 lands. It shares the
  flow tests, `requirements.adoc`, the specification documents and the test mapping with PLAN-02 to
  PLAN-04, so expect the operator overlap question at `next` and run it in sequence with them. It is
  staged last but is not gated behind Parts B and C.
- **PLAN-05 to PLAN-07:** the new module `token-sheriff-session/` does not exist yet, so the surface
  reader reports its entries as unresolved. The gate cannot see overlaps between these three inside the
  new module, so they are sequenced by their `Depends on:` lines rather than by the disjointness gate.
  Never run two of them in parallel.
- **PLAN-08 to PLAN-10:** run strictly in order, for the same reason; they resolve inside
  `token-sheriff-quarkus-parent/`.

## Decisions

- 2026-11-23 — Epic created from the operator's request. The source proposal `doc/client_addendum.md`
  (untracked, never committed) was moved into `sources/client_addendum.md`.
- 2026-11-23 — The corpus read ran as four read-only leaves, one per repository: API Sheriff, Audit
  Notary, pm-mcp-clients and the Token Sheriff baseline. One envelope would have exceeded a leaf's
  context. Every load-bearing claim was spot-checked in the orchestrator before it was recorded.
- 2026-11-23 — `parallelization_scope = 2` (operator).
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
  - Addendum §8.1 is dropped: it shipped in 0.9.10 as CLIENT-26.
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
  - **Recorded as** ADR-0032 question 12 (PLAN-01).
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
  Consequence: PLAN-04's two helpers wait behind PLAN-01 (ADR-0032), like the rest of PLAN-04.
- 2026-12-07 — **Dependency declarations made machine-readable; plan-marshall tool defects routed out (operator).**
  - The `Depends on:` bullet of every live spec (PLAN-01 to PLAN-11, PLAN-14, PLAN-16) now lists plan ids only. The
    prose moved to a `Sequencing note:` bullet beside it. `corpus dependencies` reports `parsed` for all 13.
  - The two plan-marshall defects seen during the drain went to `/home/oliver/git/plan-marshall`'s `lessons-routing`
    inbox as `client-framework-aspects-017` and `-018`:
    - `-017`: `corpus append-deliverable` writes its Done-when onto the `**Done when:**` label line.
    - `-018`: `corpus spec-skills` fails with `No module named 'extension_base'`.
  - They were landed there by plan-marshall PR #2115 (merge `5ee28955`); this epic no longer tracks them.

## Consumer hand-off notes

Nothing here is staged. Each note goes to the consumer's own repository once the named release exists.

- **Delivered to Audit Notary (2026-11-23):** `Audit-Notary/doc/tokensheriff.md` collects every finding
  below, the planned modules, the ADR state and the local-MCP-gateway gap analysis, and states the
  directive "for further changes, assume this epic is implemented".
  - Written at the operator's explicit request. This is a deliberate exception to the orchestrator's
    write boundary: one documentation file, with no git operation in that repository. Committing it is
    the operator's.
  - Keep the file in step: when a plan here changes a requirement id, a default or the module layout,
    note that Audit Notary's copy is stale.
  - ⚠ **Known staleness (PLAN-13 landed 2026-11-24 for COMMONS and VALIDATION; CLIENT follows with PLAN-14):** PLAN-13 and PLAN-14 renumber every requirement id, so that file's ids
    (CLIENT-26, -27, -29, VALIDATION-13.4/13.5 and the planned CLIENT-31..36) and its `doc/` paths will
    change. Update it from the "Former identifiers" tables once PLAN-14 lands. API Sheriff's references
    to Token Sheriff ids translate the same way.

- **Audit Notary, deletable against 0.9.10 now:**
  - `security/QueryResponseModeRequestBuilder` (84 lines) and its test → `ResponseMode.QUERY`
    (CLIENT-27).
  - `security/TokenClientNativeRegistration` (64 lines) → the client jar's own `reflect-config.json`
    (CLIENT-26). Prove it with one native build first; `NativeRegistrationTest` also covers JGit enums,
    so keep that part.
  - The hand-made metadata cache in `LoginService.metadata()` → `CachingDiscoveryResolver` (CLIENT-29;
    opt-in through the discovery-cache config).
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
- **Audit Notary, after Part C:** `web/SessionResource` shrinks to a `SessionViewContributor` (rights,
  pseudonym, first-login flag). The polled session view then stops renewing the session.
- **API Sheriff, later:** move onto `token-sheriff-session` once Part B is released. ADRs 0018, 0043,
  0046, 0058 and 0080 are amended, never deleted. Threats BFF-20 and BFF-21 move to the new threat
  model as the ADR decides.
- **API Sheriff, security lead to verify there (HYPOTHESIS):** the step-up re-drive replaces the
  session without a subject check, and the widening path compares the subject with `String.equals`.
  Confirm or refute at `API-Sheriff/api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/reserved/CallbackEndpoint.java`
  § subject comparison (:415) and destroy-then-bind (:516). CLIENT-34 (PLAN-02) gives it the
  constant-time primitive.
- **API Sheriff, deletable once PLAN-02 and PLAN-04 are released** (findings from `consumer-seams-0-9-11`, 2026-12-07):
  - `BffRuntimeProducer.sessionSatisfiesChallenge` → PLAN-02 deliverable 1. This also closes the gateway's looser
    rules: a blank `acr_values` and no skew.
  - The step-up PAR sequence in `ScopedEngineFlows.stepUp` and `pushedRedirect` → PLAN-02 deliverable 6. This
    unblocks the change its PR #663 held back.
  - `TokenRefreshCoordinator.refreshedActiveScopes` and `liveRefreshToken`, and `RpInitiatedLogout.newState` →
    PLAN-04 deliverables 1 and 7.

## Open Defects


- **Incomplete landing: `plan-12-documentation-review-consolidation-009.md`** (PLAN-12, 2026-11-24).
  `inbox landing-check` reported `complete: false`; missing keys: `unresolved_review_threads`,
  `review_body_findings_total`, `review_body_findings_handled`, `sonar_open_new_issues` (all `unknown`).
  The landing was reconciled as far as it goes. Re-reads at analysis (`review-gate`: `undecidable_read` on the
  23-comment CodeRabbit body; Sonar `read_open_issues`: `undecidable`, `head_revision_unavailable`) are
  `unknown` as well, so the figures stay unmeasured; the Done-when "zero Sonar issues and hotspots" is not
  evidenced.
- **PLAN-13 unverified Sonar figure** (2026-11-25): the landing says `sonar_open_new_issues=0`; the re-read returned
  `undecidable` (`head_revision_unavailable`), so the figure is unverified, not contradicted; the Done-when "zero Sonar issues and
  hotspots" is not evidenced (same state as PLAN-12). `review_body_findings_handled` is not re-verified (progress file not read).
- **PLAN-13 residuals** (2026-11-25; `landings/PLAN-13.md`; none fixed inline; retire each when PLAN-16 lands):
  L3-1 xref targets are not checked against the linked document's anchors (`RequirementIdIntegrityTest.java:485-493`);
  L3-2 only `.adoc`, `.md`, `.java` are swept (`:69`); L3-3 the `return base` fall-through is untested (`:650-656`) and the class is
  713 lines against `AGENTS.md` § Test Class Size; L2-3 `doc/commons/requirements.adoc:334`. Destinations: PLAN-16 deliverables 6
  and 7.
- **PLAN-12's layer-3 findings are closed by PLAN-15** (shipped as #954, `0545cffd`, 2026-11-24;
  `landings/PLAN-15.md`): the `AccessTokenCache` Javadoc, ADR-0013's general rule (restored at
  `retrieval-flow.adoc:154-159`, thinner than the ADR, see below), ADR-0010's `supersedes` line, and the advisory
  leftovers. The Sonar and review-body numbers of PLAN-12 stay `unknown` (entry above).
- **PLAN-15 residual documentation defects** (2026-11-24; `landings/PLAN-15.md`; none fixed inline; staged by the
  operator's direction under the standing residual rule in Decisions; retire each item when its plan lands):
  - Destinations: L3-1, L3-2, L3-4, L3-5 and L2-2 -> PLAN-16 (deliverables 1-3); L3-3 -> PLAN-04 (deliverable 6);
    L2-1 -> PLAN-03 (deliverable 5).
  - L3-1 `AccessTokenCache.java:44-45` and `:70` keep "raw token verification on cache hits" and "verifies token
    content on each hit", which describe only the hash-collision guard and read as a signature guarantee.
  - L3-2 `doc/validation/architecture.adoc:36`: "the window ends when the token expires or is evicted" omits maximum
    token age and DPoP or custom-rule rejection.
  - L3-3 ADR-0010 `:63-66`: the DPoP nonce retry is stated without its conditions (DPoP sender constraint, non-blank
    clean header, never after `invalid_scope`; `TokenEndpointClient.java:253-265`, `:592-599`).
  - L3-4 `doc/validation/architecture.adoc:262` (and the `maxPayloadSize` table row): "bounds token parts only"
    contradicts `security-settings.adoc:56`.
  - L3-5 ADR-0017 `:21-27`: one run-on em-dash sentence.
  - L2-1 `retrieval-flow.adoc:154-159` omits two decision points of the deleted ADR-0013: "source compatibility is
    not the acceptance test" and "a deprecation window only dates the exposure".
  - L2-2 `benchmarking/doc/local-testing.adoc:28-33`: the new path sits below a Quick Start that already does
    `cd benchmarking/scripts`.
  - Not shown by reading: the Asciidoctor render of the `token-type-validation-rfc-9068` anchor.
- **PLAN-15 finding `-001`, archived** (declined review comments and code-side follow-ups; the decline was
  procedural, because the files lie outside PLAN-15's Expected Surface, and each still applies at HEAD).
  Destinations: `token-handling.adoc` x2 -> PLAN-04 (deliverable 6); `performance-scoring.adoc:136`,
  `benchmarking/README.adoc:43`, `JfrBenchmarkRunner` and `DiscoveryResolver` -> PLAN-16 (deliverables 3-5); the
  ADR-0031 item -> Watch below:
  - `doc/client/specification/token-handling.adoc:114-115` (verifier refusals belong in the documented domain of
    `RefreshFlow.classify`; line 114 still says "exactly two sources") and `:118-120` (the refusal-kind table
    hardcodes four kinds with no control against `RefreshFailureClassification.Kind`).
  - `benchmarking/doc/performance-scoring.adoc:136` (the claim that one anomalous run does not flip the trend).
  - `benchmarking/README.adoc:43` (`serve-reports.sh library` shown as the way to view `benchmark-jfr` results; the
    script has no JFR target).
  - Product-code follow-ups, never hosted by PLAN-13 or PLAN-14: the ADR-0031
    deployment scope check evaluates a default method's scopes alone, not the merged set; `JfrBenchmarkRunner
    .createConfiguration()` overrides the `jmh.*` values with fixed ones; `DiscoveryResolver.validateEndpointSchemes`
    lists the HTTPS-checked endpoints by hand.

## Watches

- **ADR-0031 deployment scope check on interface default methods** (2026-11-24, from PLAN-15's finding `-001`): the
  check evaluates a default method's scopes on their own, so a merged set (class-level `@BearerAuth` plus the
  inherited default method) over the 64-scope limit fails at request time with a 500 instead of at deployment.
  `doc/adr/0031-...adoc:48` records this limit as ACCEPTED BY THE OPERATOR, so extending the check reverses an
  accepted decision and is not a residual: it is not staged. Re-open only if the operator reverses the limit;
  then it belongs to a plan for `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`.
- **pm-mcp-clients / plan-marshall-mcp L-2** (`plan-marshall-documentation/doc/later-improvements.adoc`):
  OAuth for the web adapter, with BFF versus a token-mediating backend still undecided. Two things to
  re-check: the BFF branch would make it a third consumer of Part C, and the daemon side needs
  token-sheriff-validation only. Trigger: L-2 moves out of "later".
- **Native build on a real consumer** (carried over from `api-sheriff-seams`): the client jar's
  `reflect-config.json` has not yet been proven in a consumer's native image. Re-check when Audit
  Notary deletes `TokenClientNativeRegistration`.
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
- **Java baseline stays 21** (operator question, 2026-11-23).
  - **Why:** nifi-extensions uses `token-sheriff-validation` (plus its `generators` test-jar) and runs
    inside NiFi. The official `apache/nifi` image ships JDK 21: `docker run apache/nifi:2.8.0 java
    -version` gives 21.0.10 (BellSoft), and the Docker Hub 2.10.0 layer shows 21.0.11. A validation jar
    built for Java 25 (class-file version 69) would fail to load in NiFi with
    `UnsupportedClassVersionError`. Apache NiFi documents Java 21 as its minimum, and Java 25 is only in
    CI work (NIFI-14981).
  - **Not a reason to move:** Token Sheriff's JDK-specific test branches split 21/25 from 27, because
    the JDK `HttpClient` changed in 27 (`BackChannelHttpMalformedResponseTest:133`,
    `BackChannelHttpBodyPhaseTest:104`). They depend on the runtime and would survive a baseline change.
  - **Consequence for PLAN-05 to PLAN-07:** extracted API Sheriff code that uses the unnamed variable
    `_` (Java 22+) is rewritten with named variables.
  - **Trigger to revisit:** NiFi's system requirements list Java 25, or the `apache/nifi` image ships
    JDK 25, or nifi-extensions stops consuming Token Sheriff.
- **Repository split-out triggers** (ADR-0032 question 12). Re-check at every release after the
  session and BFF modules first ship, and at 1.0.
  - Fires when: 3 or more releases changed only session/BFF code; under 20 % of session/BFF PRs touch
    engine paths; a dependency must stay out of validation's supply chain; main PR CI exceeds about
    20 minutes; or a distinct maintainer or security-advisory process is wanted.
  - When one fires, stage a promotion plan (move the module directories, add a new BOM).
- **Compare-and-set persist** (carried over from `api-sheriff-seams` history item 8): API Sheriff's
  refresh persist checks presence only. SESSION-3 `persist` must decide whether it compares and sets.
  Re-check at PLAN-05 outline.
<!-- end-condense-generation: 1 -->

## Incomplete landing records of PLAN-01, PLAN-02, PLAN-14, PLAN-18 and PLAN-19 (retired 2026-12-14)

- **PLAN-14 landing came in incomplete (`renumber-client-requirements-006`, missing `unresolved_review_threads`,
  `review_body_findings_total`, `review_body_findings_handled`).** The manifest had no review-gate step, so the lane
  wrote `unknown` for all three. Settled by the post-merge `runbook_lane review-gate --pr-number 975` re-read
  (0 / 0 / 0, `merge_allowed`). Kept for one cycle as a record, then archived at the next `condense`.
- **PLAN-18 landing came in incomplete (`challenge-parser-and-key-material-seams-009.md`, missing
  `unresolved_review_threads`, `review_body_findings_total`, `review_body_findings_handled`; 2026-12-09).** The lifecycle
  publishes no `review-gate` facts, so the lane wrote `unknown` for all three. Settled by the `runbook_lane review-gate
  --pr-number 980` re-read on 2026-12-09 (0 / 0 / 0, `merge_allowed`, `all_handled`); `review_body_findings_handled` was not
  re-verified against `finding:` lines (a lifecycle plan has no progress file). The merge head's Sonar figure is the PR
  head's (`5ea3fe14`, 0), not re-read. Kept for one cycle as a record, then archived at the next `condense`.
- **PLAN-19 landing came in incomplete (`sanitiser-hardening-and-json-escaping-008.md`, missing
  `unresolved_review_threads`, `review_body_findings_total`, `review_body_findings_handled`, `sonar_open_new_issues`;
  2026-12-09).** The lifecycle publishes none of the four, so the lane wrote `unknown`. Settled for the first three by
  the `runbook_lane review-gate --pr-number 982` re-read at 13:34Z (0 / 0 / 0, `merge_allowed`, `all_handled`);
  `review_body_findings_handled` was not re-verified (the plan's progress file is gone), and the review bodies themselves
  named 3 and 1 findings, all dispositioned on their threads before the merge. The Sonar figure is the lane's own
  narrative (0 new-code issues), not re-read. Kept for one cycle as a record, then archived at the next `condense`.
- **PLAN-01 landing came in incomplete (`plan-01-adr-session-and-bff-modules-006.md`, missing `sonar_open_new_issues`;
  2026-12-09).** The docs-only PR is path-filtered out of `build / sonar-build`, so Sonar holds no analysis of #983 and the
  `sonar-roundtrip` step was recorded `skipped` on the operator's selection. The figure is unmeasurable, not zero. The three
  review facts were re-read (0 / 0 / 0): `unresolved_review_threads` agrees, and the body-finding counts (the landing's 3 / 3)
  are `undecidable`. A docs-only epic plan will hit the same gate every time. Kept for one cycle as a record, then archived at the
  next `condense`.
- **PLAN-02 landing came in incomplete (`step-up-binding-backchannel-selector-006.md`, missing `unresolved_review_threads`,
  `review_body_findings_total`, `review_body_findings_handled`, `sonar_open_new_issues`; 2026-12-10).** Settled by re-reads:
  `review-gate` 0 / 0 / 0; SonarCloud 0 open issues and 0 hotspots at `68b4ab99`. CodeRabbit never reviewed the fix commits.
  Kept for one cycle, then archived at the next `condense`.

## Stale requirement ids in the staged corpus (PLAN-01 landing, resolved 2026-12-14)

- **The staged corpus cites requirement ids that are taken (PLAN-01 landing, L1-1, 2026-12-09).** CLIENT-31, -32 and -33 belong
  to PLAN-18 (#980); the highest id is CLIENT-36. Stale in: PLAN-03 (CLIENT-31), PLAN-04 (CLIENT-32, CLIENT-33), PLAN-06
  (consumes CLIENT-32, -33), PLAN-08 and PLAN-09 (cite CLIENT-31), WS-01, WS-02 and the Part A line of this file. CLIENT-34 and
  CLIENT-35 shipped with PLAN-02 and CLIENT-36 with PLAN-11 (2026-12-10), so the next free id is CLIENT-37. Do not emit PLAN-03,
  PLAN-04 or PLAN-05 to PLAN-10 until `cleanup` renumbers them (lesson `2026-12-09-13-002`).

## Incomplete landing record of PLAN-03 (retired 2026-12-15)

- **Incomplete landing record of PLAN-03** (`pending-authorization-store-015.md`): `unresolved_review_threads`,
  `review_body_findings_total` and `_handled` were `unknown`; a `review-gate` re-read on 2026-12-14 gives 0 / 0 / 0.
  Settled; retire at the next cleanup.

## Compare-and-set persist (Watch, retired 2026-12-15)

- **Compare-and-set persist** (carried over from `api-sheriff-seams` history item 8): API Sheriff's
  refresh persist checks presence only. SESSION-3 `persist` must decide whether it compares and sets.
  Re-check at PLAN-05 outline.

## Start-script defects and PLAN-07 L3-1 to L3-3 (fixed by PLAN-20, retired 2026-12-23)

- **Integration containers cannot write their logs or JFR recordings into `target/`** (2026-12-22, `prompt-audit-001`,
  layer 3). `scripts/start-integration-container.sh` in `token-sheriff-quarkus-integration-tests` gives only the
  retry-probe directory `chmod a+rwx`; `target/` and `target/jfr-output` get none (script read 2026-12-22). The audit
  session saw the distroless app write no `target/quarkus.log` and the JFR app restart in a loop, so
  `verify -Pbenchmark-jfr` fails; neither was re-run here, and CI is unchecked. **In PLAN-20 deliverable 2** (operator, 2026-12-23). No integration test reads the main app log, only the retry-probe log.
- **The start script prefers a leftover `:jfr` image for every later start** (2026-12-22, `prompt-audit-002`, layer 3).
  Confirmed by reading `start-integration-container.sh`: a `token-sheriff-integration-tests:jfr` image wins over
  `:distroless` and overwrites `DOCKER_IMAGE_TAG`. No such image existed on this machine on 2026-12-22. **In PLAN-20
  deliverable 2** (operator, 2026-12-23).
- **The start script overwrites the caller's `LOG_TARGET_DIR`** (2026-12-22, seen while specifying PLAN-10 deliverable 6,
  layer 3). `start-integration-container.sh` exports `LOG_TARGET_DIR="${PROJECT_DIR}/target"` unconditionally, so the
  `${wrk.results.dir}` that `benchmarking/benchmark-integration-wrk/pom.xml` passes has no effect. Read, not run.
  **In PLAN-20 deliverable 2** (operator, 2026-12-23).
- **PLAN-07 layer-3 minors** (2026-12-23, `landings/PLAN-07.md` L3-1 to L3-4). L3-1 to L3-3 are in PLAN-20
  (operator); L3-4 is not planned. L3-1: a `max_age=0` challenge is accepted, but the default verifier has zero skew, so the re-authentication is
  refused as stale once `auth_time` is a second old. L3-2: `refreshIfDue` answers `GONE` for a session that lives under
  the handle a concurrent step-up issued. L3-3: stale `ServerSessionBinding` Javadoc on where grants are written. L3-4:
  the step-up store's time never goes back after a forward clock jump.

## Two PLAN-08 watches (verified at its landing, retired 2026-12-23)

- **PLAN-08's step-up allowance** (2026-12-23): after #1030 a `max_age` of 0 needs none. The branch defaults it to none
  (`ffb17f83`) and has a `Sec-Fetch-Site: same-origin` check on the step-up start; verify both at the landing.
- **The expired-session sweep ships with PLAN-08** (2026-12-23): seen on its branch, not merged. Verify at the landing; if it
  is missing, PLAN-09 needs it. Token refresh is PLAN-09 deliverable 6.

## PLAN-08 minors and two watches (closed by PLAN-09, retired 2026-12-23)

- **PLAN-08 minors, reported to the operator** (2026-12-23, `landings/PLAN-08.md`). **In PLAN-09 deliverable 7** (operator, 2026-12-23). L3-1: a refused
  code or client secret answers `502`, not `400`, and the test for it (L2-2) injects an exception the engine does not throw.
  L3-4: under `SameSite=Strict` a new login leaves the old session live. L3-5: the sweep timer is never cancelled, and no
  test covers its scheduling (L2-1). L3-6: a logout token over 2048 characters is probably refused by Quarkus's form limit.
  L3-7: a missing `openid` scope passes the start and fails every login. L3-8: behind an unconfigured proxy all users
  share one pending-login bound. L3-2 (logout check) and L3-3 (no `recordAccess`) are PLAN-09 scope already.
- **`HANDLE_RETIRED` must not clear the session cookie** (2026-12-23, PLAN-20): the new `SessionRefreshOutcome` says the
  session lives under a newer handle. No extension code calls the refresh yet, so this binds PLAN-09
  deliverable 6, which states it. After two re-issues in one request a live session still answers `GONE`.
- **No release between PLAN-08 and PLAN-09** (2026-12-23): `main` holds the BFF extension without its logout check
  (ADR-0033 Q8), and no request renews a session, so an active user is logged out after 30 minutes. PLAN-09 closes both.
  Nothing technical stops a release cut from `main` before that. Retire when PLAN-09 lands.
<!-- condense-generation: 2 -->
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

> **Condensed 2026-12-07.** The full narrative up to that date is kept verbatim in `history.md`
> (generation 1). Each digest below cites the range it stands for as `history.md:START-END`.

## Vision

Two consumers of the confidential-client engine have each built the browser-facing layer of a
backend-for-frontend (BFF) themselves:

- **API Sheriff:** the `bff` package, 66 files, 16,413 lines; it pins Token Sheriff 0.9.9.
- **Audit Notary:** about 2,300 lines across its `security` and `web` packages; it pins 0.9.10.

Both built a session store, a store of pending logins, logout with revocation, CSRF and a return-address
check, and they differ in ways no decision accounts for. Audit Notary also lacks back-channel logout,
refresh, session bounds and per-source fairness, all of which API Sheriff hardened.

This epic gives Token Sheriff those framework aspects, so that no consumer re-implements a protocol or
session rule:

- **Part A:** five engine seams in `token-sheriff-client`, all shipped: CLIENT-34, -35, -37 (the pending-authorization
  store), -38 (the refresh disposition table) and -39 (the logout step). The next free id is CLIENT-40.
- **Part B:** a framework-neutral `token-sheriff-session` module (SESSION-1 to SESSION-3 shipped with PLAN-05, #998).
- **Part C:** a Quarkus extension, `token-sheriff-bff-quarkus`.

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

- **WS-05 documentation baseline: complete.** PLAN-12 (#952), PLAN-15 (#954), PLAN-13 (#956) and PLAN-14 (#975,
  2026-12-07, `landings/PLAN-14.md`) have shipped and are archived. CLIENT now runs 1..30 and the guard enforces all three
  prefixes. On 2026-12-07 the analyze verb re-grounded the staged specs through the map (19→24, 26→30, 27→18, 28→26,
  29→19, 30→27). The planned CLIENT-31..36 were the next free ids then. All six are taken since 2026-12-10; the next free id is CLIENT-37.
  History of the three landings: `history.md:54-75`.
  - PLAN-14 and PLAN-18/PLAN-19 edit the same client sources (`flow/StepUpChallengeParser.java`,
    `flow/InsufficientScopeChallengeParser.java`, `dpop/`, `auth/PemKeyPairLoader.java`, `internal/JsonEscaper.java`;
    `corpus cross-check`, 2026-12-07). PLAN-18 and PLAN-19 therefore declare `Depends on: PLAN-14`.
- **Release 0.9.11 progress (2026-12-10):** shipped PLAN-14 (#975), PLAN-16 (#977), PLAN-17 (#978, ADR-0032),
  PLAN-18 (#980, `landings/PLAN-18.md`), PLAN-19 (#982, `landings/PLAN-19.md`), PLAN-02 (#986, `landings/PLAN-02.md`) and PLAN-11 (#987, `landings/PLAN-11.md`);
  nothing of the 0.9.11 set is left (2026-12-10). PLAN-01 (ADR-0033, #983, `landings/PLAN-01.md`) shipped
  in the same window, so Parts A (the staged seams PLAN-03, PLAN-04) and B / C (PLAN-05 to PLAN-10) are unblocked by it, but
  their specs need the corrections listed under Open Defects first.
- **Release 0.9.11 (operator, 2026-12-07).** The next release ships PLAN-14, PLAN-16, PLAN-17, PLAN-18, PLAN-19,
  PLAN-02 and PLAN-11: none of them waits for ADR-0033. PLAN-17 (JWKS publish rule) is the security item; it
  declares 4 shared files with PLAN-14 (`doc/LogMessages.adoc` and `doc/developer/test-impl-mapping.adoc`, which it only appends to; `doc/adr/`; `doc/validation/requirements.adoc`); the operator accepted running both together on 2026-12-07. PLAN-01 (the ADR) may also run in this window,
  but PLAN-03, PLAN-04 and Parts B and C (PLAN-05 to PLAN-10) wait for it and belong to a later release. Cutting
  0.9.11 is the operator's act once that set has shipped; afterwards write the hand-off note to API Sheriff's
  epic `api-sheriff-tokensheriff-dedup` (its WS-02 is parked on this release), naming which gateway copy each of
  PLAN-17 to PLAN-19 retires.
- **Residuals follow the standing rule in Decisions (2026-11-24).** PLAN-03 gained deliverable 5 (the no-shim
  decision points in `retrieval-flow.adoc`) and PLAN-04 gained deliverable 6 (refresh-classification documentation;
  ADR-0010 added to its surface). **PLAN-16** is the container for the validation, benchmarking and client-discovery
  modules, 5 deliverables, `Depends on: PLAN-14`; it shares 8 files with PLAN-13 and 4 with PLAN-14, so it runs
  after them, and shares only ADR-0017 with PLAN-01 (one file, not a block). Nothing else depends on it.
  **PLAN-16 now has 7 deliverables** (2026-11-25): PLAN-13's landing added deliverable 6 (guard follow-ups in
  `RequirementIdIntegrityTest`: xref targets, file kinds swept, the `resolveRepositoryRoot` fall-through, the 713-line size)
  and deliverable 7 (the `doc/commons/requirements.adoc:334` sub-id sentence). It overlaps PLAN-14 on the guard file, so
  it starts from PLAN-14's version. Room left: 3 deliverables.
- **Cleanup of 2026-12-14:** PLAN-03 to PLAN-10 were re-grounded at `2b1f0996` against ADR-0033 (61 claims stamped,
  stale requirement ids replaced, the browser-bound pending login added to PLAN-03, PLAN-08 and PLAN-09; PLAN-03 also
  amends ADR-0033).
- **PLAN-03** shipped 2026-12-14 (#995, `CLIENT-37`, `landings/PLAN-03.md`).
- **PLAN-04** shipped 2026-12-15 (#997, `CLIENT-38` and `CLIENT-39`, `landings/PLAN-04.md`), with four named behaviour changes in
  `TokenLifecycleManager.refresh` (PR body, ADR-0033 follow-up).
- **PLAN-05** shipped 2026-12-15 (#998, `SESSION-1` to `SESSION-3`, `landings/PLAN-05.md`): the module `token-sheriff-session/`
  exists and the BOM manages it as opt-in. **PLAN-06 and PLAN-07 are unblocked by it.**
- **PLAN-06** shipped 2026-12-20 (#1009, `f11ca9a7`, `SESSION-4` to `SESSION-7`, `landings/PLAN-06.md`), and with it the PLAN-05
  findings L3-1 to L3-3. Two things the spec did not plan: the client gained `TokenLifecycleManager.refreshBearer` and
  validation's `TokenBuilder` now maps an `amr` array of strings to a string list. **PLAN-07 is unblocked by it.**
- **Release 0.9.11 is not tagged yet (latest tag 0.9.10, 2026-12-14)** and `main` now carries PLAN-03, PLAN-04 and PLAN-05, which
  were planned for a later release: a 0.9.11 cut from `main` includes all three, the new module among them.
- **PLAN-09** shipped 2026-12-23 (#1040, `ea419013`, `landings/PLAN-09.md`): `BFF-1` to `BFF-10` are implemented.
  **PLAN-10 is unblocked by it** and is the last plan of the epic.
- **PLAN-10** has 6 deliverables since 2026-12-23: the ADR-0033 amendment for its wider suite, and PLAN-20 L3-1 to L3-4.
- **PLAN-07** shipped 2026-12-22 (#1022, `aab711a7`, `SESSION-8` to `SESSION-10`, `landings/PLAN-07.md`): the session
  module is feature-complete and WS-03 has no plan left.
- **PLAN-08** shipped 2026-12-23 (#1033, `b58a0ba8`, `landings/PLAN-08.md`): the BFF extension exists and is opt-in in the
  BOM. **PLAN-09 is unblocked by it.**
- **PLAN-20** shipped 2026-12-23 (#1030, `b589e903`, `landings/PLAN-20.md`): WS-07 has no plan left. PLAN-10 then
  waited for PLAN-09 only.
- **PLAN-08 to PLAN-10:** run strictly in order, for the same reason; they resolve inside
  `token-sheriff-quarkus-parent/`.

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
- 2026-12-24 — **PLAN-21 staged (operator): one follow-up plan that collects the open findings.** PLAN-10 was started without
  the PLAN-09 defects, so they go there too. It takes every open finding this repository owns: the PLAN-09 defects, the residues of
  PLAN-01 to PLAN-08, PLAN-11 and PLAN-16 to PLAN-20 that still hold, and the security audit of the session and BFF code, which runs
  first. New workstream WS-08. Ten deliverables, the cap of the standing rule; unsplit because the operator asked for one plan.
  Left out: findings other repositories own, limits the operator accepted, and parked features. Info-level findings that need no
  change stay in the landing records. It depends on PLAN-10.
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

## Consumer hand-off notes

Nothing here is staged. Each note goes to the consumer's own repository once the named release exists.

- **Delivered to Audit Notary (2026-11-23):** `Audit-Notary/doc/tokensheriff.md` collects every finding
  below, the planned modules, the ADR state and the local-MCP-gateway gap analysis, and states the
  directive "for further changes, assume this epic is implemented".
  - Written at the operator's explicit request. This is a deliberate exception to the orchestrator's
    write boundary: one documentation file, with no git operation in that repository. Committing it is
    the operator's.
  - Keep the file in step: when a plan here changes a requirement id, a default or the module layout,
    note that Audit Notary's copy is stale.
  - ⚠ **Known staleness (PLAN-13 landed 2026-11-24 for COMMONS and VALIDATION; PLAN-14 landed 2026-12-07 for CLIENT, PR #975):**
    that file's ids (CLIENT-26, -27, -29, VALIDATION-13.4/13.5) and its `doc/` paths are stale: old CLIENT-26, -27 and -29
    are now CLIENT-30, -18 and -19. CLIENT ran 1..30 then; since 2026-12-10 CLIENT-31..36 are taken and the next free id is CLIENT-37. Update it from the
    "Former identifiers" tables. API Sheriff's references to Token Sheriff ids translate the same way.

- **Audit Notary, deletable against 0.9.10 now:**
  - `security/QueryResponseModeRequestBuilder` (84 lines) and its test → `ResponseMode.QUERY`
    (CLIENT-18).
  - `security/TokenClientNativeRegistration` (64 lines) → the client jar's own `reflect-config.json`
    (CLIENT-30). Prove it with one native build first; `NativeRegistrationTest` also covers JGit enums,
    so keep that part.
  - The hand-made metadata cache in `LoginService.metadata()` → `CachingDiscoveryResolver` (CLIENT-19;
    opt-in through the discovery-cache config).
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
  - The number is fixed: the session / BFF ADR is Token Sheriff ADR-0033, not ADR-0032 (see Open Defects for the citations
    to re-point).

## Open Defects

- **PLAN-07 landing is incomplete on `total_tokens`** (2026-12-23, message `rb-07-session-step-up-and-binding-seam-001.md`,
  `missing_keys: total_tokens`). The `land-spec` session measures none; nothing else is missing.
- **PLAN-07 L3-4** (2026-12-23, `landings/PLAN-07.md`, minor, not planned): the step-up store's time never goes back
  after a forward clock jump. L3-1 to L3-3 are fixed by PLAN-20.
- **PLAN-20 landing is incomplete on `total_tokens`** (2026-12-23, `rb-20-session-and-script-cleanup-001.md`): a
  recurrence of the PLAN-07 entry above; nothing else is missing.
- **PLAN-08 landing is incomplete on `total_tokens`** (2026-12-23, `rb-08-bff-extension-core-001.md`): a further
  recurrence of the PLAN-07 entry above; nothing else is missing.
- **PLAN-09 landing is incomplete on `total_tokens`** (2026-12-23, `rb-09-bff-csrf-identity-and-hooks-001.md`): a further
  recurrence of the PLAN-07 entry above; nothing else is missing.
- **PLAN-09 defects, reported to the operator** (2026-12-23, `landings/PLAN-09.md`, proposed for PLAN-10). **L3-1 (major):** the
  `401` for an endpoint protected by `@Authenticated` or `@RolesAllowed` has no body, so no login address. Minor: L3-2 the
  extension displaces implicit Basic authentication even when off; L3-3 a permission on `/*` locks the extension's own paths;
  L3-4 an application-wide body handler breaks back-channel logout; L3-5 a clearing cookie without `no-store`; L3-6 a foreign
  page can swap the session through single sign-on, against the requirement; L3-7 one slow refresh holds up other sessions;
  L3-8 a wrong client secret with PAR looks like a provider outage; L2-1 and L2-2 two weak or missing tests.
- **PLAN-09's findings against the session module** (2026-12-23, minor, not planned): a refresh asked for under an old handle can
  act on the grant of a step-up in flight, and only the latest retired handle is recognised. Both very unlikely
  (`landings/PLAN-09.md`, answer g); residual risks in `doc/bff/threat-model.adoc`.
- **PLAN-08's findings against the session and client modules** (2026-12-23, minor, not planned). A login in flight can
  bind a session after a back-channel logout for its `sid`; `endAll` counts a session as ended although clearing its
  tokens failed; `PrivateKeyJwtAuth` does not check the key type against the algorithm; PAR pushes before the
  pending-login store admits the login.
- **PLAN-20 layer-3 minors, reported to the operator** (2026-12-23, `landings/PLAN-20.md` L3-1 to L3-4). L3-1: the
  step-up diagram in `doc/session/architecture.adoc:665,674` lacks the start instant and shows the `verify` form that
  refuses `max_age=0`. L3-2: `threat-model.adoc:236-241` does not say that provider and application clocks can differ,
  in either direction. L3-3: the integration-test start executions (`pom.xml:342,516`) do not pin `DOCKER_IMAGE_TAG`, so
  a `jfr` tag exported in the shell runs the tests against a stale image. L3-4: the missing-image message names the
  wrong profile for `jfr`. **In PLAN-10 deliverable 6** (operator, 2026-12-23).

> ↪ Archived to history.md § "Open Defects" — every archived entry is settled: each residual is carried by a live
> staged plan, and the rest are historic figures of shipped plans that no later read can measure.


> ↪ Archived to history.md § "Start-script defects and PLAN-07 L3-1 to L3-3 (fixed by PLAN-20, retired 2026-12-23)" — fixed by #1030 (`b589e903`), checked by reading the merged code

- **External citations of "Token Sheriff's ADR-0032" now point at the wrong ADR (2026-12-08).** PLAN-17 (#978)
  took ADR-0032 for the JWKS install rule, so PLAN-01's session/BFF ADR will be ADR-0033 (all live specs, charters and
  this file re-pointed on 2026-12-08). Outside this tree the old number remains:
  - Audit Notary `doc/concepts/authentication-and-identity.adoc:228,341` and `doc/use-cases/01-access.adoc:30,491,507`;
  - API Sheriff ledger `api-sheriff-tokensheriff-dedup/epic.md:80`.
  Not this epic's write. **Due since 2026-12-09: PLAN-01 merged (#983) and the number is fixed at 0033.** Re-point them
  through each repository's own plan or ledger; add the item to the Audit Notary hand-off note. Retire when both are re-pointed.
  [keep: owed_outside — two other repositories still cite the old ADR number]

> ↪ Archived to history.md § "Incomplete landing records of PLAN-01, PLAN-02, PLAN-14, PLAN-18 and PLAN-19 (retired 2026-12-14)" — each record was settled by a re-read and kept its one cycle
> ↪ Archived to history.md § "Stale requirement ids in the staged corpus (PLAN-01 landing, resolved 2026-12-14)" — the specs of PLAN-03, PLAN-04, PLAN-06, PLAN-08 and PLAN-09 were renumbered by cleanup

- **ADR-0033 layer-3 defects, reported to the operator (PLAN-01 landing, 2026-12-09).** The default plan profile stages a fix only
  on the operator's word. **L3-1 (major):** the Q8 exemption of the `form_post` callback from the `Origin` / `Sec-Fetch-Site`
  check rests on the session-bound `state` check, but the ADR decides no browser binding for the pending-login record (no cookie,
  no attribute), and Q4's `SameSite=Lax` cookie is not sent on the cross-site `POST`; unless the record is bound to the browser by
  a cookie that survives that `POST`, the callback is open to login CSRF. It changes what PLAN-03, PLAN-08 and PLAN-09 must
  specify. Options: an ADR-0033 amendment, or the requirement in those specs only. **L3-2 to L3-9 (minor):** absent-header
  behaviour of the Q8 check, receiver limits and host module for back-channel logout, two Context differences and the cookie
  attributes never decided, the Q8 / Q11 token-delivery contradiction, `TokenStore` as a shared-store SPI against Q7, the
  single-consumer test applied to one module only, a log-range decision that does not match `LogMessages.adoc` (one prefix per
  module), and the unnamed host of the pending-login store's threat. Details with `file:line` in `landings/PLAN-01.md`.
  **Operator decision (2026-12-14):** for L3-1, amend the ADR and the specs. The requirement is in PLAN-03, PLAN-08 and
  PLAN-09. PLAN-03 landed the ADR-0033 amendment (#995), which also settles the pending-login store's home (L3-9); L3-1
  and L3-9 are closed. L3-2 to L3-8 stay unstaged.
  [keep: open_item — L3-2 to L3-8 are undecided]
- **Login cancellation at the callback (PLAN-03 landing L3-1, 2026-12-14, minor).** `take` consumes the pending login on
  reference and binding alone, before `state` is checked, so a cross-site page can cancel a login in flight. Not
  documented, and the API cannot check `state` first. **Closed for the extension by PLAN-08** (`BffEndpoints.java:209-213`
  compares the `state` digest from the cookie before `take`); it stays for a direct user of the store. Also minor: the saturation `WARN` recurs per
  freed slot, and each refused start scans the whole store. Details in `landings/PLAN-03.md`.
  [keep: open_item — waits for the operator's word]
> ↪ Archived to history.md § "Incomplete landing record of PLAN-03 (retired 2026-12-15)" — settled by a `review-gate` re-read (0 / 0 / 0) and kept its one cycle
- **Layer-3 defects of PLAN-02 and PLAN-11, reported to the operator (2026-12-10).** Staged only on the operator's word.
  **PLAN-11 L3-1 (major):** `TokenLifecycleManager.java:845` refreshes with the configured resources, not the ones the session
  was authorized with. **PLAN-02 L3-1 (major, pre-existing parser behaviour):** `StepUpChallengeParser.java:125-135` drops a
  non-numeric or overflowing `max_age`, so verification accepts any authentication age. **PLAN-02 L3-2:** the back-channel
  logout IT delivers logout tokens over plain HTTP against `AGENTS.md:518`; the operator has not been asked that on its own.
  Minors and the missing parity test (PLAN-02 L2-1) are in the landing records.
  [keep: open_item — waits for the operator's word]
- **Layer-3 defects of PLAN-04 (#997), reported to the operator (2026-12-15, all minor).** `landings/PLAN-04.md`. **L3-1:** the logout
  WARN latch is one never-reset flag per `LogoutStep` instance (`LogoutStep.java:138-145`), so an outage hours after the first
  failure logs at DEBUG only; the spec and `step-up-and-logout.adoc` state it. **L3-2:** a cleanup failure after a session
  was removed mid-refresh is logged at DEBUG by class name only (`TokenLifecycleManager.java:1118-1131`), so a live refresh token can
  stay at the authorization server with nothing above DEBUG. **L3-3:** a session re-stored under a new id during a non-rotating
  refresh gets its valid token revoked (`:1124`, documented in `CLIENT-38`; not re-read). **L3-4:** the three keep-session rows
  share one DEBUG line (`:1220-1230`). **L3-5:** a joining caller rethrows the leader's own exception instance, one `Throwable`
  across threads (`:1450-1460`); no test pins the `IllegalStateException` after a leader `Error`. Layer 2: `CLIENT-38` and
  `CLIENT-39` are missing from `best-practices.adoc` (the third landing in a row, after `CLIENT-26` to `-36` and `-37`); the
  refusal-kind table in `token-handling.adoc` is not guarded by a test (the spec allows a note); the unknown-kind edge has no
  runtime test and cites an operator acceptance no file records; `LogoutStepSpecIT.java:221` and `EndSessionFlowTest.java:102`,
  `:276` compare the state with itself. Staged only on the operator's word.
  [keep: open_item — waits for the operator's word]
- **Layer-3 defects of PLAN-05 (#998), reported to the operator (2026-12-15, all minor).** `landings/PLAN-05.md`. **L3-1:** `reissue`
  replaces on presence alone (`InMemorySessionStore.java:292-318`), so a step-up from a stale snapshot overwrites a newer record,
  while `T-STALE-RECORD` is listed as mitigated and names `persist` only. **L3-2:** a snapshot of a handle a re-issue already
  retired can still re-issue (`ServerSessionBinding.java:318-330`). **L3-3:** a subject-changing write ends the new subject's
  oldest sessions, against `threat-model.adoc:77-78` and `architecture.adoc:133-134`. **L3-4:** each `bind` refused at a full store
  scans up to 10,000 entries under the one monitor (`:188-196`, `:466-474`). **L3-5:** `SESSION_TOTALS_BY_MANAGER` only grows
  (`ServerSessionBinding.java:117`, `:168-172`), so `TokenSheriffSession-100` can fire with no live binding. **L3-6:**
  `session_slices_are_free_of_cycles` matches one slice and cannot fail, yet `architecture.adoc:276-277` cites it
  (`SessionArchitectureTest.java:64-67`). Staged only on the operator's word.
  **L3-1 to L3-3 are fixed by PLAN-06 (#1009, `f11ca9a7`, 2026-12-20), checked by reading the merged code:** `reissue` compares the
  record and the handle generation (`InMemorySessionStore.java:348-349`), `persist` compares the record (`:427-428`), and a
  replacement with another `iss` or `sub` throws before any write (`requireSameIdentity :444-448`); `SessionWriteIntegrityTest:76-153`
  pins all three. They retire at the next cleanup. **L3-4 to L3-6 are undecided**, and L3-6 is re-confirmed: the per-package cycle
  rule still cannot fail and `architecture.adoc:520-526` still says "the per-package slices are free of cycles" (PLAN-06 L2-3).
  [keep: open_item — L3-4 to L3-6 wait for the operator's word; L3-1 to L3-3 are fixed and retire at the next cleanup]
- **Layer-3 defects of PLAN-06 (#1009), reported to the operator (2026-12-20, all minor).** `landings/PLAN-06.md`. **L3-1:**
  `SessionRefreshCoordinator.java:35` imports `validation.pipeline.NonValidatingJwtParser`, whose JavaDoc says it is not public API,
  against `architecture.adoc:515` ("published packages only"); the ArchUnit rule bans only `..internal..` package names, so it
  passes. **L3-2:** after three superseded record writes `applyClaims` returns `REFRESHED` and drops the new groups without a retry
  (`:401-405`), so a group removed at the IdP can stay in the record until a later refresh (documented as a residual window).
  **L3-4:** with an IdP that returns no `expires_in`, `refreshDue` is always true and a success sets no back-off, so every
  sequential `refreshIfDue` redeems the refresh token again (`:277`; scheduling is the caller's). Also minor and kept in the
  landing record only: groups emptied by an ID token without `groups`, `refresh()` joining a declined `refreshBearer`, no IdP
  redirect for an already-expired session, `SessionRefreshCoordinator` at 774 lines. Documentation and test-rule gaps: the
  narrative's "eight gated classes" is nine in the pom and both docs; five test classes are over 500 lines and the PR body names
  four. L3-1 bears on PLAN-07, which extends the same module. Staged only on the operator's word.
  [keep: open_item — layer-3 defects of a shipped plan, reported to the operator; staged only on the operator's word]
- **Incomplete landing records of PLAN-04 and PLAN-05** (`refresh-disposition-logout-step-020.md`: `effort` unknown;
  `session-module-core-006.md`: `effort`, `review_body_findings_total` and `_handled` unknown). A `review-gate` re-read on
  2026-12-15 gives 0 / 0 / 0 for both pull requests and nothing contradicts either landing; the PLAN-04 body count (7, by hand) is
  undecidable against it. Settled; retire at the next cleanup. **Recurrence (PLAN-06, 2026-12-20):**
  `session-lifecycle-and-termination-008.md` also lacks `effort` (`landing-check` `complete: false`); its `review-gate` re-read gives
  0 / 0 / 0 and nothing contradicts the landing, the same account and the same settlement.
  [decided: handle-open 2026-12-15, confidence 95 over threshold 90 — settled on the positive account of the two `review-gate`
  re-reads; see Decisions 2026-12-15 (handle-open)]

Digest of the settled entries (`history.md:312-367`):

The incomplete PLAN-12 landing (`history.md:315-321`) and the unverified PLAN-13 Sonar figure (`history.md:322-324`)
record facts of shipped plans that stay `unknown`. Neither Done-when "zero Sonar issues" is evidenced, and no
re-read can change that now.

Residuals carried by live plans, to be retired when each lands:

| Residual | Carried by | Source |
|---|---|---|
| PLAN-13 guard follow-ups | PLAN-16 deliverables 6 and 7 — discharged by #977 (2026-12-08) | `history.md:325-329` |
| PLAN-15 layer-3 and layer-2 documentation defects | PLAN-16 deliverables 1-3 (discharged by #977), PLAN-04 deliverable 6 (L3-3), PLAN-03 deliverable 5 (L2-1) | `history.md:334-351` |
| PLAN-15 finding `-001` | PLAN-04 deliverable 6, PLAN-16 deliverables 3-5 (discharged by #977), the ADR-0031 Watch | `history.md:352-367` |

PLAN-12's layer-3 findings were closed by PLAN-15 (`history.md:330-333`).

The `DiscoveryResolver` item is now a drift guard only: re-grounding at `cedbcc06` found every URL field already
checked (PLAN-16 claim verdict).

## Watches

- **The integration-test stack is one per machine** (2026-12-23, PLAN-20): compose project, image tags and host ports are
  the same in every worktree, and one run's `clean` removes another's containers. PLAN-08 and PLAN-20 broke each
  other's runs. Do not run PLAN-10 beside another plan that starts the stack.
- **No security audit ran on the code of PLAN-08 and PLAN-09** (2026-12-23): browser-facing login and request code, read by
  CodeRabbit, the runs' reviewers and the landing analysis only. Belongs to the open audit decision before a release.

> ↪ Archived to history.md § "PLAN-08 minors and two watches (closed by PLAN-09, retired 2026-12-23)" — read in the merged code at `ea419013`
> ↪ Archived to history.md § "Two PLAN-08 watches (verified at its landing, retired 2026-12-23)" — both hold in the merged code (`BffConfigMapper.java:92`, `BffEndpoints.java:299`, `BffRouteRegistrar.java:74`)

- **Engine has no hand-back of the displaced grant** (2026-12-23, PLAN-07 residue): no exchange returns it and no
  refresh takes the expected grant; four residual risks of the session threat model rest on that. No follow-up is staged.
- **A sealed-cookie binding cannot observe that a session ended** (2026-12-23, PLAN-07 residue): logout-wins does not
  hold over it. API Sheriff has to state that when it adopts the seam; PLAN-10's integrator guide is the place to say it.
- **PLAN-07's security audit covered the diff at `413b8350`, before five review rounds of fixes** (2026-12-23). Those
  fixes were reviewed by CodeRabbit but not audited again, and three final commits by no reviewer.
- **`land-spec` says to wait on `build_server wait` "until the status is terminal"** (2026-12-23): the job's state is
  `job_status`, `status` reports the call. The PLAN-07 run read five running builds as finished. The wording is this
  repository's skill, `.claude/skills/land-spec/SKILL.md`.

- **ADR-0031 deployment scope check on interface default methods** (2026-11-24, from PLAN-15's finding `-001`): the
  check evaluates a default method's scopes on their own, so a merged set (class-level `@BearerAuth` plus the
  inherited default method) over the 64-scope limit fails at request time with a 500 instead of at deployment.
  `doc/adr/0031-...adoc:48` records this limit as ACCEPTED BY THE OPERATOR, so extending the check reverses an
  accepted decision and is not a residual: it is not staged. Re-open only if the operator reverses the limit;
  then it belongs to a plan for `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`.
  [keep: open_item — an armed watch on an operator-accepted limit; it re-opens only if the operator reverses ADR-0031]
- **pm-mcp-clients / plan-marshall-mcp L-2** (`plan-marshall-documentation/doc/later-improvements.adoc`):
  OAuth for the web adapter, with BFF versus a token-mediating backend still undecided. Two things to
  re-check: the BFF branch would make it a third consumer of Part C, and the daemon side needs
  token-sheriff-validation only. Trigger: L-2 moves out of "later".
- **Native build on a real consumer** (carried over from `api-sheriff-seams`): the client jar's
  `reflect-config.json` has not yet been proven in a consumer's native image. Re-check when Audit
  Notary deletes `TokenClientNativeRegistration`.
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
- **Java baseline stays 21** (operator question, 2026-11-23).
  - **Why:** nifi-extensions uses `token-sheriff-validation` (plus its `generators` test-jar) and runs
    inside NiFi. The official `apache/nifi` image ships JDK 21: `docker run apache/nifi:2.8.0 java
    -version` gives 21.0.10 (BellSoft), and the Docker Hub 2.10.0 layer shows 21.0.11. A validation jar
    built for Java 25 (class-file version 69) would fail to load in NiFi with
    `UnsupportedClassVersionError`. Apache NiFi documents Java 21 as its minimum, and Java 25 is only in
    CI work (NIFI-14981).
  - **Not a reason to move:** Token Sheriff's JDK-specific test branches split 21/25 from 27, because
    the JDK `HttpClient` changed in 27 (`BackChannelHttpMalformedResponseTest:133`,
    `BackChannelHttpBodyPhaseTest:104`). They depend on the runtime and would survive a baseline change.
  - **Consequence for PLAN-05 to PLAN-07:** extracted API Sheriff code that uses the unnamed variable
    `_` (Java 22+) is rewritten with named variables.
  - **Trigger to revisit:** NiFi's system requirements list Java 25, or the `apache/nifi` image ships
    JDK 25, or nifi-extensions stops consuming Token Sheriff.
  [keep: open_item — an armed watch with its own revisit trigger (NiFi on Java 25); PLAN-05 to PLAN-07 only cite it]
- **Repository split-out triggers** (ADR-0033 question 12). Re-check at every release after the
  session and BFF modules first ship, and at 1.0.
  - Fires when: 3 or more releases changed only session/BFF code; under 20 % of session/BFF PRs touch
    engine paths; a dependency must stay out of validation's supply chain; main PR CI exceeds about
    20 minutes; or a distinct maintainer or security-advisory process is wanted.
  - When one fires, stage a promotion plan (move the module directories, add a new BOM).
- **No security audit ran on the session module's PLAN-06 code** (2026-12-20, PLAN-06 landing; reworded 2026-12-21 after the
  operator asked whether the plans carry an audit step). They do: `finalize-step-security-audit` is a tier-`full` finalize step.
  PLAN-06 ran at `execution_profile=standard`, so the manifest composer dropped it (the plan's own `decision.log`: "dropped
  finalize-step-security-audit from phase_6.steps (execution_profile=standard): effective tier full exceeds the standard posture
  cutoff"). The drop is by posture, not by the plan's surface. Plans archived at `full` carry the step; `standard` ones do not
  (only PLAN-06's `execution.toon` and `decision.log` were read; the other plans were counted by mention, not opened). The module
  holds the session record, refresh and logout paths. Operator decision 2026-12-21: PLAN-07 runs with the audit forced in (see its
  spec header; since 2026-12-22 in the `land-spec` form, see Decisions). That audit reads the PLAN-07 footprint, so it does NOT by itself cover PLAN-06 files PLAN-07 leaves untouched; a
  standalone `plan-marshall:recipe-security-audit` on the merged PLAN-06 change stays optional. Re-check before 0.9.11 is tagged.
  [keep: open_item — armed watch, closes when PLAN-07's audit step has run and its findings are reconciled]
- **ADR-0033's dated follow-up still says the session module "does not exist yet"** (2026-12-20, PLAN-06 landing, from the lane's
  report; the ADR file itself was not read here). It is stale since #998. Carry the correction into whichever plan next edits
  ADR-0033 (PLAN-07 is the next one that touches the session module), not a plan of its own.
  [keep: open_item — a documentation correction waiting for a plan that edits ADR-0033]
> ↪ Archived to history.md § "Compare-and-set persist (Watch, retired 2026-12-15)" — PLAN-05 decided it: `persist` compares and sets (`InMemorySessionStore.replaceIfCurrent`, `PersistOutcome.SUPERSEDED`, #998); the presence-only `reissue` that remains is PLAN-05 L3-1 under Open Defects

(Watches carried verbatim from `history.md:368-431`.)

<!-- condensed: history.md -->
<!-- end-condense-generation: 2 -->

## Native build on a real consumer (Watch, retired 2026-12-24)

- **Native build on a real consumer** (carried over from `api-sheriff-seams`): the client jar's
  `reflect-config.json` has not yet been proven in a consumer's native image. Re-check when Audit
  Notary deletes `TokenClientNativeRegistration`.

## Integration-test stack is one per machine (Watch, retired 2026-12-25 by PLAN-21)

- **Retired 2026-12-25 (PLAN-21, #1055): the integration-test stack is one per machine.** The start script now refuses over a stack of
  another worktree (`scripts/lib-docker-compose.sh`, `foreign_stack_owners`). Left: the check sees running containers only, and the image
  tag stays shared (`landings/PLAN-21.md`, minors).

## Missing security audit (Watch, retired 2026-12-25 by PLAN-21)

- **Retired 2026-12-25 (PLAN-21, #1045): the missing security audit.** The audit ran first and its report is in the archived inbox message
  `rb-21-open-findings-001.md`: 0 blockers, 1 new major, fixed. Three further audits covered the changed lines.

## SA-1 (Open Defect, retired 2026-12-26 by PLAN-24)

- **SA-1: the bearer path does not tell an ID token from an access token** (major; predates PLAN-21, which declared it as residue;
  `landings/PLAN-21.md` L3-1, re-read at `0ce73653`). With login and bearer tokens sharing `expected-audience`, the ID token of a login is
  accepted as a bearer token on any endpoint without a required scope. Only the guide's advice mitigates it
  (`doc/bff/integrator-guide.adoc:162-173`). The fix changes a default of `token-sheriff-validation` and needs a plan of its own, with an
  audience setting for the bearer path. **First part shipped as PLAN-22 (#1069, `8e004760`):** a `typ` that names another kind is
  refused by default, and `expected-token-type` applies to access tokens only (VC-17 fixed). **Second part, validation module, shipped as PLAN-23 (#1073, `dec3cdcd`):** an audience per kind
  of token, a value valid for both kinds refused by default once a list per kind is set, and an optional list of claims an access
  token must carry. **Still open:** the BFF extension does not apply it by itself, and `expected-audience=client-id,api` alone, which
  `doc/bff/integrator-guide.adoc:163-166` advises, is accepted as before (`landings/PLAN-23.md` L3-1). PLAN-24 is staged for it and
  waits for the operator's release of BFF main code. `landings/PLAN-22.md` m1, m2 and m4 stay minors and are in neither plan.
  [keep: open_item — carried by PLAN-23 and PLAN-24, open until both have landed]

## Java 27 in the build matrix (Watch, dropped 2026-12-26)

- **TASK FOR SATURDAY 2026-12-26: test Java 27 and put it back into the build matrix** (operator, 2026-12-24). #1046 takes `"27"` out of
  `java-versions` in `.github/project.yml`, because the CI step "Set up JDK 27" fails: `api.adoptium.net` is offline while Adoptium
  investigates a security incident (read 2026-12-24; run 51644405040). Not a fault of this repository's code.
  1. Read what Adoptium says about the incident. Go on only when it is reported closed, not merely when the download answers again. If it
     names JDK builds that must not be used, tell the operator before anything else.
  2. Open a pull request that restores `'["25","27"]'` and removes the comment above it. Its job `build / build (27)` is the test.
  3. Green: merge through the queue and retire this entry. Red: if the download still fails, set a new date here; if the build
     fails, report it to the operator as a defect of its own.
  Until then no CI job covers the Java 27 behaviour (body timeout, `ProtocolException` form). The epic is not archived with this task open.
  [keep: open_item — due 2026-12-26]

<!-- condense-generation: 3 -->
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

> **Condensed 2026-12-24** (first time 2026-12-07). The full narrative up to that date is kept verbatim in `history.md`
> (generation 2; generation 1 is the state of 2026-12-07). Each digest below cites the range it stands for as
> `history.md:START-END`.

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

- **PLAN-21** has shipped (2026-12-25) as three pull requests: #1045 (`9bcc10a4`), #1053 (`b3d51a25`) and #1055 (`0ce73653`); see
  `landings/PLAN-21.md`.
- **PLAN-22** (WS-09) has shipped (2026-12-26) as #1069 (`8e004760`); see `landings/PLAN-22.md`. It is the first part of SA-1, the
  `typ` header.
- **PLAN-23** (WS-10) has shipped (2026-12-26) as #1073 (`dec3cdcd`); see `landings/PLAN-23.md`. It is the second part of SA-1 in
  the validation module and its Quarkus extension: an audience per kind of token, a shared value refused by default, claims
  required of an access token.
- **PLAN-24** (WS-10) has shipped (2026-12-26) as #1074 (`cadeaa9f`); see `landings/PLAN-24.md`. The BFF extension applies the
  audience per kind to the issuer of its login by itself.
- **PLAN-25** (WS-11) is staged and emitted (2026-12-26): the last plan of this epic. The epic closes after its landing.
- **Operator's rule (2026-12-26): plans of the epic `quality-report-2026-12` start only after this epic is closed.** So no plan of
  that epic runs beside PLAN-23 or PLAN-24. That epic was told through its inbox.
- **Release 0.9.11 is not tagged** (latest tag 0.9.10, checked 2026-12-24). The operator cuts it after this epic is archived. A release cut from `main` now contains Parts A, B and C,
  with the audit and the fixes of PLAN-21 since `0ce73653`. Cutting it is the operator's
  act; afterwards write the hand-off note to API Sheriff's epic `api-sheriff-tokensheriff-dedup`, naming which gateway copy each
  shipped plan retires.
- Shipped: PLAN-01 to PLAN-24 (`landings/`). The notes on their order, their overlaps and the
  0.9.11 set are in `history.md:582-637`.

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

## Consumer hand-off notes

Carried over unchanged from `history.md:974-1076`. Nothing here is staged. Each note goes to the consumer's own repository once the named release exists.

- **Delivered to Audit Notary (2026-11-23):** `Audit-Notary/doc/tokensheriff.md` collects every finding
  below, the planned modules, the ADR state and the local-MCP-gateway gap analysis, and states the
  directive "for further changes, assume this epic is implemented".
  - Written at the operator's explicit request. This is a deliberate exception to the orchestrator's
    write boundary: one documentation file, with no git operation in that repository. Committing it is
    the operator's.
  - Keep the file in step: when a plan here changes a requirement id, a default or the module layout,
    note that Audit Notary's copy is stale.
  - ⚠ **Known staleness (PLAN-13 landed 2026-11-24 for COMMONS and VALIDATION; PLAN-14 landed 2026-12-07 for CLIENT, PR #975):**
    that file's ids (CLIENT-26, -27, -29, VALIDATION-13.4/13.5) and its `doc/` paths are stale: old CLIENT-26, -27 and -29
    are now CLIENT-30, -18 and -19. CLIENT ran 1..30 then; since 2026-12-10 CLIENT-31..36 are taken and the next free id is CLIENT-37. Update it from the
    "Former identifiers" tables. API Sheriff's references to Token Sheriff ids translate the same way.

- **Audit Notary, deletable against 0.9.10: done by Audit Notary #22 (`40444c6`, 2026-11-23), kept as a record:**
  - `security/QueryResponseModeRequestBuilder` (84 lines) and its test → `ResponseMode.QUERY`
    (CLIENT-18).
  - `security/TokenClientNativeRegistration` (64 lines) → the client jar's own `reflect-config.json`
    (CLIENT-30). Prove it with one native build first; `NativeRegistrationTest` also covers JGit enums,
    so keep that part.
  - The hand-made metadata cache in `LoginService.metadata()` → `CachingDiscoveryResolver` (CLIENT-19;
    opt-in through the discovery-cache config).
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
  - ⚠ **Bearer tokens beside logins (SA-1, second part open; see the PLAN-22 note):** an application that also accepts bearer tokens lists the client id and the API
    audience in `expected-audience` and requires a scope on every such endpoint, because the ID token of a login passes the audience check
    too. `expected-client-id` refuses a token without `azp`.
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
    narrow `createIdToken` loses that. A configured value of `logout+jwt` or `dpop+jwt` refuses every access token; it is not checked
    at start.
  - **Unchanged:** a token typed `JWT`, without `typ` or with another value; `validateWithoutTokenType`; no new setting, API or record.
    Keycloak 26 tokens are not affected. Refresh tokens are not affected: their pipeline does not run the header check (the lane's
    message lists them; `landings/PLAN-22.md` L2-1).
  - ⚠ **SA-1 is still open in its main case:** an ID token typed `JWT` passes as an access token. The advice of the PLAN-21 note
    stands: require a scope on every bearer endpoint. Where the provider types access tokens `at+jwt`, set
    `expected-token-type=at+jwt`; that now closes it and no longer breaks the login.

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
  - ⚠ **Not covered:** an entry with `audience-validation-disabled=true` in an application that also takes bearer tokens, and a
    `TokenValidator` bean of the application's own.
  - The advice of the PLAN-21 and PLAN-22 notes to list the client id beside the API and to require a scope because of it is
    **replaced** by this entry.

## Open Defects

- **Rest of SA-1 and the last unowned leftovers: carried by PLAN-25** (staged 2026-12-26). The medium: an application with the BFF
  extension, `audience-validation-disabled=true` and bearer endpoints takes the ID token of a login as a bearer token, and nothing
  warns (`landings/PLAN-24.md` L3-1). With it: settings of `IssuerConfig` that can never work, logout tokens without `typ`, the Dev UI,
  EC keys named `ECDSA`. Not a defect: the literal comparison of `typ` in the logout and DPoP validators (PLAN-22 m1); both demand one
  type and fail closed.
  [keep: open_item — carried by PLAN-25]

> ↪ Archived to history.md § "SA-1 (Open Defect, retired 2026-12-26 by PLAN-24)" — fixed by PLAN-22 (#1069), PLAN-23 (#1073) and PLAN-24 (#1074)

> ↪ Archived to history.md § "Open Defects" — every finding this repository owns is carried by PLAN-21, or is settled; the table names both

| Finding | Where it went | Source |
|---|---|---|
| PLAN-09 defects (one major: the `401` without a body) | PLAN-21, 2 and 3 | `history.md:1089-1094` |
| PLAN-09 findings against the session module | PLAN-21, 5 (b) and 6 (c) | `history.md:1095-1097` |
| PLAN-08 findings against the session and client modules | PLAN-21, 3 (l), 6 (a), 6 (b), 7 (a) | `history.md:1098-1101` |
| PLAN-07 L3-4 | PLAN-21, 6 (g) | `history.md:1081-1082` |
| PLAN-06 L3-1, L3-2 | PLAN-21, 6 (f) and 6 (i) | `history.md:1183-1194` |
| PLAN-05 L3-4 to L3-6 (L3-1 to L3-3 were fixed by #1009) | PLAN-21, 6 (d), 6 (e), 6 (j) | `history.md:1168-1182` |
| PLAN-04 L3-1 to L3-5, the best-practices gap | PLAN-21, 5 (c) to (f), 5 (h), 9 (b) | `history.md:1155-1167` |
| PLAN-02 L3-1, L3-2, L2-1 and PLAN-11 L3-1 (two majors) | PLAN-21, 4 (a), 4 (b), 5 (a), 10 (b) | `history.md:1148-1154` |
| PLAN-03 L3-1, login cancellation (closed for the extension by #1033) | PLAN-21, 7 (e) and 7 (f) | `history.md:1141-1146` |
| ADR-0033 L3-2 to L3-8 | PLAN-21, 9 (a) | `history.md:1127-1140` |
| PLAN-10 defects (one major in the step-up example, three majors in the guide) | PLAN-21, 8 (g), 9 (g) and 9 (h) | `landings/PLAN-10.md` |
| PLAN-20 L3-1 to L3-4 | fixed by PLAN-10 (#1042) | `history.md:1102-1107` |
| PLAN-06 L3-4, a provider without `expires_in` | settled for the extension: one token request per session in 30 seconds (#1040); documented for other callers | `history.md:1183-1194` |
| Landing records without `total_tokens` or `effort` (PLAN-04 to PLAN-10, PLAN-20; PLAN-21 without `total_tokens`, 2026-12-25) | settled: `land-spec` measures no tokens; nothing contradicts a landing | `history.md:1079-1088`, `history.md:1195-1221` |

## Watches

> ↪ Archived to history.md § "Java 27 in the build matrix (Watch, dropped 2026-12-26)" — dropped by the operator; the matrix stays at Java 25
> ↪ Archived to history.md § "Integration-test stack is one per machine (Watch, retired 2026-12-25 by PLAN-21)" — retired by PLAN-21 (#1055): the start script refuses over a foreign stack
> ↪ Archived to history.md § "Missing security audit (Watch, retired 2026-12-25 by PLAN-21)" — retired by PLAN-21 (#1045): the audit ran and its findings are fixed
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
- **Java baseline stays 21** (operator question, 2026-11-23).
  - **Why:** nifi-extensions uses `token-sheriff-validation` (plus its `generators` test-jar) and runs
    inside NiFi. The official `apache/nifi` image ships JDK 21: `docker run apache/nifi:2.8.0 java
    -version` gives 21.0.10 (BellSoft), and the Docker Hub 2.10.0 layer shows 21.0.11. A validation jar
    built for Java 25 (class-file version 69) would fail to load in NiFi with
    `UnsupportedClassVersionError`. Apache NiFi documents Java 21 as its minimum, and Java 25 is only in
    CI work (NIFI-14981).
  - **Not a reason to move:** Token Sheriff's JDK-specific test branches split 21/25 from 27, because
    the JDK `HttpClient` changed in 27 (`BackChannelHttpMalformedResponseTest:133`,
    `BackChannelHttpBodyPhaseTest:104`). They depend on the runtime and would survive a baseline change.
  - **Consequence for PLAN-05 to PLAN-07:** extracted API Sheriff code that uses the unnamed variable
    `_` (Java 22+) is rewritten with named variables.
  - **Trigger to revisit:** NiFi's system requirements list Java 25, or the `apache/nifi` image ships
    JDK 25, or nifi-extensions stops consuming Token Sheriff.
  [keep: open_item — an armed watch with its own revisit trigger (NiFi on Java 25); PLAN-05 to PLAN-07 only cite it]
  [decided: handle-open 2026-12-24, confidence 96: stays armed; see Decisions 2026-12-24 (handle-open)]
- **Repository split-out triggers** (ADR-0033 question 12). Re-check at every release after the
  session and BFF modules first ship, and at 1.0.
  - Fires when: 3 or more releases changed only session/BFF code; under 20 % of session/BFF PRs touch
    engine paths; a dependency must stay out of validation's supply chain; main PR CI exceeds about
    20 minutes; or a distinct maintainer or security-advisory process is wanted.
  - When one fires, stage a promotion plan (move the module directories, add a new BOM).
  [decided: handle-open 2026-12-24, confidence 92: stays armed; see Decisions 2026-12-24 (handle-open)]

> ↪ Archived to history.md § "Native build on a real consumer (Watch, retired 2026-12-24)" — Audit Notary removed its own registration (#22, `40444c6`) and its
> native integration tests passed on that pull request

> ↪ Archived to history.md § "Watches" — closed or carried on: the displaced grant is PLAN-21 5 (b); the sealed-cookie limit is
> PLAN-21 9 (e) and a hand-off note; the `land-spec` wording is PLAN-21 10 (c); ADR-0033 no longer says that the session module does not exist
> (`history.md:1234-1235`, `history.md:1236-1237`, `history.md:1240-1242`, `history.md:1316-1319`)
<!-- end-condense-generation: 3 -->

## Java 25 bytecode and NiFi (Open Defect, accepted 2026-12-27 by the operator)

The operator accepted it first, and then had `token-sheriff-validation` set back to Java 21 on the same day (#1083, `a5506901`). The text as it
stood:

- **The next release does not load in NiFi: `main` builds Java 25 bytecode** (major; found on 2026-12-27, `landings/PLAN-25.md` B-1; in the
  build since #1012, 2026-12-21). To decide before 0.9.11 is cut.
  - **Read on 2026-12-27:** `maven.compiler.release` 25 from the parent POM; class-file version of `TokenValidator` 65 in 0.9.10 and 69 in the
    0.9.11 snapshots. nifi-extensions uses `token-sheriff-validation` 0.9.10, compiles with release 21 against NiFi 2.13.0; NiFi's own
    build and its Docker file say Java 21. A class of version 69 fails there with `UnsupportedClassVersionError`.
  - **A pin in this repository alone does not help:** the BOM of the parent brings `cui-http` 3.3, which is Java 25 bytecode too (3.2 is 21),
    and the code uses the unnamed variable, which Java 21 does not have.
  - **What NiFi misses:** the refusals by `typ` and by the logout event, the audience per kind and the other fixes since 0.9.10. A processor
    that takes access tokens only and sets `expected-audience` to its own identifier already refuses ID tokens with 0.9.10.
  - Former watch text: `history.md:2143-2158`.

<!-- condense-generation: 4 -->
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

> **Condensed 2026-12-27** (before: 2026-12-07, 2026-12-24). The full narrative up to that date is kept verbatim in `history.md`
> (generation 3). Each digest below cites the range it stands for as `history.md:START-END`.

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

- **PLAN-26** (WS-12) is running (operator, 2026-12-27): the final follow-up. The epic closes after its landing. Its deliverable 5 is
  withdrawn by a message to its mailbox (Decisions, #1083); the spec file still shows it.
- PLAN-01 to PLAN-25 have shipped (`landings/`). PLAN-25 landed on 2026-12-27 as #1078 (`a6d4fa90`); see `landings/PLAN-25.md`. The notes on PLAN-21 to PLAN-25: `history.md:1428-1448`.
- **Operator's rule (2026-12-26): plans of the epic `quality-report-2026-12` start only after this epic is closed.** That epic was told
  through its inbox.
- **Release 0.9.11 is not tagged** (latest tag 0.9.10). The operator cuts it after this epic is archived. Afterwards write the hand-off
  note to API Sheriff's epic `api-sheriff-tokensheriff-dedup`, naming which gateway copy each shipped plan retires.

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

## Consumer hand-off notes

Carried over unchanged from `history.md:974-1076`. Nothing here is staged. Each note goes to the consumer's own repository once the named release exists.

- **Delivered to Audit Notary (2026-11-23):** `Audit-Notary/doc/tokensheriff.md` collects every finding
  below, the planned modules, the ADR state and the local-MCP-gateway gap analysis, and states the
  directive "for further changes, assume this epic is implemented".
  - Written at the operator's explicit request. This is a deliberate exception to the orchestrator's
    write boundary: one documentation file, with no git operation in that repository. Committing it is
    the operator's.
  - Keep the file in step: when a plan here changes a requirement id, a default or the module layout,
    note that Audit Notary's copy is stale.
  - ⚠ **Known staleness (PLAN-13 landed 2026-11-24 for COMMONS and VALIDATION; PLAN-14 landed 2026-12-07 for CLIENT, PR #975):**
    that file's ids (CLIENT-26, -27, -29, VALIDATION-13.4/13.5) and its `doc/` paths are stale: old CLIENT-26, -27 and -29
    are now CLIENT-30, -18 and -19. CLIENT ran 1..30 then; since 2026-12-10 CLIENT-31..36 are taken and the next free id is CLIENT-37. Update it from the
    "Former identifiers" tables. API Sheriff's references to Token Sheriff ids translate the same way.

- **Audit Notary, deletable against 0.9.10: done by Audit Notary #22 (`40444c6`, 2026-11-23), kept as a record:**
  - `security/QueryResponseModeRequestBuilder` (84 lines) and its test → `ResponseMode.QUERY`
    (CLIENT-18).
  - `security/TokenClientNativeRegistration` (64 lines) → the client jar's own `reflect-config.json`
    (CLIENT-30). Prove it with one native build first; `NativeRegistrationTest` also covers JGit enums,
    so keep that part.
  - The hand-made metadata cache in `LoginService.metadata()` → `CachingDiscoveryResolver` (CLIENT-19;
    opt-in through the discovery-cache config).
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
  - ⚠ **Bearer tokens beside logins (SA-1, second part open; see the PLAN-22 note):** an application that also accepts bearer tokens lists the client id and the API
    audience in `expected-audience` and requires a scope on every such endpoint, because the ID token of a login passes the audience check
    too. `expected-client-id` refuses a token without `azp`.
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
  - ⚠ **SA-1 is still open in its main case:** an ID token typed `JWT` passes as an access token. The advice of the PLAN-21 note
    stands: require a scope on every bearer endpoint. Where the provider types access tokens `at+jwt`, set
    `expected-token-type=at+jwt`; that now closes it and no longer breaks the login.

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
    `cui-http` built for Java 21: 3.2, which it pins today, or 3.4 once released; never 3.3. API Sheriff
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
    `iat` as required claims and `JWT` as type do not count. ⚠ An injected `JsonWebToken` or `Principal`, a lookup with a
    `BearerToken` literal and a direct call of `BearerTokenProducer` or a `TokenValidator` are not seen.
  - **API Sheriff's own BFF** gets none of the BFF rule by itself. The same rule for its routes: a route that takes bearer tokens of the issuer
    that also logs users in needs an API audience, a required scope, or a claim or type only access tokens carry.
  - `PrivateKeyJwtAuth` accepts an EC key its provider names `ECDSA` (Bouncy Castle). The Dev UI shows per issuer the shared switch, the
    required claims and whether an audience is required.

## Open Defects

- **An injected `JsonWebToken` or `Principal` takes the ID token of a login, without a message** (medium; `landings/PLAN-25.md` L3-1). Only in an
  application with the BFF extension, `audience-validation-disabled=true`, no audience list and no separating claim or type. Documented
  as a limit in BFF-12, the integrator guide, the threat model and the configuration reference. No consumer uses the extension today.
  Carried by PLAN-26, 1; the minors L3-2 to L3-4 of PLAN-25 by PLAN-26, 2 and 3.
  [keep: open_item — carried by PLAN-26]

> ↪ Archived to history.md § "Java 25 bytecode and NiFi (Open Defect, accepted 2026-12-27 by the operator)" — solved on the same day by #1083

Closed, with their accounts: the rest of SA-1, by PLAN-25 (`history.md:2069-2075`); SA-1 itself, by PLAN-22 to PLAN-24, and every finding PLAN-21
carried (`history.md:2076-2096`).

## Watches

- **cui-http 3.4** (from #1083, 2026-12-27): before 0.9.11 is cut, is 3.4 released and managed by the BOM? Without it an application on Java 21
  that does not pin `cui-http` itself gets 3.3 and fails to start. Check the class version of the 0.9.11 artifact (65) at the same time.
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
<!-- end-condense-generation: 4 -->

## Watches settled or digested on 2026-12-27 after generation 4

### cui-http 3.4 (settled)

As it stood:

- **cui-http 3.4, for the release of 0.9.11:** 3.4 is on Maven Central and is Java 21 bytecode, and the parent 2.3.1 manages it (read on 2026-12-27). #1088 brings
  that parent here. Cut 0.9.11 after #1088 is merged, and check the class version of the released validation artifact (65). The snapshots since #1083 have it.
  [keep: open_item — an armed watch with its own trigger]

Settled by #1088 (`069aa14c`, merged on 2026-12-27), verified on the same day:

- The effective POM of all 18 modules manages `cui-http` 3.4; `token-sheriff-validation` compiles at release 21, every other module at 25.
- The validation artifact of the snapshot `0.9.11-20261227.214717-67` has 207 classes, all version 65; none of its runtime dependencies is above 65.
- That snapshot ran on Java 21.0.5 (the JVM of the image `apache/nifi:2.0.0`, without a network, not inside NiFi): 10 of 10 checks as expected. A signed token was accepted; another
  audience, an expired token, `logout+jwt` and a foreign signature were refused; once with the keys inline, once fetched over HTTP through `cui-http`.
- The runs of `069aa14c` and `c58e6255` on `main` are green (Maven build, integration, end-to-end).
- One change of 3.4 reaches the client engine: `BackChannelHttp` validates with `SecurityConfiguration.defaults()`, which now refuses a `;` in a URL path. Compared directly: 3.3
  admits `/oauth;v=1/token`, 3.4 refuses it.

### Native public-client login (digested, stays armed)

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

## Epic closed on 2026-12-28

**Pursued:** the Vision in `epic.md`: Token Sheriff supplies the session layer and the backend-for-frontend, so that no consumer builds a protocol or session rule itself.

The state before the close, as `resume-summary` rendered it:

~~~markdown
**Resume anchor**: CLOSING on the operator's word of 2026-12-27. All 26 plans have shipped, the queue is empty, no Open Defect is left; ten other open items go to quality-report-2026-12. AFTER THE CLOSE: the operator cuts 0.9.11 (latest tag 0.9.10); check the class version of the released validation artifact (65); then send the three consumer notes in handoff/ with the release number.
**Phase**: orchestrating
**Plan profile**: default
**Inbox (derived)**: 0 queued, 169 archived
**Archived**: 26 rows in queue/archive/, 26 files in plans/archive/ and 12 charters in workstreams/archive/
**Queue** (staged, in order):
- (empty)

| # | Plan | Workstream | Status | Surface (expected) | Lane |
|---|------|------------|--------|--------------------|------|
| — | (empty) | — | — | — | — |
~~~

### Outcome: 26 plans shipped, none closed unshipped, none parked

| Part | Plans | Pull requests |
|---|---|---|
| Decision (ADR-0033), documents and requirement ids | 01, 12, 13, 14, 15 | #983, #952, #956, #975, #954 |
| A: engine seams (CLIENT-34 to CLIENT-39) | 02, 03, 04, 11 | #986, #995, #997, #987 |
| Seams for API Sheriff | 16, 17, 18, 19 | #977, #978, #980, #982 |
| B: `token-sheriff-session` (SESSION-1 to SESSION-10) | 05, 06, 07, 20 | #998, #1009, #1022, #1030 |
| C: `token-sheriff-bff-quarkus` (BFF-1 to BFF-12) | 08, 09, 10 | #1033, #1040, #1042 |
| Open findings | 21 | #1045, #1053, #1055 |
| ID token taken as access token (SA-1) and leftovers | 22, 23, 24, 25, 26 | #1069, #1073, #1074, #1078, #1087 |

Per plan, from `queue/archive/`:

| Plan | Slug | Status | PR | Analysis |
|---|---|---|---|---|
| PLAN-01 | adr-session-and-bff-modules | shipped | 983 | `landings/PLAN-01.md` |
| PLAN-02 | step-up-binding-and-backchannel-selector | shipped | 986 | `landings/PLAN-02.md` |
| PLAN-03 | pending-authorization-store | shipped | 995 | `landings/PLAN-03.md` |
| PLAN-04 | refresh-disposition-and-logout-step | shipped | 997 | `landings/PLAN-04.md` |
| PLAN-05 | session-module-core | shipped | 998 | `landings/PLAN-05.md` |
| PLAN-06 | session-lifecycle-and-termination | shipped | 1009 | `landings/PLAN-06.md` |
| PLAN-07 | session-step-up-and-binding-seam | shipped | #1022 | `landings/PLAN-07.md` |
| PLAN-08 | bff-extension-core | shipped | 1033 | `landings/PLAN-08.md` |
| PLAN-09 | bff-csrf-identity-and-hooks | shipped | 1040 | `landings/PLAN-09.md` |
| PLAN-10 | bff-integration-native-and-docs | shipped | #1042 | `landings/PLAN-10.md` |
| PLAN-11 | resource-indicators | shipped | 987 | `landings/PLAN-11.md` |
| PLAN-12 | documentation-review-consolidation-and-adrs | shipped | 952 | `landings/PLAN-12.md` |
| PLAN-13 | renumber-commons-and-validation-requirements | shipped | 956 | `landings/PLAN-13.md` |
| PLAN-14 | renumber-client-requirements | shipped | 975 | `landings/PLAN-14.md` |
| PLAN-15 | plan-12-residual-fixes | shipped | 954 | `landings/PLAN-15.md` |
| PLAN-16 | module-residuals | shipped | 977 | `landings/PLAN-16.md` |
| PLAN-17 | jwks-rotation-publish-rule-and-readiness | shipped | 978 | `landings/PLAN-17.md` |
| PLAN-18 | challenge-parser-and-key-material-seams | shipped | #980 | `landings/PLAN-18.md` |
| PLAN-19 | sanitiser-hardening-and-json-escaping | shipped | 982 | `landings/PLAN-19.md` |
| PLAN-20 | session-and-script-cleanup | shipped | #1030 | `landings/PLAN-20.md` |
| PLAN-21 | open-findings | shipped | 1045,1053,1055 | `landings/PLAN-21.md` |
| PLAN-22 | token-kind-refusal | shipped | 1069 | `landings/PLAN-22.md` |
| PLAN-23 | token-kind-audience | shipped | 1073 | `landings/PLAN-23.md` |
| PLAN-24 | bff-token-kind-default | shipped | 1074 | `landings/PLAN-24.md` |
| PLAN-25 | token-kind-leftovers | shipped | 1078 | `landings/PLAN-25.md` |
| PLAN-26 | final-follow-up | shipped | 1087 | `landings/PLAN-26.md` |

### The three criteria of "Done"

1. **Released: open.** All parts are in `main`, not in a release. By the operator's order of 2026-12-26, 0.9.11 is cut after this epic is archived.
2. **A hand-off note per consumer: met** as drafts in `handoff/`; they go out with the release number.
3. **The client documents name the BFF layer as ADR-0033 decides: met** (searched on 2026-12-27).

### Decision record

`## Decisions` in `epic.md`, complete since the start of the epic; earlier wordings in the generations 1 to 4 in this file. ADR-0033 and ADR-0035 hold what lasts.

### Carried forward as leads

- **Until the release:** send the three consumer notes; check that the released validation artifact is class version 65.
- **To `quality-report-2026-12`:** ten open items (operator, 2026-12-27), sent to its inbox; the text is in `handoff/quality-report-2026-12.md`.
- **ADR-0031:** a merged scope set over 64 on an interface default method fails at the request, not at the deployment. Accepted by the operator.
- **Web adapter of plan-marshall-mcp (L-2):** a possible third consumer of the BFF layer. Trigger: L-2 leaves "later".
- **Native public client for Audit Notary's MCP gateway:** parked until its spike.
- **Splitting the repository (ADR-0033, question 12):** check the triggers at every release and at 1.0.

### Why it closes now

Every staged plan has shipped, the queue and the inbox are empty, and no finding of this epic of severity medium or higher is open. What the last check found besides went to `quality-report-2026-12`. The operator starts the plans of `quality-report-2026-12` only after this close.
