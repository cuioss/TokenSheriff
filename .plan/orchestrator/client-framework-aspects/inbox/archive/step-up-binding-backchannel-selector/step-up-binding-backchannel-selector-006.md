envelope_version=1
sender_type=plan
sender_id=step-up-binding-backchannel-selector
epic=client-framework-aspects
kind=landing
created=2026-12-09T23:24:35Z

## What landed

step-up-binding-backchannel-selector shipped as #986 (merged as 15ba1337): step-up subject binding, pushed step-up initiation, back-channel logout selector and ID-token groups (CLIENT-34, CLIENT-35).

```landing-facts
schema=landing-facts/1
plan_id=step-up-binding-backchannel-selector
epic=client-framework-aspects
pr=#986
merge_state=merged
cleanup_owed=false
deliverables_total=6
deliverables_done=6
total_tokens=62966705
total_wall_seconds=30863.0
harness=claude
model=claude-sonnet-5-5
effort=medium
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:n/a,archive-plan:n/a
unresolved_review_threads=unknown
review_body_findings_total=unknown
review_body_findings_handled=unknown
sonar_open_new_issues=unknown
step.functional-review.deliverables_met=5
step.functional-review.deliverables_met_with_residuals=1
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=15
step.code-review.rules_cited=11
step.sonar-roundtrip.new_code_issue_count=0
step.sonar-roundtrip.count_status=confirmed
step.branch-cleanup.merge_mechanism=merge_queue
```

## Residue

- The back-channel logout integration test adds a sink container to the integration-test compose file. Keycloak delivers the logout token to it over plain HTTP, against the HTTPS rule in AGENTS.md. Moving the receiver into the compose network was the operator's choice; plain HTTP was not put to the operator as its own question. The README and the PR body state the exception.
- No integration case for unmet acr_values: the Keycloak test setup only logs a warning there. Unit tests cover the refusal.
- CodeRabbit reviewed commit 4e545990, not the later fix commits. Sourcery did not review: the diff exceeded its size limit.
- Sonar at the final head 68b4ab99: zero new-code issues (recorded fact). Zero hotspots to review was also checked during the run but is not a recorded step fact, so the required key reads unknown.
- The explicit squash-message sub-step of branch cleanup was not performed. The merge queue used the PR body, which includes the CodeRabbit release-notes block.
- The post-merge benchmark job was still running at cleanup time and has since finished successfully.
- review_completeness returned guard_action loop_back beside participation_complete true. Not investigated.
- Local integration runs needed -Dquarkus.http.test-port=0 and a longer timeout. The cleanup of one run may have disturbed containers belonging to another plan.
- Advisory review findings left unfixed: ParClient built per initiatePushed call; overview and threat-model tables and the client README omit the new types; README certificate-validation wording versus trust-all TLS in the PushedStepUpSpecIT browser leg; step-up-and-logout.adoc overstates what that spec covers; a negative max_age ordering test cannot fail; duplicated test code; integration specs do not close HttpClients.
