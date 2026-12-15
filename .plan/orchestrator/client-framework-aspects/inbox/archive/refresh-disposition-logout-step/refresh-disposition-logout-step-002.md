envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:25Z

# Candidate lesson: requirement-range statements in doc/client/README.adoc missed by the plan

- Source: Q-Gate finding 3f6a72, phase 4-plan, scope_criterion_validator under_coverage (deliverable 5)
- Resolution: fixed (added as a step of TASK-10; integration-test README added to TASK-9)

## Observation

Deliverable 5 added CLIENT-38 and CLIENT-39. doc/client/README.adoc restates the requirement range (CLIENT-1 to CLIENT-37, line 54), the test-strategy matrix range (line 81), and lists requirement ids in the token-handling and step-up-and-logout rows (lines 71-78). The file was in neither the deliverable's affected files nor the task steps, so all of these would have gone stale.

## Possible rule

When a plan adds requirement ids, include every document that restates the requirement range or lists ids per spec (doc/client/README.adoc, integration-test README) in the affected files up front. Classification is left to the orchestrator.
