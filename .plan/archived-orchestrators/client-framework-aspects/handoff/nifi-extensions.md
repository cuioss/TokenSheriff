# Token Sheriff 0.9.11 for nifi-extensions

> **Draft, not sent.** To: `cuioss/nifi-extensions`; it has no epic for this, so the operator chooses the place (an issue, or the text of the version update). Send it when 0.9.11 is on
> Maven Central, and check the release number first. Written on 2026-12-27. nifi-extensions was read on that day: Token Sheriff 0.9.10, `cui-http` 3.4.

**NiFi can take this release.** `token-sheriff-validation` is Java 21 bytecode, and the `cui-http` 3.4 you set is too. Do not go back to `cui-http` 3.3, which needs Java 25.
A snapshot of 0.9.11 validated tokens on Java 21.0.5, the JVM of the image `apache/nifi:2.0.0`, with keys fetched through `cui-http` 3.4. It did not run inside NiFi.

- **ID tokens as access tokens.** A processor that takes access tokens only needs one thing: `expected-audience` with its own identifier and not the client id.
- **Newly refused, whatever is configured** (`TOKEN_TYPE_MISMATCH`, `TokenSheriff-143`): a token typed `logout+jwt`, `dpop+jwt`, `secevent+jwt` or `token-introspection+jwt`, or
  carrying the back-channel logout event.
- **Newly refused when an issuer is built** (`IllegalArgumentException` naming issuer and setting): an `expectedTokenType` of another kind, with a media type parameter or with whitespace within
  it; a `null` element in a list, also of a disabled issuer. `IssuerConfigurationParser` maps your settings, so its error text should carry the message.
- **Optional new settings** on `IssuerConfig`, worth a processor property: `accessTokenRequiredClaims` (`scope` fits Keycloak) and
  `expectedTokenType=at+jwt` where the provider types its access tokens. None changes anything while it is unset. Do not use `expectedAccessTokenAudience`: it is for an
  issuer that serves logins too, and alone it fails the build. `expectedAudience` is the setting for one kind of token.
- New event type: `ACCESS_TOKEN_REQUIRED_CLAIM_MISSING`. A mapping over all event types, as for metrics, has one more.
- The `Set` methods of the builder copy their argument: changing the set afterwards no longer changes the configuration.
