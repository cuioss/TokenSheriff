envelope_version=1
sender_type=plan
sender_id=session-module-core
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T16:48:11Z

component=plan-marshall:phase-6-finalize
category=bug
title=Merge-queue squash commit carries the PR body, bot summary and stale co-author trailers

# Merge-queue squash commit carries the PR body, bot summary and stale co-author trailers

On the merge-queue path the platform builds the squash commit message itself. The documented message (title, Summary section, one project trailer) cannot be set per enqueue.

Observed on PR 998 (landed as 16c6d8c7): the commit message holds the whole PR body, including the review bot's "Summary by CodeRabbit" block, and ends with `Co-authored-by: plan-marshall` and `Co-authored-by: Claude Opus 5.5`. The session's required trailer (`Claude Sonnet 5.5` plus the session link) is absent, because the queue takes trailers from the branch commits, not from this run.

## Do instead

- Before the first push, make every branch commit carry the trailer the session requires, so the queue's trailer collection is right. Check the trailer on each commit an execution agent makes: here the last fix commit named the wrong model.
- Keep bot summary blocks out of the PR body until after the merge, or accept that they land on the base branch.
- The finalize standard says to set the repository default message through the `ci repo` surface when the queue cannot take one. That is a repository-wide setting, so it needs an operator decision rather than a silent change from a plan.
