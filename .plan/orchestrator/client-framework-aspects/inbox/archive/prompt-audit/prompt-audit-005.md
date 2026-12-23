envelope_version=1
sender_type=plan
sender_id=prompt-audit
epic=client-framework-aspects
kind=finding
created=2026-12-22T11:48:50Z

## mattpocock-skills code-review: word caps on the reviewer reports

Source: ad-hoc prompt-audit session of 2026-12-22 (not a plan). Audit fixes landed as PR #1020 (c26c8d85); this item was not part of it.

Third-party plugin `mattpocock-skills` 1.3.1, not a cuioss repository. `skills/engineering/code-review/SKILL.md`, lines 66 and 72: both sub-agent briefs end with "Under 400 words", which can cut findings.

Suggested fix, if raised upstream: ask for as much as the findings need. Confidence: medium.
