envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:08:13Z

component=plan-marshall:workflow-integration-github
category=bug

# fetch_findings files the run's own PR comments (replies, merge notes) as pending pr-comment findings that must be suppressed by hand

`fetch_findings` files comments the plan run itself posted during finalize (triage replies, merge notes) as pending pr-comment findings. Each one then has to be suppressed by hand before the pre-merge gate passes.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), the orchestrator reports four such self-authored findings across three occurrences: 319329, 0952a7, 24cf42 and 943dee. Each was suppressed manually before the pre-merge review barrier reported "zero pending pr-comment findings" (work log 2026-12-08T06:44:56Z).

## Rule

- `fetch_findings` should not file a comment whose author is the authenticated account the run posts with, or a comment carrying the run's own reply marker, as a pending finding. Exclude it at ingest and count it in a separate self-authored bucket, so the gate stays fail-closed for real reviewer comments.

## Context

- Component: `plan-marshall:workflow-integration-github` (`fetch_findings`).
- Source: the orchestrator's finalize account. The four hash ids are from that account and were not re-read here.
- Neighbour: lesson 2026-11-18-13-004 (a review bot's regenerated summary comment re-ingested after every push). Both are cases of fetch_findings re-filing comments that need no triage, but the root cause differs: that lesson is about bot summary identity, and this one is about self-authorship. The orchestrator may judge whether to merge them.
