envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:18Z

# Candidate lesson: documentation behavior claims were written without checking the code's execution order

**Source**: plan-16-module-residuals. Q-Gate finding 1b7693 (code-review loop-back, doc/validation/architecture.adoc:36). pr-comment findings 40977c (AccessTokenCache Javadoc), 813352 (architecture.adoc:36, custom rules rerun on every hit), eef467 (maxStringLength claim), 23977d (badge baseline includes the current run), 02bfc7 (JFR runner requires JSON result format). All were fixed.

## What happened

This plan's documentation deliverables stated runtime behavior that the code does not have:
- A DPoP or custom-rule rejection was said to end the cache window, but those checks run after `AccessTokenCache.get` returns and do not evict the entry.
- `maxStringLength` was said to bound every JSON string, but the DSL-JSON converter skips unknown properties without applying it.
- The performance-scoring guide described a single trend baseline, but the badge is computed after archiving, so the current run is part of its baseline.
- The JFR guide allowed any `jmh.result.format`, but the converter only parses JSON.

The code-review step looped back once on the first claim. The two review bots then raised the other five against the same docs.

## Candidate rule

For a documentation-alignment deliverable, each behavioral sentence (what ends, what is bounded, what a baseline contains, which formats work) should be traced to the code path that implements it, including call order relative to the cache, archive, or converter, before it is written. The outline or task should list those claims to verify. This catches them in phase 5 instead of across code-review and two review-bot rounds.

## Components

- plan-marshall:phase-5-execute (documentation implementation tasks)
- pm-documents:ref-documentation
