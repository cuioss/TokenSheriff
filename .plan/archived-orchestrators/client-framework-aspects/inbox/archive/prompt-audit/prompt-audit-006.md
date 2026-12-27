envelope_version=1
sender_type=plan
sender_id=prompt-audit
epic=client-framework-aspects
kind=finding
created=2026-12-22T11:48:50Z

## plan-marshall: history narrative in phase-4-plan

Source: ad-hoc prompt-audit session of 2026-12-22 (not a plan). Audit fixes landed as PR #1020 (c26c8d85); this item was not part of it.

Belongs to the plan-marshall repository, not TokenSheriff; route outward. Audited version 0.1.2311.

`skills/phase-4-plan/SKILL.md`, line 992: "PR #323 ships lesson-ID validation at write time ..." describes a change rather than the current rule.

Suggested fix: state the current rule only. Confidence: medium.
