# 73: The SMO inbox's and a conditional Exemption's Allowed Actions

**Spec:** [Annual VA spec](../spec.md); design in ADR 0062 items 2, 3 and 6.
**Release:** 1
**What to build:**
- **Each SMO inbox item** (`GET /api/dashboards/smo-inbox`, `dashboard/SmoInbox.Item`) answers `allowed: { start, requestExemption }`.
  - `start`: the rule `Submissions.start` refuses by: Not Started, the open Cycle, and segregation of duties.
  - `requestExemption`: the `REQUESTING` gate, segregation of duties at SUBMIT and the open Cycle, from `Exemptions.java:123-127`.
  - These replace `SmoInboxScreen.tsx:53-59, 63` (`EXEMPTIBLE`) and the Start test at `:87`. `files-scanning` stays a refusal of the request itself, since it is about the form's content and not whether the request may be made.
- **A conditional Exemption** (`Submissions.ConditionalExemption`, on `GET /api/submissions/{id}`) answers `allowed: { recordVa }`.
  - `recordVa` is the rule `Exemptions.java:138-140, 256-266` refuses by: Exempted, conditional, not already recorded, not past `lapsesOn` (reading today from the `Clock`), and segregation of duties. That rule is extracted into one predicate.
  - It replaces `ConditionalExemptionPanel.tsx:99-127`, which reads `lapsedAt`. So the form is no longer offered between `lapsesOn` and the lapse job's run, when the server already answers `exemption-lapsed`. That is a drift today.
