envelope_version=1
sender_type=plan
sender_id=step-up-binding-backchannel-selector
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-09T23:22:38Z

# Candidate lesson: IT teardown skipped the second ephemeral Keycloak client when the first deletion threw

Source signal: automated review, review-bot finding remediated in-run (`pr-comment`, resolution `fixed`), finding hash `fcedd4`.

## Finding

PR #986, CodeRabbit inline comment (Minor, Functional Correctness) on `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/src/test/java/de/cuioss/sheriff/token/integration/client/BackChannelLogoutSpecIT.java:117`, reviewed commit 4e545990:

> If the SID-client deletion throws, teardown skips the SUB-client deletion. The `finally` block closes only the Java resources, so the SUB client remains in a shared stack without a deletion attempt. Run each deletion independently and preserve cleanup failures.

Fixed by TASK-15 (commit 5e2876fb): both deletions now run independently and every cleanup failure is kept.

## Slipped-then-caught context

The plan's own reviews flagged this BEFORE the PR and did not block on it:
- functional-review 19:49:37Z, advisory residual at D6.R1: "a failing delete of the first client skips the second".
- code-review 20:00:20Z, advisory at BackChannelLogoutSpecIT.java:115-121: "A failed first client deletion skips the second".

Both reviews rated it advisory, so the PR went out with it. The review bot then raised it and it cost a fix loop (6-finalize -> 5-execute -> 6-finalize, plus two more review rounds).

## Candidate corrective rule

- IT teardown that removes several shared-stack resources (Keycloak clients, realms, users) must attempt EVERY removal independently, each in its own try or collected-failure block, and rethrow the combined failures at the end. A sequential chain in which one throw skips the rest is a defect.
- When a phase-6 internal review flags a resource-leak-on-failure-path advisory in IT fixtures that run against a shared container stack, fix it before the PR. Treat it as blocking-equivalent, because external review bots reliably flag this class.

Classification (global or epic) is left to the orchestrator.
