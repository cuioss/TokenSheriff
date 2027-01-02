# WS-05: Build, benchmarks, repository and release

epic: quality-report-2026-12

> Charter document for one workstream — a coherent slice of the epic with its own goal
> and surface. Lives at `workstreams/WS-05-build-benchmark-repo.md` and is tracked in the
> `workstreams[]` field of the epic header, `status.json`. See
> `persona-plan-orchestrator/standards/orchestration-model.md` for the tier contract.

## Charter

Owns the benchmarking modules, the coverage and architecture guards of the build, the repository documents and the release path. Its findings are BT-* and the security and document findings of the build and of the workflows. It closes when every such finding has landed or is shown closed.

## Scope

- In scope: `benchmarking/`, the guards in the module POMs, `.github/`, the repository documents (`README.md`, `AGENTS.md`, `doc/developer/`).
- Out of scope: The shared workflows in `cuioss-organization`. `release.current-version` and `release.next-version` in `.github/project.yml`.

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-03-build-benchmark-release | staged | Benchmarks, coverage guards and the release path |
| PLAN-12-test-stack-and-guides | shipped | Test stack that fails cleanly, and the guides left out of PLAN-07 |
| PLAN-14-rest-api-dependency | running | An application without a REST stack, and the unstable login test |
| PLAN-15-dependabot-pull-requests | shipped | Land the open Dependabot pull requests, `dsl-json` 2.2.0 first |

## Sequencing and Surface Notes

- PLAN-12 holds the rest of WS-04, whose charter is archived.
- PLAN-03: `SECURITY.md` is a new file in the repository root; the surface reader cannot resolve it, so it takes no part in the overlap check.
