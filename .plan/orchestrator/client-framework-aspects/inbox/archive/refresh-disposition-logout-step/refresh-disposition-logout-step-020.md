envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=landing
created=2026-12-15T02:07:14Z

## What landed

refresh-disposition-logout-step shipped as #997 (merged through the merge queue, merge commit 708cbc74f5a069c64bbbe417c0b8a12f2e17cbed).

```landing-facts
schema=landing-facts/1
plan_id=refresh-disposition-logout-step
epic=client-framework-aspects
pr=#997
merge_state=merged
cleanup_owed=false
deliverables_total=7
deliverables_done=7
total_tokens=91344767
total_wall_seconds=39972.0
harness=claude
model=claude-sonnet-5-5
effort=unknown
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,finalize-step-security-audit:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,adr-propose:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:n/a,archive-plan:n/a
unresolved_review_threads=0
review_body_findings_total=7
review_body_findings_handled=7
sonar_open_new_issues=0
step.sonar-roundtrip.open_issue_rules=none
step.functional-review.deliverables_met=5
step.functional-review.deliverables_met_with_residuals=2
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=13
step.code-review.rules_cited=10
step.branch-cleanup.merge_mechanism=merge_queue
step.branch-cleanup.head_binding_unconsulted=architecture-refresh
```

## Residue

How the numbers were read

- No finalize step records the three review numbers. unresolved_review_threads was read from the PR after the merge (5 review threads, none unresolved; the 8 items GitHub lists as unresolved are review bodies and plain comments). The two review-body counts were counted by hand from CodeRabbit's two review bodies (6 plus 1). There is no review-gate fact behind them.
- sonar_open_new_issues is the read at PR head 888e47cc: 0 issues and 0 hotspots left to review, so no rule is left open.
- emit-landing and archive-plan run after or with this message, hence n/a.
- The model is self-reported; effort was not stamped. plugin_version is the version stamped at plan start (0.1.2253), while the finalize step documents were loaded from 0.1.2272.

Review coverage

- CodeRabbit did not review the last commit, 888e47cc (Javadoc only): review quota used up. Sourcery did not review at all: diff over its size limit.
- One CodeRabbit finding was declined as a judgement call (48d008: generate the specification tables from the code).

Evidence limits

- The "tests fail at cedbcc06 / 9c242518" criteria are evidenced by compile failures against the old tree only.
- No test pins the wording of the error a joining caller receives. The self-suppression guard at TokenLifecycleManager.java:1090 is untested.

Unfixed advisories

- doc/LogMessages.adoc:214 and the matching ClientLogMessages wording; ClientLogMessages.java:79 (record 3) and :292 (record 118).
- ADR-0033:482-483 misstates the old behaviour.
- The coverage comment in token-sheriff-client/pom.xml; the RefreshFailureClassification note omits the CLIENT-38 copy.
- RefreshSessionRemovedCleanupTest Javadoc and assertion; LogoutStepSpecIT.java:221-222 compares the state with itself; RefreshRedemptionTest could be parameterized.
- The LogoutResult constructor does not enforce the paired state. A contained cleanup failure is logged at DEBUG only.
- The lifecycle manager cannot tell why a session is gone (noted as a Javadoc limitation).
- Possible Javadoc follow-up: cite CLIENT-38 and CLIENT-39.

Outside this plan

- AGENTS.md:168 lists five coverage-gated classes while 15 are gated. Needs an operator decision; nothing waits on it.
- RotationResult.toString() prints the server-controlled grantedScope without sanitizing it (predates this plan).

After the merge

- The post-merge CI wait timed out with the JMH benchmark run 49441484000 still running; it finished successfully before this message was written.
