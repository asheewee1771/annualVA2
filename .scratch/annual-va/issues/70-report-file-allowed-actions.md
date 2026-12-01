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
**Status:** closed
**Effort (orchestrator estimate):** not estimated; medium.

- [x] Every report file the API returns carries the five keys, and each proposal's `replacedFile` carries `download`. Each key is the same Java predicate or SQL fragment its command refuses by. Inline checks are extracted into one of the two, and the two ready-evidence copies are merged into one.
- [x] A paired Seam 1 test per key, as `SupersededByLiveRescanTest`: the key is false and the command is refused with its code; then the key is true and the command succeeds. This includes a file in an In Review VA Submission (every write key false) and a disposed replaced file (`download` false, 410).
- [x] The browser copies listed above are gone, including the business use of `inProgress` in `isReplaceable`. The screens read `allowed`, and evidence pickers list the files whose `useAsEvidence` is true.
- [x] Both gates pass.

### Verification (2026-12-01)

**What was built.** Every report file the API returns (the files list, one file's status, and the answers of an upload and a rescan) carries `allowed: { replace, delete, download, confirm, useAsEvidence }`, and every proposal's `replacedFile` (Findings list, proposal history, batches, rework queue) carries `allowed: { download }` (ADR 0062).
- **One rule, two uses.**
  - `replace`: the VA Submission's `edit` and `Row.replaceRefusal()`, over the SQL fragments `PARSED_UNREPLACED` and `HAS_ACTIVE_RESCAN`; `LOCK_REPLACEABLE` embeds the first.
  - `delete`: `edit` and `DELETABLE`, which the guarded `DELETE` embeds.
  - `download`: `Row.downloadRefusal()`, which the download throws from (404 or 410).
  - `confirm`: `edit` and `PARSED_UNREPLACED`, which the `CONFIRM` guard embeds.
  - `useAsEvidence`: `Row.readyEvidence()` and the caller being the System's SMO/Tech Lead. `FindingStore.IS_READY_EVIDENCE` is deleted and `ExemptionEvidence` is now `EvidenceFiles`, asked by the Exemption request and the memo proposal alike.
  - `replacedFile.download`: the download's own predicate, through the new port `finding.ReportFileDownloads` (implemented by `ingestion.DownloadableFiles`). Only reads ask it.
- **For tickets 71 and 72.** `Submissions.mayEdit(ReadTarget)` (used here) and `Submissions.allowed(ReadTarget)` (no caller yet) give other modules the VA Submission's answer; `StepGates` stays package-private.
- **Screens.** Replace, Delete, Download, the scan-date form and the evidence pickers read `allowed`. `isAccepted`, `isReplaceable` (with its `inProgress` use), `isDeletable`, `isDownloadable`, `isConfirmable` and the three ready-evidence filters are deleted. The drift is fixed: a replaced file whose content was disposed of no longer offers a download.
- **One deliberate behaviour change** (named in ADR 0062's correction, as ticket 68 did): a rescan sent while another is on its way is refused with `409 replace-in-progress` before its bytes are quarantined; an empty one gets that 409 where it got `400 file-empty`. The unique index still settles a real race.
- **Commits.** `0d41589` (back end and tests), `04dd6bd` (front end), `7d367aa` (ADR 0062, run book, architecture document), `3c9a6d5` (report); merged by `1bb701e`. The user's two decisions are in `c236cf0`.

**How it was verified.**
- Seam 1: `ReportFileAllowedTest` (10 tests) pairs each key with its command: false and refused with its code, then true and accepted. It includes a file of an In Review VA Submission (every write key false for all three readers, each command `409 invalid-transition`, the Cyber Manager 403), a disposed replaced file (`download` false on the file and on `replacedFile`, 410), the rework queue's `replacedFile`, and two rescans that race (the loser's bytes discarded, its refusal audited). `DeleteReportFileTest`'s race test was rearranged for the early check and still pins the `LOCK_REPLACEABLE` re-check (the reviewer's mutant removing the re-check was killed by it alone).
- Mutants: eleven by the implementer on a scratch copy (each key without `edit`, the rescan rules, disposed content, evidence not READY, evidence for any reader, the command without its early check), all killed by `ReportFileAllowedTest`.
- Back-end gate: `./mvnw -B -ntp clean verify` on the final back end: 1,455 tests, 0 failures, 1 skipped, line coverage 98.0 %, branch 91.9 %, BUILD SUCCESS. Front-end gate: `npm run check` passed on the final tree. `refresh-tech-arch-doc.py --check` is clean.
- Review: reviewer Must-fix 0, with two decisions put to the user (below). `/code-reviewer`: PASS in both rounds (`artifacts/code-reviewer/70-report-file-allowed-actions-compliance.html`). Round one's one Medium (`Proposals.write` ran the downloadable-files query inside the settlement and delete transactions for a view nobody read) is fixed; round two has no Critical, High or Medium, and all seven checks saw the final tree.

**Not covered.**
- Lows left, in the report. The ones most likely to matter later:
  - A refused stale-key press on the prepare screen: a refused Confirm keeps its problem in a component that `allowed.confirm` unmounts, and a refused file command does not re-read the VA Submission (react R-1, R-2, R-5, R-7). The react check suggests one follow-up ticket.
  - `ReportFiles` reads the upload's answer inside the `try` that discards the quarantined bytes on failure (springboot SB2-01; older than this ticket, which adds one statement to that window).
  - `Submissions.allowed(ReadTarget)` has no caller until ticket 71; any caller must pass a target from `readTarget` or `precheckEdit`.
- IM8 manual-review items for a person: that the Cyber Manager and VA POC may see the `allowed` booleans on file reads; a SIT walk of a stale screen; that an empty rescan sent during another's check is now an audited 409 where it was an unaudited 400; `ExemptionQueueScreen`'s evidence download still has no key (ADR 0062 item 6 defers it).
- Semgrep lists two High results in `e2e/scripts/` (browser-test tooling), in files this ticket does not touch; they are not counted here.
- Nothing was checked in a browser.

All four boxes are ticked.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2). The report file has the most browser copies (five in `ScanReportCard.tsx`, plus the ready-evidence filter three times), and it drifted in ticket 65 and in ticket 68 (`99909a1`).

**2026-12-01, built; two decisions by the user and the ADR corrected to the code:**
- **`useAsEvidence` is not combined with `allowed.edit`** (this ticket's "What to build" says each key combines it "where its command needs it"). A memo proposal needs the VA Submission editable, but an Exemption request is also accepted In Review and Awaiting Endorsement, so the key is the file's rule and the caller's role only. The user chose "Keep as built" on 2026-11-30; ADR 0062 names it as the one exception to items 1 and 7 (`docs/agents/reviewer-decisions.md`).
- **The scan dates section keeps its old list.** The user chose "Keep the old list" on 2026-11-30: a file a rescan has replaced is left out by a display filter, and the form comes from `allowed.confirm`.
- **`replace` and the one-active-rescan index.** The rule lived only in the index, which a key cannot read, so the command now also reads `HAS_ACTIVE_RESCAN` first. This is the one deliberate behaviour change above (reviewer: a fact forced by ADR 0062 item 2).
- **`confirm`'s "parsed check"** stays the metadata read's 404; the key is the `CONFIRM` guard's fragment, which implies it.
- The file:line references in the table above were written on 2026-11-28 and have shifted.
