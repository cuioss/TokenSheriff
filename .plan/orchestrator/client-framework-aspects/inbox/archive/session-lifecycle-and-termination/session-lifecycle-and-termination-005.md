envelope_version=1
sender_type=plan
sender_id=session-lifecycle-and-termination
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-20T22:06:32Z

component=plan-marshall:phase-5-execute
category=anti-pattern
title=A refactor can silently empty a coverage gate, and nothing fails when a gate include matches no class

## What happened

During the session plan a refactor moved logic out of the classes the module's JaCoCo coverage gate named, so the gate matched nothing and passed. It was found by a later review and fixed in f4d25429. The review also added `SessionLogout` and its nested classes to the gate, and placed `SessionRefreshCoordinator` in the binding slice. Open advisory from the code review: nothing guards against an include that matches no class, so the same thing can happen again. Related doc drift: `doc/developer/test-impl-mapping.adoc` listed five gated classes while the pom gated eight.

## Corrective action

When a change moves or splits a class, check the pom's coverage includes and the documents that list them in the same commit. Add a guard that fails when a configured include matches no class (a build rule or a test that reads the JaCoCo XML), so an emptied gate cannot read as green.
