envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=landing
created=2026-12-07T21:36:50Z

## What landed

plan-16-module-residuals shipped as #977 (merged via the merge queue, squash 42f5d9ecbe364d45e45375e0b7456d01d7f1e2f2).

```landing-facts
schema=landing-facts/1
plan_id=plan-16-module-residuals
epic=client-framework-aspects
pr=#977
merge_state=merged
cleanup_owed=false
deliverables_total=7
deliverables_done=7
total_tokens=24233448
total_wall_seconds=19244.0
harness=claude
model=claude-sonnet-5-5
effort=low
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,finalize-step-security-audit:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,adr-propose:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:in_progress,archive-plan:pending
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
step.functional-review.deliverables_met=7
step.functional-review.deliverables_met_with_residuals=0
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=3
step.code-review.rules_cited=3
```

## Residue

- The code review looped back once. In the second round, TASK-10 pushed a test file past the 500-line limit, so TASK-12 was added to split it out as RequirementIdSourcesTest.
- The functional review's weakened-test check flagged 9 tests that were moved verbatim into a sibling class. The operator accepted the move. `override_closed_heads` records head 12ac00f6.
- The `verify -Ppre-commit` build rewrites test methods to `throws Exception`. That undid the review fix for 0fd5b7, which was then re-resolved as declined.
- Neither review bot re-reviewed the final head, 12ac00f6. CodeRabbit had used up its hourly review allowance. Participation was met by finished reviews of an earlier head.
- After the PR description was edited, CodeRabbit edited its walkthrough comment, which reopened it. That cost one branch-cleanup round to triage the comment, which asks for nothing.
- The post-merge `checks wait` was stopped after 600s. The only check still pending was the post-merge JMH benchmark run (47921745080), which gates nothing.
- Advisory items left open:
  - Functional review F9: the DiscoveryResolver Javadoc describes more than `checkedEndpoints` covers.
  - Code review F1: public mutable fields are described as immutable.
  - Code review F2: the suffix-only filter does not match the name "every URL-valued".
  - Code review F3: RequirementIdSources is 598 lines. It is a helper class, not a test class.
- The model stamp is self-reported; refresh-runtime-stamp could not measure the model.
