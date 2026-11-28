# 74: The management summary offers only Quarters it can summarise

**Spec:** [Annual VA spec](../spec.md); found by the ADR 0062 inventory (architecture review candidate 2).
**Release:** 1
**What to build:** The Exports screen's Quarter select (`ExportsScreen.tsx:82-86`) always offers Q1 to Q4. But `ManagementSummaries.java:51-62` refuses a Quarter Handled outside the app with 400. The select should offer only the Quarters the server accepts. The cycle matrix the screen already reads (`GET /api/dashboards/cycle-matrix`) should say which Quarters are Handled outside the app, from the same rule the summary refuses by, and the screen should leave those out. This is ADR 0062 item 5 (a choice list) on a small scale.
**Blocked by:** none
**Status:** ready-for-agent
**Effort (orchestrator estimate):** not estimated; small.

- [ ] The read the Exports screen uses says, for each Quarter, whether a management summary may be made for it, using the rule `ManagementSummaries` refuses by.
- [ ] A Seam 1 test: a Quarter Handled outside the app reads as not allowed, and asking for its summary is refused with 400. Another Quarter reads as allowed and succeeds.
- [ ] The Quarter select offers only the allowed Quarters.
- [ ] Both gates pass.

## Comments

**2026-11-28, raised and approved:** split from ADR 0062's tickets on the user's decision, because it is a one-screen fix independent of ticket 69.
