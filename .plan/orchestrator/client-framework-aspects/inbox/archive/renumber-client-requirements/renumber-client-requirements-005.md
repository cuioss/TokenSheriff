envelope_version=1
sender_type=plan
sender_id=renumber-client-requirements
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T13:44:13Z

component=plan-marshall:automatic-review
category=anti-pattern
created=2026-12-07

# Pre-merge barrier fed a pair-shaped token to review_completeness --finished-review-bots

Source: script-failure cluster `plan-marshall:automatic-review:review_completeness` (one `[ERROR] ... script_failure` work-log line, hash 2e4daf, at 2026-12-07T13:11:35Z, during `default:branch-cleanup`). Plan renumber-client-requirements (PLAN-14), PR #975.

## What happened

During the branch-cleanup pre-merge review barrier, `review_completeness` exited 1 with `failure_kind=script_internal_failure`:

    error: malformed_bot_flag
    detail: "--finished-review-bots expects bare bot_kind tokens but received the pair-shaped token 'coderabbit:review_body'. A bot_kind:value pair belongs on one of the pair-form flags ..."

The caller passed `coderabbit:review_body` (a bot_kind:comment-kind pair) on the bare-form flag `--finished-review-bots`. The script refused correctly. The barrier then reported "clean" 15 seconds later (13:11:50Z), so a corrected call presumably followed, but the first call was malformed.

## Candidate rule

When building `review_completeness` arguments, pass bare `bot_kind` tokens (for example `coderabbit`) on `--finished-review-bots`, and pass `bot_kind:value` pairs only on the pair-form flags. Check whether the branch-cleanup / pre-merge barrier workflow text prescribes the flag values explicitly. If it lets the agent derive them from pr-comment finding rows (which carry `bot_kind` and `kind` side by side), it should state which field feeds which flag.
