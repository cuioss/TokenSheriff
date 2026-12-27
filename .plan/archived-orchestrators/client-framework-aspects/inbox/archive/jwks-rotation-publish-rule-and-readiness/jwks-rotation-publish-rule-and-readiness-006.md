envelope_version=1
sender_type=plan
sender_id=jwks-rotation-publish-rule-and-readiness
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-08T07:08:38Z

component=plan-marshall:phase-6-finalize
category=improvement

# Finalize step docs are split between standards/ and workflow/, so a hand-written dispatch notation guesses the wrong directory

Finalize step docs that are dispatched as a `workflow` live in two different directories of `phase-6-finalize`. `pre-push-quality-gate.md` is under `standards/`, and `sonar-roundtrip.md` is under `workflow/`. An orchestrator that composes the dispatch notation by hand guessed `standards/` for sonar-roundtrip, and the dispatch named a path that does not exist.

## What happened

In plan jwks-rotation-publish-rule-and-readiness (PR #978), a sonar-roundtrip dispatch named `plan-marshall:phase-6-finalize/standards/sonar-roundtrip.md` instead of `.../workflow/sonar-roundtrip.md`. Checked here with `extension_api resolve-workflow` against the installed 0.1.2257 copy:

- `phase-6-finalize/standards/sonar-roundtrip.md`: `workflow_not_found`.
- `phase-6-finalize/standards/pre-push-quality-gate.md`: resolves. The work log at 2026-12-07T17:49:16Z shows this notation dispatched successfully.

There is a side observation from the same check. On the not-found branch, `installed_probes` reports `.../plugins/cache/plan-marshall/plan-marshall/skills/phase-6-finalize/...` with no version segment, while the success branch reports `.../plan-marshall/0.1.2257/skills/...`. The probe list on a miss therefore names a path that is never a real install location.

## Rule

- The dispatch notation for a finalize step should come from the step's own declaration (the manifest or step registry), never be composed by hand. Alternatively, keep every dispatchable finalize step doc in one directory.
- On a miss, `resolve-workflow` should report the versioned install path it actually probed.

## Context

- Component: `plan-marshall:phase-6-finalize` (doc layout and step dispatch notation). Side observation for `plan-marshall:extension-api` (`resolve-workflow` miss-branch probe path).
- Source: the orchestrator's account, item 5 of its candidate list (dispatch slip), checked here with `resolve-workflow` on both notations.
