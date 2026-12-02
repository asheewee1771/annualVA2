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
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; small to medium.

- [ ] Every Scan Report the API returns carries the four keys and `allowedModes`. Each key comes from the one predicate its command refuses by, and the mode list from the same rule the mode command checks.
- [ ] Paired Seam 1 tests. A Scan Report holding a file reads `changeMode` false and is refused with `report-not-empty`. Secure Configuration's `allowedModes` lacks NOT_APPLICABLE, and choosing it is refused. Each of the other keys is pinned false then true.
- [ ] The mode form offers only `allowedModes` and disables Save when `changeMode` is false. The upload, manual-entry and justification-review controls read their keys. The browser copies are gone.
- [ ] Both gates pass.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2).

**2026-12-02, build note:** `changeMode` governs choosing another mode (`report-not-empty`). The command accepts the mode a Scan Report already has whatever it holds, so a justification rewrite follows `allowed.edit` alone, and the form disables the mode choice, not Save, while `changeMode` is false.
