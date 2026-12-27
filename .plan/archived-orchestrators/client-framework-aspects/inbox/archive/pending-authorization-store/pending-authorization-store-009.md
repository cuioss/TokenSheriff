envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:17Z

# Code review finding: the put contract left out the eviction case

Component: token-sheriff-client, pending-authorization store (Q-Gate 779f8f, 6-finalize)

## What happened

The `put` contract in `PendingAuthorizationStore` did not say that a source at its own bound evicts its oldest login instead of being refused when the store is full. The record was closed as superseded by the next code review round (at 0c0b6332), not by a fix of its own. A later functional review advisory still noted the total-bound wording lacked this exception in four places (12:00Z); I did not check whether all four were updated.
