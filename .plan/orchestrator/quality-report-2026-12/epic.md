# Epic: Quality report of December 2026: remediation of the findings

slug: quality-report-2026-12

> Hand-written narrative for one epic under `.plan/orchestrator/quality-report-2026-12/`. The layout and
> authority contract live in the central standard, `persona-plan-orchestrator/standards/orchestration-model.md`.
> The ledger JSON files (`status.json`, the `queue/{PLAN-ID}.json` rows) and `resume_anchor.md` are the machine
> authority; any statement here that conflicts with them is stale prose.
>
> START HERE and the Ordered Queue are not in this file. They live in the generated, git-tracked `queue-view.md`
> next to it. `queue-view.md` is never hand-edited. A merge conflict in it is never merged by hand: merge the source
> files, run `python3 .plan/execute-script.py plan-marshall:plan-orchestrator:orchestrator regenerate-view --slug quality-report-2026-12`
> on the merged tree, and `git add` the result.

## Vision

The quality report of December 2026 reviewed the whole repository at `ea244474`: production code, tests, documents,
build and workflows. It has 410 findings: 1 critical, 59 major, 281 minor and 69 for information. This epic brings every
finding to an end state: fixed in a pull request that names its id, shown to be fixed or wrong at HEAD, or recorded as
needing no action. It is too large for one plan because the findings lie in every module and many of them change what a
validator, a login or a session accepts.

The report is kept unchanged in `source-report/` (twelve files, moved from `doc/quality-report/` when the epic was opened).
`findings-disposition.md` says for every finding where it went. The epic is done when no finding of that file is open
and no plan is in the queue.

Rules of the epic, set by the operator on 2026-12-25:

- Parallelization 2: at most two plans of this epic are in flight.
- Plan profile `default`: every finding that still holds is owned by a staged plan.
- Size of a plan, set by the operator on 2026-12-26: five to ten plans for the whole epic, cut by topic and artifact. The
  limit of a plan is one pull request of at most 100 changed files (the review limit of CodeRabbit), not a number of
  deliverables.
- Plans are launched with `/land-spec <spec> effort=<level>` (queue lane `runbook`). The spec path is the one in the
  ledger worktree, `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/plans/`, because the copy
  on `main` is older until the ledger is landed.

## Queue annotations

- 10 plans, PLAN-01 to PLAN-10, all on the `runbook` lane, with 273 deliverables. A plan is one pull request for one
  topic of one artifact. Its spec lists parts, one per topic, and numbers the deliverables through all parts.
- Order. PLAN-01 (client, login flow) and PLAN-02 (validation extension for Quarkus, request handling) come first: they
  share two documents, one of them append-only on both sides (weight 1.5). PLAN-03 (build, benchmarks, release) names
  whole source trees for new `package-info.java` files and guards, so it shares 5 to 34 files with every other plan and
  is emitted beside another plan only on the operator's word. PLAN-04 and PLAN-06 are the code plans of the validation
  library, PLAN-05 the second code plan of the client. PLAN-07 (extension tests and guides) shares 22 files with PLAN-02
  and stands after it. PLAN-08 follows PLAN-04 and PLAN-06, PLAN-09 follows PLAN-01 and PLAN-05, PLAN-10 follows PLAN-01
  and PLAN-02.
- Size. Files per plan, estimated from the declared surface with a directory entry counted as two files: PLAN-01 71,
  PLAN-02 80, PLAN-03 89, PLAN-04 75, PLAN-05 62, PLAN-06 67, PLAN-07 93, PLAN-08 70, PLAN-09 79, PLAN-10 86. These are
  estimates, not measurements. Every spec tells its run to stop at a deliverable boundary before 100 files and to name
  what is left; the orchestrator stages the rest as a follow-up plan.
- PLAN-01 names the test directory of the BFF extension as a HYPOTHESIS entry (fixtures with a second issuer). That is
  test code only.
- PLAN-10 is the only plan whose surface holds main code of the BFF extension, of its deployment module, or `doc/bff/`.
  It is emitted on the operator's word only (Watches). Its part L (deliverables 36 to 38) finishes SC-4,
  SA-3 and CF-2 inside the BFF extension, so that PLAN-01 and PLAN-02 leave that extension alone.
- BF-27 and SE-2 have the same cause in two modules; both are in PLAN-10 (parts D and I), and the operator decides the
  rule once (`open-decisions.md`).

## Decisions

- 2026-12-25 — Epic opened on the operator's word ("create a new epic basing on doc/quality-report"). Slug
  `quality-report-2026-12`, because the archived epic of the earlier review holds `quality-report`.
- 2026-12-25 — The report moved as the first step, as the operator asked: copied byte-identical to `source-report/`
  (ledger commit `3cc9b2ce`), and removed from `doc/` by pull request #1068. Precedent: #827 did the same for the earlier
  report. The two halves reach `main` separately: the removal with #1068, the copy with the next ledger landing.
