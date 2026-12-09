envelope_version=1
sender_type=plan
sender_id=plan-01-adr-session-and-bff-modules
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:47:02Z

# Candidate lesson: browser-origin check would have rejected the default form_post login callback

- Source: CodeRabbit inline finding b11a53 on PR #983 (Major, Functional Correctness), fixed in-run (fix commit 9af45cc5)
- Plan: plan-01-adr-session-and-bff-modules
- File: doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc:292

## What happened

ADR-0033 Q8 required an Origin / Sec-Fetch-Site check on every state-changing request to the BFF. The engine defaults to the form_post response mode, so the identity provider delivers the authorization callback as a cross-site POST that cannot pass that check. As written, the rule would have broken the default login flow. The fix names the callback as the one exception, protected instead by the session-bound state check of CLIENT-5.

## Candidate rule

When specifying a blanket request guard (CSRF, Origin, Sec-Fetch-Site), list every legitimate cross-site entry point the protocol creates (form_post callback, back-channel logout, and similar) and name the protocol-specific protection that replaces the guard on each. Check the guard's predicate against the scenarios it must let through, not only those it must block.

## Classification hint

Epic-relevant for the session/BFF plans of client-framework-aspects. Relates to the next candidate (back-channel logout), which has the same root cause. Left to the orchestrator.
