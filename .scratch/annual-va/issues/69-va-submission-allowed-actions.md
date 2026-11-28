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
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; medium. One read gains a field, four screens change, and the ADR 0057 suites grow.

- [ ] The VA Submission read answers `allowed` with all four keys for every caller who may read it. Each key comes from the same Java predicate as its commands:
  - `edit` and `submit`: the `SUBMITTING` gate and ownership from `Submissions.lockForEdit` and `precheckEdit`, plus `SegregationOfDuties` for `submit`;
  - `review`: the `REVIEWING` gate, the open Cycle and `SegregationOfDuties` at REVIEW;
  - `endorse`: the `ENDORSING` gate and `SegregationOfDuties` at ENDORSE.

  Step-up is not part of any key.
- [ ] `StateTableTest` and `PermissionMatrixTest` (ADR 0057 items 1 and 3) also assert, for every state and every person, that a true key's commands are not refused for a reason the server knew, and that a false key's commands are refused. A Seam 1 test pins the segregation-of-duties case: a Cyber Manager marked `sodConflict` reads `allowed.review` false and is refused with `sod-conflict`, and the same holds for a VA POC with `endorse`.
- [ ] The prepare, rework, review, endorse and Declaration screens read `allowed`. `isEditable` in `api/submissions.ts` and `ReworkScreen`'s own state check are deleted. `READ_ONLY_REASONS` stays as wording only.
- [ ] ADR 0062, its amendments to ADRs 0032, 0034 and 0057, the glossary's "Allowed Actions" and the `AGENTS.md` convention are already written (2026-11-28); check that they match what was built. Both gates pass.

## Comments

**2026-11-28, raised and approved:** the user accepted the design from `/improve-codebase-architecture` candidate 2 in a grilling session, with every recommendation taken. This ticket goes first because it fixes the two drifts that refuse a person with a 403, and because tickets 70 to 73 combine their keys with this one's `edit` and `review`.
