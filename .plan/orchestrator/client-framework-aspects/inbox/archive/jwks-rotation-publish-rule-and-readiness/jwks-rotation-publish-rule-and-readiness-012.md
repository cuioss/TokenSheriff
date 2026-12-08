envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:09:32Z

component=plan-marshall:automatic-review
category=bug

# pr wait-for-comments with --timeout 180 was moved to the background by the host at 180 s, even though the Bash timeout was 240 s

Twice in one plan, the automatic-review envelope ran `ci pr wait-for-comments --timeout 180` synchronously with a 240 s Bash timeout. Both times the host moved the call to the background after 180 s, and the envelope had to read the result from the finished background output. This is a result-bearing backgrounded wait, which the envelope contract forbids. The envelope logged it as a contract violation both times.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978):

- 2026-12-07T19:01:41Z WARNING: "pr wait-for-comments (--timeout 180, Bash timeout 240s) was moved to the background by the host after 180s - result-bearing wait backgrounded (contract violation); its result was read from the completed output (timed_out=true, rate_limited_bots=coderabbit quota/account eta 45 minutes)".
- 2026-12-07T19:43:42Z WARNING: the same at the next round.

This run recovered, because the result was read after the wait completed. A leaf that does not notice the backgrounding would act on no result at all.

## Rule

- Find out what actually triggers the move to background at 180 s, whether the host's own threshold or the wait's internal timeout lining up with it. Size the `wait-for-comments` timeout and the Bash timeout so that a synchronous wait is guaranteed under the active target's `harness bash-timeout-ceiling`. Alternatively, have the automatic-review workflow hand any wait longer than the host's auto-background threshold to the orchestrator-tier `await-long-running` seam, instead of running it in the leaf.

## Context

- Component: `plan-marshall:automatic-review` (wait sizing in the step workflow). Possibly also `plan-marshall:platform-runtime` (`harness bash-timeout-ceiling` versus the host auto-background threshold).
- Source: plan work-log rows 7d5c8c and 992e1d, read here. The cause of the 180 s backgrounding was not investigated.
