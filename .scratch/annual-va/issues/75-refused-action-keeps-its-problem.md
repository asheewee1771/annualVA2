# 75: A refused action keeps its problem on screen and the screen catches up with the server

**Spec:** [Annual VA spec](../spec.md); follow-up found by the reviews of tickets 70 to 73 (ADR 0062).
**Release:** 1
**What to build:** The screens now offer a control only while the server's `allowed` key for it is true (ADR 0062). That fixed what is offered, but two problems are left when a stale screen acts. Both were raised by the react check or the reviewer in tickets 70, 71, 72 and 73, were not fixed there because each ticket's scope was the keys, and are the same family:

1. **The refused action's problem is lost when its key flips false.** A control that is refused with a 409 reads the VA Submission or the list again; the key is now false, so the parent unmounts the control, and with it the component state that held the server's problem. The user sees the control vanish with no reason.
   - Cyber Manager's justification review: `ReviewForm.tsx` (`problem` in `useState`), mounted by `ReviewedJustifications` in `ReviewScreen.tsx` only while `allowed.reviewJustification` is true. A refused review (for example `invalid-transition` after the VA Submission was returned) makes the key false.
   - The VA happened form: `VaHappenedForm` in `ConditionalExemptionPanel.tsx` keeps `problem` in state and calls `onRecorded()` on a 409; the panel renders the form only while `allowed.recordVa` is true. It happens only when the page was open across the lapse date, since the key is already false on a load after that date.
   - A refused Confirm of a scan date and target: `ConfirmForm` in `ScanDateForm.tsx` shows its problem, and `ScanDateForm` mounts it only while `file.allowed.confirm` is true, so a re-read that turns the key false (for instance after the VA Submission is submitted in another tab) takes the problem with it. Verify whether the form re-reads on a refusal at all (it calls `onSaved` only on success); if it does not, this is the second problem below instead.
2. **A refused action does not make the screen re-read.** The key stays true on a screen that the server has already moved past, so the control stays offered and is refused again.
   - A refused Download of a replaced file: `LastReportedIn` in `FindingRow.tsx` sets the problem in the parent and does not re-read, so `allowed.download` stays true.
   - Any of the controls in 1 that does not re-read on a refusal.

The fix is one small, shared way for a screen to hold a refusal and catch up, used by every control above. Recommended shape (a choice for the implementer to confirm against the code, recorded in the ticket's comments): the problem is kept in the component that stays mounted (the parent or the section, not the control that the key unmounts), shown where the control was, and a refusal with status 409 (the server saying the state moved) makes the section read its resource again, while a 400 (a bad field) keeps the control and shows the problem against the field, as it does now. Do not re-read at each poll: every read of the Scan Reports and of some lists is an audit entry (ticket 72's note), so re-read only after a refusal.

**Blocked by:** none
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; small to medium. Front end only, unless the check below finds a control whose refusal answer is not a problem with a status.

- [x] Each of the controls named above (justification review, VA happened, Confirm scan date, Download of a replaced file) keeps the server's problem on screen after a refusal even when its key turns false, shown where the control was, and a 409 makes the screen read its data again so the keys are current.
- [x] A 400 (a wrong field) behaves as before: the control stays, the problem is linked to its field.
- [x] No business rule is worked out in the browser: the screen still offers a control only from `allowed`, and the new code reads only the problem's status, as the screens already do.
- [x] No new read at each poll; the reads that do happen after a refusal are the ones the screen already makes. If a control's refusal is not an `ApiError` with a status, say so in the comments and keep the problem as before.
- [x] `cd frontend && npm run check` passes. Tests stay on Seam 1 (no React tests); if a back-end answer must change to make a refusal carry a status, add a Seam 1 test for it and run the back-end gate too.
- [ ] A walk in the browser (`/browser-test` or by hand, on a `dev-local` setup) of at least two of the cases: a Cyber Manager's review screen left open while the VA Submission is returned, then Confirm clicked; an SMO's prepare screen left open while the VA Submission is submitted in another tab, then Confirm clicked. Record what was seen under Verification.

### Verification (2026-12-14), merged but not closed: box 6 is open

**What was built.** A refused action keeps its problem on screen even when its `allowed` key turns false, and a refusal whose status says the state moved makes the screen read again (`hooks/useRefusal.ts`: `useRefusal`, `useKeyedRefusal`; rule `stateMoved` = 409, 410 or 404, status only). Applied to the Cyber Manager's justification review (`JustificationReview`, `HeldReviewForm`), the VA happened form (`ConditionalExemptionPanel`, notices split out into `ExemptionNotice`), Confirm scan date and target (held per file in `FileSection`), and Download of a replaced file (`StatusCell`). Which of the two problems each control had is in the comment below. Commits `3707a11` and `396076c`; merged by `14c8af0`. Front end only: the back end is unchanged, so no Seam 1 test.

