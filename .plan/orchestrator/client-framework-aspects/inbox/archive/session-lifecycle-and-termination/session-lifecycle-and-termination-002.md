envelope_version=1
sender_type=plan
sender_id=session-lifecycle-and-termination
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-20T22:06:11Z

component=plan-marshall:phase-5-execute
category=bug
title=Claims read back from a refreshed ID token must be type-strict and size-bounded, or one odd token ends or corrupts a live session

## What happened

Seven code-review findings on `SessionRefreshCoordinator` came from the same root: the code that copies claims from a refreshed ID token into the session record trusted the claim's JSON shape.

- A multi-valued `amr` was stored as one bracketed string (e1e7f3), and a non-conforming `amr` as one bogus method (e06500).
- A non-string `sid` or `acr` replaced the held value with its JSON text (b29f42).
- A fractional `auth_time` ended the session (8c4704), and the range check did not stop expansion of a huge negative exponent (1d2be6).
- The body decoder used default parser limits and ended sessions whose ID token the engine had accepted (278c2a).
- An `amr` mapper that turned a string array into a string ended the session on refresh (33e202); the fix reached into token-sheriff-validation (`TokenBuilder`).

## Corrective action

For every claim copied into long-lived state: decide per claim what a wrong type means (keep the held value, or end the session) and write that down once; bound numeric parsing before expanding it; use the same parser limits as the component that accepted the token; and add a parameterised test over wrong-typed values for each claim. Check how the validation module's own mappers shape the claim before assuming its type.
