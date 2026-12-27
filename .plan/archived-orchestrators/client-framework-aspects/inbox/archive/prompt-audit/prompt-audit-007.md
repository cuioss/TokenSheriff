envelope_version=1
sender_type=plan
sender_id=prompt-audit
epic=client-framework-aspects
kind=finding
created=2026-12-22T11:48:51Z

## plan-marshall: several SKILL.md files are too long to read in one sitting

Source: ad-hoc prompt-audit session of 2026-12-22 (not a plan). Audit fixes landed as PR #1020 (c26c8d85); this item was not part of it.

Belongs to the plan-marshall repository, not TokenSheriff; route outward. Audited version 0.1.2311.

Lines: `phase-6-finalize` 2624, `manage-status` 2397, `automatic-review` 2104, `phase-5-execute` 1643, `manage-config` 1636.

Much of it is fragile orchestration that needs exact text. Suggested direction: move reference detail into `standards/` files. Confidence: low.
