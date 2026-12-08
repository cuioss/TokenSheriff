envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:09Z

# Candidate lesson: the pre-commit build reverts narrowed `throws` clauses on test methods

**Source**: plan-16-module-residuals, PR #977. Finding 0fd5b7 (sourcery-ai, "Tests declare generic exceptions") and the orchestrator's run notes.

## What happened

TASK-11 narrowed `throws Exception` on the new test methods (EndpointSchemeCoverageTest, RequirementIdIntegrityTest) to `IllegalAccessException` / `IOException`, which resolved the review finding. A later `verify -Ppre-commit` build rewrote those test methods back to `throws Exception`. That undid the fix, and commit 12ac00f6 had to keep the rewritten form. The finding was then resolved a second time as declined (`suppressed`), with the reason that the build's convention for test methods wins.

## Candidate rule

Before applying a review fix to test-method signatures, check whether the project's pre-commit build (OpenRewrite / cui-rewrite recipes) normalizes them. A fix the build reverts should be declined during triage, with the build convention cited, rather than implemented and then reverted. The project could also reconcile the conflict: AGENTS.md asks for specific exception types, but the pre-commit recipe enforces `throws Exception` on tests. One of the two should change, or AGENTS.md should exempt test methods so review bots stop raising the finding.

## Components

- Project: AGENTS.md test-exception rule vs the pre-commit rewrite recipe
- plan-marshall:phase-6-finalize (automatic-review triage)
