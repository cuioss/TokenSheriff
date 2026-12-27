envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:16Z

# Code review finding: the source-key example invited a caller-controlled key

Component: token-sheriff-client, pending-authorization store (Q-Gate 3abb5b, 6-finalize)

## What happened

The `PendingAuthorizationStore` Javadoc example for the source key could be read as allowing a key the caller can vary at will, which disables the per-source bound. The follow-up wording named the client address, and the security audit then showed that an IPv6 host can rotate within its /64 (finding 79a8d2, fixed in c6e76eff: the IPv6 key is the /64 prefix).

## Worth keeping

Guidance for any per-source limit has to say what the client cannot vary, including the IPv6 prefix case.
