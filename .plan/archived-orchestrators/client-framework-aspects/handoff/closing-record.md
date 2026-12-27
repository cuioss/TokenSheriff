# Closing record of `client-framework-aspects`

> **Draft.** At the close, append it to `history.md`, fill in the two blocks of `resume-summary` verbatim and the date, and check the leads against `epic.md` once more.

## Epic closed on <date>

**Pursued:** the Vision in `epic.md`: Token Sheriff supplies the session layer and the backend-for-frontend, so that no consumer builds a protocol or session rule itself.

**Terminal queue state (`resume-summary`):** <`summary`> <`ordered_queue`>

### Outcome: 26 plans shipped, none closed unshipped, none parked

| Part | Plans | Pull requests |
|---|---|---|
| Decision (ADR-0033), documents and requirement ids | 01, 12, 13, 14, 15 | #983, #952, #956, #975, #954 |
| A: engine seams (CLIENT-34 to CLIENT-39) | 02, 03, 04, 11 | #986, #995, #997, #987 |
| Seams for API Sheriff | 16, 17, 18, 19 | #977, #978, #980, #982 |
| B: `token-sheriff-session` (SESSION-1 to SESSION-10) | 05, 06, 07, 20 | #998, #1009, #1022, #1030 |
| C: `token-sheriff-bff-quarkus` (BFF-1 to BFF-12) | 08, 09, 10 | #1033, #1040, #1042 |
| Open findings | 21 | #1045, #1053, #1055 |
| ID token taken as access token (SA-1) and leftovers | 22, 23, 24, 25, 26 | #1069, #1073, #1074, #1078, #1087 |

Each plan has its analysis in `landings/`.

### The three criteria of "Done"

1. **Released: open.** All parts are in `main`, not in a release. By the operator's order of 2026-12-26, 0.9.11 is cut after this epic is archived.
2. **A hand-off note per consumer: met** as drafts in `handoff/`; they go out with the release number.
3. **The client documents name the BFF layer as ADR-0033 decides: met** (searched on 2026-12-27).

### Decision record

`## Decisions` in `epic.md`, complete since the start of the epic; earlier wordings in the generations 1 to 4 in this file. ADR-0033 and ADR-0035 hold what lasts.

### Carried forward as leads

- **Until the release:** send the three consumer notes; check that the released validation artifact is class version 65.
- **To `quality-report-2026-12`:** ten open items (operator, 2026-12-27), sent to its inbox; the text is in `handoff/quality-report-2026-12.md`.
- **ADR-0031:** a merged scope set over 64 on an interface default method fails at the request, not at the deployment. Accepted by the operator.
- **Web adapter of plan-marshall-mcp (L-2):** a possible third consumer of the BFF layer. Trigger: L-2 leaves "later".
- **Native public client for Audit Notary's MCP gateway:** parked until its spike.
- **Splitting the repository (ADR-0033, question 12):** check the triggers at every release and at 1.0.

### Why it closes now

Every staged plan has shipped, the queue and the inbox are empty, and no finding of this epic of severity medium or higher is open. What the last check found besides went to `quality-report-2026-12`. The operator starts the plans of `quality-report-2026-12` only after this close.
