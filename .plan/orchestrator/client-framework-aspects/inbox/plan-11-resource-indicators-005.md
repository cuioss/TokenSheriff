envelope_version=1
sender_type=plan
sender_id=plan-11-resource-indicators
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-10T01:55:27Z

# Candidate lesson: `review_completeness` given a `bot_kind:value` pair on the bare-form `--finished-review-bots` flag

**Source signal:** script-failure cluster (notation `plan-marshall:automatic-review:review_completeness`)
**Plan:** plan-11-resource-indicators (PR #987, merged as 45c1fd0c)
**Phase:** 6-finalize, second automatic-review firing, 2026-12-10T01:26:57Z, log hash 2e4daf

## What happened

```
exit_code=1 failure_kind=script_internal_failure
status: error
error: malformed_bot_flag
detail: "--finished-review-bots expects bare bot_kind tokens but received the pair-shaped token
'coderabbit:review_body'. A bot_kind:value pair belongs on one of the pair-form flags; fed to a
bare-form flag it would be read as a bot named 'coderabbit:review_body' and silently match nothing. ..."
```

The guard caught the mistake and the step still finished `done` at 01:27:06.

## Observation

Some `review_completeness` flags take bare `bot_kind` tokens (`--finished-review-bots`) and some take `bot_kind:value` pairs. The caller mixed them up and put a pair on a bare-form flag. Without the guard, this would have quietly treated a review as not finished.

## Related context from the same step (first firing)

At 2026-12-09T22:29:19Z (log hash 1e972a), the host moved `pr wait-for-comments --timeout 180` to the background at 180s, even though the Bash timeout was 240s. The step logged this as a contract violation and continued with the completion-aware poll. This is a separate problem worth checking: the host moved a foreground wait below its own declared Bash timeout.

## Possible directions (for the orchestrator to classify)

- In the automatic-review workflow, show which flags are bare-form and which are pair-form, with one example each, near the `review_completeness` call.
- Look into why a 240s foreground Bash call was moved to the background at 180s.
