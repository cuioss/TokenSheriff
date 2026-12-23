# WS-07: Cleanup around the session module and the integration containers

epic: client-framework-aspects

## Charter

What is left over after the session module shipped, plus the integration-container defects found on the way. It runs
beside the BFF workstream and closes when its one plan has landed.

## Scope

- In scope: the session module's documentation, its small defects, the integration-container start script.
- Out of scope: the BFF extension, its tests and the integrator's guide (WS-04).

## Plans

| Plan | Status | Notes |
|------|--------|-------|
| PLAN-20-session-and-script-cleanup | shipped (#1030) | module docs, start script, `max_age=0`, `GONE` after a step-up |

## Sequencing and Surface Notes

- Runs beside PLAN-08; PLAN-10 depends on it.
