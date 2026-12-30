# CLAUDE.md

@AGENTS.md

Claude Code specifics only; everything else is in `AGENTS.md`.

- Merge your own pull request, through the merge queue, once CI is green and every AI-reviewer comment is
  addressed and resolved; no separate approval is needed. The limits in `AGENTS.md`, _Git Workflow_, apply.
  This holds for a `/land-spec` run as well: the user starts it with the spec path, and it merges without a
  merge confirmation once its gates hold.
- Writing under `.plan/temp/` is covered by the `Write(.plan/**)` permission and prompts for nothing.
- Read, change and create files with the Read, Edit and Write tools, not with shell commands. Search with the
  Glob and Grep tools where the session has them, otherwise with `find`, `grep` and `ls` through Bash.
- Through plan-marshall, start every integration, JFR or benchmark build with `maven run --no-parallel`: the
  build server then runs no other build beside it, and `build_server queue` shows who builds and until when. A
  build started directly with `./mvnw` takes no part in that order. Give the integration-test command its memory
  limits with `--env` (`AGENTS.md`, _One Integration Stack per Machine_).
