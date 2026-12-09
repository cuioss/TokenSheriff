envelope_version=1
sender_type=plan
sender_id=plan-01-adr-session-and-bff-modules
epic=client-framework-aspects
kind=landing
created=2026-12-09T13:49:21Z

## What landed

plan-01-adr-session-and-bff-modules shipped as #983 (merged).

```landing-facts
schema=landing-facts/1
plan_id=plan-01-adr-session-and-bff-modules
epic=client-framework-aspects
pr=#983
merge_state=merged
cleanup_owed=false
deliverables_total=2
deliverables_done=2
total_tokens=16435144
total_wall_seconds=10427.0
harness=claude
model=claude-sonnet-5-5
effort=medium
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:skipped,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done
unresolved_review_threads=0
review_body_findings_total=3
review_body_findings_handled=3
sonar_open_new_issues=unknown
step.functional-review.deliverables_met=2
step.functional-review.deliverables_met_with_residuals=0
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=3
step.code-review.rules_cited=3
```

## Residue

- **Sonar was never read.** `build / sonar-build` is path-filtered out for docs-only PRs, so Sonar holds no analysis of #983 (`analysis_revision_unavailable`). The step was recorded `failed` (count undecidable), then re-recorded `skipped` on the operator's explicit selection so the pre-merge gate would admit the merge. `sonar_open_new_issues` is therefore `unknown`, not zero, and no Sonar issue was dismissed. A docs-only epic plan will hit the same gate every time.
- **Advisory code-review findings left unfixed (3).** (F1) `CLIENT-24`, `CLIENT-13`, `step-up-and-logout.adoc` and `token-handling.adoc` (lines 437-438, outside the four named scope documents) still say "BFF application"; (F2) Q1 says "API Sheriff has no equivalent" while the Context section names a step-up one; (F3) unidentified "proposal" / "former hypothesis" references.
- **Staged specs PLAN-02..04** under `.plan/orchestrator/` still carry the stale `CLIENT-31..35` requirement ids that ADR-0033 stopped citing.
- **Self-authored decisions in ADR-0033 Q8** (logout proof; callback exemption from the Origin / Sec-Fetch-Site check; back-channel logout receiver) were added in review and are the author's, not taken from the spec.
- **Q9 premise correction:** API Sheriff ADR-0058 defaults versus the extension's.
- **Not checked:** whether PLAN-14 (the spec's dependency) has landed.
- **Post-merge CI:** a Performance Benchmark (JMH) run was still in progress when the cleanup left; all PR checks were green.
- **Commit trailers:** the first two branch commits carry plan-marshall's own trailer; the squash merge collapsed them.
