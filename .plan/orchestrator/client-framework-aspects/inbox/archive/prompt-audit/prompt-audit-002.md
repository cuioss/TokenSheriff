envelope_version=1
sender_type=plan
sender_id=prompt-audit
epic=client-framework-aspects
kind=finding
created=2026-12-22T11:48:49Z

## The start script prefers a leftover :jfr image for every later start

Source: ad-hoc prompt-audit session of 2026-12-22 (not a plan). Audit fixes landed as PR #1020 (c26c8d85); this item was not part of it.

`start-integration-container.sh` picks `token-sheriff-integration-tests:jfr` over `:distroless` whenever the former exists. After one JFR profiling run, a later manual start, benchmark run or integration-test run starts the JFR image. Observed locally: a plain start after a JFR build ran the JFR app and crash-looped (see the write-access finding).

Suggested fix: choose the JFR image only when the caller asks for it (`COMPOSE_OVERRIDE=docker-compose.jfr.yml` or `DOCKER_IMAGE_TAG=jfr`).
