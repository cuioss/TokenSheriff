envelope_version=1
sender_type=plan
sender_id=pending-authorization-store
epic=client-framework-aspects
kind=candidate-lesson
created=2026-12-14T13:40:19Z

# Script failure: invented manage-findings verb and flag

Component: plan-marshall:manage-findings

## What happened

Two argparse rejections (exit 2) during finalize:

- 11:44:41Z: `manage-findings qgate query`; the verb is `qgate list`.
- 11:52:19Z: `manage-findings list --severity`; `--severity` exists on `add`, not on `list`.
