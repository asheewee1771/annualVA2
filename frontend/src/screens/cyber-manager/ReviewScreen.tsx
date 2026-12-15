import { useCallback, useMemo, useState } from "react";
import { fetchScanReportModes, reviewScanReport, type ScanReportMode } from "../../api/scanReports.ts";
import { fetchSubmission, type Submission } from "../../api/submissions.ts";
import { AppLink } from "../../app/AppLink.tsx";
import { ErrorPanel } from "../../components/ErrorPanel.tsx";
import { FilterChips, type Chip } from "../../components/FilterChips.tsx";
import { RefusalNotice, RefusalSlots, useRefusalShown } from "../../components/RefusalNotice.tsx";
import { useRefusal, type Refusal } from "../../hooks/useRefusal.ts";
import { useResource, type Resource } from "../../hooks/useResource.ts";
import { NotAllowedNow } from "../shared/NotAllowedNow.tsx";
import { NotApplicableSection } from "../shared/NotApplicableSection.tsx";
import { reportTitle } from "../shared/scanReports.ts";
import { STATE_LABELS } from "../shared/systemStates.ts";
import { BatchesSection } from "./BatchesSection.tsx";
import { auditHistoryPath, CM_INBOX_PATH } from "./paths.ts";
import { CHANGED_SINCE_LAST_REVIEW, NOT_IN_A_BATCH, ReviewFindingsList } from "./ReviewFindingsList.tsx";
import { ReviewForm } from "./ReviewForm.tsx";
import { FinishReview } from "./FinishReview.tsx";
import { ReviewSessionContext, useReviewSession, type ReviewSession } from "./reviewSession.ts";

/**
 * Confirm and Dispute for one justification where the server's `allowed.reviewJustification` for it is true. A refused
 * review reads the screen again, which can turn the key false or take the report out of the section, so the refusal is
 * held by {@link ReviewedJustifications}, which stays mounted, and its problem is shown here, where the form was, while
 * this stays on screen.
 */
function JustificationReview({ report, refusal }: { report: ScanReportMode; refusal: Refusal }) {
  const { submissionId, classification, reviewed } = useReviewSession();
  useRefusalShown(refusal);
  if (report.allowed.reviewJustification) {
    return (
      <ReviewForm
        idPrefix={`review-${report.reportType}`}
        subject={`the not-applicable justification of ${reportTitle(report.reportType)}`}
        classification={classification}
        send={(input) => reviewScanReport(submissionId, report.reportType, report.justificationVersion, input)}
        onReviewed={reviewed}
        refusal={refusal}
      />
    );
  }
  return refusal.problem ? <ErrorPanel problem={refusal.problem} /> : null;
}

/**
 * The Scan Reports marked not applicable: each justification, clearly marked, with its review and its
 * {@link JustificationReview}. The refusals are held here, which survives the read a refusal causes, and one notice
 * shows any that its justification is no longer on screen to show.
 */
function ReviewedJustifications({ reports }: { reports: readonly ScanReportMode[] }) {
  const { reviewed } = useReviewSession();
  const refusals = useRefusal(reviewed);
  return (
    <RefusalSlots>
      <NotApplicableSection
        id="review-not-applicable"
        reports={reports}
        controls={(report) => (
          <JustificationReview
            report={report}
            refusal={refusals.forKey(report.reportType, reportTitle(report.reportType))}
          />
        )}
      />
      <RefusalNotice refusals={refusals} lead="The review of" />
    </RefusalSlots>
  );
}

type FindingsView = "all" | "changed";

/** Every Finding, grouped by batch; or only those changed since their last review, to re-review after a return. */
const VIEWS: readonly Chip<FindingsView>[] = [
  { key: "all", label: "All Findings" },
  { key: "changed", label: "Changed since last review" },
];

/** The Findings whose proposal changed since your last review of them, batched or not, each to review again. */
function ChangedFindingsSection() {
  return (
    <section className="card" aria-labelledby="review-changed">
      <h3 id="review-changed">Findings changed since your last review</h3>
      <p className="muted">
        Proposed again since you last reviewed them. Everything you confirmed and that is not listed here stays
        confirmed; Findings never reviewed are under All Findings.
      </p>
      <ReviewFindingsList
        filter={CHANGED_SINCE_LAST_REVIEW}
        heading="Changed since last review"
        caption="Findings changed since your last review, the most severe first"
      />
    </section>
  );
}

