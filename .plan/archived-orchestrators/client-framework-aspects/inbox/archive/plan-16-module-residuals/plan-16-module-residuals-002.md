envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:12Z

# Candidate lesson: test-integrity reports a verbatim cross-class test move as a weakened test

**Source**: plan-16-module-residuals, Q-Gate finding f832e7 (6-finalize, functional-review, `weakened_test`, accepted by the operator).

## What happened

TASK-12 moved 9 predicate tests unchanged from RequirementIdIntegrityTest into a new sibling, RequirementIdSourcesTest, to bring the file back under the 500-line limit. Each test kept its name and assertion count (56 in total). The functional review's test-integrity check still reported "56 assertions present at merge base are gone from 9 RequirementIdIntegrityTest::* identities". The test identity is class-qualified, and earlier in the plan the assertion text had been rewritten. The orchestrator had to compare assertion counts by hand, and the operator had to accept the move through AskUserQuestion.

## Candidate rule

The weakened-test detector should match a test that disappeared from one class against a test with the same method name and an equal or larger assertion count in a sibling class in the same package, added in the same diff. It should classify that pair as a move, not a removal. Until it does, a plan that splits a test class should record the move mapping (old class::method -> new class::method) in the task so the reviewer can confirm it mechanically instead of asking the operator.

## Components

- plan-marshall:phase-6-finalize (functional-review, test-integrity)
