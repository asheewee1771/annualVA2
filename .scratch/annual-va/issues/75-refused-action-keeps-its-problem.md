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
**Status:** closed
**Effort (orchestrator estimate):** not estimated; small to medium. Front end only, unless the check below finds a control whose refusal answer is not a problem with a status.

- [x] Each of the controls named above (justification review, VA happened, Confirm scan date, Download of a replaced file) keeps the server's problem on screen after a refusal even when its key turns false, shown where the control was, and a 409 makes the screen read its data again so the keys are current.
- [x] A 400 (a wrong field) behaves as before: the control stays, the problem is linked to its field.
- [x] No business rule is worked out in the browser: the screen still offers a control only from `allowed`, and the new code reads only the problem's status, as the screens already do.
- [x] No new read at each poll; the reads that do happen after a refusal are the ones the screen already makes. If a control's refusal is not an `ApiError` with a status, say so in the comments and keep the problem as before.
- [x] `cd frontend && npm run check` passes. Tests stay on Seam 1 (no React tests); if a back-end answer must change to make a refusal carry a status, add a Seam 1 test for it and run the back-end gate too.
- [x] A walk in the browser (`/browser-test` or by hand, on a `dev-local` setup) of at least two of the cases: a Cyber Manager's review screen left open while the VA Submission is returned, then Confirm clicked; an SMO's prepare screen left open while the VA Submission is submitted in another tab, then Confirm clicked. Record what was seen under Verification.

### Verification (2026-12-14)

**Browser walk (box 6), 2026-12-14, `dev-local`, built-in browser, from `main` at `df537d1`: both required cases passed.** Setup: the dev-local database already held VA Cycle 2026 and the six-System Register; the Register was uploaded again so the walk's System was in the current Quarter, and the 2027 dates of the sample reports were moved to 2026-12-13 in throwaway copies because the app refuses future dates. The same persona in a second tab did the action that made the first tab stale. Screenshots are in `D:\tmp\t75\walk\` (`A1-stale-review.jpg`, `A2-after-refusal.jpg`, `B1-stale-confirm.jpg`, `B2-just-after-refusal.jpg`, `B3-settled.jpg`).
- **Case B, an SMO's prepare screen:** tab 1 showed a Draft VA Submission with a parsed Dependency-Check file and its Confirm form; tab 2 (same SMO) submitted it. In tab 1, not reloaded, Confirm was refused `409 invalid-transition` ("This VA Submission's files cannot be changed in its present state", no report content). The screen showed "The scan date and target of dependency-check-report.json:" with the server's problem under the files, and it stayed after the re-read and a wait. The Confirm form, the inputs and the upload controls went away. After the refusal the page made one read of the files, one of the Scan Reports and two of readiness (one from each re-read), and nothing at a poll.
- **Case A, a Cyber Manager's review screen:** tab 1 showed the not-applicable justification of a Burp Suite report with Confirm and Dispute; tab 2 (same Cyber Manager) returned the VA Submission. In tab 1, not reloaded, Confirm was refused `409 invalid-transition` ("can be reviewed, returned or passed to endorsement only while it is In Review"). The screen then read "Returned for Rework" with its notice, the justification was still listed Awaiting review, the problem stayed under it, and Confirm and Dispute were gone. One read each of the batches, the Findings, readiness, the VA Submission and the Scan Reports followed, and nothing at a poll for a further 8 seconds.
- **Console:** only the browser's own "409 (Conflict)" line per refusal; no React or script errors. No defect found.
- **Not walked:** the Download of a replaced file after its content was disposed of (a 410); it needs a replaced file and a disposal and was skipped. Not covered by any browser check; the code path is the same hook.
- **One thing seen that the ticket already names:** in Case B the page header still said "Draft" after the refusal, because the re-read covers the files and the Scan Reports but not the VA Submission itself (ticket 76, item 2).
- **Left in the dev-local database by the walk (not tracked):** the walk's System was Returned for Rework and two Systems were moved to Q4 by the second Register upload.
- The preview servers and the throwaway files were removed and `git status` was clean afterwards; the PostgreSQL container was left running.

#### Verification of the build (written at merge)

**What was built.** A refused action keeps its problem on screen even when its `allowed` key turns false, and a refusal whose status says the state moved makes the screen read again (`hooks/useRefusal.ts`: `useRefusal`, `useKeyedRefusal`; rule `stateMoved` = 409, 410 or 404, status only). Applied to the Cyber Manager's justification review (`JustificationReview`, `HeldReviewForm`), the VA happened form (`ConditionalExemptionPanel`, notices split out into `ExemptionNotice`), Confirm scan date and target (held per file in `FileSection`), and Download of a replaced file (`StatusCell`). Which of the two problems each control had is in the comment below. Commits `3707a11` and `396076c`; merged by `14c8af0`. Front end only: the back end is unchanged, so no Seam 1 test.

**How it was verified.** `cd frontend && npm run check` passes on the final tree (Prettier, `tsc -b`, `vite build`, no raw HTML, dependency-cruiser, fallow). The back-end gate was not rerun (no back-end change; the last green run is ticket 74's: 1,493 tests, 0 failures, coverage met). Reviewer: Must-fix 0, no human decision. `/code-reviewer`: PASS (`artifacts/code-reviewer/75-refused-action-keeps-its-problem-compliance.html`), no Critical or High. The reviewer's small bug (a refused Confirm marked every file's inputs invalid) and two tidy-ups were fixed in `396076c` before the gate; the checks saw the final tree. Semgrep: 0 findings.

**Not covered.**
- **Browser:** the build was checked in a browser only by the walk above (two cases, both passed, run after the merge); the Download case and the other controls were not walked there.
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


**Browser walk:** not attempted inside the implementer run (it needs the whole `dev-local` stack); done afterwards by the main agent's walk, recorded under Verification above (both required cases passed).

**2026-12-14, closed:** all six boxes are ticked. The follow-up for the controls this ticket did not name, the two recorded edges and the hook's structure is [ticket 76](76-refused-action-keeps-its-problem-everywhere.md).
