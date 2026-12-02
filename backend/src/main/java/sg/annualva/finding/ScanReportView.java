package sg.annualva.finding;

import java.util.List;
import org.jspecify.annotations.Nullable;
import sg.annualva.submission.Submissions;

/**
 * How one Scan Report of a VA Submission is provided, as anyone who may see the System reads it (story 23).
 *
 * @param reportType which of the three Scan Reports
 * @param mode uploaded, not applicable or entered by hand
 * @param justification why it is not applicable or entered by hand, as the SMO/Tech Lead wrote it (data, shown as text,
 *     never logged or audited); null when it is uploaded
 * @param reviewState where the Cyber Manager's review of a not-applicable justification is; null for any other mode
 * @param justificationVersion the version of the justification as read now: it goes up whenever the justification or the
 *     mode changes, and a review of a not-applicable justification names it, so a screen read before a rewrite cannot
 *     confirm the rewrite (ticket 28)
 * @param latestReview for a not-applicable Scan Report, the Cyber Manager's latest review of its justification, with the
 *     wording and the version it was about (story 50, decision 2026-10-24): after a Dispute and a rewrite the review state
 *     is PENDING again and this still shows what was Disputed and why; null for any other mode, and until the first
 *     review
 * @param allowed what the caller may do to the Scan Report now (ADR 0062 item 6)
 * @param allowedModes the modes this Scan Report may be set to, the rule the mode command refuses by (ADR 0062 item 5)
 */
public record ScanReportView(
        ReportType reportType, ReportMode mode, @Nullable String justification, @Nullable ReviewState reviewState,
        int justificationVersion, @Nullable ReviewView latestReview, Allowed allowed, List<ReportMode> allowedModes) {

    /**
     * A Scan Report's Allowed Actions (ADR 0062 items 3 and 6): the VA Submission's keys that its commands pass first,
     * and the Scan Report's own rule.
     *
     * @param changeMode the VA Submission's {@code allowed.edit}, and the Scan Report holds no report file and no
     *     Finding ({@code ScanReportStore.HOLDING_CONTENT}): the checks {@link ScanReports#setMode} refuses {@code
     *     report-not-empty} by, for a change to another mode. Setting the mode it already has (a rewritten
     *     justification) is not refused for content, so the key is about the mode alone
     * @param uploadReportFiles the VA Submission's {@code allowed.edit}, and the mode takes report files
     *     ({@link ReportMode#takesReportFiles}); supporting evidence is not a report file and goes in every mode while
     *     {@code edit} holds
     * @param enterFindings the VA Submission's {@code allowed.edit}, and the mode takes Findings typed in
     *     ({@link ReportMode#takesFindingsByHand})
     * @param reviewJustification the VA Submission's {@code allowed.review}, and the mode has a justification to review
     *     ({@link ReportMode#hasJustificationToReview})
     */
    public record Allowed(boolean changeMode, boolean uploadReportFiles, boolean enterFindings,
            boolean reviewJustification) {

        /**
         * The keys of a Scan Report in this mode, for a caller whose keys on the VA Submission are {@code submission}, each
         * combined with the Scan Report's own rule.
         */
        static Allowed of(Submissions.Allowed submission, ReportMode mode, boolean holdsContent) {
            return new Allowed(submission.edit() && !holdsContent, submission.edit() && mode.takesReportFiles(),
                    submission.edit() && mode.takesFindingsByHand(),
                    submission.review() && mode.hasJustificationToReview());
        }

        /**
         * The VA Submission's keys that a Scan Report reads, as a caller who has just passed
         * {@link Submissions#lockForEdit} has them: {@code edit} is true, and an editable VA Submission is never In
         * Review, so {@code review} is false. The others are not read here.
         */
        private static final Submissions.Allowed EDITING = new Submissions.Allowed(true, false, false, false);

        /**
         * The keys of a Scan Report the SMO/Tech Lead has just written, as {@link #of} gives them for it once it is read,
         * without the read ({@code ScanReportAllowedTest} pins that the write's answer equals the list's).
         */
        static Allowed afterEdit(ReportMode mode, boolean holdsContent) {
            return of(EDITING, mode, holdsContent);
        }
    }
}
