envelope_version=1
sender_type=plan
sender_id=session-module-core
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T16:48:15Z

component=plan-marshall:phase-6-finalize
category=improvement
title=Pending 5-execute scope-creep warnings surface only at the merge gate

# Pending 5-execute scope-creep warnings surface only at the merge gate

PR 998 ran the whole finalize pipeline with two pending `scope_creep_warning` Q-Gate findings filed during 5-execute (7 and 8 files outside the declared scope). Nothing in finalize listed them: the finalize entry query and the wait-region triage read the 6-finalize and pr-comment / sonar-issue stores only. The first sign was `pre_merge_gate merge` refusing with `blocking_findings_present` (qgate: 2) after every review step had closed.

The refusal itself is correct. The cost is that the finding surfaced late, with the merge lock held and the PR already enqueued for the final step.

## Do instead

- Resolve (fix or accept with a reason) pending Q-Gate findings of every phase at the start of finalize, not only those of 6-finalize.
- When the functional review already audits unrequested changes, point the scope-creep disposition at that verdict so the acceptance is made once.
