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
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; small to medium.

- [ ] Every SMO inbox item carries `start` and `requestExemption`, and every conditional Exemption carries `recordVa`. Each comes from the one predicate its command refuses by.
- [ ] Paired Seam 1 tests, including a conditional Exemption the day after `lapsesOn` with the lapse job not yet run: `recordVa` is false, and recording is refused with `exemption-lapsed`.
- [ ] The inbox and the conditional Exemption panel read `allowed`, and `EXEMPTIBLE` and the panel's own conditions are gone.
- [ ] Both gates pass.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2).

**2026-12-03, built:** `Submissions.inboxAllowed` (`StepGates.inboxAllowed`) answers the inbox's `start` and `requestExemption` and `StepGates.mayRecordVa` a conditional Exemption's `recordVa`; the build is written up in ADR 0062 ("Corrected while ticket 73 was built") and the README. `StepGates.STARTING`, `REQUESTING` (moved from `Exemptions`), `RECORDING` (moved) and `recordingRefusal` are the rules the commands refuse by; segregation of duties is asked once for all the inbox's Systems (`SegregationOfDuties.conflictedSystems`). `InboxAllowedTest` pairs each key with its command, including the day after `lapsesOn` with the lapse job not run (`recordVa` false, `409 exemption-lapsed`). The panel keeps its notices for a lapsed, confirmed or recorded Exemption (they offer nothing); only the form reads `allowed.recordVa`. Open: a refused record whose key then turns false takes the form and its problem away (the same shape as tickets 70 to 72's follow-up).
