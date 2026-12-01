package sg.annualva.ingestion;

import static sg.annualva.jdbc.Timestamps.instant;
import static sg.annualva.jdbc.Timestamps.requiredInstant;
import static sg.annualva.jdbc.Timestamps.utc;
import static sg.annualva.jdbc.Timestamps.utcOrNull;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import sg.annualva.finding.ReportType;
import sg.annualva.parser.ParsedReport;
import sg.annualva.submission.Submissions;

/**
 * The Scan Report file tables. Constant SQL, named parameters (as-2). Every change the scan job makes is guarded by the
 * state the job read (the status and the attempts), so two instances, or a pass that read an old row, can never both
 * apply an outcome: the loser's update changes nothing and says so.
 *
 * <p>A live report file is one the SMO/Tech Lead has not deleted (ticket 60), and the {@code report_file_live} view (V48)
 * is its one definition (ticket 68, ADR 0061 item 8): every statement here reads and writes files through it, but those
 * that must see deleted files too, which name the table and say why ({@code LiveReportFileReadsTest} lists them).
 */
@Repository
class ReportFileStore {

    /**
     * A file as the table holds it, with the System of its VA Submission.
     *
     * @param quarantineKey where the unscanned bytes are held; null once they are deleted
     * @param cleanKey where the unchanged copy is held; null unless the file passed every stage
     * @param scanTicket the scanner's handle for the current attempt; never shown or logged
     * @param scanSubmittedAt when the current attempt began, or failed to begin
     * @param replacesId the parsed report file this one is a rescan of; null for an ordinary upload
     * @param supersededBy the rescan that replaced this file; null while it has not been
     * @param scanDateConfirmed the business date the SMO/Tech Lead says the scan was made; null until they confirm it
     * @param targetConfirmed the target the SMO/Tech Lead confirmed or corrected; null until they confirm it
     * @param supersededByLiveRescan whether a rescan that is not deleted supersedes this file; false for one never
     *     superseded, and for one whose rescan was deleted since (it stays superseded, ticket 60)
     * @param parsedUnreplaced whether its Findings were read and no rescan has replaced it ({@code PARSED_UNREPLACED}):
     *     the file a rescan may replace and whose scan date and target are confirmed
     * @param hasActiveRescan whether it has an active rescan ({@code HAS_ACTIVE_RESCAN}). That rescan is on its way
     *     through the checks only while the file is {@code parsedUnreplaced}; once it has replaced the file it is still
     *     active. So the two are read together ({@link #replaceRefusal})
     * @param deletable whether the SMO/Tech Lead's deletion would take it ({@code DELETABLE})
     */
    record Row(
            UUID id, UUID submissionId, UUID systemId, ReportType reportType, FileKind kind, String displayName,
            long sizeBytes, String uploadSha256, @Nullable String detectedFormat, @Nullable String quarantineKey,
            @Nullable String cleanKey, PipelineStatus status, @Nullable RejectCode rejectCode,
            @Nullable String scanTicket, int scanAttempts, @Nullable Instant scanSubmittedAt, UUID uploadedBy,
            Instant uploadedAt, @Nullable Instant scanDateFromFile, @Nullable String targetFromFile,
            @Nullable UUID replacesId, @Nullable UUID supersededBy, @Nullable LocalDate scanDateConfirmed,
            @Nullable String targetConfirmed, @Nullable Instant contentDisposedAt, boolean supersededByLiveRescan,
            boolean parsedUnreplaced, boolean hasActiveRescan, boolean deletable) {

        /**
         * Why a rescan may not replace the file; empty when one may. The one rule the replace refuses by, before it
         * quarantines the rescan's bytes, and {@code allowed.replace} reads (ADR 0062 item 2): a file whose Findings were
         * not read, or that a rescan has replaced; then one that has a rescan on its way.
         */
        Optional<NoReplace> replaceRefusal() {
            if (!parsedUnreplaced) {
                return Optional.of(NoReplace.NOT_REPLACEABLE);
            }
            return hasActiveRescan ? Optional.of(NoReplace.RESCAN_ON_ITS_WAY) : Optional.empty();
        }

        /**
         * Why a download of the file's content is refused; empty when it is served. The one rule the download refuses by
         * and {@code allowed.download} reads (ADR 0062 item 2): a file that has not passed every stage there is for it, or
         * whose clean copy was not kept, has nothing to serve; then one whose content an approved disposal deleted.
         */
        Optional<NoDownload> downloadRefusal() {
            if (!status.viewable() || cleanKey == null) {
                return Optional.of(NoDownload.NOT_ACCEPTED);
            }
            return contentDisposedAt == null ? Optional.empty() : Optional.of(NoDownload.DISPOSED);
        }

        /**
         * Whether it can stand as evidence, an Exemption's or a Risk Accepted approval memo: a supporting evidence file
         * that passed every stage there is for one (READY, ADR 0026). The one rule both requests refuse by
         * ({@link ReadyEvidence}) and {@code allowed.useAsEvidence} reads (ADR 0062 item 2).
         */
        boolean readyEvidence() {
            return kind == FileKind.EVIDENCE && status == PipelineStatus.READY;
        }
    }

