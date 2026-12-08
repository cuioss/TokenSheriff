envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:08:23Z

component=plan-marshall:plan-marshall
category=anti-pattern

# Orchestrator rebase notes asserted that upstream commits touched none of the PR's files without checking the overlap

An orchestrator rebase note claimed that the upstream commits picked up by the rebase touched none of the PR's files. That was false: #977 had touched `doc/validation/architecture.adoc`, which PR #978 also edits. The functional review caught it as F7.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), branch cleanup rebased 48c3e4fe -> deca28bc onto a main carrying #977 ("close PLAN-16 module residuals in validation, client, benchmarking"). The orchestrator's rebase note stated there was no overlap with the PR's footprint, and the claim was written from memory or inference. The functional review at the rebased head found the overlap (F7). The same claim is the premise an operator relies on when waiving review re-fires (see the sibling candidate about the patch-identical-rebase waiver).

## Rule

- An overlap claim between upstream commits and the PR footprint must be computed: the file list of the upstream range (`git diff --name-only old_base..new_base`) intersected with the plan's footprint. It must never be stated from inference. Prefer a script output that the note quotes.

## Context

- Component: `plan-marshall:plan-marshall` (orchestrator-side finalize narration; `phase-6-finalize` branch-cleanup rebase reporting).
- Source: the orchestrator's own account of its slip, item 5 of its candidate list. The rebase is confirmed by work-log line f6bee5, and #977 exists on main as 42f5d9ec. The claim that #977 touched `doc/validation/architecture.adoc` comes from the orchestrator and the F7 finding and was not re-read here.
