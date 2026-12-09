envelope_version=1
sender_type=plan
sender_id=plan-01-adr-session-and-bff-modules
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:46:47Z

# Candidate lesson: ADR cited requirement ids that already existed with other meanings

- Source: Q-Gate code-review finding 4b1442 (phase 6-finalize, severity error, fix_kind correction), resolved taken_into_account
- Plan: plan-01-adr-session-and-bff-modules (PR #983)
- File: doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc:58

## What happened

ADR-0033 reserved the requirement ids CLIENT-31..35 for the engine seams the session and BFF layers need. CLIENT-31, CLIENT-32 and CLIENT-33 already existed in doc/client/requirements.adoc with different meanings, so the ADR pointed at the wrong requirements. The code-review round caught it and the ADR was corrected before merge.

## Candidate rule

Before an ADR or spec cites or reserves new requirement ids, read the current highest id in the target requirements document and allocate from the next free number. Never assume a contiguous free range from memory or from a staged epic spec.

## Classification hint

Likely epic-scoped (client-framework-aspects: several plans add CLIENT-* requirements in parallel), but possibly a global authoring rule for any plan that allocates requirement ids. Left to the orchestrator.