    /** Why a rescan may not replace a file. */
    enum NoReplace {
        /** Its Findings were not read, or a rescan has replaced it already. */
        NOT_REPLACEABLE,
        /** A rescan of it is on its way through the checks: the one a file may have at a time. */
        RESCAN_ON_ITS_WAY
    }

    /** Why a file's content is not served. */
    enum NoDownload {
        /** It has not passed every stage (it is still checked, or was rejected): "not found", as its content is. */
        NOT_ACCEPTED,
        /** An approved disposal deleted its content; its record is kept (ticket 49). */
        DISPOSED
    }

    /** What a deletion of a report file came to. */
    enum Deletion {
        /** Not a live file of the VA Submission: nothing was written. */
        NOT_FOUND,
        /** Supporting evidence, or a file a live rescan supersedes: nothing was written. */
        NOT_DELETABLE,
        DELETED
    }

    /** One entry of the order a file went through. */
    record Stage(UUID fileId, PipelineStatus status, Instant at) {}

    /** A settled file whose quarantined bytes have not been deleted yet. */
    record Leftover(UUID id, PipelineStatus status, String quarantineKey) {}

    /**
     * What the scan job writes when a file reaches a resting status: the stages it passed through in order (the last is
     * the status it rests in), why it was rejected if it was, and what the checks learnt.
     *
     * @param cleanKey the key of the unchanged copy, for a file that passed every stage
     * @param attempts the scan attempts the file has used when it rests
     * @param parsed what the parser read, for a file that was parsed: its Findings are kept in the same transaction and its
     *     scan date and target are written to the file
     */
    record Settlement(
            List<PipelineStatus> stages, @Nullable RejectCode rejectCode, @Nullable String cleanKey,
            @Nullable String cleanSha256, @Nullable String format, int attempts, @Nullable ParsedReport parsed) {

        PipelineStatus resting() {
            return stages.get(stages.size() - 1);
        }
    }

    /**
     * Whether a live rescan supersedes the file {@code f}: the rescan its {@code superseded_by} names is a live report
     * file. A rescan supersedes a file only once it is parsed, so it is never rejected; one deleted since leaves the file
     * superseded, but by nothing live, and the file can then be deleted too (the user's decision of 2026-11-22).
     */
    private static final String SUPERSEDED_BY_LIVE_RESCAN =
            "EXISTS (SELECT 1 FROM report_file_live r WHERE r.id = f.superseded_by)";

    /**
     * Whether the Findings of the file {@code f} were read and no rescan has replaced it: the one file a rescan may
     * replace ({@code LOCK_REPLACEABLE}, {@code SUPERSEDE}) and whose scan date and target are confirmed
     * ({@code CONFIRM}). Only a machine-readable file is ever PARSED (supporting evidence rests in READY, V13). One whose
     * rescan was deleted since stays superseded (ticket 60), so it is neither replaced again nor confirmed.
     */
    private static final String PARSED_UNREPLACED = "(f.pipeline_status = 'PARSED' AND f.superseded_by IS NULL)";

