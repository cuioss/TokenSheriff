envelope_version=1
sender_type=orchestrator
sender_id=consumer-seams-0-9-11
epic=client-framework-aspects
kind=finding
created=2026-12-06T22:42:51Z

# Candidate deliverables for PLAN-04 (refresh disposition and logout step): three small helpers

Source: API Sheriff reuse analysis, 2026-12-06 (API Sheriff `main` 4c7507cb, Token Sheriff `main` 6faf79a5),
filed by the `consumer-seams-0-9-11` epic, which does NOT stage these because `lifecycle`, `RotationResult`
and `logout` sit on PLAN-04's surface.

## Findings (all low priority, each a few lines in the consumer)

1. **Granted scopes as a set.** API Sheriff splits `RotationResult`'s granted-scope string on whitespace itself
   — read at API-Sheriff `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/refresh/TokenRefreshCoordinator.java`
   § `refreshedActiveScopes` (lines ~1121-1126). Proposal: a parsed `Set<String>` accessor on `RotationResult`.
2. **Live refresh token after a redemption.** API Sheriff derives which refresh token is still live after a
   redeemed-but-not-burned failure — read at the same file § `liveRefreshToken` (lines ~1050-1060).
   Proposal: `RefreshRedemption.liveToken(presented)` or an equivalent on the published disposition table
   (CLIENT-32), so the disposition and the surviving token come from one place.
3. **Logout `state` generation.** `EndSessionFlow` requires the caller to supply `state` while `FlowContext`
   generates login state itself; API Sheriff mints it with its own `SecureRandom` — read at API-Sheriff
   `api-sheriff/src/main/java/de/cuioss/sheriff/gateway/bff/logout/RpInitiatedLogout.java` § `newState`
   (lines ~365-370). Proposal: a state generator on `EndSessionFlow`, beside CLIENT-33's logout step.
