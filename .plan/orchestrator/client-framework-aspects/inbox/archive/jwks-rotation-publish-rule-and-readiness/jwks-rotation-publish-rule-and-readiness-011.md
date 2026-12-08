envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:09:23Z

component=documentation
category=improvement

# TokenSheriff ADR Status lines must stay a bare status value, because the ADR tooling parses that line

Project knowledge for TokenSheriff `doc/adr/`: the ADR tooling reads each ADR's Status line as a status value. When prose is written into that line, for example when ADR-0030 is marked as amended by ADR-0032, the tooling misreads the status and drops the ADR from the accepted list.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), TASK-8 rewrote the Status lines of ADR-0030 and of the new ADR-0032 into prose. The code review filed b5ccc5 and 3e9a1e at 2026-12-07T18:25: "Status line carries prose, so the ADR tooling misreads its status and drops it from the accepted list". Both were fixed in the next round (f02ed1a6, "ADR Status paragraphs fixed").

## Rule

- Keep the ADR Status line to the bare status keyword. Put amendment and supersession notes in a separate paragraph or section beneath it.

## Context

- This is KNOWLEDGE-shaped: a project convention, not a framework defect. The natural home is an architecture hint (`best-practice`) on the documentation module of TokenSheriff, or the project's ADR authoring notes, rather than the global lesson corpus.
- Source: 6-finalize Q-Gate findings b5ccc5 and 3e9a1e (code-review), read here.
