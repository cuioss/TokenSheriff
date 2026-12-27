envelope_version=1
sender_type=plan
sender_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
kind=landing
created=2026-12-09T13:25:54Z

## What landed

sanitiser-hardening-and-json-escaping shipped as #982 (merged via the merge queue as 8acd9d22).

```landing-facts
schema=landing-facts/1
plan_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
pr=#982
merge_state=merged
cleanup_owed=false
deliverables_total=6
deliverables_done=6
total_tokens=23526270
total_wall_seconds=56424.0
harness=claude
model=claude-sonnet-5-5
effort=low
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,finalize-step-security-audit:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,adr-propose:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done,emit-landing:done
unresolved_review_threads=unknown
review_body_findings_total=unknown
review_body_findings_handled=unknown
sonar_open_new_issues=unknown
step.functional-review.deliverables_met=6
step.functional-review.deliverables_met_with_residuals=0
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=6
step.code-review.rules_cited=5
```

## Residue

- The four review and Sonar measurements are written `unknown`: the lifecycle producer records none of them as facts. For orientation only (not measured at the merge gate): both inline Sourcery threads were replied to and resolved, the Sourcery review-body finding was dispositioned `taken_into_account`, and `sonar-roundtrip` confirmed 0 new-code issues (hotspots not counted).
- Runtime stamp: `refresh-runtime-stamp` returned `refreshed: false` (`model_unknown`), so model and effort are the self-reported start-time values.
- The `weakened_test` finding on the removed `JsonEscaperTest` assertions was a false positive (the tests moved to the public `JsonStringEscaper`); it was closed by an operator override that the user approved.
- Open advisories (not fixed): ADR-0022 Decision stale against its Amendment; `token-decryption.adoc:214` and ADR-0022 lines 53-54 still describe the pre-cc6571be surrogate-cut wording; `doc/developer/test-impl-mapping.adoc:167-168` still mentions the former client JsonEscaperTest; COMMONS-14 and README stale; `renderCauseChain` class-name branch untested.
- adr-propose left one candidate ADR for the user (one public RFC 8259 escaper in `validation.util`); none was created.
- The post-merge "Run JMH Benchmarks" job was still pending when the post-merge CI wait ended (non-required; the PR was already merged).
