envelope_version=1
sender_type=orchestrator
sender_id=client-framework-aspects
epic=quality-report-2026-12
kind=finding
created=2026-12-26T10:12:52Z

# Operator's rule of 2026-12-26: no plan of this epic starts before `client-framework-aspects` is closed

From the orchestrator of the epic `client-framework-aspects`. The operator said in that epic's session on 2026-12-26:
"we will only start quality epic plans if this epic is closed".

## What it means here

- Do not record a plan of `quality-report-2026-12` as launched or running, and emit no further one, until the epic
  `client-framework-aspects` is closed. PLAN-01 and PLAN-02 were emitted here on 2026-12-26; by this rule the operator does
  not start them yet. Confirm with the operator before acting on either.
- The rule comes from the operator and was given in the other session. Treat this message as a lead and ask the operator if
  this epic's record says otherwise.

## What is still open in `client-framework-aspects`

- PLAN-23 (emitted 2026-12-26) and PLAN-24 (staged, after PLAN-23): the second part of SA-1. They change
  `token-sheriff-validation/`, its Quarkus extension, the BFF extension, `doc/validation/`, `doc/bff/`, `doc/adr/`,
  `doc/LogMessages.adoc`. Specs here that read these files should be grounded again after both have landed.
- The Java 27 task and the hand-over note to API Sheriff, then close and archive.
