---
name: run-benchmark-suite
description: Run full benchmark suite with ablation sweep, connection sweep, JFR profiling, and doc updates. Use this skill whenever the user wants to run benchmarks, performance tests, load tests, measure throughput or latency, profile with JFR, do a connection sweep, or update benchmark analysis documents — even if they don't use the exact term "benchmark suite".
user-invocable: true
---

# Benchmark Suite Runner

Repeatable benchmark execution workflow for all 6 endpoints: health, JWT, mock-jwt, direct-validation, ablation-baseline, ablation-header-only.

## Parameters

- `phase`: Which workflow to run. One of `sweep`, `connections`, `jfr`, `docs`, `all` (default: `all`)
- For `connections`: optional comma-separated list of connection counts (default: `50,100,150,200,250,300`)

## Working Directory

All benchmark commands run from `benchmarking/benchmark-integration-wrk/` relative to the project root.

The integration stack is one per machine: see `AGENTS.md`, _One Integration Stack per Machine_, before the first run.

## Workflow 1: Full Ablation Sweep (`phase=sweep`)

1. Navigate to `benchmarking/benchmark-integration-wrk/`
2. Run the full benchmark suite:
   ```bash
   ../../mvnw clean verify -Pbenchmark
   ```
   This runs all 6 endpoints at default connections (50) with fresh tokens per run.
3. Extract results:
   ```bash
   grep "Requests/sec" target/benchmark-results/wrk/*.txt
   ```
4. Analyze server logs — load `references/log-analysis-checklist.md` and follow the checklist against:
   - `target/benchmark-results/quarkus.log`
     (the benchmark passes that directory to the start script as `LOG_TARGET_DIR`; the script creates the log file there, writable for the container user)
   - `target/benchmark-results/keycloak-logs-*.txt`
   - `target/benchmark-results/wrk/*.txt` (for non-2xx errors)
5. Report results summary to the user.

## Error Handling

- If a benchmark run fails mid-sweep (container crash, OOM, non-2xx spike), stop the current workflow, report which iteration failed, and offer to re-run from that point.
- If containers are left running after an interrupted sweep, always clean up with the stop script before re-running.
- If `target/benchmark-results/` contains stale data from a previous run, warn the user before overwriting.

## Workflow 2: Connection Sweep (`phase=connections`)

1. Navigate to `benchmarking/benchmark-integration-wrk/`
2. Start containers:
   ```bash
   LOG_TARGET_DIR=target/benchmark-results bash ../../token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh
   ```
   `LOG_TARGET_DIR` puts the server log where the Maven-driven workflows put it and where the checklist reads it: `target/benchmark-results/quarkus.log` of this module. Without it the log is `target/quarkus.log` of the integration-test module.
3. Loop over connection counts (default: 50, 100, 150, 200, 250, 300):
   ```bash
   ../../mvnw verify -Pbenchmark -Dwrk.connections=$CONNS -Dskip.container.lifecycle=true
   cp -r target/benchmark-results/wrk target/benchmark-results/wrk-${CONNS}c
   ```
4. Stop containers:
   ```bash
   bash ../../token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/stop-integration-container.sh
   ```
5. Analyze logs for each connection count using `references/log-analysis-checklist.md`.
6. Build comparison table from results across all connection counts.
7. Report the comparison table to the user.

## Workflow 3: JFR Profiling (`phase=jfr`)

1. Navigate to `benchmarking/benchmark-integration-wrk/`
2. Run JFR profiling for JWT (default):
   ```bash
   ../../mvnw clean verify -Pbenchmark-jfr
   ```
3. Run JFR for other benchmarks. Supported values for `-Djfr.benchmark=`: `jwt` (default), `health`, `direct-validation`, `mock-jwt`, `ablation-baseline`, `ablation-header-only`.
   The run in step 2 stops its containers, and the image records once per container start (240s,
   always into `jwt-profile.jfr`). So give each benchmark a fresh container, and rename each recording
   after the containers have stopped:
   ```bash
   mv target/jfr-output/jwt-profile.jfr target/jfr-output/jwt.jfr
   IT=../../token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests
   for BENCH in direct-validation mock-jwt; do
     COMPOSE_OVERRIDE=docker-compose.jfr.yml bash $IT/scripts/start-integration-container.sh
     ../../mvnw verify -Pbenchmark-jfr -Djfr.benchmark=$BENCH -Dskip.container.lifecycle=true
     COMPOSE_OVERRIDE=docker-compose.jfr.yml bash $IT/scripts/stop-integration-container.sh
     cp $IT/target/jfr-output/jwt-profile.jfr target/jfr-output/$BENCH.jfr
     rm -f target/jfr-output/jwt-profile.jfr
   done
   ```
4. JFR output is at `target/jfr-output/`. Analyze each recording with:
   ```bash
   for f in target/jfr-output/*.jfr; do jfr print --events ExecutionSample,ObjectAllocationSample,GarbageCollection "$f"; done
   ```
5. Summarize hot methods, allocation sites, and GC activity.

## Workflow 4: Update Docs (`phase=docs`)

1. Read current benchmark results from `target/benchmark-results/`.
2. Update these analysis documents with fresh data:
   - Find the most recent `benchmarking/doc/Analysis-*-Integration.adoc` — connection sweep tables (throughput, avg latency, P99)
   - Find the most recent `benchmarking/doc/Analysis-*-Latency-Decomposition.adoc` — ablation decomposition table + six-layer decomposition
   - Find the most recent `benchmarking/doc/Analysis-*-JFR-Profiling.adoc` — JFR analysis (only if JFR data available)
3. Preserve existing document structure; only update data tables and numbers.

## Workflow 5: All (`phase=all`, default)

Execute workflows 1 through 4 sequentially. Stop and report if any workflow fails.

## Key Project Files

| File | Purpose |
|------|---------|
| `benchmarking/benchmark-integration-wrk/pom.xml` | Maven profiles: benchmark, benchmark-jfr, quick, stress, max, autoscale |
| `benchmarking/doc/Analysis-*-Integration.adoc` | Connection sweep data tables (find the most recent) |
| `benchmarking/doc/Analysis-*-Latency-Decomposition.adoc` | Ablation decomposition (find the most recent) |
| `benchmarking/doc/Analysis-*-JFR-Profiling.adoc` | JFR analysis (find the most recent) |
| `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/start-integration-container.sh` | Container lifecycle start (supports COMPOSE_OVERRIDE) |
| `token-sheriff-quarkus-parent/token-sheriff-quarkus-integration-tests/scripts/stop-integration-container.sh` | Container lifecycle stop (supports COMPOSE_OVERRIDE) |
