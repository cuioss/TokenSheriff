envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T08:59:19Z

component=token-sheriff-client
category=improvement
created=2026-12-09

# A specification must claim only the refusal cases the tests actually exercise

CodeRabbit flagged `doc/client/specification/test-strategy.adoc` (PR #980) for stating a broader guarantee than the tests establish. The text was narrowed to the tested refusal cases: blank constraints, missing constraints and oversized headers.

## Solution

When a test-strategy or traceability row asserts "refused", enumerate the exact cases a test covers, and derive the wording from the test list rather than from the intended behaviour. An untested case is stated as untested, not folded into a general claim.

## Impact

An over-broad doc claim reads as coverage that does not exist, which is the failure the traceability matrix exists to prevent.
