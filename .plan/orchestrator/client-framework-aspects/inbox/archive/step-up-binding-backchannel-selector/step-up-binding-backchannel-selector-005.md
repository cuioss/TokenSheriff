envelope_version=1
sender_type=plan
sender_id=step-up-binding-backchannel-selector
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T23:22:48Z

# Candidate lesson: IT fixture created a Keycloak client but leaked it when post-create verification threw

Source signal: automated review, review-bot finding remediated in-run (`pr-comment`, resolution `fixed`), finding hash `1c1f2b`.

## Finding

PR #986, CodeRabbit inline comment (Minor, Functional Correctness) on `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/KeycloakAdminSupport.java:167`, reviewed commit 4e545990:

> After POST returns 201, either read-back request can fail. The attribute check can also throw. The client then exists, but `BackChannelLogoutSpecIT` never sets its `sidClientCreated` or `subClientCreated` flag because this method did not return. Teardown therefore skips that client. Roll back the created client when verification fails, or register cleanup ownership immediately after creation.

Fixed by TASK-15 (commit 5e2876fb): the helper deletes the created client when a post-create check fails and keeps the original failure.

## Slipped-then-caught context

The plan's own reviews flagged this before the PR and did not block on it:
- functional-review 19:49:37Z, advisory residual at D6.R1: "a client whose creation succeeds but whose read-back throws is not flagged for deletion".
- code-review 20:00:20Z, advisory at BackChannelLogoutSpecIT.java:105-110: "Ephemeral client leaks when creation verification fails".

## Candidate corrective rule

A fixture helper that creates an external resource and then verifies it must take cleanup ownership AT THE MOMENT the create succeeds, not when the helper returns. Two ways to do this:
- roll back inside the helper when any later step throws, or
- register the resource with the teardown tracker before the verification steps run.

A "created" flag set by the caller after a successful return leaves a leak window. This pattern recurs in Keycloak admin helpers for this epic's ITs.

This record shares its root cause with the sibling candidate about teardown skipping the second client deletion (finding `fcedd4`). The orchestrator may merge the two.

Classification (global or epic) is left to the orchestrator.
