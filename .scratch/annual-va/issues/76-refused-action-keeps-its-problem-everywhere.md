# 76: The remaining controls keep a refused action's problem, and the shared hook is simpler

**Spec:** [Annual VA spec](../spec.md); follow-up to [ticket 75](75-refused-action-keeps-its-problem.md), raised by its `/code-reviewer` run (ADR 0062).
**Release:** 1
**What to build:** Ticket 75 gave four controls a shared way to keep a refused action's problem on screen and to read again when the state moved (`frontend/src/hooks/useRefusal.ts`: `useRefusal`, `useKeyedRefusal`, rule `stateMoved` = 409, 410 or 404). Its reviewers found the same defect family in controls the ticket did not name, and three structure findings in the new code. This ticket finishes the family.

1. **Controls still on the old pattern.** Each keeps its own `useState<Problem>` (and, in places, a duplicate `UNREACHABLE`), so a re-read that turns its key false, or a list that reloads, can take the problem with it, and the rule for when it re-reads differs between controls in the same row. Verify per control, from the code and the order of calls, which of the two problems it has (the problem lost when its key flips and the control unmounts; or no re-read after a refusal), write that down in the ticket's comments as ticket 75 did, then move it onto the shared hook:
   - the Finding review and the batch review forms (`ReviewForm` as used by `ReviewFindingsList` and `BatchesSection`; ticket 75 already gave `HeldReviewForm` a caller-held refusal, and left these two on `ReviewForm`'s own, which now also re-reads on 404/410);
   - `ProposalForm` and `DeleteFinding` in `frontend/src/screens/smo/FindingRow.tsx` (and any twin in `ScanReportCard.tsx`);
   - any other control a search for `useState<Problem` and for `catch (failure)` in `frontend/src/screens` finds that is offered from an `allowed` key; list what the search found and what you left out and why.
2. **Two edges ticket 75 recorded.**
   - A refused Confirm re-reads the files and Scan Report modes but not the VA Submission itself, so the read-only notice and `allowed.edit` on a stale prepare screen wait for their next read. Decide, from the code, whether a refusal should also re-read the VA Submission. Note the prepare screen re-reads the Scan Reports when `allowed.edit` flips, and every read of the Scan Reports is an audit entry (ticket 72): do not add a poll or a second read per refusal.
   - `ConditionalExemptionNotice` (the frozen-state notice) drops the whole "VA happened" panel and its problem if the VA Submission moves to Exemption Requested. Keep the problem visible there, or say why it cannot be.
3. **Simplify the hook (thermo-nuclear Mediums on ticket 75).** One idea is split four ways (`useRefusal`, `Refusal`, `useKeyedRefusal`, `HeldReviewForm`) with `ReviewForm` as a self-owning twin of `HeldReviewForm`; `useKeyedRefusal.forKey` builds a new object each render and its key and problem are separate state cells that can drift; `FileSection` in `ScanReportCard.tsx` (684 lines) holds two refusal mechanisms plus `ConfirmRefused` with a silent "a file" fallback. Reduce it to one mechanism with one entry point if it can be done without changing behaviour; keep the per-file Confirm behaviour ticket 75 fixed (a refused Confirm marks only that file's inputs and names the file).

**Blocked by:** 75 (merged; its last box, a browser walk, is separate and does not block this)
**Status:** closed
**Effort (orchestrator estimate):** not estimated; small to medium. Front end only, unless a control's refusal is not an `ApiError` with a status (then say so and keep its problem as before).

- [x] Every control found by item 1 keeps the server's problem on screen after a refusal even when its key turns false or its list reloads, shown where the control was, and a refusal whose status says the state moved (the shared rule) makes the screen read its data again once. The ticket's comments say, per control, which of the two problems it had.
- [x] A 400 (a wrong field) behaves as before for each: the control stays and the problem is linked to its field.
- [x] The two edges in item 2 are decided in the comments and built or explicitly left, each with its reason; no new read at any poll and no second audited read per refusal.
- [x] The shared mechanism is one hook with one way in (item 3), or the comments say what could not be merged and why; the per-file Confirm behaviour is unchanged.
- [x] No business rule is worked out in the browser: a control is still offered only from `allowed`, and the new code reads only the problem's status.
- [x] `cd frontend && npm run check` passes. Tests stay on Seam 1 (no React tests); a back-end change, if one is needed, gets a Seam 1 test and the back-end gate.

### Verification (2026-12-15)

- `cd frontend && npm run check` exit 0 on the final tree (Prettier, `tsc -b`, `vite build`, no raw HTML, dependency-cruiser, fallow). Back end unchanged (empty diff), so no Maven run.
- `/code-reviewer` round 5: WARN, no Critical or High. Build PASS, Semgrep PASS (not rerun in round 5), IM8 PASS (carried from round 1), thermo-nuclear 0/0/4/5, code-review 0/0/0/5, React 0/0/2/3. Report: `artifacts/code-reviewer/76-refused-action-keeps-its-problem-everywhere-compliance.html`.
- Browser walk of this ticket: **not done**. Ticket 75's walk passed for its own cases.
- Left open, non-blocking: the open Mediums are structural (registry could be a derived rule; three ways to hand refusals down; the read-once hold copied across holders; `FinishReview` outside the shared notice; registry context re-renders every row on registration; registry is a Set, not a count) plus Lows (focus after Dismiss, Dismiss label has no record name, `show()` can replace another record's held problem, alert markup). `Editable` stays stale after a refused Propose, Bulk apply or Delete of a Finding, as decided above.

## Comments

**2026-12-14, raised by the agent at the user's request:** follow-up named in ticket 75's `/code-reviewer` report (code-review and react Mediums, thermo-nuclear Mediums) and in its Verification ("Not covered"). A browser walk of tickets 75 and 76 together is wanted at the end: a refused action on a stale screen must show its problem and then catch up. Ticket 75's walk (box 6) is run separately.

**2026-12-14, implementer: which problem each control had** (read from the code and the order of calls, before changing anything). P1 = the problem is lost when its key flips and the control unmounts (or the control is made again); P2 = no re-read after a refusal, or a different rule from the shared `stateMoved` (409, 410, 404).

| Control | P1 | P2 |
|---|---|---|
| Finding review (`ReviewForm` in `ReviewFindingsList`) | yes: problem in the form's state; the form is mounted only while `finding.allowed.review`, and the row itself can leave a filtered list (`NOT_IN_A_BATCH`, changed since last review) after the re-read | no: it re-reads on 409, 410, 404 (`onReviewed`) |
| Batch review (`ReviewForm` in `BatchGroup`) | yes: same, `batch.allowed.review` | no |
| `FinishReview` (return, pass to endorsement) | yes: rendered only while `reviewable`; a refused move re-reads, the key goes false (the VA Submission was returned in another tab), panel and problem go | partly: it re-read on 409 only |
| `ProposalForm` (`FindingRow`) | no: it stays until the proposal succeeds (it is disabled by `Editable`, not hidden; a new status makes a new form) | yes: it never re-read after a refusal |
| `DeleteFinding` (`FindingRow`) | yes: problem in the control, mounted only while `finding.allowed.delete`, and the row leaves the list on a 404 | different rule: it re-read after any failure, including a 400 |
| `BulkBar` apply | no (it is disabled by `Editable`, cleared by the person) | yes: no re-read after a refusal |
| `ManualFindingForm` | yes: mounted only while `mode.allowed.enterFindings` | yes: no re-read |
| `ScanReportModeForm` | yes: it is made again when the mode, the allowed modes or `allowed.changeMode` change (its `key`), which dropped its state | yes: no re-read |
| Download of a report file (`FileRow`) | no (held in `FileSection`) | yes: no re-read |
| Delete, Replace and Upload of a report file | no (held in `FileSection` since ticket 75) | different rule: they re-read after every outcome; they now re-read once, and for a refusal that says the state moved the hook's read is the one |
| Rework: `ReworkFinding` save | yes: keyed by the Finding, so the queue read after it can make it again or empty | yes: no re-read |
| Endorse and Return for rework (`useMove`) | no (held by the screen) | different rule: re-read on 409 only |
| Start (`SmoInboxScreen`) | no (held by the screen) | different rule: re-read after any failure |
| VA happened, Confirm scan date, Download of a replaced file, justification review | done in ticket 75 | |

Every refusal is an `ApiError` with a status (a failure that is not one reads as "the server could not be reached", status 0, as before), so no back end change and no Seam 1 test.

**What the search found and left out** (`useState<Problem` and `catch (failure)` in `frontend/src/screens`): left out because the control is not offered from an `allowed` key, or its problem is already held where it stays mounted and it re-reads every time, or it is not a refused action: `DeclarationForm`/`SubmitProblem` (ticket 70 holds the problem in the section and re-reads after any failure: the reads are the VA Submission, the wording and the readiness, and the rule there is deliberately every status); `ExemptionRequestScreen` (a form reached from the inbox's `requestExemption`, a whole screen of its own: the key is not read again on it); `SelectAllMatching` (a read, not an action); `NotificationsScreen`, `RoleHolderReviewScreen`, `RegisterScreen`, `ExportsScreen`, `DisposalScreen`, `DeclarationScreen` (VA POC), `CloseCyclePanel`, `ExemptionQueueScreen`: forms and decisions of screens whose controls are not offered from an `allowed` key in this release or are one-shot forms on a screen that stays mounted; a person can choose to move them later. `EndorseScreen`'s `useMove` and `SmoInboxScreen` start were moved onto the hook only for the one rule.

**Edge 1: should a refusal also re-read the VA Submission? Built for Confirm only.** A file's `allowed.confirm` includes the VA Submission's answer and the prepare screen already re-reads the files, the Scan Reports and the Findings when `allowed.edit` flips (`SubmissionPrepareScreen` effect). A refused Confirm now re-reads the files and the VA Submission, and not the Scan Reports: the Scan Reports are read once, by that existing effect, and only if `allowed.edit` actually changed. Before, every refused Confirm read the Scan Reports (audited) and the read-only notice waited. So the audited reads per refusal go from one to zero or one; no poll, no second read per refusal. A refusal of Delete, Replace, Upload and Download of a file, of the mode form and of the Finding form still reads what it read (files and modes, or the modes). Not built: the same VA Submission read for a refused Propose, Bulk apply or Delete of a Finding (the Findings list is audited and the flip effect reads it again, so it would be two list reads for one refusal), or for a refused Delete or Replace of a file: left for a decision.

**Edge 2: `ConditionalExemptionNotice`.** Built: the notice (always mounted on the prepare screen) holds the refusal and shows its problem when the panel is gone, whether the key turned false or the VA Submission moved to Exemption Requested.

**Item 3, the hook.** `useRefusal(reread)` is now the one hook and the one way in: it holds one `{ key, label, problem }` (one state cell, so key and problem cannot drift), returns the refusal of an action with no record of its own and `forKey(key, label)` for one record, plus `held` for the places that show a refusal away from its record (`RefusalNotice`: a Finding that left a list, a file, with its name, so the "a file" fallback is gone). A control is handed a `Refusal` (`problem`, `refuse(failure)`, `clear()`); `refuse` returns whether it re-read, so a caller that reads after its own call (Upload, Replace) does not read twice. `useKeyedRefusal`, `HeldReviewForm` and the self-owning `ReviewForm` are gone; `ReviewForm` takes a refusal. `forKey` still builds a small object each render; nothing depends on its identity (no effect or memo takes it), so it was left. One refusal is held at a time per hook; a new refusal replaces it. `FileSection` now has one mechanism and no `ConfirmRefused`; the per-file Confirm still marks only that file's inputs and names the file (the label). `ScanReportCard.tsx` stays at 684 lines (the manual-finding gate moved to `ManualFindingEntry`).

**Behaviour changes to know about:** a refusal with a status other than 409, 410, 404 or 403 (a 400, 5xx or an unreachable server) no longer re-reads for Delete a Finding, Delete a file, Start a VA Submission, and the VA POC moves (they re-read after any failure or after 409 only); a 404 or 410 now re-reads for the Finish review and the VA POC moves. One problem is held at a time per list, so a refused Delete on one Finding replaces the earlier one on another.

**Not done (box 6 of ticket 75's kind):** no browser walk, as the environment forbids starting the stack here. Tests stay on Seam 1 (no React tests, nothing to add: no back end change).

**2026-12-14, decision by the user (reviewer's Human Decision Needed, also left open by ticket 75): a 403 counts as state moved.** `stateMoved` is now 409, 410, 404 or 403 (status only). ADR 0062 makes a refused role, ownership or segregation-of-duties check a 403, which the view's `allowed` key stands for, so a 403 means the key was stale and one re-read brings it current. A 400 still keeps the control and does not re-read; a 5xx or an unreachable server does not re-read (the delete-lost-response case stays open, not decided). The shared rule above (409, 410 or 404) in this ticket's table and in ticket 75 read as before 2026-12-14.

**2026-12-14, implementer, correction pass after `/code-reviewer` (thermo-nuclear High, react Medium).**

Fixed:
- `ProposalForm`, the "Last reported in" Download (`StatusCell`) and `BulkBar` no longer hold their refusal inside a component a re-read can unmount. `FindingsSection` holds one refusal for the rows and the bulk bar (`useRefusal(reload)`), keyed `<findingId>:delete|propose|download` and `bulk`, each with a label ("The proposal for X"). Each control shows its problem where it was; `RefusalNotice` shows it under the list when the row, or the bulk bar, is gone. Choosing another status on a row clears the held refusal (a new attempt, as the form's `key` did before). No new read: still `reload` once, after a refusal that says the state moved.
- `RefusalNotice` now owns the "shown elsewhere" comparison (`shownFor`: the keys whose controls show their own problem), instead of each caller computing `shown`.
- `Refusal.show(problem)` for the browser's own early feedback on a chosen file; `showEarly` no longer fakes an `ApiError` or goes near `refuse` (so it can never read, even if `stateMoved` widens).

Left, with reasons:
- `stateMoved` and the 403 re-read: not touched, the user is deciding whether `csrf-rejected` and `step-up-required` 403s are exempt.
- The "offered ? form : problem" branch written in six places (thermo-nuclear Medium, code-review/react Low): each has a different form, key and problem layout; one component would take as many props as it saves lines. Left.
- `refuse` returning whether it re-read (Upload, Replace), and the reread dispatching on the key in `FileSection` with the magic keys "mode" and "manual": a per-key `reread` would need `forKey(key, label, reread)` and change every caller; the coupling is documented on `Refusal.refuse`. Left.
- The three-level callback to re-read the VA Submission after a refused Confirm, and `ScanReportCard` still at 684 lines and about 14 props: a context for the prepare screen's reads is a larger change than this ticket. Left.
- `clear` drops whatever is held, including another control's problem (one slot per hook, by design: one problem at a time, as in ticket 75). Left.
- `Refusals` passed whole to `FindingsTable`/`FindingRow` where only `forKey` is used: kept, `held` is read by the section only, and a `Pick` adds a type for no behaviour. Left.
- `NoFindingsYet` extraction as a drive-by: it was needed to get `FindingsList` under the fallow cognitive limit after the new prop; it stays in the same commit as the change that required it.
- Comment lines over 120 columns: Prettier does not wrap comments; not changed.
- `ConditionalExemptionNotice` shows a bare problem with no lead line: left (its text is the server's, and the panel's own heading is gone with it); worth a look in the walk.
- A refused Confirm no longer reads the Scan Report modes unless `allowed.edit` flips (permitted by edge 1): to check in the browser walk, which is still not done.

**2026-12-14, refinement by the user (the /code-reviewer's code-review Medium): a 403 of type `csrf-rejected` or `step-up-required` does not count as state moved.** The client already refreshes the CSRF token or sends the person to a fresh sign-in for those, so a re-read would only add an audited read. `stateMoved` reads the status and the problem's `type`, never its text. Every other 403 re-reads once.


**2026-12-14, implementer, correction pass 2 (`/code-reviewer` round 2).**

Fixed:
- **H1, Upload of a report file.** The actions on the files are now held by `ScanReportCard`, beside the mode and manual refusals, one problem per kind (`files-<kind>`); `FileSection` shows it where the control was, and the card shows it under the sections when the section is gone (no files and the Scan Report takes none). A refused Confirm is still held per file with the file's name and shown under that kind's scan dates, and still reads the files and the VA Submission only. `ScanReportCard.tsx` went from 684 to 663 lines (`ScanDates` moved to its own file, `EvidenceNote` and `UploadSlot` extracted, `showEarly` replaced by `Refusal.show`).
- **M (code-review), `clear`.** `Refusal.clear()` now forgets the problem only if it is that control's own, so changing a select on another row, choosing a file, or a download click no longer wipes another record's held problem. A retry of the same control still clears it.
- **M (react), `FinishReview`.** The move's problem is shown beside the readiness error or the loading line, so a failed readiness re-read cannot replace it.
- **M (thermo-nuclear), `shownFor`.** Replaced by `RefusalSlots` / `useRefusalShown`: each control that shows its own problem reports itself (only while it would render one: the Propose form while open, the download problem only with a proposal, the rework status fields only while open with a status chosen), and `RefusalNotice` shows whatever no control reports. The key lists and their mirrored render conditions are gone, and this also closes the two Lows about a propose or download problem being hidden with no control to show it.
- **L (thermo-nuclear L1, code-review Low 3):** `forKey(key, label, own)` takes the record's own re-read, so `FileSection` no longer chooses the read from "a key means Confirm". **Low (react L4):** the hook's comment warns that `forKey` and its Refusals are new each render.

Left, with reasons:
- Making the hook return only `{ held, forKey }` with a required key (thermo L1): the key-less result is what six callers use for an action with no record; changing them all is more than this pass, and the card-level notice already filters by key prefix.
- Second `UNREACHABLE` in `SelectAllMatching` (thermo L2): not a refused action, out of scope; one export from `api/problem.ts` is a separate tidy.
- A lead line for `FinishProblem` and `ConditionalExemptionNotice` when the panel is gone (react L2): the server's title names the action; to look at in the browser walk, which is still not done.
- Comment lines over 120 columns: Prettier does not wrap comments.

**2026-12-15, implementer, correction pass 3 (`/code-reviewer` round 3).** The class was found in a new place each round, so the rule is now structural: a held refusal is shown by exactly one place, whatever unmounts.

- **The rule.** A control that shows its own problem reports it (`useRefusalShown`, only while it is on screen and holds a problem); `RefusalNotice` is the one catch-all per list or card and shows any held key that no control reports, with what it was about as text. It does not look at key names or kinds, so no key list can fall out of step with a render condition. Every list that uses `RefusalSlots` (`FindingsSection`, `ReworkScreen`, `ReviewFindingsList`, `ScanReportCard`) has one unfiltered catch-all. The other holders (`BatchGroup`, justification review, `FinishReview`, `ConditionalExemptionNotice`, `EndorseScreen`, `SmoInboxScreen`) show their problem themselves in the same component that holds it, so they cannot have two places.
- **H1, a refused per-file Confirm.** Held under `confirm-<fileId>` with the file's name, shown by the file's own `ScanDateForm` (under its name, where the form was) and reported; if its re-read drops the file, the card's catch-all shows it. The FileSection-level notice and its key filters (`heldWhere`, `files-` prefix) are gone. The mode form and the manual Finding form also report themselves, and have labels, so the mode refusal has a fallback if its form goes.
- **M, one slot per kind.** The actions on a file are held per file and action (`file-<id>:download|delete|replace`) and shown in the file's row or Replace form; only the upload is per kind (`files-<kind>`), shown in its form. Another file's or action's `clear()` or `show()` no longer touches them.
- **M, registration.** `useRefusalShown` is a layout effect and registers only while the control holds a problem, so a page of rows registers nothing until one is refused, the registry holds at most one key, and there is no painted frame with both or neither.
- **M, stale notice with no dismiss.** Chosen: the catch-all has a Dismiss button (and the hook has `dismiss`), not an automatic clear when the record is gone, since a refusal can come from a record the list never showed (the page was changed) and the person should be the one to drop it. It still clears when the same control is tried again or another refusal replaces it.
- **Cheap Lows.** One `UNREACHABLE` exported from `api/problem.ts` and used by `useRefusal` and `FindingsSection` (the other screens still define their own: not refused actions, out of scope). `ScanReportCard.tsx` went from 663 to 459 lines (the file rows and list moved to `ReportFileList.tsx`, `uploadWords` extracted).
- **Left.** `Refusal.key` being public and the hook returning both a key-less Refusal and a factory (a registry detail, judged and not counted by the reviewer); `refuse` returning whether it read (documented, avoids a second audited read); the repeated "problem or null" line. Browser walk still not done. Ticket boxes and Status untouched.
- **2026-12-15, round 4 (two Medium).** (1) `ReviewedJustifications` and `BatchesSection` now hold the refusals (per `reportType` and per `batchId`, with `useRefusal(reviewed)`) inside a `RefusalSlots` with one `RefusalNotice` each; `JustificationReview` and `BatchGroup` take their `Refusal` and report it with `useRefusalShown`. A refused justification Confirm whose re-read drops the report from the section is now shown by the notice, with a Dismiss. (2) `ReworkScreen`: a refusal of a save that says the state moved reads the queue, the readiness and, once, the VA Submission (`onMoved`), so `allowed.edit` is the server's and Save is not offered again; the refusal stays shown. Ticket boxes and Status untouched.
- **2026-12-15, closed.** Round 5 passed (WARN, no Critical or High); both round 4 Mediums closed. Merged to main. Browser walk not done; the remaining Mediums and Lows are listed under Verification.
