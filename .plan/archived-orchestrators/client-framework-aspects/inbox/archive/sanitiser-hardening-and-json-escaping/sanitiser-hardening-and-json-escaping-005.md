envelope_version=1
sender_type=plan
sender_id=sanitiser-hardening-and-json-escaping
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:23:56Z

# Candidate lesson: truncating at a surrogate boundary must back off only when a valid surrogate pair crosses the cut

**Source:** plan sanitiser-hardening-and-json-escaping, PR #982 automated review. Findings fac751 (sourcery) and 9622fa (coderabbit) reported the same defect. Both were fixed in-run by TASK-12, commit cc6571be.

**Defect:** `ErrorTextSanitizer.cut` removed any trailing high surrogate from the kept prefix, even when the next code unit was not a low surrogate. An unpaired high surrogate at the truncation boundary was therefore dropped instead of being kept and escaped. Example: input units ['a', U+D800, 'b'] with maxLength=2 and marker "..." returned "a..." where "a" + backslash-uD800 + "..." was documented. The same loss affected a cause message with an unpaired high surrogate at unit 256. The bug slipped past the plan's own tests because those covered only the split-valid-pair case.

**Fix:** `cut` now backs off only when the kept high surrogate is followed by a low surrogate. Otherwise the high surrogate is kept so `isUnsafeAt` escapes it. A regression test for the unpaired case sits beside the split-pair test.

**Candidate corrective action (for the orchestrator to classify):** Boundary-safe truncation of UTF-16 text needs two test cases at the cut, not one: a valid pair that straddles the cut (back off) and an unpaired high surrogate at the cut (keep and escape). Possible home: Java string-handling or test-design standards. Both review bots caught this independently, which suggests the plan's test design should have caught it first.
