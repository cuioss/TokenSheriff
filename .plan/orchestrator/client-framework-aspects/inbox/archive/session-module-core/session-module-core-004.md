envelope_version=1
sender_type=plan
sender_id=session-module-core
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T16:48:22Z

component=plan-marshall:automatic-review
category=bug
title=review_completeness check rejects a pair-shaped token on the bare-name flags

# review_completeness check rejects a pair-shaped token on the bare-name flags

The call `review_completeness check --finished-review-bots "coderabbit:review_body"` failed with `malformed_bot_flag`: that flag takes bare bot names, while `--participated-bots` and `--stale-participation-bots` take `bot:evidence` pairs. The producer's `finished_review_bots` rows carry an evidence kind, so forwarding a row verbatim looks right and is wrong.

The same failure marker reached the script-failure signal count for the plan (7 clusters), although every one was a recoverable call-shape mistake.

## Do instead

- When forwarding producer output to the predicate, strip the evidence kind for the bare-name flags and keep it for the pair flags. The `review_completeness` docstring has the partition.
- Better: accept a pair token on the bare-name flags by dropping the evidence part, or print the corrected call in the error.
