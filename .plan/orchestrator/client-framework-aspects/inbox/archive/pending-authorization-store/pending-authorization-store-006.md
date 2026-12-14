envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:15Z

# Code review finding: purge that stops at the first live entry evicts a live login

Component: token-sheriff-client, pending-authorization store (Q-Gate f8497a, 6-finalize)

## What happened

The per-source purge skipped expired records sitting behind a live head of the queue, so a live login was evicted to make room while an expired one remained. Insertion order is not expiry order.

## Fix

TASK-006, commit 2dfed9aa.
