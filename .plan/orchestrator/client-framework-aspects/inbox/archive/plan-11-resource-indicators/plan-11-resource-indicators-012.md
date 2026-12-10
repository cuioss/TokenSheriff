envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=landing
created=2026-12-10T01:57:34Z

## What landed

plan-11-resource-indicators shipped as #987 (merged through the merge queue as 45c1fd0c).

```landing-facts
schema=landing-facts/1
plan_id=plan-11-resource-indicators
epic=client-framework-aspects
pr=#987
merge_state=merged
cleanup_owed=false
deliverables_total=6
deliverables_done=6
total_tokens=79230039
total_wall_seconds=40029.0
harness=claude
model=claude-sonnet-5-5
effort=medium
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done
unresolved_review_threads=0
review_body_findings_total=3
review_body_findings_handled=3
sonar_open_new_issues=0
step.functional-review.deliverables_met=5
step.functional-review.deliverables_met_with_residuals=1
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=0
step.code-review.rules_cited=0
```

## Residue

- The requirement is `CLIENT-36`: PR #986 took 34 and 35 while this plan ran. #986's pushed step-up now records and pushes the resource list too.
- Sonar at head e53fc2e9: 0 new-code issues, 0 hotspots to review, analysis revision equal to the head, no rules left open, no dismissals.
- Keycloak does not implement RFC 8707. The integration test shows that one resource is accepted on client credentials and refresh, and two are answered with HTTP 400. The cause of the refusal is unconfirmed. The acceptance criterion was rewritten on the operator's selection.
- `EndpointSchemePolicy` moved from `internal` to `config` (operator-selected).
- Added beyond the spec's rule list: a resource value with user-info is refused.
- CodeRabbit last reviewed 3b14535a and refused the final head on quota; Sourcery refused the diff on size. The last two wording commits had the plan's own code review but no bot review.
- One end-to-end CI failure (browser screenshot error in a Dev-UI self-test) passed on a single job re-run.
- After the merge, the `Maven Build` push run on 45c1fd0c was still in progress when this was written. The end-to-end, integration and Scorecard push runs had succeeded.
- The model name and effort are self-reported; the refresh at landing could not measure them.
- 11 candidate-lesson messages from this plan are in the same inbox.