**How it was verified.** `cd frontend && npm run check` passes on the final tree (Prettier, `tsc -b`, `vite build`, no raw HTML, dependency-cruiser, fallow). The back-end gate was not rerun (no back-end change; the last green run is ticket 74's: 1,493 tests, 0 failures, coverage met). Reviewer: Must-fix 0, no human decision. `/code-reviewer`: PASS (`artifacts/code-reviewer/75-refused-action-keeps-its-problem-compliance.html`), no Critical or High. The reviewer's small bug (a refused Confirm marked every file's inputs invalid) and two tidy-ups were fixed in `396076c` before the gate; the checks saw the final tree. Semgrep: 0 findings.

**Not covered.**
- **Box 6, the browser walk, is not done.** Nothing in this ticket was checked in a browser. It needs the whole `dev-local` stack (Spring Boot on 8443 and the shared PostgreSQL), a seeded VA Cycle and a VA Submission taken to In Review across two personas with step-up.
- **Medium (code-review, react):** the same defect family remains in controls the ticket did not name: Finding review and batch review, `ProposalForm` and `DeleteFinding` in `FindingRow.tsx` still keep their own problem and lose it on a re-read. A follow-up ticket is recommended.
- **Mediums (thermo-nuclear):** one idea is split four ways (`useRefusal`, `Refusal`, `useKeyedRefusal`, `HeldReviewForm`), `useKeyedRefusal.forKey` builds a new object each render and its key and problem can drift, and `FileSection` holds two refusal mechanisms in a 684-line file.
- **Open edges the implementer recorded:** a refused Confirm re-reads the files and modes but not the VA Submission, so the read-only notice on a stale prepare screen waits for its next read; `ConditionalExemptionNotice` still drops the whole VA happened panel and its problem if the VA Submission moves to Exemption Requested.
- **IM8 items for a person:** that the back end never puts report content in a Problem title or detail for 400, 404, 409 or 410 (the screen now keeps and shows them); that one re-read per refusal is acceptable where every read is an audit entry; that a 404 or 410 re-read reveals nothing more than the 404 already does.
- Semgrep also lists two High results in `e2e/scripts/` (not touched here, not counted).

## Comments

**2026-12-14, raised by the agent at the user's request:** the user asked for this write-up after tickets 70 to 74 were merged. Not yet approved for scope. Sources: ticket 70's react check (Confirm and Download), ticket 72's reviewer (`ReviewForm`), ticket 73's reviewer (`VaHappenedForm`), and the IM8 manual-review items of tickets 70 and 71 (a stale-screen walk in the SIT).

**2026-12-14, implementer: which problem each control had** (read from the code and the order of calls, before changing anything).

| Control | Problem 1 (key flips, control unmounts, problem lost) | Problem 2 (no re-read after a refusal) |
|---|---|---|
| Justification review (`ReviewForm`, mounted by `ReviewScreen`) | yes: the problem is in `ReviewForm` state; a 409 calls `onReviewed`, the key goes false, the form unmounts | no: it already re-reads on a 409 |
| VA happened (`VaHappenedForm`) | yes: problem in the form's state, `onRecorded()` on a 409, the panel drops the form when `allowed.recordVa` turns false | no: it already re-reads on a 409 |
| Confirm scan date and target (`ConfirmForm`) | latent, becomes real once it re-reads | yes: it called `onSaved` only on success, and `onSaved`/`onConfirmed` only re-reads the readiness, never the files whose `allowed.confirm` it is, so a refusal (always 409 on the server: `invalid-transition`, `file-superseded`) left the key true. The file can also leave the list (a rescan) and take `ScanDateForm` with it, so the problem is held a level up, in `FileSection` |
| Download of a replaced file (`LastReportedIn`) | no: the problem is in `StatusCell`, which stays mounted | yes: the parent set the problem and never re-read. The server refuses a download with 410 (`disposed`) or 404 (not accepted, or the file gone), not 409 |

Every refusal is an `ApiError` with a status (the back end already answers `RejectedRequestException`/`ResourceNotFoundException` with one), so no back-end change and no Seam 1 test was needed.

**Shared way:** `hooks/useRefusal.ts`. `useRefusal(reread)` returns `{ problem, setProblem, refuse }`; the component that stays mounted holds it, shows the problem where the control was, and passes the object to the control as `refusal`. `refuse(failure)` stores the problem and calls `reread` once when the status says the state moved. It never reads at any other time. Used by `JustificationReview` (new, in `ReviewScreen.tsx`), `ConditionalExemptionPanel` (with the notices split out into `ExemptionNotice`), `FileSection` in `ScanReportCard.tsx` (its existing problem, now shared with Confirm) and `StatusCell` in `FindingRow.tsx`. `ReviewForm` holds its own refusal (a wrapper over `HeldReviewForm`, which takes the caller's), so the batch and Finding review forms (not named by this ticket) behave as before except that they now also re-read on a 404 or 410 as well as a 409 (the shared `stateMoved` rule; harmless, one extra read after a refusal). A refused Confirm is kept per file (`useKeyedRefusal`): its problem marks only that file's inputs and is shown under the files with the file's name.

**Decision for a human:** the ticket says a 409 re-reads. Download is refused with 410 and 404, never 409, so the rule is "409, 410 or 404" (`stateMoved` in `useRefusal.ts`, status only). A 400 and anything else (403, 5xx, unreachable) keeps the control and does not re-read. Narrow it to 409 only if you prefer; then the Download of a replaced file would still be offered after a refusal.

**Not done:** the Confirm refusal re-reads the files and Scan Report modes (the section's `onChanged`), not the VA Submission itself, so the read-only notice at the top of a stale prepare screen still waits for its own next read; the Confirm control and every other file key are current. `ConditionalExemptionNotice` still drops the whole panel (and the problem) if the VA Submission moves to Exemption Requested; not in the ticket.


**Browser walk not done (box left unticked):** it needs the whole `dev-local` stack started from this worktree (Spring Boot on the fixed port 8443 and the one PostgreSQL the main checkout also uses), a seeded VA Cycle, Register upload and a VA Submission taken to In Review across two personas with step-up, which was not attempted inside this implementer run. `npm run check` is green; the walk of two cases is still to do.