    /**
     * Whether the file {@code f} has an active rescan (glossary): a live rescan of it that was not rejected, which is the
     * one the index {@code report_file_one_live_rescan_idx} (V47) lets a file have. While the file is not superseded,
     * that rescan is still on its way through the checks, and a second one is refused.
     */
    private static final String HAS_ACTIVE_RESCAN =
            "EXISTS (SELECT 1 FROM report_file_live r WHERE r.replaces_id = f.id AND r.reject_code IS NULL)";

    /**
     * Whether the SMO/Tech Lead's deletion takes the file {@code f} (ticket 60): a machine-readable one that no live
     * rescan supersedes: one never superseded, or one whose rescan was deleted since (the user's decision of 2026-11-22:
     * it stays superseded, and can then go too). Supporting evidence is kept.
     */
    private static final String DELETABLE =
            "(f.kind = 'MACHINE_READABLE' AND NOT " + SUPERSEDED_BY_LIVE_RESCAN + ")";

    /**
     * A file as a read gives it. The last three columns are rules a command's guarded statement refuses by, read by the
     * same fragment for the file's Allowed Actions and for the command's early check (ADR 0062 item 2).
     */
    private static final String COLUMNS =
            "SELECT f.id, f.submission_id, s.system_id, f.report_type, f.kind, f.display_name, f.size_bytes, "
            + "f.upload_sha256, f.detected_format, f.quarantine_key, f.clean_key, f.pipeline_status, f.reject_code, "
            + "f.scan_ticket, f.scan_attempts, f.scan_submitted_at, f.uploaded_by, f.uploaded_at, f.scan_date_from_file, "
            + "f.target_from_file, f.replaces_id, f.superseded_by, f.scan_date_confirmed, f.target_confirmed, "
            + "f.content_disposed_at, " + SUPERSEDED_BY_LIVE_RESCAN + " AS superseded_by_live_rescan, "
            + PARSED_UNREPLACED + " AS parsed_unreplaced, " + HAS_ACTIVE_RESCAN + " AS has_active_rescan, "
            + DELETABLE + " AS deletable ";

    private static final String JOIN_SUBMISSION = "JOIN va_submission s ON s.id = f.submission_id ";

    /** One live file: a deleted one is not found. */
    private static final String FIND = COLUMNS + "FROM report_file_live f " + JOIN_SUBMISSION + "WHERE f.id = :id";

    /**
     * Whether a file, deleted or not, still holds this clean copy. A deleted file keeps its content until its Cycle is
     * disposed of (ADR 0061 item 2), so a pass that lost a race must not discard a copy a deleted row still holds.
     */
    private static final String HOLDS_CLEAN_COPY =
            "SELECT count(*) FROM report_file WHERE id = :id AND clean_key = :key";

    /** The VA Submission's live files: a deleted one is no longer part of it. */
    private static final String OF_SUBMISSION =
            COLUMNS + "FROM report_file_live f " + JOIN_SUBMISSION + "WHERE f.submission_id = :submission ORDER BY f.seq";

    private static final String INSERT =
            "INSERT INTO report_file (submission_id, report_type, kind, display_name, size_bytes, upload_sha256, "
            + "quarantine_key, pipeline_status, uploaded_by, uploaded_at, updated_at, replaces_id) "
            + "VALUES (:submission, :type, :kind, :name, :size, :sha, :quarantine, 'QUARANTINED', :by, :now, :now, "
            + "CAST(:replaces AS uuid)) RETURNING id";

    private static final String INSERT_STAGE =
            "INSERT INTO report_file_stage (file_id, status, entered_at) VALUES (:file, :status, :now)";

    private static final String STAGES =
            "SELECT file_id, status, entered_at FROM report_file_stage WHERE file_id = ANY(CAST(:files AS uuid[])) "
            + "ORDER BY seq";

    /**
     * Files that count against a Scan Report's limit: every live one but the rejected and the superseded (one whose rescan
     * was deleted since included: it stays superseded).
     */
    private static final String COUNT_TOWARDS_LIMIT =
            "SELECT count(*) FROM report_file_live WHERE submission_id = :submission AND report_type = :type "
            + "AND kind = :kind AND reject_code IS NULL AND superseded_by IS NULL";

