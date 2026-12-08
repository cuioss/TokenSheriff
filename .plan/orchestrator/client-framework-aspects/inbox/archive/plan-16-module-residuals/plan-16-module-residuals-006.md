envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:23Z

# Candidate lesson: `architecture search` was rejected by argparse three times in functional-review

**Source**: plan-16-module-residuals, script-failure cluster `plan-marshall:manage-architecture:architecture` (work log entries de7194, e4258b, 4e413b, 2026-12-07T17:43-17:44Z, failure_kind=argparse_rejection), raised inside the functional-review author envelope.

## What happened

- Two calls had the form `architecture.py --plan-id plan-16-module-residuals search --content --pattern '...'`, with `--plan-id` placed before the verb, and were rejected.
- One call passed `--module` to `search`. That flag is declared only on sibling verbs (`commands`, `derived-module`); `search` accepts category, content, ignore-case, literal, pattern, plan-id, pre, pre-ref, project-dir.

## Candidate rule

`architecture search` takes `--plan-id` after the verb, and it cannot be scoped with `--module`. To scope a search to one module, use `architecture files --module X` or a path-qualified `--pattern`. The functional-review workflow (or the manage-architecture client-api `search` section) should show one correct invocation with `--plan-id` placement, so reviewer envelopes stop guessing. This matches the known "verb-scoped vs router-scoped --plan-id" recurrence signature.

## Components

- plan-marshall:manage-architecture
- plan-marshall:phase-6-finalize (functional-review workflow)
