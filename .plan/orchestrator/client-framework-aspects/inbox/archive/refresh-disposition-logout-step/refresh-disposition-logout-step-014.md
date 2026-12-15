envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:56Z

# Candidate lesson: spec promised unconditional remote revocation on logout

- Source: review-bot finding 480c80 (coderabbitai, PR #997 inline, doc/client/specification/step-up-and-logout.adoc:245)
- Resolution: fixed (commit 18bb65c3)

## Observation

The spec paragraph said logout cannot complete while tokens remain live, but LogoutStep still redirects when revocation fails and sends no revocation request when the provider has no revocation_endpoint. The fix states local removal as unconditional and remote revocation as best effort.

## Possible rule

When adding a step that implements a spec section, re-read the existing guarantee paragraphs in that section against the step's failure paths. Classification is left to the orchestrator.
