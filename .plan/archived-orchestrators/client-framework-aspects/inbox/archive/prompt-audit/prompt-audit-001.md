envelope_version=1
sender_type=plan
sender_id=prompt-audit
epic=client-framework-aspects
kind=finding
created=2026-12-22T11:48:49Z

## Integration containers cannot write their logs or JFR recordings into target/

Source: ad-hoc prompt-audit session of 2026-12-22 (not a plan). Audit fixes landed as PR #1020 (c26c8d85); this item was not part of it.

Observed locally (host uid 1000):
- The JFR app (`Dockerfile.native.jfr`, `USER 1001`) restarts in a loop with `DCmdException: Could not start recording, not able to write to file /tmp/jfr-output/jwt-profile.jfr`, so `./mvnw clean verify -Pbenchmark-jfr` fails after 30 s.
- The distroless app (uid 65532) writes no `target/quarkus.log`.
- With `chmod o+w` on `target/` (log) or 777 on `target/jfr-output` (JFR), both work.

`token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh` runs `chmod a+rwx` for the retry-probe directory only; it creates `target/jfr-output` with a plain `mkdir -p`.

Not checked: whether CI is affected.

Suggested fix: give both directories the same write access the retry-probe directory gets.
