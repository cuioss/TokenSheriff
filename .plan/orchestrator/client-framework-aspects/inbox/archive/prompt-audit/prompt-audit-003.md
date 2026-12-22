envelope_version=1
sender_type=plan
sender_id=prompt-audit
epic=client-framework-aspects
kind=finding
created=2026-12-22T11:48:50Z

## plan-marshall: the 16 execution-context agent descriptions carry worked examples

Source: ad-hoc prompt-audit session of 2026-12-22 (not a plan). Audit fixes landed as PR #1020 (c26c8d85); this item was not part of it.

Belongs to the plan-marshall repository, not TokenSheriff; route outward. Audited version 0.1.2311.

`agents/execution-context*.md`, lines 3-9: every description repeats an `Examples:` block. About 13,900 characters (roughly 3,500 tokens) of agent listing in every session.

Suggested fix, in the generator: one or two sentences per description, no examples. Confidence: medium.