    /**
     * A parsed file is superseded by its rescan, in the transaction that records the rescan as parsed. Only a live parsed
     * file that nothing has superseded yet; a unique index lets only one rescan of a file be active (not rejected, not
     * deleted), so this applies unless the SMO/Tech Lead deleted the file while its rescan was being checked.
     */
    private static final String SUPERSEDE =
            "UPDATE report_file_live f SET superseded_by = :rescan, superseded_at = :now, updated_at = :now "
            + "WHERE f.id = :id AND " + PARSED_UNREPLACED;

    /**
     * The scan date and target the SMO/Tech Lead confirmed, only on a live parsed file that no rescan has replaced: a file
     * that is being superseded waits for the settlement that supersedes it, and then is not changed.
     */
    private static final String CONFIRM =
            "UPDATE report_file_live f SET scan_date_confirmed = :scanDate, target_confirmed = :target, "
            + "updated_at = :now WHERE f.id = :id AND f.submission_id = :submission AND " + PARSED_UNREPLACED;

    /** The live files with the scanner; one deleted while it was there is left, and its verdict is never asked for. */
    private static final String IN_FLIGHT =
            "SELECT id FROM report_file_live WHERE pipeline_status = 'SCAN_SUBMITTED' ORDER BY seq";

    private static final String COUNT_IN_FLIGHT =
            "SELECT count(*) FROM report_file_live WHERE pipeline_status = 'SCAN_SUBMITTED'";

    /**
     * Live quarantined files whose next attempt is due: never tried, or last tried at least an attempt timeout ago. A
     * deleted file is never sent.
     */
    private static final String WAITING =
            "SELECT id FROM report_file_live WHERE pipeline_status = 'QUARANTINED' "
            + "AND (scan_submitted_at IS NULL OR scan_submitted_at <= :due) ORDER BY seq LIMIT :limit";

    /**
     * The row as the job read it: its status and attempts unchanged and, as each statement is made through the view, not
     * deleted since. A pass that lost a race, or read a file the SMO/Tech Lead has since deleted, changes nothing.
     */
    private static final String AS_READ = "WHERE id = :id AND pipeline_status = :from AND scan_attempts = :attempts";

    /** A scan attempt began: the file is with the scanner, under a new ticket. Applies only to the row the job read. */
    private static final String ATTEMPT_STARTED =
            "UPDATE report_file_live SET pipeline_status = 'SCAN_SUBMITTED', scan_ticket = :ticket, "
            + "scan_attempts = scan_attempts + 1, scan_submitted_at = :now, updated_at = :now " + AS_READ;

    /** An attempt could not be made: it still counts, and the next one waits the attempt timeout from now. */
    private static final String ATTEMPT_FAILED =
            "UPDATE report_file_live SET scan_attempts = scan_attempts + 1, scan_submitted_at = :now, updated_at = :now "
            + AS_READ;

    /** The file rests in a new status: every column the checks learnt is written at once. */
    private static final String SETTLE =
            "UPDATE report_file_live SET pipeline_status = :status, reject_code = :code, "
            + "clean_key = COALESCE(:clean, clean_key), clean_sha256 = COALESCE(:sha, clean_sha256), "
            + "detected_format = COALESCE(:format, detected_format), scan_ticket = NULL, scan_attempts = :after, "
            + "scan_date_from_file = :scanDate, target_from_file = :target, "
            + "updated_at = :now " + AS_READ;

    /**
     * Settled files that still hold quarantined bytes: the bytes are deleted after the commit that settled them. A file
     * deleted while it was still being checked is as good as settled: nothing will scan its bytes any more. So this reads
     * the table, deleted files included, and is the one read of {@code deleted_at}.
     */
    private static final String LEFTOVERS =
            "SELECT id, pipeline_status, quarantine_key FROM report_file WHERE quarantine_key IS NOT NULL "
            + "AND (pipeline_status NOT IN ('QUARANTINED', 'SCAN_SUBMITTED') OR deleted_at IS NOT NULL) "
            + "ORDER BY updated_at, seq LIMIT 200";

