# 70: A report file's Allowed Actions

**Spec:** [Annual VA spec](../spec.md); design in ADR 0062 items 2, 3 and 6.
**Release:** 1
**What to build:** `ReportFileView` (`GET /api/submissions/{id}/files`, and every read that returns a file) answers `allowed: { replace, delete, download, confirm, useAsEvidence }`. A proposal's `replacedFile` answers `allowed: { download }`. Each key combines the VA Submission's `allowed.edit` (ticket 69), where its command needs it, with the file's own rule, and that rule is written once (ADR 0062 item 2):

| Key | Server rule today | Browser copy to delete |
|---|---|---|
| `replace` | the Java check at `ReportFiles.java:132`, `LOCK_REPLACEABLE` and the one-active-rescan index | `ScanReportCard.tsx:111-118` |
| `delete` | `SUPERSEDED_BY_LIVE_RESCAN` in the guarded `DELETE` | `ScanReportCard.tsx:225-227` |
| `download` | `PipelineStatus.viewable()`, the clean copy and `contentDisposedAt` (`ReportFiles.java:332-335`) | `ScanReportCard.tsx:49-51, 230-232`; `FindingRow.tsx:107, 152` |
| `confirm` | the parsed check and the `CONFIRM` guard | `ScanReportCard.tsx:433-435, 584` |
| `useAsEvidence` | `ReadyEvidence.java:27` and `FindingStore.IS_READY_EVIDENCE`, which are two copies | `ExemptionRequestScreen.tsx:38`, `FindingsSection.tsx:327`, `ReworkScreen.tsx:170-172` |

This fixes the drift where Download is offered on a replaced file whose content was disposed of, and the server answers 410.
**Blocked by:** 69 (The VA Submission's Allowed Actions)
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; medium.

- [ ] Every report file the API returns carries the five keys, and each proposal's `replacedFile` carries `download`. Each key is the same Java predicate or SQL fragment its command refuses by. Inline checks are extracted into one of the two, and the two ready-evidence copies are merged into one.
- [ ] A paired Seam 1 test per key, as `SupersededByLiveRescanTest`: the key is false and the command is refused with its code; then the key is true and the command succeeds. This includes a file in an In Review VA Submission (every write key false) and a disposed replaced file (`download` false, 410).
- [ ] The browser copies listed above are gone, including the business use of `inProgress` in `isReplaceable`. The screens read `allowed`, and evidence pickers list the files whose `useAsEvidence` is true.
- [ ] Both gates pass.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2). The report file has the most browser copies (five in `ScanReportCard.tsx`, plus the ready-evidence filter three times), and it drifted in ticket 65 and in ticket 68 (`99909a1`).
