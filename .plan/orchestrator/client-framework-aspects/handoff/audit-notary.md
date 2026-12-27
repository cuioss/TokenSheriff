# Token Sheriff 0.9.11 for Audit Notary

> **Draft, not sent.** To: Audit Notary; it has no epic for this, so the operator chooses the place. Send it when 0.9.11 is on Maven Central, and check
> the release number first. Written on 2026-12-27 from `epic.md`, "Consumer hand-off notes". Audit Notary was read at `13aaea5` (Token Sheriff 0.9.10, Java 25).

The layer your ADR-0004 designs against is released: `token-sheriff-session` (SESSION-1 to 10) and `token-sheriff-bff-quarkus` (BFF-1 to 12).
The integrator's guide is `doc/bff/integrator-guide.adoc`.

## What it replaces

| Audit Notary | Token Sheriff |
|---|---|
| `security/LoginTransactions` | `PendingAuthorizationStore` (CLIENT-37), used by the extension |
| `security/SessionStore`, `UserSession`, `SessionJanitor` | the session module; the extension also ends expired sessions |
| `security/LoginService`, `web/AuthResource`, `web/Cookies` | the endpoints and cookies of the extension |
| `web/RequestGate` | the extension's anti-CSRF check and `SecurityIdentity`. It also ends the fault that a refused request renews the session (SESSION-2) |
| `web/SessionResource` | a `SessionViewContributor` for rights, pseudonym and first-login flag; the polled view no longer renews the session |

It adds refresh, back-channel logout, session bounds and step-up. `RightsMapper`, the address rules (`ReturnAddressPolicy`) and the event stream stay yours; close the stream on
the session-ended event (`SessionEndedListener`).

## Read before you raise the version

- **`TokenStore.store` returns the bundle it replaced;** an own `TokenStore` does not compile unchanged.
- **An unfit signing key stops the start** (`PrivateKeyJwtAuth`): wrong algorithm for the key, RSA below 2048 bits.
- **DPoP and `private_key_jwt` are opt-in** in the extension.
- `cui-http` 3.4 comes with it: a provider endpoint with a `;` in its URL path is refused, which 3.3 admitted.
- Newly refused tokens: another kind by `typ`, and logout tokens outside `LogoutTokenValidator` (`TOKEN_TYPE_MISMATCH`, `TokenSheriff-143`).

## Configuration when the extension is on

- **Only logins, no bearer tokens:** `audience-validation-disabled=true` without an audience list starts. Read the user from Quarkus' `SecurityIdentity`. An injected `Principal`
  or `JsonWebToken` is the bearer token's, not the user's, and it stops the start.
- **Logins and bearer tokens of the same issuer** (the MCP server, for example): put the API's identifier in `expected-access-token-audience`, never the client id, and let the
  provider put it into the access tokens. `expected-id-token-audience` is then the client id by default.
- The start fails when nothing tells an access token from an ID token and an endpoint requires no scope. The message names the endpoint and the ways out;
  `shared-token-audience-allowed=true` accepts it and is logged at every start (`TokenSheriffBff-112`, `-113`).
- Further settings per issuer: `access-token-required-claims` (`scope` fits Keycloak), `expected-token-type` (access tokens only).

## Your documents

ADR-0004 and the concept name CLIENT-26, -27 and -29; they are CLIENT-30, -18 and -19 now. "Former identifiers" in `doc/client/requirements.adoc` has the full table. BFF ids run to 12.

The local MCP gateway needs a public client (`none`), a loopback redirect and possibly the device grant. Token Sheriff has none of them; they wait for your spike. PKCE, DPoP with
refresh binding, `iss` validation and `resource` (CLIENT-36) are there.