    /**
     * A file the SMO/Tech Lead is about to delete, held until the transaction ends: whether it is a live file of this VA
     * Submission. A settlement of the file, or the supersede of it by a rescan, waits for the deletion, or the deletion
     * for them; once this returns, the row is held and {@code DELETE}, a new statement, reads it as it now is. The lock is
     * the one an update of the row's other columns takes (as the single statement of ticket 60 took), so it blocks the
     * settlement's writes but not a row that only refers to the file.
     */
    private static final String LOCK_DELETABLE =
            "SELECT count(*) FROM (SELECT id FROM report_file_live WHERE id = :id AND submission_id = :submission "
            + "FOR NO KEY UPDATE) held";

    /**
     * The SMO/Tech Lead deletes a report file (ticket 60) that {@code LOCK_DELETABLE} holds: only a machine-readable one of
     * this VA Submission that no live rescan supersedes: one never superseded, or one whose rescan was deleted since (the
     * user's decision of 2026-11-22: it stays superseded, and can then go too). A parsed rescan is deleted like any file.
     * The rescan the check reads is another row: one whose deletion has not committed yet still counts as live, so the
     * answer is a refusal, never a file superseded by nothing live and still held. It is the one write of
     * {@code deleted_at}, which takes the row out of the view.
     */
    private static final String DELETE =
            "UPDATE report_file_live f SET deleted_at = :now, deleted_by = :by, updated_at = :now "
            + "WHERE f.id = :id AND f.submission_id = :submission AND " + DELETABLE;

    /**
     * A file a rescan is about to be kept for, held until the transaction ends: whether it is still a live parsed file
     * that no rescan has superseded.
     */
    private static final String LOCK_REPLACEABLE =
            "SELECT count(*) FROM (SELECT f.id FROM report_file_live f WHERE f.id = :id AND " + PARSED_UNREPLACED
            + " FOR UPDATE) held";

    /**
     * A rescan whose replaced file was deleted while it was being checked settles as an ordinary upload, and no longer
     * says it replaces anything. The rescan is live: its settlement, in the same transaction, was written through the view.
     */
    private static final String FORGET_REPLACED =
            "UPDATE report_file_live SET replaces_id = NULL, updated_at = :now WHERE id = :id";

    /**
     * A delete that failed moves the file to the back of the sweep, so the files not yet tried come first. The sweep
     * ({@code LEFTOVERS}) includes deleted files, so this writes the table.
     */
    private static final String DEFER_RELEASE = "UPDATE report_file SET updated_at = :now WHERE id = :id";

    /** The sweep forgets the quarantine key of a file whose bytes are gone, a deleted file's too, so it writes the table. */
    private static final String CLEAR_QUARANTINE_KEY =
            "UPDATE report_file SET quarantine_key = NULL WHERE id = :id AND quarantine_key = :key";

    private final JdbcClient jdbc;