- 2026-12-25 — Parallelization 2 (stated by the operator in the invocation), plan profile `default` (the operator's
  answer; `consolidating` was the alternative).
- 2026-12-25 — Not staged in this epic: SA-1 and VC-17, which the epic `client-framework-aspects` owns (its PLAN-22 for
  the first part, its open defect for the second; the operator said SA-1 is being worked on), and SC-2, on which the
  operator decides (see Watches).
- 2026-12-26 — Five workstreams, cut by artifact: WS-01 validation, WS-02 client, WS-03 session-bff,
  WS-04 quarkus-validation-extension, WS-05 build-benchmark-repo.
- 2026-12-25 — The findings were re-grounded at `04ecda64` and the deliverables drafted by eight read-only leaves, one
  per slice of a module, instead of the single envelope the `decompose` workflow names: the report is about 1 MB and one leaf
  cannot hold it. The leaves wrote drafts outside the ledger; the orchestrator checked them and wrote every ledger file.

- 2026-12-26 — 364 findings are owned by a plan (353 open, 11 partly fixed), 43 were found fixed on `main` at `04ecda64` (the critical QK-1 among them, by #1054), none needs no
  action, 3 are not staged here. `findings-disposition.md` has the row for each.
- 2026-12-26 — Cut of the plans, on the operator's word ("way too many plans", "repack by topic / artifact", "max 5-10
  plans", "the limit is the 100 file limit by CodeRabbit"): a first cut of 74 plans with at most five deliverables each
  was replaced before any of its plans was launched. Ten plans carry the same deliverables, 12 to 38 per plan. The scope
  guard of about six deliverables per spec is not applied in this epic; the operator's limit is the size of the pull
  request.
- 2026-12-26 — The rows and specs of the first cut were removed, not marked superseded, as the operator said. No queue
  verb removes a staged row, so the 74 row files and specs were removed with `git rm`; the first cut stays in the
  history of the ledger branch (`c64a33c9`). Its two emitted commands (old PLAN-01 and PLAN-02) were never launched.
- 2026-12-26 — Three findings of other modules need a change in the BFF extension (SC-4, SA-3, CF-2). Their BFF side is
  part L of PLAN-10, so that one plan owns that extension. SC-4 has its own deliverable there (PLAN-10 #36); SC-5 stays
  in PLAN-02.
- 2026-12-26 — The choices a finding leaves to the operator are in `open-decisions.md`, each with the default the spec
  is written to. They are not asked one by one before staging; a spec is changed when the operator chooses otherwise.
- 2026-12-26 — Wording shared by DV-28 and VS-29 (RFC 7519 "requires"): PLAN-04 (part G) edits the Javadoc, the log text
  and its catalogue row, PLAN-08 (part F) the other documents.
- 2026-12-26 — #1068 merged as `185da3d8`: `doc/quality-report/` is off `main`. The epic `client-framework-aspects` was
  told through its inbox (`quality-report-2026-12-001.md`), because its PLAN-22 cites the old path.

## Open Defects

- `SECURITY.md` (PLAN-03) is a new file in the repository root. The surface reader cannot resolve a bare file name that
  does not exist yet, so the entry is reported `unresolved` and takes no part in the overlap check. No other plan names
  the file.

## Watches

- SA-1 belongs to `client-framework-aspects`. Its PLAN-22 (first part, with VC-17) landed as #1069 on 2026-12-26. Its
  PLAN-23 (second part) is emitted there and its PLAN-24 is staged. While one of them is in flight, the disjointness gate
  compares every candidate of this epic with it. The specs here were grounded at `04ecda64`, before #1069: a plan of
  WS-01 checks its claims about `TokenHeaderValidator` and `expected-token-type` at the start — re-check at every `next`.
- Order of the two epics, reported and not yet confirmed here. The orchestrator of `client-framework-aspects` wrote to
  this epic's inbox (`client-framework-aspects-001.md`, 2026-12-26) that the operator said in that session: "we will
  only start quality epic plans if this epic is closed". Until the operator says otherwise in this epic, record no plan
  of this epic as launched or running and emit no further one before `client-framework-aspects` is closed. PLAN-01 and
  PLAN-02 stay emitted and unlaunched. Its PLAN-23 and PLAN-24 change `token-sheriff-validation/`, the validation
  extension, the BFF extension and their documents: ground the specs of this epic again after both have landed —
  re-check at every `next`.
- SC-2 is not staged in this epic; the operator decides on it. PLAN-10 is the only plan whose surface holds main code of
  `token-sheriff-quarkus-parent/token-sheriff-bff-quarkus/`, of its deployment module, or `doc/bff/`: ask the operator before it is
  emitted. PLAN-01 names test code only there — re-check at every `next`.
- The report copy in `source-report/` is on `main` only after the next ledger landing; the operator asks for a landing.
  A lane reads the report at the ledger-worktree path its spec names — re-check when the ledger has landed (the specs
  may then name the path on `main`).
