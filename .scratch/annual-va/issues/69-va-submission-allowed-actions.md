# 69: The VA Submission's Allowed Actions

**Spec:** [Annual VA spec](../spec.md); design in ADR 0062 (architecture review candidate 2, the user's decisions of 2026-11-28).
**Release:** 1
**What to build:** `GET /api/submissions/{id}` answers `allowed: { edit, submit, review, endorse }` for the caller (ADR 0062 item 6), each worked out by the rule the matching commands refuse by (item 2). The screens then read these keys instead of the state:
- **Prepare screen:** `SubmissionPrepareScreen.tsx:174` provides `EditableContext` from `allowed.edit` (amends ADR 0032 item 7).
- **Rework screen:** `ReworkScreen.tsx:217` reads `allowed.edit` too. Keeping Draft out of that screen is a choice of which screen to show, not a second copy of the rule.
- **Review screen:** `ReviewScreen.tsx:91` gates every review control on `allowed.review`.
- **Endorse screen:** `EndorseScreen.tsx:229` gates endorse, Not Endorsed and the VA POC's return on `allowed.endorse`.
- **Declaration form:** Submit also needs `allowed.submit`.

This fixes two drifts: the review and endorse controls are shown today to a person whom segregation of duties refuses with 403.
**Blocked by:** none
**Status:** closed
**Effort (orchestrator estimate):** not estimated; medium. One read gains a field, four screens change, and the ADR 0057 suites grow.

- [x] The VA Submission read answers `allowed` with all four keys for every caller who may read it. Each key comes from the same Java predicate as its commands:
  - `edit` and `submit`: the `SUBMITTING` gate and ownership from `Submissions.lockForEdit` and `precheckEdit`, plus `SegregationOfDuties` for `submit`;
  - `review`: the `REVIEWING` gate, the open Cycle and `SegregationOfDuties` at REVIEW;
  - `endorse`: the `ENDORSING` gate and `SegregationOfDuties` at ENDORSE.

  Step-up is not part of any key.
- [x] `StateTableTest` and `PermissionMatrixTest` (ADR 0057 items 1 and 3) also assert, for every state and every person, that a true key's commands are not refused for a reason the server knew, and that a false key's commands are refused. A Seam 1 test pins the segregation-of-duties case: a Cyber Manager marked `sodConflict` reads `allowed.review` false and is refused with `sod-conflict`, and the same holds for a VA POC with `endorse`.
- [x] The prepare, rework, review, endorse and Declaration screens read `allowed`. `isEditable` in `api/submissions.ts` and `ReworkScreen`'s own state check are deleted. `READ_ONLY_REASONS` stays as wording only.
- [x] ADR 0062, its amendments to ADRs 0032, 0034 and 0057, the glossary's "Allowed Actions" and the `AGENTS.md` convention are already written (2026-11-28); check that they match what was built. Both gates pass.

### Verification (2026-11-29)

**What was built.** `GET /api/submissions/{id}`, and every command that returns the VA Submission, answers `allowed: { edit, submit, review, endorse }` for the caller, all four keys always present (ADR 0062).
- **One rule, two uses.** The step gates moved from `Submissions` to a package-private `StepGates`. `Gate.refusal(state, cycleClosed)` is the one predicate the command throws from (`atStep`) and the keys read (`mayPass`). `edit` uses `editable`, the check `lockForEdit` and `precheckEdit` make. Segregation of duties is `SegregationOfDuties`, as before. Step-up is not part of any key. `Submissions.java` went from 932 lines to 821.
- **Screens.** The prepare, rework, review, endorse and Declaration screens offer their controls from `allowed`; `isEditable` and `EditableState` are deleted. A refused submit keeps the server's problem at screen level. One shared `NotAllowedNow` notice shows where the controls would otherwise be; the state chooses wording only.
- **The two drifts are fixed.** A Cyber Manager or VA POC whom segregation of duties refuses no longer sees the review or endorse controls.
- **ADR 0062 was corrected to the build** (see the comment of 2026-11-29 below).
- **Commits.** `1243b6b` (back end and tests), `a0bafcf` (front end), `e633cfb` (ADR 0062, run book, architecture document), `5e4cd6c` (report); merged by `676d20f`.

**How it was verified.**
- Seam 1:
  - `StateTableTest` reads `allowed` as the SMO/Tech Lead, the Cyber Manager and the VA POC in every state. Each key must equal what the table allows; a false key's commands are refused with 409 `invalid-transition`; a true key's commands (the nine edits in Draft and Returned for Rework, the three reviews In Review, and every move) are not refused, and a 5xx fails the test.
  - `PermissionMatrixTest` sends every keyed command as each of the seven people right after reading the keys.
  - `ReviewSegregationTest` and `EndorseSegregationTest` pin `review` and `endorse` false with `sod-conflict`, and `edit` true with `submit` false for an SMO/Tech Lead who is also the Cyber Manager.
  - `CycleCloseTest` pins, after the close date and before the lifecycle job: `endorse` and `review` false; a Draft's `edit` true with an edit accepted, and `submit` false with the submit refused.
  - Mutants: removing the segregation-of-duties clause, the closed-Cycle clause or the ownership check from the keys was caught (implementer); making `lockForEdit` or `lockForReview` refuse what the key allows failed the new test for all twelve commands (reviewer, on scratch copies).
- Back-end gate: `./mvnw -B -ntp clean verify` passed on the final back end: 1,445 tests, 0 failures, 1 skipped, coverage checks met, BUILD SUCCESS. The last pass changed only `frontend/`, and the tree outside it is byte-identical to the one that run covered. Front-end gate: `npm run check` passed on the final tree. `refresh-tech-arch-doc.py --check` is clean.
- Review: reviewer Must-fix 0 after one correction pass. `/code-reviewer`: PASS, no Critical, High or Medium open (`artifacts/code-reviewer/69-va-submission-allowed-actions-compliance.html`), after three rounds: round one's six Mediums and round two's two were fixed. Build, thermo-nuclear, code-review and react saw the final tree; semgrep, im8 and springboot saw round two's, which differs only in seven front-end files.

**Not covered.**
- The Lows left are in the report. The ones most likely to matter later: a javadoc in the back end states the wrong order of checks (code-review S9); `PermissionMatrixTest` reuses `StateTableTest`'s command table by reaching into it; "Step-up is not part of any key" is stated but not pinned by a stale-sign-in test.
- The public accessor tickets 70 to 72 need for the VA Submission's `allowed` (worked out once per request, ADR 0062 item 3) is not added; those tickets add it next to `StepGates.allowed`.
- `AuditCompletenessTest` reads `frontend/src/api/audit.ts`, so a later front-end-only pass that edits that file must rerun the back-end suite.
- Nothing was checked in a browser.

All four boxes are ticked.

## Comments

**2026-11-28, raised and approved:** the user accepted the design from `/improve-codebase-architecture` candidate 2 in a grilling session, with every recommendation taken. This ticket goes first because it fixes the two drifts that refuse a person with a 403, and because tickets 70 to 73 combine their keys with this one's `edit` and `review`.

**2026-11-29, built; the ADR corrected to the code (implementer, confirmed by the reviewer as facts, not choices):** three statements in this ticket and in ADR 0062 item 6 as first written do not match the code, and the ADR now carries a dated correction. This ticket's text above is left as it was approved.
- **`endorse` does not cover "Not Endorsed".** No VA POC command records Not Endorsed; the VA Cycle's close and the lapse job do (`spec.md`, "Not Endorsed | Final, set when the VA Cycle closes"). The key covers endorse and the VA POC's return.
- **`submit` also needs the VA Cycle open** (ADR 0044 item 6).
- **`edit` is not refused by a closed Cycle**, because `lockForEdit` is not (ADR 0044 item 6, decided 2026-10-25: edits "are refused by their state once the close has run"). Between the close date and the lifecycle job a Draft reads `edit` true and `submit` false; `CycleCloseTest` pins it.
- Criterion 1 names "the `SUBMITTING` gate" for `edit`; `edit` uses the `editable` state check and ownership, and only `submit` passes the gate.
- Criterion 3 says `ReworkScreen`'s own state check is deleted; it keeps "is it Returned for Rework" as the choice of screen, which the ticket's body allows.
