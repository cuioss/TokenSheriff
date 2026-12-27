envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=landing
created=2026-12-09T09:01:32Z

## What landed

challenge-parser-and-key-material-seams shipped as #980 (merged through the merge queue as 24bd26b6).

```landing-facts
schema=landing-facts/1
plan_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
pr=#980
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=31878400
total_wall_seconds=44994.0
harness=claude
model=claude-sonnet-5-5
effort=low
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:done
unresolved_review_threads=unknown
review_body_findings_total=unknown
review_body_findings_handled=unknown
sonar_open_new_issues=0
step.functional-review.deliverables_met=5
step.functional-review.deliverables_met_with_residuals=0
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=5
step.code-review.rules_cited=4
```

## Residue

- The three review-gate keys are `unknown`: the lifecycle publishes no `review-gate` facts. The review itself closed clean: CodeRabbit's four inline findings were fixed or answered and their threads resolved, and Sourcery (optional bot) declined the PR for size.
- `sonar_open_new_issues=0` is the roundtrip's confirmed read at PR head 5ea3fe14 (0 new-code issues, 0 security hotspots). The merge commit 24bd26b6 was not re-read.
- The post-merge CI wait hit its deadline with only the Performance Benchmark job (JMH) still running; the other 24 checks were green.
- `emit-landing:done` is written before its own record; `archive-plan` runs after this emission and is not in `steps`.
- Open question for the epic: whether to keep the new heading "Challenge-parser and key-material seam requirements" in `doc/client/requirements.adoc`. Five code-review advisories are in the plan's decision log only (non-blocking).
- Eight `candidate-lesson` messages were sent separately by lessons-capture.
