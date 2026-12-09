envelope_version=1
sender_type=plan
sender_id=plan-01-adr-session-and-bff-modules
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T13:47:10Z

# Candidate lesson: browser-header check would have rejected authenticated back-channel logout

- Source: CodeRabbit inline finding bfe88e on PR #983 (Major, Security & Privacy), fixed in-run (fix commit 9af45cc5)
- Plan: plan-01-adr-session-and-bff-modules
- File: doc/adr/0033-Session_and_BFF_layers_above_the_confidential-client_engine.adoc:295

## What happened

ADR-0033 Q8 applied the mandatory Origin / Sec-Fetch-Site check to logout. An OpenID Connect back-channel logout POST comes server-to-server from the provider and carries neither header, so the check would have rejected it before the planned receiver could end the sessions. The fix limits the browser-header check to browser-initiated logout and sends back-channel logout to a separate receiver that validates the signed logout token.

## Candidate rule

Keep browser-initiated and server-to-server endpoints apart in the spec. A guard built on browser headers only applies to requests a browser sends. A server-to-server channel needs its own receiver with its own authentication, such as a signed logout token.

## Classification hint

Same root cause as the form_post callback candidate from this plan: a blanket guard checked only against the attack it blocks, not against the legitimate flows it must allow. The orchestrator may merge the two.
