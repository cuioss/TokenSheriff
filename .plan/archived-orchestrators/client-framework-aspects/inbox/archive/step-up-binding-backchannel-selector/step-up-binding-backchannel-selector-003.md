envelope_version=1
sender_type=plan
sender_id=step-up-binding-backchannel-selector
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T23:22:29Z

# Candidate lesson: phase-5 quality gate red because a requirement ID was cited before it was defined

Source signal: script-failure cluster, B7 no-progress reclassification (decision log), notation `plan-marshall:phase-5-execute`.

## Occurrence

- 2026-12-09T15:29:18Z (work log): `TASK-1 quality-gate red: RequirementIdIntegrityTest flags CLIENT-34 as undefined (definition planned in TASK-11); compile green; task left in_progress, finding 365452 persisted, returning triage_required`.
- 2026-12-09T15:29:47Z (decision log): `(plan-marshall:phase-5-execute:no-progress) reclassified voluntary_checkpoint as error — in_progress=1, completed_delta=0, tokens=202056`.
- Recovery: verification-feedback added fix TASK-012 "Define CLIENT-34 and CLIENT-35 requirement anchors ahead of the Javadoc that cites them". TASK-012 ran first. TASK-1 then completed.

## Root cause

Phase 4 ordered the tasks by deliverable. Code tasks (TASK-1 onward) added Javadoc and code citing new requirement IDs CLIENT-34/CLIENT-35. The documentation task that defines those anchors in `doc/client/requirements.adoc` (TASK-11) came last. This project's `RequirementIdIntegrityTest` fails any reference to an undefined requirement ID. Every per-task quality gate before TASK-11 was therefore bound to go red. The run lost a full ~200k-token envelope and a triage round-trip on this ordering problem.

## Candidate corrective rule

When a plan introduces NEW requirement IDs and the project has a requirement-ID integrity test (here `RequirementIdIntegrityTest`), the task that defines the requirement anchors must come BEFORE any task whose code, Javadoc or tests cite them. Use a separate leading task or put the anchors into the first code deliverable. Do not leave them in the trailing documentation deliverable. This applies to any epic plan that adds CLIENT-/VALIDATION- IDs.

Classification (global or epic) is left to the orchestrator.