**Blocked by:** 69 (The VA Submission's Allowed Actions)
**Status:** closed
**Effort (orchestrator estimate):** not estimated; small to medium.

- [x] Every SMO inbox item carries `start` and `requestExemption`, and every conditional Exemption carries `recordVa`. Each comes from the one predicate its command refuses by.
- [x] Paired Seam 1 tests, including a conditional Exemption the day after `lapsesOn` with the lapse job not yet run: `recordVa` is false, and recording is refused with `exemption-lapsed`.
- [x] The inbox and the conditional Exemption panel read `allowed`, and `EXEMPTIBLE` and the panel's own conditions are gone.
- [x] Both gates pass.

### Verification (2026-12-14)

**What was built.** Each SMO inbox item answers `allowed: { start, requestExemption }`, and a conditional Exemption on the VA Submission read answers `allowed: { recordVa }` (ADR 0062).
- **One rule, two uses.**
  - The state rules live in `StepGates`: `STARTING` (Not Started only, which the `start` command's `already-started` refusal also reads), and `REQUESTING` and `RECORDING` (moved over from `Exemptions`).
  - `StepGates.recordingRefusal(exemption, today)` is one predicate that `Exemptions.recordVa` and the key both use. It reads today from the `Clock` in the business zone, so `recordVa` is false from the day after `lapsesOn`, before the lapse job runs (the command then refuses `409 exemption-lapsed`).
  - Segregation of duties for the inbox is asked once for all its Systems, `SegregationOfDuties.conflictedSystems`, which `require` also calls. A System with no VA Submission is checked against the Register's assignment only; a Not Started row left by a rejection is checked with its real id, as the command does.
  - The inbox's rows come from `RegisterSystems.active(Need.SUBMIT, cycle)`, the reader `quarterIn` uses for `placed`, so a retired System, one not in the Cycle, or one in a Quarter handled outside the app has no item and no key. `Submissions.inboxAllowed`'s Javadoc and ADR 0062 say the key relies on that set and must be given no other Systems.
- **Screens.** The inbox offers Start and Request Exemption from `allowed` (`EXEMPTIBLE` and the Start test are gone); a Start button no longer shows where the server would refuse it. The conditional Exemption panel shows its form only when `allowed.recordVa` is true.
- **Commits.** `df49d2e` (back end and tests), `4029539` (front end), `3ac0621` (ADR 0062, run book), `985367f`, `972cd7c`, `c1734c6`, `e66eb3e` (the gate's correction pass), `d0b282d` (report); merged by `d534a46`.

**How it was verified.**
- Seam 1: `InboxAllowedTest` pairs each key with its command. Start: true then accepted (201), false once started (`already-started`), a Not Started row left by a rejection reads true and is accepted. Request Exemption: true in Draft, false in Exemption Requested and Exempted (`state-not-exemptible`), true while a file is being checked (that stays a refusal of the request). Segregation of duties: both keys false and both commands `403 sod-conflict`, for a System with no VA Submission, for a Not Started row, and for a VA POC who acted at the endorsing step of a rejected Exemption. Closed VA Cycle: both false, `cycle-closed`. Retired System, System not in the Cycle, and Quarter handled outside the app: no item, and `start` refuses with its code. `recordVa`: true on `lapsesOn`, false the day after with the lapse job not run (`409 exemption-lapsed`) and after it runs, false once recorded, false for a Cyber Manager, a VA POC and an SMO in conflict.
- Mutants: 10 by the implementer, all killed; two more in the correction pass (the state read as Not Started killed; the row id ignored in segregation of duties survived once, a test was added, then killed). One survivor is equivalent and kept as defence in depth: dropping the inbox key's ownership conjunct (the inbox lists the caller's Systems only). Results in `D:\tmp\t73\mutants.txt`.
- Back-end gate: `./mvnw -B -ntp clean verify` on the final tree: 1,491 tests, 0 failures, 1 skipped, coverage checks met (line 98 %, branch 91 %), BUILD SUCCESS. Front-end gate: `npm run check` passed on the final tree. `refresh-tech-arch-doc.py --check` is clean. The fingerprint of `git diff e346bb6 HEAD` was re-checked by the main agent after each pass.
- Review: reviewer Must-fix 0, no human decision. `/code-reviewer`: PASS in both rounds (`artifacts/code-reviewer/73-exemption-and-inbox-allowed-actions-compliance.html`), no Critical or High. Round one's Mediums were handled in one correction pass: the inbox `start` key read right only because the rows are pre-filtered (now pinned by three tests and stated in the Javadoc and ADR 0062; the code-review check lowered it to a Low), the panel's fallback notice that implied a lapse (reworded), a triple submissions lookup and a one-entry map (fixed). Build, thermo-nuclear, code-review, semgrep, react and springboot saw the final tree. IM8 was carried over from round one (the pass changed no auth, logging or input handling). Semgrep: 0 findings.

**Not covered.**
- **Left Mediums (thermo-nuclear, all structure).** The inbox's Allowed Actions refetch state and ids that `DashboardSystems.Row` already carries (an extra `inCycle` read); `Submissions.inboxAllowed` is a pass-through and the `InboxAllowed` record lives in the aggregate; `StepGates` now owns Exemption-specific rules and `Exemptions` has a `refused(target, Refused)` overload that only unpacks a record. No behaviour change either way.
- **Left on purpose from the ticket text:** the panel keeps its notices for a lapsed, confirmed or recorded Exemption (they offer nothing; only the form reads `allowed.recordVa`), so "the panel's own conditions are gone" holds for the action only. When `recordVa` is false for any other reason the panel says only that it cannot be recorded here now.
- **The Exemption request screen** still offers its form without reading `allowed.requestExemption`; the inbox link is gated, and the server refuses a System that cannot take a request. The ticket did not name that screen.
- **The stale-problem shape from tickets 70 to 72** is also in `VaHappenedForm`: a refused record (409) reloads, `recordVa` turns false and the form and its problem go. It happens only when the page was open across the lapse date. The inbox does not have it. Still no follow-up ticket for the family (Confirm, Download, ReviewForm, this); the react check suggests one.
- **IM8 manual-review items for a person:** that for a System with no VA Submission only the Register's assignment decides segregation of duties for `start`; that the inbox endpoint is restricted to SMO and Tech Lead (outside this diff); that nothing treats a missing or stale `allowed` as authorisation; that the screen shows the server's problem when `requestExemption` is offered and then refused with `files-scanning`; that ADR 0062 item 6 and `docs/agents/reviewer-decisions.md` match the new keys.
- Semgrep also lists two High results in `e2e/scripts/` (not touched here, not counted).
- Nothing was checked in a browser.

All four boxes are ticked.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2).

**2026-12-03, built:** `Submissions.inboxAllowed` (`StepGates.inboxAllowed`) answers the inbox's `start` and `requestExemption` and `StepGates.mayRecordVa` a conditional Exemption's `recordVa`; the build is written up in ADR 0062 ("Corrected while ticket 73 was built") and the README. `StepGates.STARTING`, `REQUESTING` (moved from `Exemptions`), `RECORDING` (moved) and `recordingRefusal` are the rules the commands refuse by; segregation of duties is asked once for all the inbox's Systems (`SegregationOfDuties.conflictedSystems`). `InboxAllowedTest` pairs each key with its command, including the day after `lapsesOn` with the lapse job not run (`recordVa` false, `409 exemption-lapsed`). The panel keeps its notices for a lapsed, confirmed or recorded Exemption (they offer nothing); only the form reads `allowed.recordVa`. Open: a refused record whose key then turns false takes the form and its problem away (the same shape as tickets 70 to 72's follow-up).

**2026-12-14, closed; no decision was needed and no behaviour changed beyond what the ticket asked:** a Start button no longer shows where the server would refuse it (a closed Cycle, a segregation-of-duties conflict). The gate's correction pass is written up in ADR 0062 (the set the inbox's `start` key relies on).
