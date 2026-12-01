package sg.annualva.ingestion;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import sg.annualva.finding.ReportType;

/**
 * A Scan Report file as the API reports it: where it is in the pipeline and, when it was rejected, why. Nothing in it
 * comes from the file's content; the name is the one the person gave it, stripped of any path and control character.
 *
 * @param name the file name as shown to the person; it is data, never markup
 * @param uploadSha256 the SHA-256 of the bytes as received, lower-case hex
 * @param status where the file is in the pipeline
 * @param rejectCode why it was rejected; null for a file that was not
 * @param message the plain sentence for a rejected file (the same every time for a code); null otherwise
 * @param scanAttempts scan attempts made so far, at most three
 * @param detectedFormat the format the bytes were found to be; null before the type check has run
 * @param uploadedAt when it was received (UTC)
 * @param replacesId the parsed report file this one is a rescan of (story 39); null for an ordinary upload
 * @param supersededBy the rescan that replaced this file once that rescan was parsed; null while it has not been. A
 *     superseded file is kept, and can still be downloaded, until an approved disposal list disposes of its content
 * @param supersededByLiveRescan whether a rescan that is still there (not deleted) supersedes this file (ticket 68). A
 *     file whose rescan was deleted keeps {@code supersededBy} but is false here, and can then be deleted itself (ADR 0061)
 * @param contentDisposedAt when an approved disposal deleted a superseded file's content once its VA Submission was
 *     Endorsed (ticket 49); the record stays and a download answers 410 {@code disposed}. Null while the content is held
 * @param stages the order the file went through its stages, one entry each time it entered a status
 * @param allowed what the caller may do to the file now (ADR 0062)
 */
public record ReportFileView(
        UUID id, UUID submissionId, ReportType reportType, FileKind kind, String name, long sizeBytes,
        String uploadSha256, PipelineStatus status, @Nullable RejectCode rejectCode, @Nullable String message, int scanAttempts,
        @Nullable String detectedFormat, Instant uploadedAt, @Nullable UUID replacesId, @Nullable UUID supersededBy,
        boolean supersededByLiveRescan, @Nullable Instant contentDisposedAt,
        List<Stage> stages, Allowed allowed) {

    /** One status the file entered, and when (UTC). */
    public record Stage(PipelineStatus status, Instant at) {}

    /**
     * The file's Allowed Actions for the caller (ADR 0062 items 1, 3 and 6): each key is true when its command would not
     * be refused for any reason the server knows when the file is read, worked out by the rule that command refuses by
     * and, where the command writes to the VA Submission, the VA Submission's own {@code edit}. A key never promises
     * success: the command still decides.
     *
     * @param replace a rescan may replace it: the VA Submission's {@code edit}, its Findings were read, no rescan has
     *     replaced it and none is on its way
     * @param delete it may be deleted: {@code edit}, and it is a report file that no live rescan supersedes
     * @param download its content is served, to anyone who may see it: it passed every stage and was not disposed of
     * @param confirm its scan date and target may be confirmed or corrected: {@code edit}, its Findings were read and no
     *     rescan has replaced it
     * @param useAsEvidence the System's SMO/Tech Lead may name it as an Exemption's evidence file or a Risk Accepted
     *     approval memo: supporting evidence that passed every stage. Whether the request or the proposal that names it
     *     may be made is that action's own key, not this one
     */
    public record Allowed(boolean replace, boolean delete, boolean download, boolean confirm, boolean useAsEvidence) {}
}
