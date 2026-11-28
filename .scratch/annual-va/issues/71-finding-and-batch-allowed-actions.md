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
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; small to medium.

- [ ] Every Finding and every batch the API returns carries its keys. Each key is the one predicate or SQL fragment its command refuses by, and the batch's two server copies are one.
- [ ] Paired Seam 1 tests. A Manually Entered Finding whose only proposal was withdrawn reads `delete` false and is refused with `finding-has-history`. A batch with nothing pending reads `review` false and is refused with `nothing-to-review`. A Finding or batch under a VA Submission whose `review` is false reads `review` false.
- [ ] The browser copies are gone; the rows and the batch list read `allowed`.
- [ ] Both gates pass.

## Comments

**2026-11-28, raised and approved:** part of ADR 0062 (architecture review candidate 2).