    ReportFileStore(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Records a quarantined file and the first stage it entered.
     *
     * @param replacesId the parsed report file it is a rescan of, or null for an ordinary upload
     * @throws org.springframework.dao.DuplicateKeyException when that file already has a rescan on its way or parsed
     */
    UUID insert(Submissions.EditTarget submission, ReportType type, FileKind kind, String displayName, long sizeBytes,
            String sha256, String quarantineKey, UUID uploadedBy, Instant now, @Nullable UUID replacesId) {
        UUID id = jdbc.sql(INSERT)
                .param("submission", submission.submissionId())
                .param("type", type.name())
                .param("kind", kind.name())
                .param("name", displayName)
                .param("size", sizeBytes)
                .param("sha", sha256)
                .param("quarantine", quarantineKey)
                .param("by", uploadedBy)
                .param("now", utc(now))
                .param("replaces", replacesId)
                .query(UUID.class)
                .single();
        stage(id, PipelineStatus.QUARANTINED, now);
        return id;
    }

    /** @return whether the file was a parsed one that nothing had superseded */
    boolean supersede(UUID fileId, UUID rescanId, Instant now) {
        return jdbc.sql(SUPERSEDE).param("id", fileId).param("rescan", rescanId).param("now", utc(now)).update() == 1;
    }

    /**
     * Deletes a report file of the VA Submission, by this person, now: it holds the file's row first
     * ({@code LOCK_DELETABLE}), then marks it in a new statement that reads the row as it is once held ({@code DELETE},
     * ADR 0061 item 8).
     *
     * @return {@link Deletion#NOT_FOUND} for a file that is not a live file of this VA Submission (a deletion of it that
     *     committed while this waited included); {@link Deletion#NOT_DELETABLE} for supporting evidence or a file a live
     *     rescan supersedes, and nothing was written; otherwise {@link Deletion#DELETED}
     */
    Deletion delete(Submissions.EditTarget submission, UUID fileId, UUID by, Instant now) {
        if (jdbc.sql(LOCK_DELETABLE).param("id", fileId).param("submission", submission.submissionId())
                .query(Long.class).single() == 0) {
            return Deletion.NOT_FOUND;
        }
        boolean marked = jdbc.sql(DELETE).param("id", fileId).param("submission", submission.submissionId())
                .param("by", by).param("now", utc(now)).update() == 1;
        return marked ? Deletion.DELETED : Deletion.NOT_DELETABLE;
    }

    /** Holds the file a rescan replaces; whether it can still be replaced (parsed, not superseded, not deleted). */
    boolean lockReplaceable(UUID fileId) {
        return jdbc.sql(LOCK_REPLACEABLE).param("id", fileId).query(Long.class).single() == 1;
    }

    /** The rescan no longer replaces anything: the file it was a rescan of was deleted while it was being checked. */
    void forgetReplaced(UUID rescanId, Instant now) {
        jdbc.sql(FORGET_REPLACED).param("id", rescanId).param("now", utc(now)).update();
    }

    /** @return whether the file was still a parsed one that no rescan had replaced; false means nothing was written */
    boolean confirm(Submissions.EditTarget submission, UUID fileId, LocalDate scanDate, String target, Instant now) {
        return jdbc.sql(CONFIRM).param("id", fileId).param("submission", submission.submissionId()).param("scanDate", scanDate).param("target", target)
                .param("now", utc(now)).update() == 1;
    }

    /** One live file; empty for one that was deleted or does not exist. */
    Optional<Row> find(UUID id) {
        return jdbc.sql(FIND).param("id", id).query((rs, row) -> row(rs)).optional();
    }

    /** Whether the file, deleted or not, still holds the clean copy under this key. */
    boolean holdsCleanCopy(UUID id, String cleanKey) {
        return jdbc.sql(HOLDS_CLEAN_COPY).param("id", id).param("key", cleanKey).query(Long.class).single() == 1;
    }

    /** The VA Submission's live files, oldest first. */
    List<Row> ofSubmission(UUID submissionId) {
        return jdbc.sql(OF_SUBMISSION).param("submission", submissionId).query((rs, row) -> row(rs)).list();
    }

    int countTowardsLimit(UUID submissionId, ReportType type, FileKind kind) {
        return jdbc.sql(COUNT_TOWARDS_LIMIT)
                .param("submission", submissionId)
                .param("type", type.name())
                .param("kind", kind.name())
                .query(Integer.class)
                .single();
    }

    /** The order each of these files went through its stages, by file. */
    Map<UUID, List<Stage>> stages(Collection<UUID> fileIds) {
        Map<UUID, List<Stage>> byFile = new HashMap<>();
        if (fileIds.isEmpty()) {
            return byFile;
        }
        jdbc.sql(STAGES)
                .param("files", fileIds.stream().map(UUID::toString).toArray(String[]::new))
                .query((rs, row) -> new Stage(rs.getObject("file_id", UUID.class),
                        PipelineStatus.valueOf(rs.getString("status")),
                        requiredInstant(rs, "entered_at")))
                .list()
                .forEach(stage -> byFile.computeIfAbsent(stage.fileId(), id -> new ArrayList<>()).add(stage));
        return byFile;
    }

    /** The files with the scanner, oldest first. */
    List<UUID> inFlight() {
        return jdbc.sql(IN_FLIGHT).query(UUID.class).list();
    }

    int countInFlight() {
        return jdbc.sql(COUNT_IN_FLIGHT).query(Integer.class).single();
    }

    /** The quarantined files whose next attempt is due, oldest first; {@code due} is now minus the attempt timeout. */
    List<UUID> waiting(int limit, Instant due) {
        return jdbc.sql(WAITING).param("limit", limit).param("due", utc(due)).query(UUID.class).list();
    }

    /** @return whether the file was still as the job read it; false means another pass moved it first */
    boolean attemptStarted(Row file, String ticket, Instant now) {
        boolean applied = jdbc.sql(ATTEMPT_STARTED).param("id", file.id()).param("ticket", ticket)
                .param("from", file.status().name()).param("attempts", file.scanAttempts()).param("now", utc(now))
                .update() == 1;
        if (applied) {
            stage(file.id(), PipelineStatus.SCAN_SUBMITTED, now);
        }
        return applied;
    }

    /** @return whether the file was still as the job read it */
    boolean attemptFailed(Row file, Instant now) {
        return jdbc.sql(ATTEMPT_FAILED).param("id", file.id()).param("from", file.status().name())
                .param("attempts", file.scanAttempts()).param("now", utc(now)).update() == 1;
    }

    /** @return whether the file was still as the job read it; false means nothing was written */
    boolean settle(Row file, Settlement settlement, Instant now) {
        boolean applied = jdbc.sql(SETTLE).param("id", file.id()).param("status", settlement.resting().name())
                .param("code", settlement.rejectCode() == null ? null : settlement.rejectCode().name())
                .param("clean", settlement.cleanKey()).param("sha", settlement.cleanSha256())
                .param("format", settlement.format())
                .param("from", file.status().name()).param("attempts", file.scanAttempts())
                .param("after", settlement.attempts())
                .param("scanDate", scanDate(settlement.parsed()))
                .param("target", settlement.parsed() == null ? null : settlement.parsed().metadata().target())
                .param("now", utc(now)).update() == 1;
        if (applied) {
            settlement.stages().forEach(status -> stage(file.id(), status, now));
        }
        return applied;
    }

    List<Leftover> leftovers() {
        return jdbc.sql(LEFTOVERS)
                .query((rs, row) -> new Leftover(rs.getObject("id", UUID.class),
                        PipelineStatus.valueOf(rs.getString("pipeline_status")), rs.getString("quarantine_key")))
                .list();
    }

    void deferRelease(UUID id, Instant now) {
        jdbc.sql(DEFER_RELEASE).param("id", id).param("now", utc(now)).update();
    }

    /** Forgets the quarantined bytes once they are really gone. */
    void clearQuarantineKey(UUID id, String key) {
        jdbc.sql(CLEAR_QUARANTINE_KEY).param("id", id).param("key", key).update();
    }

    private void stage(UUID fileId, PipelineStatus status, Instant now) {
        jdbc.sql(INSERT_STAGE).param("file", fileId).param("status", status.name()).param("now", utc(now)).update();
    }

    private static @Nullable OffsetDateTime scanDate(@Nullable ParsedReport parsed) {
        Instant scanned = parsed == null ? null : parsed.metadata().scanDate();
        return utcOrNull(scanned);
    }

    private static Row row(ResultSet rs) throws SQLException {
        String code = rs.getString("reject_code");
        return new Row(rs.getObject("id", UUID.class), rs.getObject("submission_id", UUID.class),
                rs.getObject("system_id", UUID.class), ReportType.valueOf(rs.getString("report_type")),
                FileKind.valueOf(rs.getString("kind")), rs.getString("display_name"), rs.getLong("size_bytes"),
                rs.getString("upload_sha256"), rs.getString("detected_format"), rs.getString("quarantine_key"),
                rs.getString("clean_key"), PipelineStatus.valueOf(rs.getString("pipeline_status")),
                code == null ? null : RejectCode.valueOf(code), rs.getString("scan_ticket"),
                rs.getInt("scan_attempts"), instant(rs, "scan_submitted_at"),
                rs.getObject("uploaded_by", UUID.class), requiredInstant(rs, "uploaded_at"),
                instant(rs, "scan_date_from_file"), rs.getString("target_from_file"),
                rs.getObject("replaces_id", UUID.class), rs.getObject("superseded_by", UUID.class),
                rs.getObject("scan_date_confirmed", LocalDate.class), rs.getString("target_confirmed"),
                instant(rs, "content_disposed_at"), rs.getBoolean("superseded_by_live_rescan"),
                rs.getBoolean("parsed_unreplaced"), rs.getBoolean("has_active_rescan"), rs.getBoolean("deletable"));
    }

}
