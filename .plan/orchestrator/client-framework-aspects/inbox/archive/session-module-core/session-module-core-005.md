envelope_version=1
sender_type=plan
sender_id=session-module-core
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T16:48:29Z

component=token-sheriff-session
category=anti-pattern
title=A removal path that treats an expired entry as absent must still report a failed cleanup

# A removal path that treats an expired entry as absent must still report a failed cleanup

In `ServerSessionBinding.end(handle)` the lookup treats an expired session as gone and returns empty. When that same call is the one that removes the expired entry, the token clear for it ran inside the store's end report and a failure there was swallowed. A logout of an expired session could therefore leave tokens uncleared with nothing reported. CodeRabbit raised it late (a Major finding after the review steps had closed), and it cost a fix task and a full re-run of the review and gate steps.

The fix keeps the return value (empty, because the session was already over for the caller) and surfaces a failed clear as an `IllegalStateException`, the same as for a live session. Six tests in the nested "End of an expired session" class pin it.

## Do instead

- Whenever a lookup quietly drops an expired or stale entry, ask what that drop owes: cleanup that can fail must report the same way as on the explicit removal path.
- Test every removal path (explicit end, expiry on lookup, sweep, bound eviction) for a failing cleanup, not only the explicit one. The follow-on plans that wrap `SessionBinding` (cookie layer, BFF extension) should assume `end` can throw after the session is gone.
