package sg.annualva.finding;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * One proposal of a Finding Status, as the list and the history read it (stories 28 and 35). The texts are what the
 * SMO/Tech Lead typed: data, rendered only as text, never logged or audited. Only the fields of the status are set.
 *
 * @param id the proposal's own id
 * @param status what was proposed
 * @param evidence Remediated: what shows it was fixed
 * @param justification False Positive: why the Finding is not real
 * @param reason Risk Accepted: why the risk is accepted
 * @param approverName Risk Accepted: who accepted it, as free text
 * @param approverRole Risk Accepted: their role, as free text
 * @param approvalMemoFileId Risk Accepted, optional: the supporting evidence file of the VA Submission that is the approval
 *     memo; it is downloaded through the file endpoint, like every evidence file
 * @param plan Remediation Planned: the plan
 * @param targetDate Remediation Planned: the business date (Asia/Singapore) the fix is planned for
 * @param proposedAt when it was proposed (UTC)
 * @param batchId the Bulk-set batch it was proposed in (story 37); null for a proposal made for this Finding alone
 * @param proposedAs who made it: the SMO/Tech Lead, or a rescan that no longer reported the Finding (story 39)
 * @param replacedFile for a rescan's proposal, the file the rescan replaced: where the Finding was last reported. It is
 *     kept, superseded, and downloaded through the file endpoint like any file. For a deletion's proposal, the deleted
 *     file. Null for every other proposal
 */
public record ProposalView(
        UUID id, FindingStatus status, @Nullable String evidence, @Nullable String justification,
        @Nullable String reason, @Nullable String approverName, @Nullable String approverRole,
        @Nullable UUID approvalMemoFileId, @Nullable String plan, @Nullable LocalDate targetDate, Instant proposedAt,
        @Nullable UUID batchId, ProposedAs proposedAs, @Nullable ReplacedFile replacedFile) {

    /**
     * A Scan Report file a rescan replaced or a deletion removed: its id and the name the person gave it (data, shown as
     * text), and what the caller may do to it now.
     */
    public record ReplacedFile(UUID id, String name, Allowed allowed) {

        /**
         * The file as a proposal names it.
         *
         * @param downloadable the files of its VA Submission a download would serve now
         *     ({@link ReportFileDownloads#downloadable})
         */
        static ReplacedFile of(FindingView.SourceFile file, Set<UUID> downloadable) {
            return new ReplacedFile(file.id(), file.name(), new Allowed(downloadable.contains(file.id())));
        }

        /**
         * The replaced file's Allowed Actions (ADR 0062 item 6).
         *
         * @param download its content is served: it is still there (not deleted), passed every stage and was not
         *     disposed of, by the rule the download refuses by. A key never promises success
         */
        public record Allowed(boolean download) {}
    }
}
