envelope_version=1
sender_type=plan
sender_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:23:54Z

# Candidate lesson: plan documents must write invisible-character escapes as visible text, never as the raw characters

**Source:** plan sanitiser-hardening-and-json-escaping, phase 3-outline, Q-Gate finding 446ac6 (request_alignment, taken_into_account).

**What happened:** In deliverable 1 of the solution outline (the change description for `ErrorTextSanitizerFormatCharacterTest` and a success-criterion bullet), the expected escaped forms of U+200B and U+FEFF were written as the raw invisible characters inside backticks. The intended text was the six-character escapes backslash-u200b and backslash-ufeff. The criterion was unreadable, and as written it asked for the very raw characters the test exists to prove are absent. The third value (backslash-ud800) was correct. The fix rewrote both values as visible literal text.

**Second-order note:** In Java source, an expected escape string needs a doubled backslash (or a code-point constant), because the compiler translates backslash-u sequences in string literals. A single backslash would put the raw character back into the assertion.

**Candidate corrective action (for the orchestrator to classify):** When an outline, task, or success criterion names an invisible, format, or control character, write it as a visible escape or code point (U+200B, backslash-u200b) and never as the character itself. Consider a lint that flags Unicode Cf/Zs/Cc characters inside plan documents.
