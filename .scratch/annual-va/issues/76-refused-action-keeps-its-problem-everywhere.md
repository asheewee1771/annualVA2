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
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; small to medium. Front end only, unless a control's refusal is not an `ApiError` with a status (then say so and keep its problem as before).

- [ ] Every control found by item 1 keeps the server's problem on screen after a refusal even when its key turns false or its list reloads, shown where the control was, and a refusal whose status says the state moved (the shared rule) makes the screen read its data again once. The ticket's comments say, per control, which of the two problems it had.
- [ ] A 400 (a wrong field) behaves as before for each: the control stays and the problem is linked to its field.
- [ ] The two edges in item 2 are decided in the comments and built or explicitly left, each with its reason; no new read at any poll and no second audited read per refusal.
- [ ] The shared mechanism is one hook with one way in (item 3), or the comments say what could not be merged and why; the per-file Confirm behaviour is unchanged.
- [ ] No business rule is worked out in the browser: a control is still offered only from `allowed`, and the new code reads only the problem's status.
- [ ] `cd frontend && npm run check` passes. Tests stay on Seam 1 (no React tests); a back-end change, if one is needed, gets a Seam 1 test and the back-end gate.

## Comments

**2026-12-14, raised by the agent at the user's request:** follow-up named in ticket 75's `/code-reviewer` report (code-review and react Mediums, thermo-nuclear Mediums) and in its Verification ("Not covered"). A browser walk of tickets 75 and 76 together is wanted at the end: a refused action on a stale screen must show its problem and then catch up. Ticket 75's walk (box 6) is run separately.
