envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T08:59:18Z

component=plan-marshall:manage-architecture
category=improvement
created=2026-12-09

# `architecture search --content` was argparse-rejected three times in one run

Three `architecture search --content` invocations failed with `exit_code=2 failure_kind=argparse_rejection` during PLAN-18: one literal form (`search --content --literal --pattern '| CLIENT-27'`) and two regex-alternation or phrase forms (`--pattern 'splitTopLevel|unquote'`, `--pattern 'new IllegalArgumentException'`). The log carries only the command line, not the argparse message, so the cause is not recorded: it may be flag spelling, a pattern beginning with `|`, or an unsupported pattern shape.

## Solution

Not established by this run. The candidate is to confirm the accepted flag surface of `search --content` (is `--literal` declared, are alternation patterns supported) and document the accepted pattern shapes where the verb is described, so a caller does not retry by guessing. The runs fell back to the Grep tool.

## Impact

Each rejection costs a call and pushes content search onto the fallback tool the persona says to use second.
