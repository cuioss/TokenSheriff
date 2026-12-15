envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:05:09Z

# Candidate lesson: refresh() Javadoc preservation rule missed the failed-save exception

- Source: review-bot finding c9c592 (coderabbitai, PR #997 review body, outside-diff, TokenLifecycleManager.java:659-661)
- Resolution: fixed (commit 888e47cc: Javadoc now states failed-save cleanup also treats the rotated successor as exchange-owned)

## Observation

The refresh() Javadoc promised to preserve any bundle holding a grant other than the presented token. The new failed-save cleanup revokes the rotated successor S and removes the bundle holding S, contradicting that promise.

## Possible rule

When a new cleanup path widens what counts as "own" grants, update every Javadoc preservation guarantee on the public method in the same change. Classification is left to the orchestrator.
