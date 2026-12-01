# 71: A Finding's and a Bulk-set batch's Allowed Actions

**Spec:** [Annual VA spec](../spec.md); design in ADR 0062 items 2, 3 and 6.
**Release:** 1
**What to build:**
- **`FindingView`** answers `allowed: { delete, review }`.
  - `delete`: the VA Submission's `allowed.edit` (ticket 69), Manually Entered, and never had a proposal. That is the rule `FindingStore.REMOVE_UNPROPOSED` keeps, written once.
  - `review`: the VA Submission's `allowed.review`, and the Finding has a current proposal.
- **`BatchSummary`** answers `allowed: { review }`: `allowed.review`, and some member's current proposal is the batch's and still PENDING. Today that rule has two server copies, the SQL count at `FindingStore.java:293` and the Java loop at `Reviews.java:114-127`; merge them into one.

The browser copies to delete:
- `FindingRow.tsx:304`. It reads the current proposal where the server reads any proposal ever, which is a latent drift.
- `ReviewFindingsList.tsx:14`.
- `BatchesSection.tsx:83`.
**Blocked by:** 69 (The VA Submission's Allowed Actions)
**Status:** closed
**Effort (orchestrator estimate):** not estimated; small to medium.

- [x] Every Finding and every batch the API returns carries its keys. Each key is the one predicate or SQL fragment its command refuses by, and the batch's two server copies are one.
- [x] Paired Seam 1 tests. A Manually Entered Finding whose only proposal was withdrawn reads `delete` false and is refused with `finding-has-history`. A batch with nothing pending reads `review` false and is refused with `nothing-to-review`. A Finding or batch under a VA Submission whose `review` is false reads `review` false.
- [x] The browser copies are gone; the rows and the batch list read `allowed`.
- [x] Both gates pass.

### Verification (2026-12-01)

**What was built.** Every Finding the API returns (the Findings list, the rework queue and the answer of entering a Finding by hand) carries `allowed: { delete, review }`, and every Bulk-set batch carries `allowed: { review }` (ADR 0062).
- **One rule, two uses.**
  - `delete`: the VA Submission's `edit`, `FindingSource.deletableByHand()` and the SQL fragment `FindingStore.REMOVABLE`, which `REMOVE_UNPROPOSED` and the `removable` column both embed.
  - Finding `review`: the VA Submission's `review` and a current proposal.
  - Batch `review`: the VA Submission's `review` and a member awaiting review. The batch list's SQL count and `Reviews.reviewBatch`'s Java loop were two copies of one rule; they are now one fragment, `AWAITING_REVIEW` (built on `STILL_IN_BATCH`), embedded in the counts and in `LOCK_BATCH`, whose marks the loop reads.
- **`Submissions.allowed(ReadTarget)`** (added without a caller by ticket 70) has its first caller; its Javadoc and that of `mayEdit(ReadTarget)` now say the target must come from `readTarget` or `precheckEdit`.
- **Screens.** Delete, Confirm and Dispute on a Finding, and Confirm batch and Dispute batch, read `allowed`. The browser copies are deleted. The prepare screen re-reads the Findings when the VA Submission's `allowed.edit` changes, so Delete follows a submit.
- **No behaviour change.** No command's answer, refusal order or audit entry changed (reviewer: verified, including a PostgreSQL probe that the marks in `LOCK_BATCH`'s select list use the post-lock row version).
- **Commits.** `53d2e12` (back end and tests), `0c7e5a6` (front end), `7b78bc9` (ADR 0062, run book), `5ef091d` (report); merged by `4f71803`.

