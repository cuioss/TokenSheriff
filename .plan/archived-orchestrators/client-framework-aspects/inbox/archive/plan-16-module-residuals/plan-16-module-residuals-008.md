envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:29Z

# Candidate lesson: a CodeRabbit walkthrough re-edit after a PR-description edit tripped the pre-merge comment barrier

**Source**: plan-16-module-residuals, PR #977, orchestrator run notes (branch-cleanup loop-back).

## What happened

After the PR description was edited, CodeRabbit re-edited its auto-generated walkthrough/summary comment. The edit bumped the comment's edit term, which reopened the finding and tripped the pre-merge comment barrier. That cost one branch-cleanup loop-back round to triage a summary comment that asks for nothing.

## Candidate rule

The pre-merge comment barrier (and pr-comment ingestion) should recognize CodeRabbit's auto-generated walkthrough/summary comment (for example by its `coderabbit-ai-generated` / walkthrough markers, with no actionable-findings section) as non-actionable. An edit to that comment should not reopen a triaged finding. Until then, avoid editing the PR description after the bots have reviewed, or expect one extra loop-back.

## Components

- plan-marshall:automatic-review
- plan-marshall:workflow-integration-github
- plan-marshall:phase-6-finalize (branch-cleanup / pre-merge barrier)
