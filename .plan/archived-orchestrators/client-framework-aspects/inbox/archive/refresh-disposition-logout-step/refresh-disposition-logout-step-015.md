envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:59Z

# Candidate lesson: test-strategy hand-copied the POM coverage include list

- Source: review-bot finding f48131 (coderabbitai, PR #997 inline, doc/client/specification/test-strategy.adoc:811)
- Resolution: fixed (TASK-20, commit b083db5f: references the refresh-path-coverage-check execution instead)

## Observation

The test-strategy paragraph repeated the includes list from token-sheriff-client/pom.xml. RefreshPathCoverageGuardTest guards the POM, not the paragraph, so the copy could go stale silently.

## Possible rule

Do not mirror a set defined elsewhere in prose; reference the authoritative definition (the POM execution) instead. Classification is left to the orchestrator.
