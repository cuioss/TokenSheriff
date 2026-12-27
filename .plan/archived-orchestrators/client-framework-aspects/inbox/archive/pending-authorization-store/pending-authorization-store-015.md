envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=landing
created=2026-12-14T13:42:18Z

## What landed

pending-authorization-store shipped as #995 (merged, commit cc2274c9): a bounded, browser-bound pending-authorization store in token-sheriff-client, requirement CLIENT-37.

```landing-facts
schema=landing-facts/1
plan_id=pending-authorization-store
epic=client-framework-aspects
pr=#995
merge_state=merged
cleanup_owed=false
deliverables_total=5
deliverables_done=5
total_tokens=70896844
total_wall_seconds=21351.0
harness=claude
model=claude-sonnet-5-5
effort=high
plugin_version=0.1.2253
executor_version=0.1.2253
steps=finalize-step-sync-baseline:done,finalize-step-security-audit:done,functional-review:done,code-review:done,architecture-refresh:done,pre-push-quality-gate:done,push:done,create-pr:done,ci-verify:done,automatic-review:done,sonar-roundtrip:done,adr-propose:done,branch-cleanup:done,lessons-capture:done,finalize-step-preference-emitter:done,record-metrics:done,finalize-step-print-phase-breakdown:done
unresolved_review_threads=unknown
review_body_findings_total=unknown
review_body_findings_handled=unknown
sonar_open_new_issues=0
step.sonar-roundtrip.open_issue_rules=none
step.functional-review.deliverables_met=4
step.functional-review.deliverables_met_with_residuals=1
step.functional-review.deliverables_not_met=0
step.functional-review.criteria_unevidenced=0
step.code-review.blocking_count=0
step.code-review.advisory_count=3
step.code-review.rules_cited=3
```

## Residue

Sonar figure: read at head 66a5bb05, the head that was queued: 0 open new-code issues and 0 hotspots to review, quality gate OK, coverage on new code 96.0 %. The three review numbers are `unknown` because no finalize step records them.

Pending informational security findings, not fixed:

- 20f9a2: each refused start scans the whole store.
- df534a: the source key has no length limit.
- abf353: a forged `form_post` callback can consume a victim's pending login.

Advisory review items left open:

- ADR-0033 line 9 (`// summary:`) still pairs the pending-login defaults with `SameSite=Lax`; the amended Q8 requires `SameSite=None; Secure` for `form_post`.
- `PendingAuthorizationLimits.java` lines 26-32: Javadoc restates the constants as literals.
- `PendingAuthorizationLimitsTest.java` lines 61-62: the formatter swapped expected and actual.
- The saturation warning no longer says that started logins are kept.
- A saturation flag cleared after slot reservation can cause a rare second warning.
- CLIENT-37 is missing from the best-practices checklist (as CLIENT-26 to CLIENT-36 are).
- "pending-login store" and "pending-authorization store" are both used.
- No test fails if the per-source expiry purge stops freeing total slots.

Not run: a native-image build of the new store, and an AsciiDoc render.

Open decision for the operator: an ADR candidate (a bounded store of security state never evicts another owner's live entry to make room) was offered; no ADR file was created.

The plan's status title still reads CLIENT-31; the delivered requirement is CLIENT-37.

The merge queue used the pull request title and description as the commit message.
