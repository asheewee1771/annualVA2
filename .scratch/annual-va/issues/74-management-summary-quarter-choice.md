# 74: The management summary offers only Quarters it can summarise

**Spec:** [Annual VA spec](../spec.md); found by the ADR 0062 inventory (architecture review candidate 2).
**Release:** 1
**What to build:** The Exports screen's Quarter select (`ExportsScreen.tsx:82-86`) always offers Q1 to Q4. But `ManagementSummaries.java:51-62` refuses a Quarter Handled outside the app with 400. The select should offer only the Quarters the server accepts. The cycle matrix the screen already reads (`GET /api/dashboards/cycle-matrix`) should say which Quarters are Handled outside the app, from the same rule the summary refuses by, and the screen should leave those out. This is ADR 0062 item 5 (a choice list) on a small scale.
**Blocked by:** none
**Status:** closed
**Effort (orchestrator estimate):** not estimated; small.

- [x] The read the Exports screen uses says, for each Quarter, whether a management summary may be made for it, using the rule `ManagementSummaries` refuses by.
- [x] A Seam 1 test: a Quarter Handled outside the app reads as not allowed, and asking for its summary is refused with 400. Another Quarter reads as allowed and succeeds.
- [x] The Quarter select offers only the allowed Quarters.
- [x] Both gates pass.

### Verification (2026-12-14)

**What was built.** Each Quarter of the Cycle matrix strip answers `allowed: { managementSummary }` (ADR 0062), true unless the Quarter is Handled outside the app.
- **One rule, two uses.** `CycleMatrix.QuarterAllowed.of(phase)` is the predicate; `ManagementSummaries` refuses a Quarter by the same flag (`400 invalid-field` on `quarter`).
- **Screen.** The Exports screen's Quarter select offers only the Quarters whose key is true. A Quarter restored after a step-up that the server no longer allows is not asked for.
- **Commits.** `91b012d` (back end and tests), `6115caa` (front end), `98578d2` (ticket), then the docs commits (README, ADR 0062).

**How it was verified.**
- Seam 1: `ManagementSummaryQuarterChoiceTest` pairs the key with the command. Q1 and Q2 (Handled outside the app) read false and a summary for Q1 is `400` with field `quarter`; Q3 and Q4 read true and a summary for Q3 is queued (202).
- Mutants: 4 (allowed always true, always false, summary ignoring the key, allowed only for closed Quarters), all killed. Results in `D:\tmp\t74\mutants.txt`.
- Back-end gate: `./mvnw -B -ntp clean verify`: 1,493 tests, 0 failures, 1 skipped, coverage checks met, BUILD SUCCESS. Front-end gate: `npm run check` exit 0.
- Review: reviewer Must-fix 0, no human decision. `/code-reviewer`: PASS (`artifacts/code-reviewer/74-management-summary-quarter-choice-compliance.html`), no Critical, High or Medium except two thermo-nuclear structure Mediums left on purpose (the Exports screen keeps both the raw `quarter` state and `askedQuarter`, and the one-field `QuarterAllowed` record, which ADR 0062 justifies as the single home of the rule); build, code-review, semgrep (0 findings), im8, react and springboot are PASS. The reviewer's two doc Lows (README bullet, ADR 0062 note) were fixed before the gate; the checks saw the final tree.
- IM8 manual-review items for a person: that the front end and back end deploy together so `allowed` is always on the matrix response; that the export endpoint's role rules (VA POC only) are unchanged; that future per-Quarter rules added to `QuarterAllowed.of` stay server-side.
- Semgrep also lists two High results in `e2e/scripts/` (not touched here, not counted).

**Not covered.**
- Nothing was checked in a browser.
- While the Cycle matrix is loading, the select offers only a Quarter restored after a step-up (none otherwise).

## Comments

**2026-11-28, raised and approved:** split from ADR 0062's tickets on the user's decision, because it is a one-screen fix independent of ticket 69.

**2026-12-14, built:** each Quarter of the Cycle matrix strip now carries `allowed.managementSummary` (ADR 0062), true unless the Quarter is Handled outside the app. `ManagementSummaries` refuses by the same flag. The Exports screen offers only the Quarters flagged true; a restored Quarter the server no longer allows is not asked for. Tests: `ManagementSummaryQuarterChoiceTest` (paired, Seam 1). Server and ticket agreed; no deviation.
