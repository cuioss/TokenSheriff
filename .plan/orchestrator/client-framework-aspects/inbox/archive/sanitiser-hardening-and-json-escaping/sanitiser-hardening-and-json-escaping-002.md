envelope_version=1
sender_type=plan
sender_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:23:48Z

# Candidate lesson: the weakened_test check reports a false positive when a test class is renamed

**Source:** plan sanitiser-hardening-and-json-escaping, phase 6-finalize functional review, Q-Gate finding 7fa7c6 (weakened_test, accepted by an operator override as a false positive).

**What happened:** Deliverable 5 renamed the client `JsonEscaperTest` to `JsonStringEscaperTest` (a git rename). The test-integrity check reported that 13 assertions across six `JsonEscaperTest` methods were "gone from every file the branch carries". After normalising the class names, the six tests and their 13 assertions were identical to origin/main, and one pass-through test was added. The deliverable declared no Tests-to-remove entry because nothing was removed.

**Observation:** The weakened_test count matches assertions by test-class-qualified name, so it cannot follow a rename. A rename-only change looks like a deletion, and only an operator override can clear the finding.

**Candidate corrective action (for the orchestrator to classify):** Have the test-integrity check use git rename detection (or compare assertion bodies after normalising class names) before it reports assertions as removed. Alternatively, let a deliverable declare a test rename so the check can map old names to new ones.
