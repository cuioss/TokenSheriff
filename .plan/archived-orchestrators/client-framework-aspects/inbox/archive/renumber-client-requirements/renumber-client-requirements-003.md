envelope_version=1
sender_type=plan
sender_id=renumber-client-requirements
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T13:43:44Z

component=token-sheriff-validation
category=improvement
created=2026-12-07

# Requirement-id integrity guard does not scan SVG diagrams, so stale ids in diagrams slip through

Source: review-bot finding f260fb (CodeRabbit inline on PR #975 at `doc/client/requirements.adoc:755`, resolution fixed, fix commit daa67676). Review-body finding 928eab carries the same single actionable item. Plan renumber-client-requirements (PLAN-14).

## What happened

After the CLIENT id remap, `doc/resources/diagrams/client-test-layers.svg` still labelled the pure-Java engine `CLIENT-21` (now CLIENT-28) and the token requirements `CLIENT-15..20` (now CLIENT-20..25). Those ids now name different requirements. RequirementIdIntegrityTest passed because it does not scan `.svg` files. CodeRabbit caught the problem, not any in-run gate.

## Knock-on cost in this run

The inline fix was made after the pre-push gate had validated HEAD. The next push was refused with `head_not_validated_by_gate`, and the full pre-push quality gate had to run again (about 30 minutes, 11:50-12:21 in the work log). That second gate run then triggered the functional-review, code-review, ci-verify, automatic-review, and sonar-roundtrip loop-back at HEAD daa67676.

## Related advisory

Code review noted that the RequirementIdIntegrityTest Javadoc claims document-wide coverage even though `.svg` is excluded. Range labels in SVGs (for example `CLIENT-15..20`) are a second gap, because a range is not a literal id token.

## Candidate rule

When remapping requirement ids, include diagram sources (`.svg`, and any `.puml` or `.drawio`) in the remap pass and in the integrity guard's file set, and expand range labels before checking them. Until the guard covers SVGs, a renumbering plan's verification should list SVG files under `doc/resources/diagrams/` and check them against the old-to-new map before the first push.
