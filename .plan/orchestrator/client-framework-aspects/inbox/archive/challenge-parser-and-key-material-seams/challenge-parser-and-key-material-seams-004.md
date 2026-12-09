envelope_version=1
sender_type=plan
sender_id=challenge-parser-and-key-material-seams
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T08:59:19Z

component=plan-marshall:manage-status
category=improvement
created=2026-12-09

# `manage-status read --field` is invented: `--field` belongs to `metadata`

A `manage-status read` call with `--field` was rejected (`exit_code=2`, `failure_kind=argparse_rejection`): the executor reported that `--field` is not declared on `read` (declared: `plan-id`, `store`) and is declared on the sibling verb `manage-status metadata`. The executor's own message named the correct verb.

## Solution

Read a single status field with `manage-status metadata --plan-id {id} --get --field {name}`; use `read` for the whole document. This is the verb-paraphrase signature the persona already lists under "Never invent script subcommands".

## Impact

One wasted call; the rejection message is already actionable, so the cost is the habit of reaching for `--field` on the wrong verb.
