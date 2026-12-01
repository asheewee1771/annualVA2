package sg.annualva.finding;

import java.util.Set;
import java.util.UUID;

/**
 * Which of a VA Submission's files could be downloaded now, judged where the files are kept: the Scan Report upload
 * pipeline implements it with the rule the download itself refuses by, so the file a proposal names as replaced says
 * whether it can still be downloaded (ADR 0062 items 2 and 6) without this module reaching up into that one.
 */
public interface ReportFileDownloads {

    /**
     * The VA Submission's files whose content a download would serve now, for a caller who may see it: the live ones that
     * passed every stage and whose content was not disposed of. A deleted file is never among them. Must run in the
     * caller's transaction.
     */
    Set<UUID> downloadable(UUID submissionId);
}