**How it was verified.**
- Seam 1: `FindingAllowedTest` (13 tests) pairs each key with its command: false and refused with its code, then true and accepted. It includes a Finding with history (`finding-has-history`, including one whose proposal is in history but not current, a state no command produces and the test sets in the database), a parsed Finding (`not-manually-entered`), In Review (`invalid-transition`), the Cyber Manager, the VA POC and a stranger (403 and 404), a Cyber Manager who is also the SMO (`sod-conflict`), a batch with nothing awaiting (`nothing-to-review`) and one partly awaiting (the batch review decides exactly the members the list counted), a member whose proposal was withdrawn, the rework queue's keys, and the entry answer's keys equal to the list's right after.
- Mutants: ten by the implementer, each key's every conjunct, `AWAITING_REVIEW`, `REMOVABLE` and the batch loop, all killed by `FindingAllowedTest` (one survived once; a test was added). The reviewer added none and judged the rest pinned.
- Back-end gate: `./mvnw -B -ntp clean verify` on the final back end: 1,468 tests, 0 failures, 1 skipped, line coverage 98.0 %, branch 91.9 %, BUILD SUCCESS. Front-end gate: `npm run check` passed on the final tree. `refresh-tech-arch-doc.py --check` is clean.
- Review: reviewer Must-fix 0, no human decision. `/code-reviewer`: PASS in both rounds (`artifacts/code-reviewer/71-finding-and-batch-allowed-actions-compliance.html`). Round one's three Mediums are fixed: `Allowed.of` took four positional booleans and the hand-entry answer passed five literals (now typed, with `Allowed.justEntered()` and a test that the entry's keys equal the list's), and Delete stayed enabled after Submit on an already-loaded page (now re-read). Round two has no Critical, High or Medium. Build, thermo-nuclear, react and springboot saw the final tree. Code-review and IM8 were carried over from round one (the pass after it touched `FindingView`, `ManualFindings`, `FindingStore`, a Javadoc, the test, seven front-end files and wording); the other checks read the whole final diff. Semgrep was rerun on all 22 changed files of the final tree: 0 findings.

**Not covered.**
- Lows left, in the report. The ones most likely to matter later:
  - `FindingStore.batches` takes the caller's permission as a bare boolean (`mayReview`) into the data layer; the store should return counts and the service add the key (thermo-nuclear F-10).
  - `Row.proposed()` means "has a current proposal" but reads like the history fact `removable` holds; rename to `hasCurrentProposal()` (F-08).
  - `LockedMember` holds two booleans and the last `else` means REVIEWED by default; if `AWAITING_REVIEW` gains a condition a member could be reported REVIEWED wrongly (F-09).
  - A narrower `mayReview` accessor on `Submissions` was left on purpose: the cost is a few indexed reads on screens that are not polled.
- Stale-screen handling from ticket 70 is still open: a refused Confirm keeps its problem in a component that `allowed.confirm` unmounts, and a refused Download does not re-read. This ticket does not make them worse. The react check suggests one follow-up ticket for them.
- IM8 manual-review items for a person: that every role that may view a System may see the `allowed` booleans on every Finding and batch; a SIT walk of a stale screen (a Cyber Manager's review screen left open after the VA Submission is returned, an SMO's prepare screen left open after Submit in another tab); optionally a SIT check that a batch review that waited on a concurrent proposal reports that member as `PROPOSAL_CHANGED` (no test races it). Standing for tickets 72 and 73: any new caller of `Submissions.allowed` or `mayEdit` must pass a target from `readTarget` or `precheckEdit`.
- Semgrep also lists two High results in `e2e/scripts/` (browser-test tooling) in files this ticket does not touch; they are not counted here.
- Nothing was checked in a browser.

All four boxes are ticked.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2).

**2026-12-01, built; no decision was needed and no behaviour changed:**
- **Finding `review` is a half-rule by design.** The command also refuses `proposal-changed` when the proposal the request names is not the current one; a key cannot know that proposal, so it reads the half it can: a current proposal exists. A Finding already confirmed or Disputed stays `review` true, because a re-review is accepted. ADR 0062 item 1 holds (reviewer: a fact forced by the command's shape).
- **The latent drift the ticket names is real but unreachable today.** No command withdraws a proposal on a Manually Entered Finding (only a file that reports a Finding again withdraws one, and a Finding entered by hand is reported by no file), so the state in this ticket's test wording ("a Manually Entered Finding whose only proposal was withdrawn") is set in the database. The server reads any proposal ever, which the key now does too.
- **A batch is refused `nothing-to-review` when no member awaits review only once the VA Submission takes the review;** otherwise the refusal is `invalid-transition` or `sod-conflict`, first. ADR 0062's correction and the run book say so.
- The line numbers in this ticket's text were written on 2026-11-28 and have shifted.
