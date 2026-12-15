envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:03:33Z

# Candidate lesson: all confidence dimensions scored 100 in refine

- Source: Q-Gate finding 64a939, phase 2-refine, type triage
- Resolution: taken_into_account

## Observation

All six confidence dimensions scored 100 on the second refine pass. The Q-Gate asked to verify that nothing open was hidden behind the perfect score.

## How it was handled

Checked: both open questions answered, both current-behaviour premises re-read in TokenLifecycleManager.doRefresh, no existing test contradicts the two behaviour changes, and the remaining choices are delegated by the spec and listed as working assumptions.

## Why it may matter to the epic

The run later surfaced a regression (NPE in holdsNewerGrant) and three code-review defects in TokenLifecycleManager refresh/save paths, so a perfect refine score did not predict a clean refresh-path change. Classification is left to the orchestrator.
