envelope_version=1
sender_type=plan
sender_id=session-lifecycle-and-termination
epic=client-framework-aspects
kind=landing
created=2026-12-20T22:08:24Z

## What landed

session-lifecycle-and-termination shipped as #1009 (merged through the merge queue as f11ca9a7).

```landing-facts
schema=landing-facts/1
plan_id=session-lifecycle-and-termination
epic=client-framework-aspects
pr=#1009
merge_state=merged
cleanup_owed=false
deliverables_total=6
deliverables_done=6
total_tokens=177377876
total_wall_seconds=189621.0
harness=claude
model=claude-sonnet-5-5
effort=unknown
plugin_version=0.1.2304
executor_version=0.1.2304
steps=finalize-step-sync-baseline:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:done
unresolved_review_threads=0
review_body_findings_total=0
review_body_findings_handled=0
sonar_open_new_issues=0
step.functional-review.deliverables_met=4
step.functional-review.deliverables_met_with_residuals=2
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=13
step.code-review.rules_cited=9
```

## Residue

- **Done-when item on Sonar.** The Sonar read at head 614108ae listed 0 new-code issues and 0 hotspots, count confirmed, analysis revision equal to the head. No issue was dismissed. The unfiltered Sonar search also lists 11 smells outside new code; they are not part of this plan.
- **Client API change (operator's selection).** The plan's spec said `token-sheriff-client` is untouched. The DPoP race in the session refresh could only be closed in the client, so commit 0c12479d adds `TokenLifecycleManager.refreshBearer`. The operator chose this ("Change the client now"). Criterion D4.C1 was reworded with the operator's approval. The module also changed `TokenBuilder` in `token-sheriff-validation` (an `amr` array now maps to a string list) to stop a refresh from ending sessions.
- **Merge commit message.** The merge queue offers no per-enqueue message override, so the squash commit f11ca9a7 carries GitHub's default queue message, not the title + summary + trailer form the finalize doc asks for. No repository setting was changed.
- **Post-merge CI.** The wait after the merge timed out (547 s) on one still-running job, "Run JMH Benchmarks" (Performance Benchmark workflow, run 50685007256). Its result was not observed. Every other check, and the merge-group run, passed.
- **CodeRabbit.** The plan allows one included review per hour, so CodeRabbit did not review the last fix commit; its earlier finished review counted. A summary edit after triage reopened one finding at the pre-merge barrier and looped back once (wait-region triage 3 of 5). CodeRabbit finding 14fd0a was fixed in code at the operator's instruction, after an earlier choice to accept it.
- **Loop-back budgets spent.** code-review 6 of 6 (one round granted by the operator), functional-review 5 of 5.
- **Known residual windows (documented in SESSION-5 and the threat model).** The engine clears tokens without the session lock. A login that publishes its record before storing tokens can have sid and groups overwritten by a refresh in flight (accepted by the operator). After three superseded writes the last superseding write stays. A groups mapper that yields a string leaves a refreshed record with no groups.
- **Open advisories not fixed.** 13 code-review and 18 functional-review advisories remain (unreleased unwritten claims of ended sessions, retry bookkeeping mostly untested, a package-slice cycle rule that cannot fail yet is described as enforced in architecture.adoc, no guard against an unmatched coverage include, and similar).
- **Not done.** No security-audit step ran (it was not in the manifest); `plan-marshall:recipe-security-audit` can be run on the merged change. ADR-0033's dated follow-up still says the session module "does not exist yet".
- **Candidate lessons.** Seven `candidate-lesson` messages were sent from lessons-capture, grouped by cause rather than one per finding.
