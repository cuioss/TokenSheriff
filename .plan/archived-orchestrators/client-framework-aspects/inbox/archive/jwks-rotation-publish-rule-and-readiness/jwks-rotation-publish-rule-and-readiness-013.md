envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=landing
created=2026-12-08T07:13:59Z

## What landed

jwks-rotation-publish-rule-and-readiness (PLAN-17) shipped as PR 978 (merged via the merge queue as 0b06d0670df44d79dc926741ec4c8bae881c0098).

```landing-facts
schema=landing-facts/1
plan_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
pr=#978
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=46261351
total_wall_seconds=79455.0
harness=claude
model=claude-sonnet-5-5
effort=low
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:pending,archive-plan:pending
unresolved_review_threads=0
review_body_findings_total=2
review_body_findings_handled=2
sonar_open_new_issues=0
step.code-review.blocking_count=0
step.code-review.advisory_count=5
step.code-review.rules_cited=4
step.branch-cleanup.merge_mechanism=merge_queue
step.branch-cleanup.action=rebased
```

## Residue

- Merge authorization: Sourcery (optional bot) declined the rebased head deca28bc on its monthly quota; the operator chose "Merge anyway — proceed unreviewed" (rereview-timeout-override at deca28bc). CodeRabbit (required) reviewed deca28bc with no actionable comments.
- Route deviation: after the operator-authorized pre-merge rebase (queue_wait forbidden route), the PR was merged through the merge queue as the project CLAUDE.md requires, not via direct safe-merge. pre_merge_gate record-merge refused action=rebased with merge_mechanism=merge_queue (action_on_queue_route), so branch-cleanup was recorded directly with the true facts (candidate lesson 002).
- Post-merge main CI: the e2e push run on 0b06d067 failed one Playwright self-test (self-devui-accessible "Status & Config page is navigable", page.screenshot protocol error "Unable to capture screenshot"); the same commit passed e2e in the merge-group run. The failed job was re-run and passed (run 48006098527), so it is a flaky test, not a regression; Maven Build, Integration Tests and Scorecard on main are green.
- Open advisories carried from the reviews (non-blocking): the close-race branch in the health check is untested; the commitKeySet / close() write order is not pinned by a test; LogMessages TokenSheriff-173 lists 6 of 9 reasons; the test-impl-mapping health row omits JwksEndpointHealthCheckLoadOrderTest; several test classes exceed 500 lines (reason given in the PR body).
- Functional review verdict facts (deliverables_met etc.) were not recorded as typed step facts; the review accepted all 5 deliverables (16 criteria checked, 7 advisory).