/** Which Quarter the VA Submission is in, its state and the Overdue flag. */
function SubmissionSummary({ submission }: { submission: Submission }) {
  return (
    <p className="muted">
      VA Cycle {submission.cycle}, Q{submission.quarter}: {STATE_LABELS[submission.state]}
      {submission.overdue ? (
        <>
          {" "}
          <span className="flag flag--danger">Overdue</span>
        </>
      ) : null}
    </p>
  );
}

/**
 * Why there are no review controls, when the server's `allowed.review` is false; nothing while it is true, as the key
 * alone offers them. The state only chooses the wording (ADR 0062 item 8): In Review, where the controls would be, the
 * notice the screens show for a false key; in any other state, that it is reviewed only In Review, which holds whoever
 * reads it, and after this Cyber Manager's own Finish review or return as well.
 */
function WhyNoReviewControls({ submission }: { submission: Submission }) {
  if (submission.allowed.review) return null;
  if (submission.state === "IN_REVIEW") return <NotAllowedNow action="review" />;
  return <p className="muted">It can be reviewed only while it is In Review.</p>;
}

/**
 * The VA Submission's summary and why there are no review controls when there are none; the problem of a read that
 * failed beside them, as the last summary read is kept.
 */
function SubmissionHeading({ submission }: { submission: Resource<Submission> }) {
  const { data, error } = submission;
  return (
    <>
      {error ? <ErrorPanel problem={error.problem} /> : null}
      {data ? <SubmissionSummary submission={data} /> : null}
      {data ? <WhyNoReviewControls submission={data} /> : null}
    </>
  );
}

/**
 * The Cyber Manager's review of one VA Submission (story 50): the not-applicable justifications, the Bulk-set batches with
 * their members grouped under them and Confirm batch or Dispute batch for each (story 51), and every other Finding, each
 * with what was proposed and Confirm or Dispute with a comment. Manually Entered Findings and not-applicable Scan Reports
 * are clearly marked (story 52). The controls show only where the server's `allowed.review` is true (ADR 0062): the
 * VA Submission's for the return and Finish review, each Finding's, each batch's and each justification's own for theirs;
 * otherwise the screen says why there are none ({@link WhyNoReviewControls}). The server still decides every refusal,
 * and the screen shows its problem. Everything a person typed is shown as text. After a
 * return, the Changed since last review filter narrows the Findings to those proposed again since (story 56).
 */
export function ReviewScreen({ submissionId, classification }: { submissionId: string; classification: string }) {
  const loadSubmission = useCallback(() => fetchSubmission(submissionId), [submissionId]);
  const loadReports = useCallback(() => fetchScanReportModes(submissionId), [submissionId]);
  const [refreshKey, setRefreshKey] = useState(0);
  const submission = useResource(loadSubmission, refreshKey);
  const reports = useResource(loadReports, refreshKey);
  // The controls that belong to no single record (the return, Finish review) show only when the server says this person
  // may review the VA Submission now; a Finding's, a batch's and a justification's own keys decide theirs (ADR 0062).
  const reviewable = submission.data?.allowed.review ?? false;
  const reviewed = useCallback(() => setRefreshKey((n) => n + 1), []);
  const [view, setView] = useState<FindingsView>("all");
  const session = useMemo<ReviewSession>(
    () => ({ submissionId, reviewable, classification, refreshKey, reviewed }),
    [submissionId, reviewable, classification, refreshKey, reviewed],
  );

  return (
    <ReviewSessionContext.Provider value={session}>
      <div className="card">
        <p>
          <AppLink path={CM_INBOX_PATH}>Back to your inbox</AppLink>
          {" · "}
          <AppLink path={auditHistoryPath(submissionId)}>Audit history</AppLink>
        </p>
        <h2>Review VA Submission</h2>
        <SubmissionHeading submission={submission} />
        {reports.error ? <ErrorPanel problem={reports.error.problem} /> : null}
        {reports.data ? <ReviewedJustifications reports={reports.data} /> : null}
        <FilterChips label="Show Findings" chips={VIEWS} selected={view} onSelect={setView} />
        {view === "changed" ? (
          <ChangedFindingsSection />
        ) : (
          <>
            <BatchesSection />
            <section className="card" aria-labelledby="review-findings">
              <h3 id="review-findings">Findings proposed one by one</h3>
              <ReviewFindingsList
                filter={NOT_IN_A_BATCH}
                heading="Findings not in a batch"
                caption="Findings to review one by one, the most severe first"
              />
            </section>
          </>
        )}
        <FinishReview />
      </div>
    </ReviewSessionContext.Provider>
  );
}
