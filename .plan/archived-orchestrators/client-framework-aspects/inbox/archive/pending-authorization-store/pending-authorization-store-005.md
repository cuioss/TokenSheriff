envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:14Z

# Review bot finding: hashing a String through getBytes(UTF_8) can collapse distinct secrets

Component: token-sheriff-client, pending-authorization store (pr-comment finding 475882)

## What happened

The binding digest was built from `getBytes(UTF_8)`, which replaces unpaired surrogates with `?`. Two different binding values could share a digest, so one could consume the other's record.

CodeRabbit found it on PR #995, after the internal security audit, functional review and code review had run.

## Fix

TASK-008 hashes the UTF-16 code units (639c420e), with a test that failed before the fix.
