envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:14Z

# Review bot finding: compute everything that can throw before changing store capacity

Component: token-sheriff-client, pending-authorization store (pr-comment finding deb31b)

## What happened

`InMemoryPendingAuthorizationStore.put` added the lifetime to the clock only after it had reserved a slot or evicted the oldest login. With a clock near `Instant.MAX` the addition throws, leaving a reserved slot with no record, or a live login lost.

CodeRabbit found it on PR #995, after the internal security audit, functional review and code review had run.

## Fix

TASK-007 computes the expiry before the store changes capacity (84aacce2), with a test that failed before the fix.
