envelope_version=1
sender_type=plan
sender_id=renumber-client-requirements
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-07T13:43:33Z

component=token-sheriff-validation
category=bug
created=2026-12-07

# Normative requirement text cited a renumbered id and asserted the wrong obligation

Source: Q-Gate finding f60438 (phase 6-finalize, functional-review, rule `false_self_report`, severity error, resolution taken_into_account). Plan renumber-client-requirements (PLAN-14), PR #975.

## What happened

The CLIENT-13 normative text at `doc/client/requirements.adoc:258` reads "Logout MUST also revoke the tokens it holds (xref:#CLIENT-17[])". The cited requirement is meant to be the token lifecycle / revocation requirement. After the remap, CLIENT-17 is insufficient_scope challenge parsing. The normative MUST statement therefore pointed readers at an unrelated requirement. The plan's own report described the remap as complete, which is why the finding is classified as a false self-report. This is the same defect site as finding 883e64, seen from the normative-text side.

## Candidate rule

A renumbering plan should not report "all citations remapped" based only on the integrity guard passing. Before making that claim, check the citations inside normative (MUST/SHOULD) sentences against the old-to-new map. A wrong id in normative text changes what the requirement obliges, not only where a link points.
