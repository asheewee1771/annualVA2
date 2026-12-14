import { useCallback } from "react";
import { fetchFindings, reviewFinding, type Finding, type FindingFilter } from "../../api/findings.ts";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { RefusalNotice } from "../../components/RefusalNotice.tsx";
import { useRefusal, type Refusal } from "../../hooks/useRefusal.ts";
import { FindingReview } from "../shared/FindingCells.tsx";
import { FINDINGS_PAGE_SIZE, FindingsList } from "../shared/FindingsList.tsx";
import { ReviewForm } from "./ReviewForm.tsx";
import { useReviewSession, type ReviewSession } from "./reviewSession.ts";

/**
 * A Finding's review, and Confirm and Dispute where the Finding's `allowed.review` says so. A refused review reads the
 * list again, which can turn the key false and take the form away, so the refusal is held by the list and its problem is
 * shown here, where the form was.
 */
function FindingReviewCell({
  finding,
  session,
  refusal,
}: {
  finding: Finding;
  session: ReviewSession;
  refusal: Refusal;
}) {
  const proposal = finding.currentProposal;
  return (
    <>
      <FindingReview finding={finding} />
      {/* The Finding's key decides; `proposal` only narrows the type for the request (the key implies a current one). */}
      {finding.allowed.review && proposal ? (
        <ReviewForm
          idPrefix={`review-${finding.id}`}
          subject={finding.identifier}
          classification={session.classification}
          send={(input) => reviewFinding(finding.id, proposal.id, input)}
          onReviewed={session.reviewed}
          refusal={refusal}
        />
      ) : refusal.problem ? (
        <ErrorPanel problem={refusal.problem} />
      ) : null}
    </>
  );
}

/** The Findings proposed one by one: those whose current proposal was made in no batch (or that have none). */
export const NOT_IN_A_BATCH: FindingFilter = { batched: false };

/** The Findings whose proposal changed since their last review, in a batch or not (story 56). */
export const CHANGED_SINCE_LAST_REVIEW: FindingFilter = { changedSinceLastReview: true };

/**
 * A page at a time of Findings to review, the most severe first, each with its own Confirm and Dispute, narrowed by the
 * server to the filter: a batch's members still in it, the Findings not in a batch, or those changed since their last
 * review. It is read again on every refresh of the review screen.
 */
export function ReviewFindingsList({
  filter,
  heading,
  caption,
}: {
  /** What the list is narrowed to; kept the same object between renders, so the list is read only when it changes. */
  filter: FindingFilter;
  /** The heading, followed by how many Findings there are. */
  heading: string;
  caption: string;
}) {
  const session = useReviewSession();
  const { submissionId } = session;
  const refusals = useRefusal(session.reviewed);
  const load = useCallback(
    (page: number) => fetchFindings(submissionId, filter, page, FINDINGS_PAGE_SIZE),
    [submissionId, filter],
  );
  return (
    <FindingsList
      load={load}
      refreshKey={session.refreshKey}
      heading={heading}
      caption={caption}
      reviewCell={(finding) => (
        <FindingReviewCell
          finding={finding}
          session={session}
          refusal={refusals.forKey(finding.id, finding.identifier)}
        />
      )}
      after={(items) => (
        <RefusalNotice
          held={refusals.held}
          lead="The review of"
          shown={items.some((finding) => finding.id === refusals.held?.key)}
        />
      )}
    />
  );
}
