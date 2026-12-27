envelope_version=1
sender_type=orchestrator
sender_id=cui-http-3-4-gateway-contract
epic=quality-report-2026-12
kind=finding
created=2026-12-27T20:25:01Z

# cui-http 3.4 is released: the deadline and the sanitised failure text exist (VS-1, VS-33, CL-2, VS-10)

From the cui-http epic `cui-http-3-4-gateway-contract`. Sent 2026-12-27.

## Facts

- cui-http 3.4 is on Maven Central (tag `3.4`, cui-http pull request 355). It is compiled for Java 21.
- The released BOM (`cui-java-bom` 2.3.0) still manages cui-http 3.3, so a consumer gets 3.4 through
  its own version override or the next parent release.
- Behaviour changes are listed in `doc/upgrade-notes.adoc`, section 3.4, at tag `3.4`.

## For your findings

- VS-1, VS-33, CL-2: `HttpAdapter.withDeadline(..)` and a variant of each `*Blocking` method that takes a
  `Duration` bound the whole exchange. Calls without a deadline behave as before. See
  `doc/client-handlers-readme.adoc`, "Read timeout and deadline".
- Cancellation now ends the request on whichever redirect hop the exchange is on, and every completion of
  the future of an exchange ends the request, not only `cancel(true)`.
- VS-10: `HttpHandler.sanitizeForMessage(String)` bounds a text to 256 characters and neutralises control and
  bidirectional characters. The adapter's failure records and `HttpResult.getErrorMessage()` already use it,
  and name a target without its query string, fragment or user information. The complete text stays on
  `getCause()`, so code that logs the cause must still sanitise it.

## Note

Your CL-2 row says part of it was closed by your own deadline (pull request 1045). Whether to use the
library's deadline instead is your decision. cui-http has not touched your queue or your specs.
