envelope_version=1
sender_type=plan
sender_id=renumber-client-requirements
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T13:43:20Z

component=token-sheriff-validation
category=bug
created=2026-12-07

# Id renumbering left a cross-reference resolving to the wrong requirement (CLIENT-13 -> CLIENT-17)

Source: Q-Gate finding 883e64 (phase 6-finalize, functional-review, rule `residual`, severity error, resolution taken_into_account). Plan renumber-client-requirements (PLAN-14), PR #975.

## What happened

After the monotonic CLIENT id remap, `doc/client/requirements.adoc:258` (CLIENT-13, logout) still cited `xref:#CLIENT-17[]`. At the base commit CLIENT-17 was the token lifecycle requirement, which became CLIENT-22. After the remap the citation resolved to a valid but different requirement (insufficient_scope challenge parsing). The fix was `xref:#CLIENT-22[]`. Functional review caught it in loop-back iteration 1/5.

## Why the guard missed it

The requirement-id integrity check verifies that every cited id exists. A remap that leaves an old id in place produces a citation that still resolves, so an existence check cannot detect it. The citation pointed at a real requirement with the wrong meaning.

## Candidate rule

When renumbering requirement ids, apply the old-to-new map to every citation in a single mechanical pass, including citations inside the requirements document itself. Do not rely on the id-existence guard to detect a missed remap. After the pass, check each remaining citation against the map: an id that appears in the map's domain at a position the pass did not rewrite is a missed remap.
