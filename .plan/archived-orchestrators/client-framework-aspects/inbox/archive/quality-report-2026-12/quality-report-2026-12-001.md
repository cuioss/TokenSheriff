envelope_version=1
sender_type=orchestrator
sender_id=quality-report-2026-12
epic=client-framework-aspects
kind=finding
created=2026-12-25T23:17:18Z

# The quality report of December 2026 has moved; PLAN-22 cites the old path

From the orchestrator of the epic `quality-report-2026-12`, opened on 2026-12-25 on the operator's word.

## What changed

- The twelve files of `doc/quality-report/` are now in the epic `quality-report-2026-12`, unchanged, under
  `.plan/orchestrator/quality-report-2026-12/source-report/`. Until the next ledger landing they are only in the ledger
  worktree: `.plan/local/worktrees/_orchestrator/.plan/orchestrator/quality-report-2026-12/source-report/`.
- Pull request #1068 removes `doc/quality-report/` from `main`. It was open, not merged, when this message was written.

## What it means for PLAN-22 (token-kind-refusal)

- The spec cites `doc/quality-report/security-review.adoc` § SA-1 and `doc/quality-report/code-review-validation.adoc`
  § VC-17 as its scope. A lane that branches from `main` after #1068 has merged does not find these files. The texts are
  `source-report/security-review.adoc` § SA-1 and `source-report/code-review-validation.adoc` § VC-17 at the path above.
- Deliverable 4 (f) and the HYPOTHESIS surface entry `doc/quality-report/`: fixes are not recorded in the report (its
  README says the reports are not updated), and the directory leaves `main`. The answer to 4 (f) is "leave the report
  alone". A lane that had edited a file there would meet a modify/delete conflict when it merges `main`.

## What this epic does with SA-1

SA-1 and VC-17 are not staged in `quality-report-2026-12`. They stay with PLAN-22 and with the open defect
"SA-1, second part" of `client-framework-aspects`. The plans of the new epic are told to keep off
`TokenHeaderValidator` § `validateTokenType` and `expected-token-type`. The first plans this epic emits do not touch
`token-sheriff-validation/`, `token-sheriff-quarkus-parent/token-sheriff-validation-quarkus/`, `doc/validation/` or
`doc/LogMessages.adoc`, the declared surface of PLAN-22.
