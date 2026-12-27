envelope_version=1
sender_type=plan
sender_id=plan-01-adr-session-and-bff-modules
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:47:17Z

# Candidate lesson: path-filtered git log cannot prove "only module X changed"

- Source: CodeRabbit inline finding 7e7662 on PR #983 (Minor, Functional Correctness), fixed in-run (fix commit 9af45cc5)
- Plan: plan-01-adr-session-and-bff-modules
- File: doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc:407

## What happened

ADR-0033 defined a trigger for moving the session/BFF modules to an independent release cadence: count releases in which only session or BFF code changed. The check was a git log filtered to the module directories. A path-filtered log shows the matching commits and hides commits elsewhere, such as an engine change in the same release, so it cannot show that only those modules changed. The fix compares every changed path between release tags (git diff --name-only) before a release counts toward the trigger.

## Candidate rule

To prove that only a given set of paths changed, compute the full changed-path set between the two refs and check that it is a subset of the allowed paths. A query filtered to those paths can show that something changed there, never that nothing changed elsewhere.

## Classification hint

Likely a global rule for any ADR, script or CI check that decides on "only X changed". Left to the orchestrator.
