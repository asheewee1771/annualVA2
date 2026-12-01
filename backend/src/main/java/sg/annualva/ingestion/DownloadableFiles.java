package sg.annualva.ingestion;

import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import sg.annualva.finding.ReportFileDownloads;

/**
 * The files of a VA Submission a download would serve now, for the Findings' proposals, which name the file a rescan
 * replaced or a deletion removed. It reads the live files, as the download does ({@link ReportFiles#content}), and asks
 * each the download's own rule ({@link ReportFileStore.Row#downloadRefusal}), so a replaced file's
 * {@code allowed.download} and the download never disagree (ADR 0062 item 2).
 */
@Component
class DownloadableFiles implements ReportFileDownloads {

    private final ReportFileStore store;

    DownloadableFiles(ReportFileStore store) {
        this.store = store;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<UUID> downloadable(UUID submissionId) {
        return store.ofSubmission(submissionId).stream().filter(file -> file.downloadRefusal().isEmpty())
                .map(ReportFileStore.Row::id).collect(Collectors.toUnmodifiableSet());
    }
}
