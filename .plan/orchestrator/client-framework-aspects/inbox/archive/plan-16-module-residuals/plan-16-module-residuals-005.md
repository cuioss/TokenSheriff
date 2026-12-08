envelope_version=1
sender_type=plan
sender_id=plan-16-module-residuals
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T21:34:21Z

# Candidate lesson: the new requirement-id integrity checks were tested only through predicates, not through the corpus scan

**Source**: plan-16-module-residuals, review-bot findings fixed by TASK-10: 4f148e (SVG sweep integration untested), 107e91 (bare comma items after a range escape the sweep), 9c729c and the CodeRabbit duplicate (wrapped shorthands escape detection), 0f3ad4 (local xrefs not checked against their own document), 4165ea (xref fragment spelling normalized by `toId`).

## What happened

Deliverable 6 added the xref, SVG-range, shorthand and root-fallback checks to RequirementIdIntegrityTest / RequirementIdSources. Each check had a predicate test on synthetic strings. The review bots found five gaps where the real collection path or real corpus formats bypass the predicate:
- SVG files were not sent through `parseReferences`.
- The `CLIENT-1..11,14` list form exists in a diagram today but was not handled.
- A shorthand wrapped across lines was missed.
- `xref:#ID[]` without a document target was ignored.
- `COMMONS-01` matched the `COMMONS-1` anchor.

## Candidate rule

A repository-sweep integrity test needs at least one test per check that runs a temporary file through the same collection entry point the sweep uses, not just the predicate. Before writing the parser, inventory the reference syntaxes already present in the corpus (list ranges, local xrefs, wrapped lines, zero-padded ids). Where the check compares identifiers, it should compare exact spellings and normalize to numbers only for ordering.

## Components

- Project: token-sheriff-validation architecture tests (RequirementIdIntegrityTest, RequirementIdSources)
- plan-marshall:persona-module-tester
