envelope_version=1
sender_type=plan
sender_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:23:59Z

# Candidate lesson: architecture search was called with an invalid --path flag

**Source:** plan sanitiser-hardening-and-json-escaping, script-failure cluster on notation `plan-marshall:manage-architecture:architecture` (from `manage-logging signal-scan`, class script_failure).

**What happened:** An agent invoked `architecture search` with a `--path` flag, which the verb does not declare. argparse rejected the call. In the documented surface, matching on a path is `architecture find --pattern P` and matching on file content is `architecture search --content --pattern P`. A path-scoped lookup is `architecture which-module --path P` or `architecture files --module X`.

**Observation:** This is the invented-flag recurrence shape: a plausible flag carried over from a neighbouring verb (`which-module --path`) onto a verb that does not accept it.

**Candidate corrective action (for the orchestrator to classify):** Possibly already covered by the existing "never invent script subcommands" rule and the ARGUMENT_NAMING checks. If so, this is a recurrence data point rather than a new lesson. Otherwise, consider having `architecture search` reject `--path` with a hint that names `find --pattern` / `which-module --path`, instead of a bare argparse rejection.
