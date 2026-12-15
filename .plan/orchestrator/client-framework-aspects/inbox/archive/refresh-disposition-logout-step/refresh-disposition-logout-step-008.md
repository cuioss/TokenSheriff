envelope_version=1
sender_type=plan
sender_id=refresh-disposition-logout-step
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-15T02:04:41Z

# Candidate lesson: List.of(...).contains(null) NPE in holdsNewerGrant

- Source: Q-Gate finding 52ec61, phase 6-finalize, functional-review, severity error
- Resolution: taken_into_account (functional review closed at 13b1822d with no blocking finding)

## Observation

TokenLifecycleManager.holdsNewerGrant called ownRefreshTokens.contains(...) on a List.of list. A newer grant with a null refresh token made contains(null) throw NullPointerException during a fail-closed clear. main spared that bundle; the regression was introduced by c410229d in this plan.

## Possible rule

Immutable collections from List.of / Set.of throw on contains(null). When a lookup key can be null (stored bundles without a refresh token), guard the null before calling contains, and add a regression test with a bundle that has no refresh token. Classification is left to the orchestrator.
