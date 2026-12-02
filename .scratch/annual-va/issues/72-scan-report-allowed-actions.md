# 72: A Scan Report's Allowed Actions

**Spec:** [Annual VA spec](../spec.md); design in ADR 0062 items 2, 3, 5 and 6.
**Release:** 1
**What to build:** `ScanReportView` (`GET /api/submissions/{id}/reports`) answers `allowed: { changeMode, uploadReportFiles, enterFindings, reviewJustification }` and `allowedModes`.

| Key | Rule | Browser copy today |
|---|---|---|
| `changeMode` | `allowed.edit` (ticket 69), and the Scan Report holds no content (`ScanReports.java:100`, `report-not-empty`) | none: Save always looks enabled, which is a drift |
| `uploadReportFiles` | `allowed.edit`, and `ScanReports.takesReportFiles` | `ScanReportCard.tsx:634` |
| `enterFindings` | `allowed.edit`, and the mode is MANUAL (`ManualFindings.java:77`) | `ScanReportCard.tsx:651` |
| `reviewJustification` | `allowed.review`, and the mode is NOT_APPLICABLE (`Reviews.java:172`) | `NotApplicableSection.tsx:40` |
| `allowedModes` | the modes `ScanReports.mode()` accepts for this report type (`ScanReports.java:151`: no NOT_APPLICABLE for Secure Configuration), extracted so the command and the view share it | the `MODES` table at `ScanReportModeForm.tsx:30-34` |

Supporting evidence stays uploadable in every mode while `allowed.edit` holds.
**Blocked by:** 69 (The VA Submission's Allowed Actions)
**Status:** closed
**Effort (orchestrator estimate):** not estimated; small to medium.

- [x] Every Scan Report the API returns carries the four keys and `allowedModes`. Each key comes from the one predicate its command refuses by, and the mode list from the same rule the mode command checks.
- [x] Paired Seam 1 tests. A Scan Report holding a file reads `changeMode` false and is refused with `report-not-empty`. Secure Configuration's `allowedModes` lacks NOT_APPLICABLE, and choosing it is refused. Each of the other keys is pinned false then true.
- [x] The mode form offers only `allowedModes` and disables Save when `changeMode` is false. The upload, manual-entry and justification-review controls read their keys. The browser copies are gone.
- [x] Both gates pass.

### Verification (2026-12-02)

**What was built.** Every Scan Report the API returns (the list, and the answer of changing its mode) carries `allowed: { changeMode, uploadReportFiles, enterFindings, reviewJustification }` and `allowedModes` (ADR 0062).
- **One rule, two uses.**
  - Mode predicates `ReportMode.takesReportFiles`, `takesFindingsByHand` and `hasJustificationToReview` are called by the upload, `ManualFindings.enter` and `Reviews.reviewReport`, and by the keys.
  - `ReportMode.allowedFor(type)` is the one mode list; the mode command checks the requested mode against it (same 400 `invalid-field`, same sentence).
  - `ScanReportStore.HOLDING_CONTENT` is one SQL fragment (a report file still being checked or parsed, or a Finding entered by hand) that the command's `hasContent` and the read's content flag both embed.
  - `list()` takes the VA Submission's keys from `Submissions.allowed(target)` with a target from `readTarget`.
- **The write does not run the view's read.** The mode change builds its answer with `Allowed.afterEdit` and the typed constant `EDITING`; its `hasContent` is the command's own cheap check.
- **Screens.** The mode form offers `allowedModes` and disables the mode choice when `changeMode` is false (see the note below); upload, manual entry and the justification review read their keys; the browser copies (the `MODES` table, the mode checks, `reviewable`) are deleted. The prepare screen re-reads the Scan Reports when what they hold changes, not at each file poll (every read is an audit entry).
- **Commits.** `e385c05` (back end and tests), `47ed035` (front end), `1408d6c` (ADR 0062, run book), `1a7db19` (mode form remount, from the gate), `3c43de2` (ADR and ticket wording), `fcf45e8` (report); merged by `ff13b6d`.

**How it was verified.**
- Seam 1: `ScanReportAllowedTest` (10 tests) pairs each key with its command: a held file, a file on its way, a rejected file, supporting evidence, a Finding entered by hand (and deleting it), each VA Submission state, the roles (SMO, Cyber Manager, VA POC, another System's SMO), Secure Configuration's modes, and the write's answer equal to the list's.
- Mutants: 11 hand-made, 11 killed (`D:\tmp\t72\mutants.txt`).
- Back-end gate: `./mvnw -B -ntp clean verify` on the final back end (unchanged by the correction pass): 1,478 tests, 0 failures, 1 skipped, coverage checks met, BUILD SUCCESS. Front-end gate: `npm run check` passed on the final tree (`fe-check2.log`). The fingerprint of `git diff 4eeddd6 HEAD` was re-checked by the main agent after each pass.
- Review: reviewer Must-fix 0, no human decision. `/code-reviewer`: PASS (`artifacts/code-reviewer/72-scan-report-allowed-actions-compliance.html`), no Critical or High. Two Mediums were fixed (the mode form could keep a mode the server no longer offered after a reload; ADR 0062 and the ticket said Save is disabled by `changeMode`). Three thermo-nuclear Mediums were left on purpose (see below). React was rerun on the final tree; the other checks were carried from the first round, which saw every file but the one-line form fix and the docs. Semgrep: 0 findings.

**Not covered.**
- **Ticket text vs build.** The ticket said to disable Save when `changeMode` is false. The server accepts a justification rewrite in the mode a Scan Report already has even when it holds Findings, so Save follows `allowed.edit` and only the mode choice follows `changeMode`. ADR 0062 item 6 and the ticket's comments say so. Disabling Save as written is a one-line change.
- **Left Mediums (thermo-nuclear).** The reload triggers are in three components (each owns its event; a shared refresh key would reload files on every poll); `EDITING` / `afterEdit` is a second construction path, documented and pinned by a test; `mode()` repeats Secure Configuration in its message and `allowedFor` allocates a three-element list per report.
- **The stale-problem shape from tickets 70 and 71** is also in the Cyber Manager's `ReviewForm`: a refused review (409) makes `reviewJustification` false, which unmounts the form and loses the problem. The mode form, upload and manual entry re-read only after their own action and do not have it. Still no follow-up ticket; the react check suggests one.
- **Low:** if the Scan Reports read is slow or fails, upload and the Finding form stay hidden until it loads (fail closed; the old screen showed upload by default).
- **IM8 manual-review items for a person:** that every command behind a key still re-checks the rule server-side (the tests pin it); that a Cyber Manager not assigned to the System reads `reviewJustification` false; that no log, audit or error path prints a whole `ScanReportView` (its justification text; the implementer found none in `backend/src/main/java`); the full-codebase IM8 pass. Standing for ticket 73: a new caller of `Submissions.allowed` or `mayEdit` must pass a target from `readTarget` or `precheckEdit`.
- Semgrep also lists two High results in `e2e/scripts/` (not touched here, not counted).
- Nothing was checked in a browser.

All four boxes are ticked.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2).

**2026-12-02, build note:** `changeMode` governs choosing another mode (`report-not-empty`). The command accepts the mode a Scan Report already has whatever it holds, so a justification rewrite follows `allowed.edit` alone, and the form disables the mode choice, not Save, while `changeMode` is false.

**2026-12-02, built; no decision was needed:** the implementer's five points (Save vs `changeMode`, a same-mode `setMode` running `hasContent`, the select's order, the report-files list, `NotApplicableSection`'s filter) were judged forced by the code by the reviewer; the first is recorded above and in ADR 0062.
