envelope_version=1
sender_type=plan
sender_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:24:02Z

# Candidate lesson: a manage-findings call failed because its staged input file was written without being read first

**Source:** plan sanitiser-hardening-and-json-escaping, script-failure cluster on notation `plan-marshall:manage-findings:manage-findings` (from `manage-logging signal-scan`, class script_failure).

**What happened:** A manage-findings call failed in a cluster attributed to a read-before-Write failure: the Write that stages the script's input file is refused when the target file already exists and has not been read in the session. The exact call and staging path were not re-derived for this message. The orchestrator should confirm them from the plan's script-execution log before classifying.

**Observation:** The stage-with-Write-then-pass-a-file pattern (used for finding bodies, lesson bodies, and inbox payloads) breaks when a fixed staging filename is reused within one session. The second Write overwrites an existing file, which the harness refuses unless the file was read first. The script then gets either the stale content or nothing.

**Candidate corrective action (for the orchestrator to classify):** Workflows that stage files for manage-* scripts should either use a unique staging filename for each call (for example one with the id or a sequence number in it) or Read an existing staging file before rewriting it. Scripts that read a staged file could also report the file's mtime or a content hash so stale input is visible.
