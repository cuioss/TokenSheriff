envelope_version=1
sender_type=plan
sender_id=session-lifecycle-and-termination
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-20T22:06:18Z

component=plan-marshall:phase-5-execute
category=bug
title=A loop that clears or notifies per ended item must isolate each item, including Error, or one failure skips the rest

## What happened

Two code-review findings, same shape, in the ended-session path:

- A listener `Error` left the tokens of the remaining ended sessions uncleared (a19cde, `InMemorySessionStore`).
- A non-RuntimeException from the token clear dropped the clear AND the end event of every remaining ended session (823782, `ServerSessionBinding`).

The first fix caught RuntimeException only, so the same defect came back one review round later in the neighbouring loop.

## Corrective action

When a loop applies a side effect to a batch (clear tokens, publish an event), wrap each item separately and catch `Throwable` (rethrow only what must not be swallowed, after the loop has finished). When fixing one such loop, grep for every sibling loop over the same batch in the same change and fix them together. Add a test where the first item's action throws `Error` and assert the later items were still processed.
