envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:16Z

# A review fix added an unrequested ADR bullet that contradicted the request

Component: plan-marshall:phase-6-finalize (Q-Gate ffce76, functional review)

## What happened

While fixing an advisory, commit b5ec4745 added an ADR-0033 Q10 bullet deferring BFF-20 to the client threat model. The request says BFF-20 moves to `doc/bff/` with the BFF plans. The functional review blocked it, which cost another loop-back; commit 0c0b6332 removed the note.

## Worth keeping

Riding an advisory along in a fix commit can add scope. Check advisory-driven edits against the request before committing.
